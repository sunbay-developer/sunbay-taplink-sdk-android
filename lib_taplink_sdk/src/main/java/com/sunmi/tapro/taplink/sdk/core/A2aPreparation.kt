package com.sunmi.tapro.taplink.sdk.core

/** SPEC-SDK-CORE-CONTRACT-001 A2AI-R3/R5/R7: one unsent operation, one monotonic budget. */
internal class A2aPreparation(
    private val now: () -> Long,
    private val ready: () -> Unit,
    private val failed: (String, String) -> Unit
) {
    private val deadline = now() + 60_000L
    private enum class Phase { INITIALIZING, CONFIRMING, DONE }
    private var phase = Phase.INITIALIZING
    private val cleanups = mutableListOf<() -> Unit>()

    fun addCleanup(cleanup: () -> Unit) {
        val ended = synchronized(this) {
            if (phase == Phase.DONE) true else { cleanups.add(cleanup); false }
        }
        if (ended) cleanup()
    }

    fun remainingMillis(): Long = (deadline - now()).coerceAtLeast(0L)

    fun beginConfirmation(): Boolean {
        if (remainingMillis() == 0L) { timeout(); return false }
        return synchronized(this) {
            if (phase != Phase.INITIALIZING) false else { phase = Phase.CONFIRMING; true }
        }
    }

    fun isActive(): Boolean = synchronized(this) { phase != Phase.DONE }
    fun timeout() = finish("212", "Tapro initialization timed out")
    fun fail(code: String, message: String) {
        if (remainingMillis() == 0L) timeout() else finish(code, message)
    }
    fun succeed() {
        if (remainingMillis() == 0L) timeout() else finish(null, null)
    }

    private fun finish(code: String?, message: String?) {
        val cleanup = synchronized(this) {
            if (phase == Phase.DONE) return
            phase = Phase.DONE
            cleanups.toList().also { cleanups.clear() }
        }
        cleanup.forEach { it() }
        if (code == null) ready() else failed(code, requireNotNull(message))
    }
}
