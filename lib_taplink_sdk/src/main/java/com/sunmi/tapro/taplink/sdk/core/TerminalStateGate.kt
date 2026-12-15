package com.sunmi.tapro.taplink.sdk.core

/**
 * One terminal's availability cache and one unsent state-confirmation operation.
 * Transport adapters supply policy values, identity, monotonic time and a cancellable timer.
 * Network calls and consumer callbacks run after releasing the state lock.
 */
internal class TerminalStateGate(
    private val freshnessMs: Long,
    private val confirmationBudgetMs: Long,
    private val nowMs: () -> Long,
    private val schedule: (Long, () -> Unit) -> (() -> Unit),
    private val requestState: (String, Long) -> Unit
) {
    enum class Result { READY, BUSY, UNCONNECTED }
    private data class Snapshot(val generation: String, val revision: Long, val canAccept: Boolean, val receivedAt: Long)
    private class Pending(val generation: String, val operationId: Long, val deadline: Long, val callback: (Result) -> Unit) {
        var cancel: (() -> Unit)? = null
    }
    private val lock = Any()
    private var snapshot: Snapshot? = null
    private var pending: Pending? = null
    private var nextOperation = 0L

    init { require(freshnessMs > 0 && confirmationBudgetMs > 0) }

    fun connected(generation: String, revision: Long, canAccept: Boolean) {
        require(generation.isNotBlank() && revision >= 0)
        val old = synchronized(lock) {
            snapshot = Snapshot(generation, revision, canAccept, nowMs())
            pending.also { pending = null }
        }
        complete(old, Result.UNCONNECTED)
    }

    fun update(generation: String, revision: Long, canAccept: Boolean) {
        synchronized(lock) { updateLocked(generation, revision, canAccept) }
    }

    fun check(inFlight: Boolean, callback: (Result) -> Unit) =
        check(inFlight, false, confirmationBudgetMs, callback)

    fun check(inFlight: Boolean, forceConfirmation: Boolean,
        budgetMs: Long, callback: (Result) -> Unit) {
        val budget = minOf(budgetMs, confirmationBudgetMs).coerceAtLeast(0L)
        var immediate: Result? = null
        val attempt = synchronized(lock) {
            val current = snapshot
            immediate = when {
                inFlight -> Result.BUSY
                current == null -> Result.UNCONNECTED
                pending != null -> Result.BUSY
                !forceConfirmation && isFresh(current) -> availability(current)
                else -> null
            }
            if (immediate != null) null else Pending(current!!.generation, ++nextOperation,
                nowMs() + budget, callback).also { pending = it }
        }
        if (attempt == null) { callback(requireNotNull(immediate)); return }
        val cancel = schedule(budget) { expire(attempt) }
        val active = synchronized(lock) {
            if (pending === attempt) { attempt.cancel = cancel; true } else false
        }
        if (!active) { cancel(); return }
        if (nowMs() >= attempt.deadline) { expire(attempt); return }
        try {
            requestState(attempt.generation, attempt.operationId)
        } catch (_: Exception) {
            fail(attempt)
        }
    }

    fun result(generation: String, operationId: Long, revision: Long?, canAccept: Boolean?) {
        var outcome: Result? = null
        val attempt = synchronized(lock) {
            val current = pending ?: return
            if (current.generation != generation || current.operationId != operationId) return
            outcome = when {
                nowMs() >= current.deadline -> Result.UNCONNECTED
                revision == null || revision < 0 || canAccept == null -> Result.UNCONNECTED
                else -> {
                    val cached = snapshot
                    if (cached?.generation == generation && revision == cached.revision && canAccept == cached.canAccept) {
                        // An operation-correlated confirmation proves the unchanged state is current.
                        snapshot = cached.copy(receivedAt = nowMs())
                    } else updateLocked(generation, revision, canAccept)
                    snapshot?.takeIf(::isFresh)?.let(::availability)
                }
            }
            // A stale response cannot refresh the cache. A newer STATE already received may
            // satisfy this response, using that newer snapshot rather than its older payload.
            if (outcome == null) return
            pending = null
            current
        }
        complete(attempt, requireNotNull(outcome))
    }

    fun cancelConfirmation() {
        val old = synchronized(lock) { pending.also { pending = null } }
        old?.cancel?.invoke()
    }

    fun disconnected() {
        val old = synchronized(lock) {
            snapshot = null
            pending.also { pending = null }
        }
        complete(old, Result.UNCONNECTED)
    }

    /** Init owns its existing pending-request error contract; drop only the confirmation here. */
    fun reset() {
        val old = synchronized(lock) {
            snapshot = null
            pending.also { pending = null }
        }
        old?.cancel?.invoke()
    }

    private fun updateLocked(generation: String, revision: Long, canAccept: Boolean) {
        val current = snapshot ?: return
        if (current.generation == generation && revision > current.revision) {
            snapshot = Snapshot(generation, revision, canAccept, nowMs())
        }
    }
    private fun isFresh(value: Snapshot): Boolean = nowMs() - value.receivedAt < freshnessMs
    private fun availability(value: Snapshot) = if (value.canAccept) Result.READY else Result.BUSY
    private fun expire(attempt: Pending) = fail(attempt)
    private fun fail(attempt: Pending) {
        val claimed = synchronized(lock) {
            if (pending !== attempt) false else { pending = null; true }
        }
        if (claimed) complete(attempt, Result.UNCONNECTED)
    }
    private fun complete(attempt: Pending?, result: Result) {
        if (attempt == null) return
        attempt.cancel?.invoke()
        attempt.callback(result)
    }
}
