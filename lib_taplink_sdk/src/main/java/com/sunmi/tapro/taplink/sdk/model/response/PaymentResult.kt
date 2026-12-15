@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package com.sunmi.tapro.taplink.sdk.model.response

import com.sunmi.tapro.taplink.sdk.error.PaymentError
import com.sunmi.tapro.taplink.sdk.model.common.BatchAmount
import com.sunmi.tapro.taplink.sdk.model.common.BatchCloseInfo
import com.sunmi.tapro.taplink.sdk.model.common.CardInfo
import com.sunmi.tapro.taplink.sdk.model.common.TransactionAmount
import com.sunmi.tapro.taplink.sdk.enums.SafStatus
import java.math.BigDecimal

/**
 * Payment Result Class
 * 
 * Contains comprehensive transaction information
 * 
 * @author Tapro Team
 * @since 2025-01-XX
 */
class PaymentResult @kotlin.internal.LowPriorityInOverloadResolution constructor(
    // ========== Basic response fields ==========
    
    /**
     * Response code ("100" indicates success)
     */
    val code: String,
    
    /**
     * Response description
     */
    val message: String? = null,
    
    /**
     * Trace ID (for troubleshooting)
     */
    val traceId: String? = null,
    
    // ========== Transaction identifier fields ==========
    
    /**
     * Transaction ID (Nexus (SUNBAY payment gateway) transaction ID)
     */
    val transactionId: String? = null,
    
    /**
     * Merchant order ID / Reference order ID
     */
    val referenceOrderId: String? = null,
    
    /**
     * Transaction request ID
     */
    val transactionRequestId: String? = null,
    
    // ========== Transaction status fields ==========
    
    /**
     * Transaction status
     * Values: SUCCESS, PROCESSING, FAILED
     */
    val transactionStatus: String? = null,
    
    /**
     * Transaction batch status
     * Indicates the settlement batch status of a transaction.
     * Values: N (No need batch), U (Unfinished batch), C (Completed batch)
     */
    val transactionBatchStatus: String? = null,

    /**
     * Related transaction status
     * Indicates the status after follow-up actions on the original transaction.
     * Values: VOIDED, INCREMENTAL, REFUNDED, CAPTURE, PART_REFUNDED
     */
    val relatedTransactionStatus: String? = null,

    /**
     * Transaction type
     * Values: SALE, AUTH, FORCED_AUTH, INCREMENTAL, POST_AUTH, VOID, REFUND
     */
    val transactionType: String? = null,
    
    // ========== Amount information ==========
    
    /**
     * Transaction amount details
     */
    val amount: TransactionAmount? = null,
    
    // ========== Time fields ==========
    
    /**
     * Transaction creation time (ISO 8601 format)
     */
    val createTime: String? = null,
    
    /**
     * Transaction completion time (ISO 8601 format)
     */
    val completeTime: String? = null,
    
    // ========== Card information ==========
    
    /**
     * Card information (includes card number, card type, input method, etc.)
     */
    val cardInfo: CardInfo? = null,
    
    // ========== Transaction voucher information ==========
    
    /**
     * Batch number
     */
    val batchNo: Int? = null,
    
    /**
     * Voucher number
     */
    val voucherNo: String? = null,
    
    /**
     * System Trace Audit Number (STAN)
     */
    val stan: String? = null,
    
    /**
     * Retrieval Reference Number (RRN)
     */
    val rrn: String? = null,
    
    /**
     * Authorization code
     */
    val authCode: String? = null,
    
    // ========== Transaction result information ==========
    
    /**
     * Transaction result code
     */
    val transactionResultCode: String? = null,
    
    /**
     * Transaction result message
     */
    val transactionResultMsg: String? = null,
    
    // ========== Terminal and description information ==========
    
    /**
     * Product description
     */
    val description: String? = null,
    
    /**
     * Additional data (returned as-is)
     */
    val attach: String? = null,
    
    // ========== Receipt information ==========
    
    /**
     * Receipt JSON data
     * Contains the receipt information in JSON format
     */
    val receiptJson: String? = null,
    
    // ========== Batch close specific fields ==========
    
    /**
     * Batch close information (batch close only)
     */
    val batchCloseInfo: BatchCloseInfo? = null,
    
    // ========== Tip adjustment specific fields ==========
    
    /**
     * Tip amount (tip adjustment only, unit: smallest currency unit / cents)
     */
    val tipAmount: BigDecimal? = null,
    
    // ========== Incremental authorization specific fields ==========
    
    /**
     * Incremental amount (incremental authorization only, unit: smallest currency unit / cents)
     */
    val incrementalAmount: BigDecimal? = null,
    
    /**
     * Total authorized amount (incremental authorization only, unit: smallest currency unit / cents)
     */
    val totalAuthorizedAmount: BigDecimal? = null,
    
    // ========== Refund specific fields ==========
    
    /**
     * Merchant refund number (refund only)
     */
    val merchantRefundNo: String? = null,
    
    /**
     * Original transaction ID (refund/void/authorization completion)
     */
    val originalTransactionId: String? = null,
    
    /**
     * Original transaction request ID (refund/void/authorization completion)
     */
    val originalTransactionRequestId: String? = null,

    // ========== Connection info fields (populated from INIT response) ==========

    /**
     * Tapro application version (populated from INIT response bizData).
     * Available after the first transaction completes.
     */
    val taproVersion: String? = null,

    /**
     * Device ID / serial number (populated from INIT response bizData).
     * Available after the first transaction completes.
     */
    val deviceId: String? = null,

    /** Local SAF acceptance or confirmed local void, when the terminal has that evidence. */
    val safStatus: SafStatus? = null
) {
    // Keep the published constructor preferred for untyped Kotlin callable references.
    constructor(
        code: String,
        message: String? = null,
        traceId: String? = null,
        transactionId: String? = null,
        referenceOrderId: String? = null,
        transactionRequestId: String? = null,
        transactionStatus: String? = null,
        transactionBatchStatus: String? = null,
        relatedTransactionStatus: String? = null,
        transactionType: String? = null,
        amount: TransactionAmount? = null,
        createTime: String? = null,
        completeTime: String? = null,
        cardInfo: CardInfo? = null,
        batchNo: Int? = null,
        voucherNo: String? = null,
        stan: String? = null,
        rrn: String? = null,
        authCode: String? = null,
        transactionResultCode: String? = null,
        transactionResultMsg: String? = null,
        description: String? = null,
        attach: String? = null,
        receiptJson: String? = null,
        batchCloseInfo: BatchCloseInfo? = null,
        tipAmount: BigDecimal? = null,
        incrementalAmount: BigDecimal? = null,
        totalAuthorizedAmount: BigDecimal? = null,
        merchantRefundNo: String? = null,
        originalTransactionId: String? = null,
        originalTransactionRequestId: String? = null,
        taproVersion: String? = null,
        deviceId: String? = null
    ) : this(
        code, message, traceId, transactionId, referenceOrderId, transactionRequestId,
        transactionStatus, transactionBatchStatus, relatedTransactionStatus, transactionType,
        amount, createTime, completeTime, cardInfo, batchNo, voucherNo, stan, rrn, authCode,
        transactionResultCode, transactionResultMsg, description, attach, receiptJson,
        batchCloseInfo, tipAmount, incrementalAmount, totalAuthorizedAmount, merchantRefundNo,
        originalTransactionId, originalTransactionRequestId, taproVersion, deviceId,
        null
    )

    /** Retains the published Kotlin copy/copy$default descriptors after SAF field additions. */
    fun copy(
        code: String = this.code,
        message: String? = this.message,
        traceId: String? = this.traceId,
        transactionId: String? = this.transactionId,
        referenceOrderId: String? = this.referenceOrderId,
        transactionRequestId: String? = this.transactionRequestId,
        transactionStatus: String? = this.transactionStatus,
        transactionBatchStatus: String? = this.transactionBatchStatus,
        relatedTransactionStatus: String? = this.relatedTransactionStatus,
        transactionType: String? = this.transactionType,
        amount: TransactionAmount? = this.amount,
        createTime: String? = this.createTime,
        completeTime: String? = this.completeTime,
        cardInfo: CardInfo? = this.cardInfo,
        batchNo: Int? = this.batchNo,
        voucherNo: String? = this.voucherNo,
        stan: String? = this.stan,
        rrn: String? = this.rrn,
        authCode: String? = this.authCode,
        transactionResultCode: String? = this.transactionResultCode,
        transactionResultMsg: String? = this.transactionResultMsg,
        description: String? = this.description,
        attach: String? = this.attach,
        receiptJson: String? = this.receiptJson,
        batchCloseInfo: BatchCloseInfo? = this.batchCloseInfo,
        tipAmount: BigDecimal? = this.tipAmount,
        incrementalAmount: BigDecimal? = this.incrementalAmount,
        totalAuthorizedAmount: BigDecimal? = this.totalAuthorizedAmount,
        merchantRefundNo: String? = this.merchantRefundNo,
        originalTransactionId: String? = this.originalTransactionId,
        originalTransactionRequestId: String? = this.originalTransactionRequestId,
        taproVersion: String? = this.taproVersion,
        deviceId: String? = this.deviceId
    ): PaymentResult = PaymentResult(
        code = code,
        message = message,
        traceId = traceId,
        transactionId = transactionId,
        referenceOrderId = referenceOrderId,
        transactionRequestId = transactionRequestId,
        transactionStatus = transactionStatus,
        transactionBatchStatus = transactionBatchStatus,
        relatedTransactionStatus = relatedTransactionStatus,
        transactionType = transactionType,
        amount = amount,
        createTime = createTime,
        completeTime = completeTime,
        cardInfo = cardInfo,
        batchNo = batchNo,
        voucherNo = voucherNo,
        stan = stan,
        rrn = rrn,
        authCode = authCode,
        transactionResultCode = transactionResultCode,
        transactionResultMsg = transactionResultMsg,
        description = description,
        attach = attach,
        receiptJson = receiptJson,
        batchCloseInfo = batchCloseInfo,
        tipAmount = tipAmount,
        incrementalAmount = incrementalAmount,
        totalAuthorizedAmount = totalAuthorizedAmount,
        merchantRefundNo = merchantRefundNo,
        originalTransactionId = originalTransactionId,
        originalTransactionRequestId = originalTransactionRequestId,
        taproVersion = taproVersion,
        deviceId = deviceId,
        safStatus = this.safStatus
    )

    /** Extended copy retains current SAF fields; the published arity remains preferred. */
    @kotlin.internal.LowPriorityInOverloadResolution
    fun copy(
        code: String = this.code,
        message: String? = this.message,
        traceId: String? = this.traceId,
        transactionId: String? = this.transactionId,
        referenceOrderId: String? = this.referenceOrderId,
        transactionRequestId: String? = this.transactionRequestId,
        transactionStatus: String? = this.transactionStatus,
        transactionBatchStatus: String? = this.transactionBatchStatus,
        relatedTransactionStatus: String? = this.relatedTransactionStatus,
        transactionType: String? = this.transactionType,
        amount: TransactionAmount? = this.amount,
        createTime: String? = this.createTime,
        completeTime: String? = this.completeTime,
        cardInfo: CardInfo? = this.cardInfo,
        batchNo: Int? = this.batchNo,
        voucherNo: String? = this.voucherNo,
        stan: String? = this.stan,
        rrn: String? = this.rrn,
        authCode: String? = this.authCode,
        transactionResultCode: String? = this.transactionResultCode,
        transactionResultMsg: String? = this.transactionResultMsg,
        description: String? = this.description,
        attach: String? = this.attach,
        receiptJson: String? = this.receiptJson,
        batchCloseInfo: BatchCloseInfo? = this.batchCloseInfo,
        tipAmount: BigDecimal? = this.tipAmount,
        incrementalAmount: BigDecimal? = this.incrementalAmount,
        totalAuthorizedAmount: BigDecimal? = this.totalAuthorizedAmount,
        merchantRefundNo: String? = this.merchantRefundNo,
        originalTransactionId: String? = this.originalTransactionId,
        originalTransactionRequestId: String? = this.originalTransactionRequestId,
        taproVersion: String? = this.taproVersion,
        deviceId: String? = this.deviceId,
        safStatus: SafStatus? = this.safStatus
    ): PaymentResult = PaymentResult(
        code = code,
        message = message,
        traceId = traceId,
        transactionId = transactionId,
        referenceOrderId = referenceOrderId,
        transactionRequestId = transactionRequestId,
        transactionStatus = transactionStatus,
        transactionBatchStatus = transactionBatchStatus,
        relatedTransactionStatus = relatedTransactionStatus,
        transactionType = transactionType,
        amount = amount,
        createTime = createTime,
        completeTime = completeTime,
        cardInfo = cardInfo,
        batchNo = batchNo,
        voucherNo = voucherNo,
        stan = stan,
        rrn = rrn,
        authCode = authCode,
        transactionResultCode = transactionResultCode,
        transactionResultMsg = transactionResultMsg,
        description = description,
        attach = attach,
        receiptJson = receiptJson,
        batchCloseInfo = batchCloseInfo,
        tipAmount = tipAmount,
        incrementalAmount = incrementalAmount,
        totalAuthorizedAmount = totalAuthorizedAmount,
        merchantRefundNo = merchantRefundNo,
        originalTransactionId = originalTransactionId,
        originalTransactionRequestId = originalTransactionRequestId,
        taproVersion = taproVersion,
        deviceId = deviceId,
        safStatus = safStatus
    )

    // Explicit value operations preserve the published data-class API while copy is overloaded.
    operator fun component1(): String = code
    operator fun component2(): String? = message
    operator fun component3(): String? = traceId
    operator fun component4(): String? = transactionId
    operator fun component5(): String? = referenceOrderId
    operator fun component6(): String? = transactionRequestId
    operator fun component7(): String? = transactionStatus
    operator fun component8(): String? = transactionBatchStatus
    operator fun component9(): String? = relatedTransactionStatus
    operator fun component10(): String? = transactionType
    operator fun component11(): TransactionAmount? = amount
    operator fun component12(): String? = createTime
    operator fun component13(): String? = completeTime
    operator fun component14(): CardInfo? = cardInfo
    operator fun component15(): Int? = batchNo
    operator fun component16(): String? = voucherNo
    operator fun component17(): String? = stan
    operator fun component18(): String? = rrn
    operator fun component19(): String? = authCode
    operator fun component20(): String? = transactionResultCode
    operator fun component21(): String? = transactionResultMsg
    operator fun component22(): String? = description
    operator fun component23(): String? = attach
    operator fun component24(): String? = receiptJson
    operator fun component25(): BatchCloseInfo? = batchCloseInfo
    operator fun component26(): BigDecimal? = tipAmount
    operator fun component27(): BigDecimal? = incrementalAmount
    operator fun component28(): BigDecimal? = totalAuthorizedAmount
    operator fun component29(): String? = merchantRefundNo
    operator fun component30(): String? = originalTransactionId
    operator fun component31(): String? = originalTransactionRequestId
    operator fun component32(): String? = taproVersion
    operator fun component33(): String? = deviceId
    operator fun component34(): SafStatus? = safStatus

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PaymentResult) return false
        return code == other.code &&
            message == other.message &&
            traceId == other.traceId &&
            transactionId == other.transactionId &&
            referenceOrderId == other.referenceOrderId &&
            transactionRequestId == other.transactionRequestId &&
            transactionStatus == other.transactionStatus &&
            transactionBatchStatus == other.transactionBatchStatus &&
            relatedTransactionStatus == other.relatedTransactionStatus &&
            transactionType == other.transactionType &&
            amount == other.amount &&
            createTime == other.createTime &&
            completeTime == other.completeTime &&
            cardInfo == other.cardInfo &&
            batchNo == other.batchNo &&
            voucherNo == other.voucherNo &&
            stan == other.stan &&
            rrn == other.rrn &&
            authCode == other.authCode &&
            transactionResultCode == other.transactionResultCode &&
            transactionResultMsg == other.transactionResultMsg &&
            description == other.description &&
            attach == other.attach &&
            receiptJson == other.receiptJson &&
            batchCloseInfo == other.batchCloseInfo &&
            tipAmount == other.tipAmount &&
            incrementalAmount == other.incrementalAmount &&
            totalAuthorizedAmount == other.totalAuthorizedAmount &&
            merchantRefundNo == other.merchantRefundNo &&
            originalTransactionId == other.originalTransactionId &&
            originalTransactionRequestId == other.originalTransactionRequestId &&
            taproVersion == other.taproVersion &&
            deviceId == other.deviceId &&
            safStatus == other.safStatus
    }

    override fun hashCode(): Int {
        var result = code.hashCode()
        result = 31 * result + (message?.hashCode() ?: 0)
        result = 31 * result + (traceId?.hashCode() ?: 0)
        result = 31 * result + (transactionId?.hashCode() ?: 0)
        result = 31 * result + (referenceOrderId?.hashCode() ?: 0)
        result = 31 * result + (transactionRequestId?.hashCode() ?: 0)
        result = 31 * result + (transactionStatus?.hashCode() ?: 0)
        result = 31 * result + (transactionBatchStatus?.hashCode() ?: 0)
        result = 31 * result + (relatedTransactionStatus?.hashCode() ?: 0)
        result = 31 * result + (transactionType?.hashCode() ?: 0)
        result = 31 * result + (amount?.hashCode() ?: 0)
        result = 31 * result + (createTime?.hashCode() ?: 0)
        result = 31 * result + (completeTime?.hashCode() ?: 0)
        result = 31 * result + (cardInfo?.hashCode() ?: 0)
        result = 31 * result + (batchNo?.hashCode() ?: 0)
        result = 31 * result + (voucherNo?.hashCode() ?: 0)
        result = 31 * result + (stan?.hashCode() ?: 0)
        result = 31 * result + (rrn?.hashCode() ?: 0)
        result = 31 * result + (authCode?.hashCode() ?: 0)
        result = 31 * result + (transactionResultCode?.hashCode() ?: 0)
        result = 31 * result + (transactionResultMsg?.hashCode() ?: 0)
        result = 31 * result + (description?.hashCode() ?: 0)
        result = 31 * result + (attach?.hashCode() ?: 0)
        result = 31 * result + (receiptJson?.hashCode() ?: 0)
        result = 31 * result + (batchCloseInfo?.hashCode() ?: 0)
        result = 31 * result + (tipAmount?.hashCode() ?: 0)
        result = 31 * result + (incrementalAmount?.hashCode() ?: 0)
        result = 31 * result + (totalAuthorizedAmount?.hashCode() ?: 0)
        result = 31 * result + (merchantRefundNo?.hashCode() ?: 0)
        result = 31 * result + (originalTransactionId?.hashCode() ?: 0)
        result = 31 * result + (originalTransactionRequestId?.hashCode() ?: 0)
        result = 31 * result + (taproVersion?.hashCode() ?: 0)
        result = 31 * result + (deviceId?.hashCode() ?: 0)
        result = 31 * result + (safStatus?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "PaymentResult(code=$code, message=$message, traceId=$traceId, transactionId=$transactionId, referenceOrderId=$referenceOrderId, transactionRequestId=$transactionRequestId, transactionStatus=$transactionStatus, transactionBatchStatus=$transactionBatchStatus, relatedTransactionStatus=$relatedTransactionStatus, transactionType=$transactionType, amount=$amount, createTime=$createTime, completeTime=$completeTime, cardInfo=$cardInfo, batchNo=$batchNo, voucherNo=$voucherNo, stan=$stan, rrn=$rrn, authCode=$authCode, transactionResultCode=$transactionResultCode, transactionResultMsg=$transactionResultMsg, description=$description, attach=$attach, receiptJson=$receiptJson, batchCloseInfo=$batchCloseInfo, tipAmount=$tipAmount, incrementalAmount=$incrementalAmount, totalAuthorizedAmount=$totalAuthorizedAmount, merchantRefundNo=$merchantRefundNo, originalTransactionId=$originalTransactionId, originalTransactionRequestId=$originalTransactionRequestId, taproVersion=$taproVersion, deviceId=$deviceId, safStatus=$safStatus)"


    /**
     * Check if transaction is successful.
     *
     * @return true if response code is "100" (gateway success) and transaction status is "SUCCESS"
     */
    fun isSuccess(): Boolean {
        return "100" == code && "SUCCESS" == transactionStatus
    }

    /**
     * Check if transaction is processing (pending gateway decision).
     *
     * @return true if transaction status is "PROCESSING"
     */
    fun isProcessing(): Boolean {
        return "PROCESSING" == transactionStatus
    }

    /**
     * Check if transaction was declined by the issuer or terminal.
     *
     * Note: a failed transaction is still a final response — it arrives via [onSuccess].
     * Technical/communication errors arrive via [onFailure] instead.
     *
     * @return true if transaction status is "FAILED"
     */
    fun isFailed(): Boolean {
        return "FAILED" == transactionStatus
    }

    /**
     * Convert this result to a [PaymentError] for unified error display.
     *
     * Useful when migrating from SDK ≤ v1.0.6 where declined transactions were delivered
     * via `onFailure(PaymentError)`. Call this inside an `onSuccess` handler for
     * `isFailed()` results to reuse existing error-display code without rewriting it.
     *
     * ```kotlin
     * override fun onSuccess(result: PaymentResult) {
     *     if (result.isFailed()) showError(result.toPaymentError())
     * }
     * ```
     *
     * @return [PaymentError] populated from this result's decline details
     */
    fun toPaymentError(): PaymentError =
        PaymentError.create(
            code = code,
            message = transactionResultMsg ?: message ?: "Transaction declined",
            traceId = traceId,
            transactionId = transactionId,
            transactionRequestId = transactionRequestId
        )
}
