package com.sunmi.tapro.taplink.sdk.model.request.transaction

import java.math.BigDecimal

/**
 * Tip Adjustment Transaction Request
 *
 * Used to adjust the tip amount for a completed transaction, does not contain order-related fields
 *
 * @param originalTransactionId Original transaction ID (either this or originalTransactionRequestId must be provided)
 * @param originalTransactionRequestId Original transaction request ID (either this or originalTransactionId must be provided)
 * @param tipAmount Tip amount (required, non-negative, using basic currency unit)
 * @param attach Additional information (optional)
 * @param requestTimeout Request timeout duration (optional, unit: milliseconds)
 *
 * @author Tapro Team
 * @since 2025-01-XX
 */
class TipAdjustRequest(
    val transactionRequestId: String,
    val originalTransactionId: String? = null,
    val originalTransactionRequestId: String? = null,
    val tipAmount: BigDecimal,
    val attach: String? = null,
    val requestTimeout: Long? = null
) : BaseTransactionRequest() {

    /** Copies business fields while retaining this request's local destination. */
    fun copy(
        transactionRequestId: String = this.transactionRequestId,
        originalTransactionId: String? = this.originalTransactionId,
        originalTransactionRequestId: String? = this.originalTransactionRequestId,
        tipAmount: BigDecimal = this.tipAmount,
        attach: String? = this.attach,
        requestTimeout: Long? = this.requestTimeout
    ): TipAdjustRequest = copyRouteTo(TipAdjustRequest(
        transactionRequestId, originalTransactionId, originalTransactionRequestId, tipAmount, attach, requestTimeout
    ))

    // Preserve the published value and destructuring operations.
    operator fun component1(): String = transactionRequestId
    operator fun component2(): String? = originalTransactionId
    operator fun component3(): String? = originalTransactionRequestId
    operator fun component4(): BigDecimal = tipAmount
    operator fun component5(): String? = attach
    operator fun component6(): Long? = requestTimeout

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TipAdjustRequest) return false
        return transactionRequestId == other.transactionRequestId &&
            originalTransactionId == other.originalTransactionId &&
            originalTransactionRequestId == other.originalTransactionRequestId &&
            tipAmount == other.tipAmount &&
            attach == other.attach &&
            requestTimeout == other.requestTimeout
    }

    override fun hashCode(): Int {
        var result = transactionRequestId.hashCode()
        result = 31 * result + (originalTransactionId?.hashCode() ?: 0)
        result = 31 * result + (originalTransactionRequestId?.hashCode() ?: 0)
        result = 31 * result + tipAmount.hashCode()
        result = 31 * result + (attach?.hashCode() ?: 0)
        result = 31 * result + (requestTimeout?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "TipAdjustRequest(transactionRequestId=$transactionRequestId, originalTransactionId=$originalTransactionId, originalTransactionRequestId=$originalTransactionRequestId, tipAmount=$tipAmount, attach=$attach, requestTimeout=$requestTimeout)"


    init {
        require(originalTransactionId != null || originalTransactionRequestId != null) {
            "Either originalTransactionId or originalTransactionRequestId must be provided"
        }
        require(tipAmount >= BigDecimal.ZERO) {
            "Tip amount must be non-negative"
        }
    }

    override fun validate(): ValidationResult {
        return TransactionRequestValidator.combineResults(
            TransactionRequestValidator.validateOriginalTransactionReference(
                originalTransactionId, 
                originalTransactionRequestId
            ),
            TransactionRequestValidator.validateTransactionRequestId(transactionRequestId),
            validateTipAmount(tipAmount)
        )
    }

    private fun validateTipAmount(tipAmount: BigDecimal): ValidationResult {
        return if (tipAmount < BigDecimal.ZERO) {
            ValidationResult.failure(ValidationError.InvalidTipAmount)
        } else {
            ValidationResult.success()
        }
    }

    companion object {
        /**
         * Create TipAdjustRequest builder
         */
        fun builder(): Builder = Builder()
    }

    /**
     * TipAdjustRequest Builder
     */
    class Builder {
        private var terminalSn: String? = null
        /** Select a terminal; null uses the last successfully connected terminal. */
        internal fun setTerminalSn(value: String?): Builder = apply { terminalSn = value }

        private var transactionRequestId: String? = null
        private var originalTransactionId: String? = null
        private var originalTransactionRequestId: String? = null
        private var tipAmount: BigDecimal? = null
        private var attach: String? = null
        private var requestTimeout: Long? = null

        /**
         * Set transaction request ID
         */
        fun setTransactionRequestId(transactionRequestId: String): Builder {
            this.transactionRequestId = transactionRequestId
            return this
        }

        /**
         * Set original transaction ID
         */
        fun setOriginalTransactionId(originalTransactionId: String): Builder {
            this.originalTransactionId = originalTransactionId
            return this
        }

        /**
         * Set original transaction request ID
         */
        fun setOriginalTransactionRequestId(originalTransactionRequestId: String): Builder {
            this.originalTransactionRequestId = originalTransactionRequestId
            return this
        }

        /**
         * Set tip amount
         */
        fun setTipAmount(tipAmount: BigDecimal): Builder {
            this.tipAmount = tipAmount
            return this
        }

        /**
         * Set additional information
         */
        fun setAttach(attach: String): Builder {
            this.attach = attach
            return this
        }

        /**
         * Set request timeout duration
         */
        fun setRequestTimeout(requestTimeout: Long): Builder {
            this.requestTimeout = requestTimeout
            return this
        }

        /**
         * Build TipAdjustRequest instance
         * 
         * @throws TransactionRequestValidationException If validation fails
         */
        fun build(): TipAdjustRequest {
            val request = TipAdjustRequest(
                transactionRequestId = requireNotNull(transactionRequestId) { "transactionRequestId is required" },
                originalTransactionId = originalTransactionId,
                originalTransactionRequestId = originalTransactionRequestId,
                tipAmount = requireNotNull(tipAmount) { "tipAmount is required" },
                attach = attach,
                requestTimeout = requestTimeout
            )

            val validationResult = request.validate()
            if (!validationResult.isValid) {
                throw TransactionRequestValidationException(validationResult.errors)
            }

            request.bindTerminalSn(terminalSn)
            return request
        }
    }
}