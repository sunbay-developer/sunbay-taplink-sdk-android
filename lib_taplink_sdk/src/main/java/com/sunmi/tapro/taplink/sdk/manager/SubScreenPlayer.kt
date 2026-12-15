package com.sunmi.tapro.taplink.sdk.manager

import com.sunmi.tapro.taplink.communication.interfaces.IServiceKernel
import com.sunmi.tapro.taplink.communication.interfaces.InnerCallback
import com.sunmi.tapro.taplink.sdk.callback.PaymentCallback
import com.sunmi.tapro.taplink.sdk.config.TaplinkConfig
import com.sunmi.tapro.taplink.sdk.error.PaymentError
import com.sunmi.tapro.taplink.sdk.impl.ResponseProcessor
import com.sunmi.tapro.taplink.sdk.model.common.PaymentEvent
import com.sunmi.tapro.taplink.sdk.model.response.PaymentResult
import com.sunmi.tapro.taplink.sdk.enums.ConnectionMode
import com.sunmi.tapro.taplink.sdk.enums.TransactionAction
import com.sunmi.tapro.taplink.sdk.model.request.PaymentRequest
import com.sunmi.tapro.taplink.sdk.protocol.ProtocolRequestBuilder
import com.sunmi.tapro.taplink.sdk.util.TaplinkJsonBridge
import org.json.JSONObject

/** Only this operation's reply may complete the player stage of a SUB_SCREEN connection. */
internal class SubScreenPlayer(config: TaplinkConfig, private val done: (String?) -> Unit) {
    private val request = request()
    private val processor = ResponseProcessor()
    private val frame = ProtocolRequestBuilder.convertToBasicRequest(request, config.version,
        config.appId, config.secretKey, connectionMode = ConnectionMode.SUB_SCREEN.name,
        requestTimeoutMillis = PaymentManager.resolveRequestTimeoutMillis(null, config.timeout))

    fun open(kernel: IServiceKernel) {
        val bytes = TaplinkJsonBridge.toJsonString(frame).toByteArray(Charsets.UTF_8)
        kernel.sendData(frame.traceId, bytes, object : InnerCallback {
            override fun onError(code: String, msg: String) = done("$code: $msg")
            override fun onResponse(responseData: String) { receive(responseData) }
        })
    }

    fun receive(response: String): Boolean {
        val envelope = runCatching { JSONObject(response) }.getOrNull() ?: return false
        if (envelope.optString("traceId") != frame.traceId) return false
        if (envelope.optString("eventCode").equals("ERROR", ignoreCase = true)) {
            done(envelope.optString("eventMsg", "Player failed to open"))
        } else {
            processor.handleResponse(response, object : PaymentCallback {
                override fun onProgress(event: PaymentEvent) = Unit
                override fun onSuccess(result: PaymentResult) = done(null)
                override fun onFailure(error: PaymentError) = done(error.message)
            }, request)
        }
        return true
    }

    companion object {
        const val TIMEOUT_MS = 3_000L
        const val CONNECTION_ERROR = "351"
        const val MIN_VERSION = "1.0.5"
        fun request() = PaymentRequest(action = TransactionAction.OPEN_USB_SCREEN_PLAYER.name,
            transactionRequestId = "USP_${System.currentTimeMillis()}")

        fun supportsVersion(version: String): Boolean = taproVersionAtLeast(version, MIN_VERSION)
    }
}

internal fun taproVersionAtLeast(version: String, minimumVersion: String): Boolean {
    val current = version.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val minimum = minimumVersion.split('.').map { it.toInt() }
    for (i in minimum.indices) {
        val comparison = current.getOrElse(i) { 0 }.compareTo(minimum[i])
        if (comparison != 0) return comparison > 0
    }
    return true
}
