package com.sunmi.tapro.taplink.sdk.impl

import com.sunmi.tapro.taplink.sdk.enums.SafStatus
import com.sunmi.tapro.taplink.sdk.enums.SafUploadMode
import com.sunmi.tapro.taplink.sdk.enums.SafUploadTaskStatus
import com.sunmi.tapro.taplink.sdk.error.PaymentError
import com.sunmi.tapro.taplink.sdk.model.common.CardInfo
import com.sunmi.tapro.taplink.sdk.model.common.SafPendingSummary
import com.sunmi.tapro.taplink.sdk.model.response.PaymentResult
import com.sunmi.tapro.taplink.sdk.model.response.saf.OfflineModeResult
import com.sunmi.tapro.taplink.sdk.model.response.saf.SafConfigResult
import com.sunmi.tapro.taplink.sdk.model.response.saf.SafPendingPage
import com.sunmi.tapro.taplink.sdk.model.response.saf.SafTransactionsPage
import com.sunmi.tapro.taplink.sdk.model.response.saf.SafUploadModeResult
import com.sunmi.tapro.taplink.sdk.model.response.saf.SafPendingItem
import com.sunmi.tapro.taplink.sdk.model.response.saf.SafUploadError
import com.sunmi.tapro.taplink.sdk.model.response.saf.SafUploadTaskResult
import com.sunmi.tapro.taplink.sdk.util.TaplinkJsonBridge
import java.math.BigDecimal
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Dependency-free SAF response decoder. It deliberately exposes only masked result fields. */
internal object SafJsonCodec {
    fun responsePayload(responseJson: String): JSONObject {
        val response = TaplinkJsonBridge.parseBasicResponse(responseJson)
        val payload = response.bizData ?: throw JSONException("Missing bizData")
        return JSONObject(payload)
    }

    fun offlineMode(json: String): OfflineModeResult = responsePayload(json).let {
        OfflineModeResult(
            enabled = requiredBoolean(it, "enabled"),
            terminalSn = requiredString(it, "terminalSn"),
            updatedAt = requiredLong(it, "updatedAt"),
            riskNotice = string(it, "riskNotice")
        )
    }

    fun config(json: String): SafConfigResult = responsePayload(json).let {
        SafConfigResult(
            singleTransactionLimit = decimal(it, "singleTransactionLimit"),
            cumulativeAmountLimit = decimal(it, "cumulativeAmountLimit"),
            cumulativeCountLimit = integer(it, "cumulativeCountLimit"),
            savedAt = requiredLong(it, "savedAt"),
            terminalSn = requiredString(it, "terminalSn")
        )
    }

    fun uploadMode(json: String): SafUploadModeResult = responsePayload(json).let {
        SafUploadModeResult(
            mode = enumValue<SafUploadMode>(it, "mode"),
            terminalSn = requiredString(it, "terminalSn"),
            updatedAt = requiredLong(it, "updatedAt")
        )
    }

    fun pendingPage(json: String): SafPendingPage = responsePayload(json).let {
        SafPendingPage(
            items = items(it.getJSONArray("items"), ::pendingItem),
            totalCount = integer(it, "totalCount") ?: 0,
            totalAmount = decimal(it, "totalAmount") ?: BigDecimal.ZERO,
            totalTip = decimal(it, "totalTip"),
            receiveUnknownCount = integer(it, "receiveUnknownCount") ?: 0,
            pageNo = integer(it, "pageNo") ?: 1,
            pageSize = integer(it, "pageSize") ?: 0
        )
    }

    fun transactionsPage(json: String): SafTransactionsPage = responsePayload(json).let {
        SafTransactionsPage(
            items = items(it.getJSONArray("items"), TaplinkJsonBridge::parsePaymentResult),
            totalCount = integer(it, "totalCount") ?: 0,
            pageNo = integer(it, "pageNo") ?: 1,
            pageSize = integer(it, "pageSize") ?: 0,
            totalAmount = decimal(it, "totalAmount")
        )
    }

    fun uploadResult(json: String): PaymentResult {
        val response = TaplinkJsonBridge.parseBasicResponse(json)
        val payload = response.bizData ?: throw JSONException("Missing bizData")
        val result = finalResult(JSONObject(payload))
        return result.copy(traceId = result.traceId ?: response.traceId)
    }

    fun uploadTask(json: String): SafUploadTaskResult = responsePayload(json).let {
        SafUploadTaskResult(
            uploadTaskId = requiredString(it, "uploadTaskId"),
            operationId = requiredString(it, "operationId"),
            status = enumValue<SafUploadTaskStatus>(it, "status"),
            totalCount = it.getInt("totalCount"),
            finalCount = it.getInt("finalCount"),
            pendingCount = it.getInt("pendingCount"),
            items = items(it.getJSONArray("items"), ::finalResult),
            errors = items(it.getJSONArray("errors")) { error ->
                SafUploadError(
                    transactionRequestId = requiredString(error, "transactionRequestId"),
                    errorCode = requiredString(error, "errorCode"),
                    errorMessage = requiredString(error, "errorMessage")
                )
            }
        )
    }

    fun structuredError(responseJson: String, code: String, message: String): PaymentError {
        val root = runCatching { JSONObject(responseJson) }.getOrNull()
        val payload = root?.let { objectValue(it, "bizData") }
        val effectiveCode = payload?.let { string(it, "errorCode") }
            ?: payload?.let { string(it, "code") }
            ?: code
        val effectiveMessage = payload?.let { string(it, "message") } ?: message
        val summaryObject = payload?.optJSONObject("safPendingSummary")
        val summary = summaryObject?.let {
            SafPendingSummary(
                pendingCount = integer(it, "pendingCount") ?: 0,
                totalAmount = decimal(it, "totalAmount") ?: BigDecimal.ZERO,
                receiveUnknownCount = integer(it, "receiveUnknownCount") ?: 0
            )
        }
        return PaymentError.create(
            code = effectiveCode,
            message = effectiveMessage,
            traceId = root?.let { string(it, "traceId") },
            transactionRequestId = payload?.let { string(it, "transactionRequestId") },
            safPendingBlocked = effectiveCode == "317" &&
                (payload?.let { boolean(it, "safPendingBlocked") } ?: true),
            safPendingSummary = summary,
            operationId = payload?.let { string(it, "operationId") },
            uploadTaskId = payload?.let { string(it, "uploadTaskId") }
        )
    }

    private fun <T> items(array: JSONArray, decode: (JSONObject) -> T): List<T> =
        (0 until array.length()).map { decode(array.getJSONObject(it)) }

    private fun finalResult(source: JSONObject): PaymentResult {
        requiredString(source, "transactionRequestId")
        val result = TaplinkJsonBridge.parsePaymentResult(source)
        if (result.transactionStatus !in setOf("SUCCESS", "FAILED")) {
            throw JSONException("Missing or invalid final transactionStatus")
        }
        return result
    }

    private fun pendingItem(source: JSONObject) = SafPendingItem(
        transactionRequestId = requiredString(source, "transactionRequestId"),
        referenceOrderId = string(source, "referenceOrderId"),
        safStatus = enumValue<SafStatus>(source, "safStatus"),
        amount = source.optJSONObject("amount")?.let(TaplinkJsonBridge::parseTransactionAmount),
        createTime = string(source, "createTime"),
        cardInfo = source.optJSONObject("cardInfo")?.let(TaplinkJsonBridge::maskedPan)?.let { CardInfo(maskedPan = it) }
    )

    private fun objectValue(source: JSONObject, key: String): JSONObject? = when (val value = source.opt(key)) {
        is JSONObject -> value
        is String -> runCatching { JSONObject(value) }.getOrNull()
        else -> null
    }

    private fun string(source: JSONObject, key: String): String? =
        source.opt(key)?.takeUnless { it === JSONObject.NULL }?.toString()

    private fun requiredString(source: JSONObject, key: String): String =
        string(source, key)?.takeIf { it.isNotBlank() } ?: throw JSONException("Missing $key")

    private fun boolean(source: JSONObject, key: String): Boolean? =
        if (!source.has(key) || source.isNull(key)) null else runCatching { source.getBoolean(key) }.getOrNull()

    private fun requiredBoolean(source: JSONObject, key: String): Boolean =
        boolean(source, key) ?: throw JSONException("Missing $key")

    private fun long(source: JSONObject, key: String): Long? =
        if (!source.has(key) || source.isNull(key)) null else runCatching { source.getLong(key) }.getOrNull()

    private fun requiredLong(source: JSONObject, key: String): Long =
        long(source, key) ?: throw JSONException("Missing $key")

    private fun integer(source: JSONObject, key: String): Int? =
        if (!source.has(key) || source.isNull(key)) null else runCatching { source.getInt(key) }.getOrNull()

    private fun decimal(source: JSONObject, key: String): BigDecimal? =
        string(source, key)?.let { runCatching { BigDecimal(it) }.getOrNull() }

    private inline fun <reified T : Enum<T>> enumValue(source: JSONObject, key: String): T {
        val value = requiredString(source, key)
        return enumValues<T>().firstOrNull { it.name.equals(value, ignoreCase = true) }
            ?: throw JSONException("Invalid $key: $value")
    }
}
