package com.sunmi.tapro.taplink.sdk.impl

import com.sunmi.tapro.taplink.sdk.util.SignUtil
import org.json.JSONObject

/** Authenticates a complete SAF response before peer-provided fields are consumed. */
internal object SafProtocolVerifier {
    fun verify(
        responseJson: String,
        secretKey: String,
        expectedAction: String? = null,
        expectedTraceId: String? = null
    ): Boolean = runCatching {
        val root = JSONObject(responseJson)
        val action = root.getString("action")
        val traceId = root.getString("traceId")
        if (expectedAction != null && action != expectedAction) return false
        if (expectedTraceId != null && traceId != expectedTraceId) return false
        val bizData = when (val value = root.get("bizData")) {
            is String -> value
            else -> value.toString()
        }
        val eventCode = root.optString("eventCode").uppercase()
        val eventPart = if (eventCode in SIGNED_EVENT_CODES) "&eventCode=$eventCode" else ""
        val signData = "action=$action&bizData=$bizData$eventPart&timeStamp=${root.getString("timeStamp")}" +
            "&traceId=$traceId&version=${root.getString("version")}"
        SignUtil.verifySignature(signData, secretKey, root.getString("appSign"))
    }.getOrDefault(false)

    /** Control events whose eventCode is covered by the HMAC (SAF and Debit surcharge removal). */
    private val SIGNED_EVENT_CODES = setOf(
        "OFFLINE_ACCEPTANCE_REQUIRED",
        "OFFLINE_ACCEPTANCE_ACK",
        "SURCHARGE_REMOVAL_REQUIRED",
        "SURCHARGE_REMOVAL_RESOLVED"
    )
}
