package com.sunmi.tapro.taplink.communication.lan.session

/** Wire-only models; ownership and transaction rules belong to the shared session core. */
data class LanRequestReference(val traceId: String, val transactionRequestId: String? = null)
data class LanRecoveryResult(val status: String, val traceId: String, val transactionRequestId: String? = null)
data class LanControlMessage(
    val type: String,
    val operationId: String? = null,
    val terminalSn: String? = null,
    val intent: String? = null,
    val attemptSeq: Long? = null,
    val resumeHostInstanceId: String? = null,
    val resumeOwnerEpoch: Long? = null,
    val resumeRequest: LanRequestReference? = null,
    val hostInstanceId: String? = null,
    val ownerEpoch: Long? = null,
    val connectionId: String? = null,
    val result: String? = null,
    val reason: String? = null,
    val canAcceptTransaction: Boolean? = null,
    val stateSeq: Long? = null,
    val capabilities: List<String>? = null,
    val taproVersion: String? = null,
    val recovery: LanRecoveryResult? = null,
    val networkStatus: String? = null
)
sealed class LanDecodeResult {
    data class Decoded(val message: LanControlMessage) : LanDecodeResult()
    data class Invalid(val reason: String = "PROTOCOL_ERROR", val operationId: String? = null) : LanDecodeResult()
    data class BusinessPayload(val bytes: ByteArray) : LanDecodeResult()
}
