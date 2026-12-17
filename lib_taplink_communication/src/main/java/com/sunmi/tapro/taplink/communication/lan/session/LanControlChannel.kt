package com.sunmi.tapro.taplink.communication.lan.session

/**
 * One physical candidate connection. Its owner serializes these methods with transport events.
 * Callbacks enter the owner's state/dispatch queues; application listeners are not invoked here.
 * No socket retries, transaction timers or terminal ownership decisions are made by this adapter.
 */
class LanControlChannel(
    private val connectRequest: LanControlMessage,
    private val sendBytes: (ByteArray) -> Unit,
    private val onReady: (LanControlMessage?) -> Unit,
    private val onControl: (LanControlMessage) -> Unit,
    private val onBusiness: (ByteArray) -> Unit,
    private val onFailure: (String, LanControlMessage?) -> Unit
) {
    private enum class Phase { NEW, PENDING, LEGACY, READY, CLOSED }
    private var phase = Phase.NEW
    private var accepted: LanControlMessage? = null

    init { require(connectRequest.type == "CONNECT") }

    fun onOpen(selectedSubprotocol: String?) {
        if (phase != Phase.NEW) return
        when (selectedSubprotocol) {
            null, "" -> { phase = Phase.LEGACY; onReady(null) }
            LanControlCodec.SUBPROTOCOL -> {
                phase = Phase.PENDING
                val frame = try { LanControlCodec.encode(connectRequest) }
                    catch (_: IllegalArgumentException) { fail("PROTOCOL_ERROR"); return }
                sendBytes(frame)
            }
            else -> fail("UNSUPPORTED_PROTOCOL")
        }
    }

    fun onFrame(bytes: ByteArray, isText: Boolean = true) {
        when (phase) {
            Phase.NEW, Phase.CLOSED -> return
            Phase.LEGACY -> { onBusiness(bytes.copyOf()); return }
            else -> Unit
        }
        when (val decoded = LanControlCodec.decode(bytes)) {
            is LanDecodeResult.Invalid -> fail(decoded.reason)
            is LanDecodeResult.BusinessPayload -> {
                if (phase == Phase.READY) onBusiness(decoded.bytes) else fail("PROTOCOL_ERROR")
            }
            is LanDecodeResult.Decoded -> {
                if (!isText) fail("PROTOCOL_ERROR")
                else if (phase == Phase.PENDING) acceptResult(decoded.message) else routeControl(decoded.message)
            }
        }
    }

    fun close() { phase = Phase.CLOSED }

    private fun acceptResult(message: LanControlMessage) {
        if (message.type != "CONNECT_RESULT" ||
            (message.operationId != null && message.operationId != connectRequest.operationId)) {
            fail("PROTOCOL_ERROR", message)
            return
        }
        if (connectRequest.terminalSn != null && message.terminalSn != connectRequest.terminalSn) {
            fail("TERMINAL_MISMATCH", message)
            return
        }
        if (message.result == "REJECTED") {
            val recovery = message.recovery
            val original = connectRequest.resumeRequest
            if (recovery != null && (original == null || recovery.traceId != original.traceId ||
                    recovery.transactionRequestId != original.transactionRequestId)) {
                fail("PROTOCOL_ERROR", message)
                return
            }
            fail(message.reason ?: "PROTOCOL_ERROR", message)
            return
        }
        if (message.operationId != connectRequest.operationId || !matchesOriginalRequest(message)) {
            fail("PROTOCOL_ERROR", message)
            return
        }
        // RECOVER and QUICK may only continue the original Host/owner generation. EXPLICIT
        // without an in-flight request may obtain a new grant after its previous context expired.
        val mustResume = connectRequest.intent == "RECOVER" || connectRequest.resumeRequest != null ||
            (connectRequest.intent == "QUICK" && connectRequest.resumeHostInstanceId != null)
        if (mustResume && (connectRequest.resumeHostInstanceId == null ||
            message.hostInstanceId != connectRequest.resumeHostInstanceId || message.ownerEpoch != connectRequest.resumeOwnerEpoch)) {
            fail("PROTOCOL_ERROR", message)
            return
        }
        accepted = message
        phase = Phase.READY
        onReady(message)
    }

    private fun matchesOriginalRequest(message: LanControlMessage): Boolean {
        val request = connectRequest.resumeRequest
        val recovery = message.recovery
        if (request == null) return recovery == null
        return recovery?.status == "RESUMED" && recovery.traceId == request.traceId &&
            recovery.transactionRequestId == request.transactionRequestId
    }

    private fun routeControl(message: LanControlMessage) {
        val owner = accepted ?: return
        // Idempotent replay of the accepted CONNECT_RESULT never emits another connection callback.
        if (message == owner) return
        if (message.terminalSn != owner.terminalSn || message.hostInstanceId != owner.hostInstanceId) return
        if (message.ownerEpoch != null && message.ownerEpoch != owner.ownerEpoch) return
        if (message.connectionId != null && message.connectionId != owner.connectionId) return
        when (message.type) {
            "STATE", "REVOKED", "STATE_RESULT", "RELEASE_RESULT" -> onControl(message)
            else -> fail("PROTOCOL_ERROR", message)
        }
    }

    private fun fail(reason: String, message: LanControlMessage? = null) {
        if (phase == Phase.CLOSED) return
        phase = Phase.CLOSED
        onFailure(reason, message)
    }
}
