@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package com.sunmi.tapro.taplink.sdk.error

import com.sunmi.tapro.taplink.communication.enums.ErrorCategory
import com.sunmi.tapro.taplink.sdk.model.common.SafPendingSummary

/**
 * Payment error class
 * 
 * Contains structured error information and handling suggestions
 *
 * @author Tapro Team
 * @since 2025-01-14
 */
class PaymentError @kotlin.internal.LowPriorityInOverloadResolution constructor(
    /** Error details */
    val detail: Detail,
    
    /** Trace ID for troubleshooting */
    val traceId: String? = null,
    
    /** Merchant order number */
    val referenceOrderId: String? = null,
    
    /** Transaction ID */
    val transactionId: String? = null,
    
    /** Transaction request ID */
    val transactionRequestId: String? = null,

    /** True when error 317 blocked batch close because local SAF items remain. */
    val safPendingBlocked: Boolean = false,

    /** Pending summary returned with a SAF batch-close block. */
    val safPendingSummary: SafPendingSummary? = null,

    /** Client-generated upload-all operation identifier, when relevant. */
    val operationId: String? = null,

    /** Terminal upload task identifier, when known. */
    val uploadTaskId: String? = null,

    /** Original terminal selected for this operation, when known. */
    val terminalSn: String? = null
) {
    // Preserve the published Kotlin constructor as well as its JVM descriptor.
    constructor(
        detail: Detail,
        traceId: String? = null,
        referenceOrderId: String? = null,
        transactionId: String? = null,
        transactionRequestId: String? = null
    ) : this(
        detail, traceId, referenceOrderId, transactionId, transactionRequestId,
        false, null, null, null, null
    )

    internal fun withRequestContext(
        transactionRequestId: String?,
        terminalSn: String?,
        traceId: String? = null,
        referenceOrderId: String? = null,
        suggestion: String? = null
    ): PaymentError = PaymentError(
        detail = if (suggestion == null) detail else detail.copy(suggestion = suggestion),
        traceId = traceId ?: this.traceId,
        referenceOrderId = referenceOrderId ?: this.referenceOrderId,
        transactionId = transactionId,
        transactionRequestId = transactionRequestId ?: this.transactionRequestId,
        safPendingBlocked = safPendingBlocked,
        safPendingSummary = safPendingSummary,
        operationId = operationId,
        uploadTaskId = uploadTaskId,
        terminalSn = terminalSn ?: this.terminalSn
    )

    // Backward compatible convenience properties
    /** Error code (equivalent to detail.code) */
    val code: String get() = detail.code
    
    /** Error description (equivalent to detail.message) */
    val message: String get() = detail.message
    
    /** Handling suggestion (equivalent to detail.suggestion) */
    val suggestion: String get() = detail.suggestion
    
    /** Error category (equivalent to detail.errorCategory) */
    val category: ErrorCategory get() = detail.errorCategory
    
    /** Whether can retry with the same transactionRequestId (equivalent to detail.canRetryWithSameId) */
    val canRetryWithSameId: Boolean get() = detail.canRetryWithSameId
    
    // Backward compatibility: orderNo maps to referenceOrderId
    /** Order number (equivalent to referenceOrderId, backward compatible) */
    val orderNo: String? get() = referenceOrderId
    
    /**
     * Convenience constructor: Create PaymentError from error code and message (backward compatible)
     * 
     * @param code Error code
     * @param message Error description
     * @param orderNo Order number (optional, backward compatible)
     * @param transactionId Transaction ID (optional)
     * @param suggestion Handling suggestion (optional)
     */
    constructor(
        code: String,
        message: String,
        orderNo: String? = null,
        transactionId: String? = null,
        suggestion: String? = null
    ) : this(
        detail = Detail(
            code = code,
            message = message,
            suggestion = suggestion ?: "",
            errorCategory = ErrorCategory.fromCode(code),
            canRetryWithSameId = Detail.canRetryWithSameId(code)
        ),
        referenceOrderId = orderNo,
        transactionId = transactionId
    )
    
    companion object {
        /** Retains the seven-argument factory used by published Java and Kotlin consumers. */
        @JvmStatic
        fun create(
            code: String,
            message: String,
            suggestion: String = "",
            traceId: String? = null,
            referenceOrderId: String? = null,
            transactionId: String? = null,
            transactionRequestId: String? = null
        ): PaymentError = create(
            code, message, suggestion, traceId, referenceOrderId, transactionId, transactionRequestId,
            false, null, null, null, null
        )

        /**
         * Convenience factory: creates a [PaymentError] from an error code and message.
         *
         * Automatically derives [Detail.errorCategory] and [Detail.canRetryWithSameId] from [code].
         *
         * @param code Error code (e.g., "306", "201")
         * @param message Human-readable error description
         * @param suggestion Remediation hint (optional, defaults to empty string)
         * @param traceId Trace ID for troubleshooting (optional)
         * @param referenceOrderId Merchant order number (optional)
         * @param transactionId Transaction ID (optional)
         * @param transactionRequestId Transaction request ID (optional)
         */
        @JvmStatic
        @kotlin.internal.LowPriorityInOverloadResolution
        fun create(
            code: String,
            message: String,
            suggestion: String = "",
            traceId: String? = null,
            referenceOrderId: String? = null,
            transactionId: String? = null,
            transactionRequestId: String? = null,
            safPendingBlocked: Boolean = false,
            safPendingSummary: SafPendingSummary? = null,
            operationId: String? = null,
            uploadTaskId: String? = null,
            terminalSn: String? = null
        ): PaymentError {
            val category = ErrorCategory.fromCode(code)
            val canRetry = Detail.canRetryWithSameId(code)
            val detail = Detail(
                code = code,
                message = message,
                suggestion = suggestion,
                errorCategory = category,
                canRetryWithSameId = canRetry
            )
            return PaymentError(
                detail = detail,
                traceId = traceId,
                referenceOrderId = referenceOrderId,
                transactionId = transactionId,
                transactionRequestId = transactionRequestId,
                safPendingBlocked = safPendingBlocked,
                safPendingSummary = safPendingSummary,
                operationId = operationId,
                uploadTaskId = uploadTaskId,
                terminalSn = terminalSn
            )
        }
    }
    
    /**
     * Error detail class
     * Contains complete error information and handling suggestions
     *
     * @author Tapro Team
     * @since 2025-01-14
     */
    data class Detail(
        /** Error code (e.g., "306", "307", "201") */
        val code: String,
        
        /** Error description (e.g., "Response timeout", "Transaction rejected") */
        val message: String,
        
        /** Handling suggestion (e.g., "Query transaction status first, then retry after confirmation") */
        val suggestion: String,
        
        /** Error category */
        val errorCategory: ErrorCategory,
        
        /** Whether can retry with the same transactionRequestId */
        val canRetryWithSameId: Boolean
    ) {
        companion object {
            /**
             * Determine whether can retry with the same transactionRequestId
             * 
             * According to integration guide:
             * - 306, 307, 308 cannot use the same ID (306 needs to query status first)
             * - All other error codes can use the same ID
             * 
             * @param code Error code
             * @return true means can retry with same ID, false means must use new ID
             */
            fun canRetryWithSameId(code: String): Boolean {
                // 306, 307, 308 cannot use the same ID (306 needs to query status first)
                return code !in listOf("306", "307", "308")
            }
        }
    }
}

