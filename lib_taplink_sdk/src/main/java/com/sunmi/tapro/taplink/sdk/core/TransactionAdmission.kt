package com.sunmi.tapro.taplink.sdk.core

/** Per-terminal ownership, independent of transport, wall clock and callback execution thread. */
internal class TransactionAdmission<C> {
    class Lease<C> internal constructor(val requestId: String?, val callback: C)
    private var active: Lease<C>? = null
    private var submitted = false
    private var retired = false

    @Synchronized
    fun retireIfIdle(): Boolean {
        if (active != null) return false
        retired = true
        return true
    }

    @Synchronized
    fun acquire(requestId: String?, callback: C): Lease<C>? {
        if (retired || active != null) return null
        return Lease(requestId, callback).also { active = it; submitted = false }
    }

    /** Claims the send exactly once; disconnect can retire a pending lease before this point. */
    @Synchronized
    fun submit(lease: Lease<C>): Boolean {
        if (active !== lease || submitted) return false
        submitted = true
        return true
    }

    /** Object identity fences late results even if a caller reuses a business request ID. */
    @Synchronized
    fun complete(lease: Lease<C>): Boolean {
        if (active !== lease) return false
        active = null
        submitted = false
        return true
    }

    @Synchronized
    fun isActive(lease: Lease<C>): Boolean = active === lease

    @Synchronized
    fun cancelPending(): Lease<C>? {
        if (submitted) return null
        return active.also { active = null }
    }

    @Synchronized
    fun hasOwner(): Boolean = active != null

    @Synchronized
    fun clear() { active = null; submitted = false }
}
