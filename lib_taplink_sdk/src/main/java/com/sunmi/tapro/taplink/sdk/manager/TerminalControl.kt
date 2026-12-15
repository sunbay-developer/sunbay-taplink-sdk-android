package com.sunmi.tapro.taplink.sdk.manager

/** A verified physical connection. Wire identifiers and messages stay inside its adapter. */
internal interface TerminalControl {
    val terminalSn: String
    val generation: String
    val state: TerminalControlState
    fun observe(listener: (Long?, TerminalControlState) -> Unit)
    fun query(operationId: Long)
}

internal data class TerminalControlState(val revision: Long, val canAccept: Boolean, val receivedAtMs: Long,
    val networkStatus: String? = null)
internal data class TerminalRequestReference(val traceId: String, val transactionRequestId: String?)
