package com.sunmi.tapro.taplink.communication.lan.session

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** LAN-RC1 control framing only. This codec never authenticates an owner or dispatches a payment. */
object LanControlCodec {
    const val SUBPROTOCOL = "taplink.lan.session.v1"
    const val CHANNEL = "taplink.connection"
    const val MAX_CONTROL_BYTES = 16384
    val REQUIRED_CAPABILITIES: Set<String> = setOf("lanOwnershipV1", "transactionResumeV1", "terminalStateV1")
    private val types = setOf("CONNECT", "CONNECT_RESULT", "REVOKED", "STATE", "STATE_QUERY", "STATE_RESULT", "RELEASE", "RELEASE_RESULT")
    private val reasons = setOf("TAKEN_OVER", "TERMINAL_BUSY", "OWNER_OCCUPIED", "STATE_UNAVAILABLE",
        "LEGACY_MODE_CONFLICT", "SESSION_INVALID", "PROTOCOL_ERROR", "TERMINAL_MISMATCH",
        "UNSUPPORTED_PROTOCOL", "DUPLICATE_OPERATION", "STALE_ATTEMPT", "TRANSACTION_COMPLETED",
        "REQUEST_NOT_FOUND", "REQUEST_MISMATCH")
    private val stringFields = setOf("channel", "type", "operationId", "terminalSn", "intent",
        "resumeHostInstanceId", "hostInstanceId", "connectionId", "result", "reason", "taproVersion", "networkStatus")
    private val uuidFields = setOf("operationId", "resumeHostInstanceId", "hostInstanceId", "connectionId")
    private val integerFields = setOf("protocolVersion", "attemptSeq", "resumeOwnerEpoch", "ownerEpoch", "stateSeq")

    fun decode(bytes: ByteArray): LanDecodeResult {
        var operationId: String? = null
        return try {
            val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
            val tokener = JSONTokener(text)
            val json = tokener.nextValue() as JSONObject
            if (json.opt("channel") != CHANNEL) return LanDecodeResult.BusinessPayload(bytes.copyOf())
            operationId = (json.opt("operationId") as? String)?.takeIf(::isUuid)
            require(tokener.nextClean() == '\u0000')
            require(bytes.size <= MAX_CONTROL_BYTES)
            StrictControlJson.validate(text)
            validateFieldTypes(json)
            require(json.getLong("protocolVersion") == 1L)
            val type = json.getString("type")
            require(type in types)
            validateRequiredFields(json, type)
            val resume = optionalObject(json, "resumeRequest")?.let {
                LanRequestReference(requiredString(it, "traceId"), optionalString(it, "transactionRequestId"))
            }
            val recovery = optionalObject(json, "recovery")?.let {
                val status = requiredString(it, "status")
                require(status in setOf("RESUMED", "COMPLETED", "NOT_FOUND", "REJECTED"))
                LanRecoveryResult(status, requiredString(it, "traceId"), optionalString(it, "transactionRequestId"))
            }
            LanDecodeResult.Decoded(LanControlMessage(
                type = type, operationId = optionalString(json, "operationId"), terminalSn = optionalString(json, "terminalSn"),
                intent = optionalString(json, "intent"), attemptSeq = optionalLong(json, "attemptSeq"),
                resumeHostInstanceId = optionalString(json, "resumeHostInstanceId"), resumeOwnerEpoch = optionalLong(json, "resumeOwnerEpoch"),
                resumeRequest = resume, hostInstanceId = optionalString(json, "hostInstanceId"), ownerEpoch = optionalLong(json, "ownerEpoch"),
                connectionId = optionalString(json, "connectionId"), result = optionalString(json, "result"), reason = optionalString(json, "reason"),
                canAcceptTransaction = if (json.has("canAcceptTransaction")) json.get("canAcceptTransaction") as Boolean else null,
                stateSeq = optionalLong(json, "stateSeq"), capabilities = capabilities(json), taproVersion = optionalString(json, "taproVersion"), recovery = recovery, networkStatus = optionalString(json, "networkStatus")
            ))
        } catch (_: Exception) {
            LanDecodeResult.Invalid(operationId = operationId)
        }
    }

    fun encode(message: LanControlMessage): ByteArray {
        val json = JSONObject().put("channel", CHANNEL).put("protocolVersion", 1).put("type", message.type)
        val fields = listOf(
            "operationId" to message.operationId, "terminalSn" to message.terminalSn, "intent" to message.intent,
            "attemptSeq" to message.attemptSeq, "resumeHostInstanceId" to message.resumeHostInstanceId,
            "resumeOwnerEpoch" to message.resumeOwnerEpoch, "hostInstanceId" to message.hostInstanceId,
            "ownerEpoch" to message.ownerEpoch, "connectionId" to message.connectionId, "result" to message.result,
            "reason" to message.reason, "canAcceptTransaction" to message.canAcceptTransaction,
            "networkStatus" to message.networkStatus, "stateSeq" to message.stateSeq, "taproVersion" to message.taproVersion
        )
        fields.forEach { (key, value) -> if (value != null) json.put(key, value) }
        message.capabilities?.let { json.put("capabilities", JSONArray(it)) }
        message.resumeRequest?.let {
            json.put("resumeRequest", reference(it.traceId, it.transactionRequestId))
        }
        message.recovery?.let {
            json.put("recovery", reference(it.traceId, it.transactionRequestId).put("status", it.status))
        }
        val bytes = json.toString().toByteArray(Charsets.UTF_8)
        require(decode(bytes) is LanDecodeResult.Decoded) { "Invalid LAN control message" }
        return bytes
    }

    private fun validateFieldTypes(json: JSONObject) {
        for (key in stringFields) if (json.has(key)) requiredString(json, key)
        for (key in uuidFields) if (json.has(key)) require(isUuid(requiredString(json, key)))
        for (key in integerFields) if (json.has(key)) {
            val value = json.get(key)
            require(value is Int || value is Long)
            require((value as Number).toLong() >= if (key == "attemptSeq") 1L else 0L)
        }
        if (json.has("canAcceptTransaction")) require(json.get("canAcceptTransaction") is Boolean)
        if (json.has("intent")) require(json.getString("intent") in setOf("EXPLICIT", "RECOVER", "QUICK"))
        if (json.has("reason")) require(json.getString("reason") in reasons)
        if (json.has("result")) require(json.getString("result") in setOf("ACCEPTED", "REJECTED", "OK", "RELEASED", "DEFERRED"))
        capabilities(json)
        require(json.has("resumeHostInstanceId") == json.has("resumeOwnerEpoch"))
    }

    private fun validateRequiredFields(json: JSONObject, type: String) {
        fun requireFields(vararg names: String) { names.forEach { require(json.has(it) && !json.isNull(it)) } }
        fun identity() = requireFields("terminalSn", "hostInstanceId", "ownerEpoch", "connectionId")
        fun state() { identity(); requireFields("canAcceptTransaction", "stateSeq") }
        when (type) {
            "CONNECT" -> {
                requireFields("operationId", "intent", "attemptSeq")
                if (json.getString("intent") != "EXPLICIT") requireFields("terminalSn")
                // Missing both resume fields is an ownership-policy SESSION_INVALID, not a type error.
            }
            "CONNECT_RESULT" -> {
                requireFields("terminalSn", "hostInstanceId", "result")
                when (json.getString("result")) {
                    "ACCEPTED" -> {
                        requireFields("operationId", "capabilities", "taproVersion"); state()
                        require(capabilities(json)!!.containsAll(REQUIRED_CAPABILITIES))
                        if (json.has("recovery")) require(json.getJSONObject("recovery").getString("status") == "RESUMED")
                    }
                    "REJECTED" -> {
                        requireFields("reason")
                        if (json.has("recovery")) {
                            val expectedReason = when (json.getJSONObject("recovery").getString("status")) {
                                "COMPLETED" -> "TRANSACTION_COMPLETED"
                                "NOT_FOUND" -> "REQUEST_NOT_FOUND"
                                "REJECTED" -> "REQUEST_MISMATCH"
                                else -> error("Invalid rejected recovery")
                            }
                            require(json.getString("reason") == expectedReason)
                        }
                    }
                    else -> error("Invalid connection result")
                }
            }
            "REVOKED" -> { identity(); require(json.opt("reason") == "TAKEN_OVER") }
            "STATE" -> state()
            "STATE_QUERY", "RELEASE" -> { requireFields("operationId"); identity() }
            "STATE_RESULT" -> {
                requireFields("operationId", "terminalSn", "hostInstanceId", "result")
                when (json.getString("result")) {
                    "OK" -> state()
                    "REJECTED" -> requireFields("reason")
                    else -> error("Invalid state result")
                }
            }
            "RELEASE_RESULT" -> {
                requireFields("operationId", "terminalSn", "hostInstanceId", "result")
                when (json.getString("result")) {
                    "RELEASED", "DEFERRED" -> Unit
                    "REJECTED" -> requireFields("reason")
                    else -> error("Invalid release result")
                }
            }
        }
    }

    private fun isUuid(value: String): Boolean = runCatching {
        UUID.fromString(value).toString().equals(value, ignoreCase = true)
    }.getOrDefault(false)
    private fun requiredString(json: JSONObject, key: String): String =
        (json.get(key) as? String)?.takeIf { it.isNotBlank() } ?: error("Invalid string")
    private fun optionalString(json: JSONObject, key: String): String? = if (json.has(key)) requiredString(json, key) else null
    private fun optionalLong(json: JSONObject, key: String): Long? = if (json.has(key)) (json.get(key) as Number).toLong() else null
    private fun optionalObject(json: JSONObject, key: String): JSONObject? = if (json.has(key)) json.get(key) as JSONObject else null
    private fun capabilities(json: JSONObject): List<String>? {
        if (!json.has("capabilities")) return null
        val list = json.get("capabilities") as JSONArray
        return (0 until list.length()).map { (list.get(it) as? String)?.takeIf(String::isNotBlank) ?: error("Invalid capability") }
    }
    private fun reference(traceId: String, requestId: String?): JSONObject = JSONObject().put("traceId", traceId).also {
        if (requestId != null) it.put("transactionRequestId", requestId)
    }
}
