package com.sunmi.tapro.taplink.sdk.model

/** A connection outcome with verified terminal identity, or null before identity is established. */
internal data class TerminalConnectionEvent(
    val terminalSn: String?,
    val operationId: String,
    val type: TerminalConnectionEventType,
    val code: String? = null,
    val reason: String? = null,
    val taproVersion: String? = null,
    val recovery: TransactionRecoveryStatus? = null,
    val originalTraceId: String? = null,
    val transactionRequestId: String? = null
)

internal enum class TerminalConnectionEventType { CONNECTED, DISCONNECTED, ERROR }

internal enum class TransactionRecoveryStatus { RESUMED, COMPLETED, NOT_FOUND, REJECTED }
