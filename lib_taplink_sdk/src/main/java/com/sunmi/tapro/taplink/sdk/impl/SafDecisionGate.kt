package com.sunmi.tapro.taplink.sdk.impl

import java.util.concurrent.atomic.AtomicBoolean

/** One-use, deadline-bound merchant decision tied to an exact terminal confirmation. */
internal class SafDecisionGate(
    val transactionRequestId: String,
    val referenceOrderId: String,
    val connectionGeneration: Long,
    timeoutSeconds: Int,
    private val nowNanos: () -> Long = System::nanoTime
) {
    private val used = AtomicBoolean(false)
    private val deadlineNanos = nowNanos() + timeoutSeconds * 1_000_000_000L

    fun trySubmit(): Boolean = nowNanos() < deadlineNanos && used.compareAndSet(false, true)

    fun expire() { used.set(true) }

    fun matchesAck(transactionId: String, orderId: String, generation: Long): Boolean =
        transactionRequestId == transactionId && referenceOrderId == orderId &&
            connectionGeneration == generation
}
