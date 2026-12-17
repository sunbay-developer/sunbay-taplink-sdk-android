package com.sunmi.tapro.taplink.sdk.protocol

import com.sunmi.tapro.taplink.sdk.BuildConfig
import org.json.JSONObject
import com.sunmi.tapro.taplink.sdk.model.base.BasicRequest
import com.sunmi.tapro.taplink.sdk.model.request.PaymentRequest
import com.sunmi.tapro.taplink.sdk.util.SignUtil
import com.sunmi.tapro.taplink.sdk.util.TaplinkJsonBridge
import com.sunmi.tapro.taplink.communication.util.LogUtil
import java.text.SimpleDateFormat
import java.util.*

/**
 * Protocol Request Builder
 *
 * Converts any request object to the underlying transport protocol format (BasicRequest).
 * Uses Android's built-in JSON implementation with no external JSON dependency.
 *
 * @author Tapro Team
 * @since 2025-01-XX
 */
object ProtocolRequestBuilder {

    private const val TAG = "ProtocolRequestBuilder"

    private val VERSIONED_ACTIONS = setOf(
        "SALE", "REFUND", "VOID", "AUTH", "POST_AUTH", "INCREMENT_AUTH", "FORCED_AUTH",
        "TIP_ADJUST", "BATCH_CLOSE", "QUERY"
    )

    private val TIMESTAMP_FORMAT = SimpleDateFormat("yyyyMMddHHmmssSSS", Locale.US)

    /**
     * Convert a specific request object to [BasicRequest].
     *
     * @param request  The business request (e.g. PaymentRequest)
     * @param version  SDK version string
     * @param appid    App identifier — injected into bizData JSON
     * @param secretKey HMAC-SHA256 signing key
     * @param appToAppMode App-to-App processing mode tag (CUSTOM / HEADLESS), written into
     *   bizData.appToAppMode. Only meaningful for the APP_TO_APP connection mode; null otherwise.
     * @param connectionMode Standalone connection-mode tag written into bizData.connectionMode.
     *   Used to identify dedicated connection modes (e.g. SUB_SCREEN) independently of
     *   [appToAppMode]. SUB_SCREEN is a first-class connection mode and must NOT be conflated
     *   with the App-to-App processing mode field. null when no standalone tag applies.
     * @param requestTimeoutMillis Effective request timeout in milliseconds, injected into bizData
     *   before signing.
     */
    fun convertToBasicRequest(
        request: Any,
        version: String,
        appid: String,
        secretKey: String,
        appToAppMode: String? = null,
        connectionMode: String? = null,
        actionOverride: String? = null,
        traceIdOverride: String? = null,
        requestTimeoutMillis: Long? = null,
        resultDisplay: String? = null
    ): BasicRequest {
        try {
            val action = actionOverride ?: getActionByRequest(request)

            val bizData = TaplinkJsonBridge.toJsonObject(request)
            if (request is PaymentRequest) {
                applySaleTipAdjustment(bizData, request, action)
                applySurchargeConfig(bizData, request, action)
            }
            bizData.put("appId", appid)
            // SPEC-SDK-VERSION-001 R1/R3: collect on owned JSON before HMAC signing.
            if (request is PaymentRequest && action.uppercase(Locale.ROOT) in VERSIONED_ACTIONS) {
                val deviceInfo = bizData.optJSONObject("deviceInfo") ?: JSONObject()
                deviceInfo.put("sdkVersion", BuildConfig.VERSION_NAME)
                bizData.put("deviceInfo", deviceInfo)
            }
            // App-to-App processing mode (CUSTOM / HEADLESS) is carried in bizData so Tapro can
            // decide the per-connection foreground/headless flow. Exclusive to APP_TO_APP mode.
            if (!appToAppMode.isNullOrBlank()) {
                bizData.put("appToAppMode", appToAppMode)
            }
            // Standalone connection-mode tag (e.g. SUB_SCREEN) carried in its own bizData field,
            // decoupled from appToAppMode. Tapro reads bizData.connectionMode to route dedicated
            // connection modes independently of the App-to-App processing mode.
            if (!connectionMode.isNullOrBlank()) {
                bizData.put("connectionMode", connectionMode)
            }
            if (requestTimeoutMillis != null) {
                bizData.put("requestTimeout", requestTimeoutMillis)
            }
            // SPEC-SDK-RESULT-DISPLAY-001 R3/R4/R5: transaction frames carry SKIP or AUTO so the Host
            // can skip or show its result page; null (control/sub-screen frames) omits the key.
            // Written into the owned bizData before HMAC signing, same layer as connectionMode.
            if (!resultDisplay.isNullOrBlank()) {
                bizData.put("resultDisplay", resultDisplay)
            }

            val bizDataStr = bizData.toString()

            val timestamp = getCurrentTimestamp()
            val traceId = traceIdOverride ?: generateTraceId()

            val signData = buildSignData(version, timestamp, action, bizDataStr, traceId)
            val appSign = SignUtil.generateHMACSHA256(signData, secretKey)

            return BasicRequest(
                appSign = appSign,
                version = version,
                timeStamp = timestamp,
                action = action,
                bizData = bizDataStr,
                traceId = traceId
            )
        } catch (e: Exception) {
            LogUtil.e(TAG, "Failed to convert request to BasicRequest: ${e.message}")
            throw RequestConvertException("Failed to convert request", e)
        }
    }

    /**
     * SPEC-SDK-SURCHARGE-RATE-001 R4: the rate is signed as a decimal string, never a JSON number,
     * and is only written when the request config is the effective source. Only SALE carries it.
     */
    private fun applySurchargeConfig(bizData: JSONObject, request: PaymentRequest, action: String) {
        val config = request.surchargeConfig
        if (config == null || !action.equals("SALE", ignoreCase = true)) {
            bizData.remove("surchargeConfig")
            return
        }
        val wire = JSONObject().put("useHostConfig", config.useHostConfig)
        val rate = config.surchargeRate
        if (!config.useHostConfig && rate != null) {
            wire.put("surchargeRate", rate.toPlainString())
        }
        bizData.put("surchargeConfig", wire)
    }

    private fun applySaleTipAdjustment(bizData: JSONObject, request: PaymentRequest, action: String) {
        val config = request.tipConfig ?: return
        val isSale = action.equals("SALE", ignoreCase = true)
        if (config.isAdjustmentOnly) {
            val flag = config.allowTipAdjustment
            if (isSale && flag != null) {
                bizData.put("tipConfig", JSONObject().put("allowTipAdjustment", flag))
            } else {
                bizData.remove("tipConfig")
            }
        } else if (!isSale) {
            bizData.optJSONObject("tipConfig")?.remove("allowTipAdjustment")
        }
    }

    fun getActionByRequest(request: Any): String {
        return when (request) {
            is PaymentRequest -> request.action.uppercase()
            else -> {
                LogUtil.i(TAG, "Unknown request type: ${request.javaClass.simpleName}, using class name as action")
                request.javaClass.simpleName.replace("Request", "").lowercase()
            }
        }
    }

    private fun buildSignData(
        version: String,
        timestamp: String,
        action: String,
        bizDataStr: String,
        traceId: String
    ): String =
        "action=$action&bizData=$bizDataStr&timeStamp=$timestamp&traceId=$traceId&version=$version"

    private fun getCurrentTimestamp(): String = TIMESTAMP_FORMAT.format(Date())

    private fun generateTraceId(): String = UUID.randomUUID().toString().replace("-", "")

    class RequestConvertException(message: String, cause: Throwable? = null) : Exception(message, cause)
}
