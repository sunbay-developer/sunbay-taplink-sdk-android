package com.sunmi.tapro.taplink.sdk.model.request.transaction

/**
 * Abort Transaction Request
 *
 * Used to abort an ongoing transaction.
 *
 * @param originalTransactionRequestId Original transaction request ID (required)
 * @param description Abort reason description (optional, maximum 128 characters)
 * @param attach Additional information (optional)
 * @param requestTimeout Request timeout duration (optional, unit: milliseconds)
 *
 * @author Tapro Team
 * @since 2025-01-XX
 */
class AbortRequest(
    val originalTransactionRequestId: String? = null,
    val description: String? = null,
    val attach: String? = null,
    val requestTimeout: Long? = null
) : BaseTransactionRequest() {

    /** Copies business fields while retaining this request's local destination. */
    fun copy(
        originalTransactionRequestId: String? = this.originalTransactionRequestId,
        description: String? = this.description,
        attach: String? = this.attach,
        requestTimeout: Long? = this.requestTimeout
    ): AbortRequest = copyRouteTo(AbortRequest(
        originalTransactionRequestId, description, attach, requestTimeout
    ))

    // Preserve the published value and destructuring operations.
    operator fun component1(): String? = originalTransactionRequestId
    operator fun component2(): String? = description
    operator fun component3(): String? = attach
    operator fun component4(): Long? = requestTimeout

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AbortRequest) return false
        return originalTransactionRequestId == other.originalTransactionRequestId &&
            description == other.description &&
            attach == other.attach &&
            requestTimeout == other.requestTimeout
    }

    override fun hashCode(): Int {
        var result = (originalTransactionRequestId?.hashCode() ?: 0)
        result = 31 * result + (description?.hashCode() ?: 0)
        result = 31 * result + (attach?.hashCode() ?: 0)
        result = 31 * result + (requestTimeout?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "AbortRequest(originalTransactionRequestId=$originalTransactionRequestId, description=$description, attach=$attach, requestTimeout=$requestTimeout)"


    init {
        require(originalTransactionRequestId != null) {
            "originalTransactionRequestId must be provided"
        }
    }

    override fun validate(): ValidationResult {
        val originalTransactionValidation = TransactionRequestValidator.validateOriginalTransactionReference(
            originalTransactionRequestId
        )

        val descriptionValidation = if (description != null) {
            TransactionRequestValidator.validateDescription(description)
        } else {
            ValidationResult.success()
        }

        return TransactionRequestValidator.combineResults(
            originalTransactionValidation,
            descriptionValidation
        )
    }

    companion object {
        /**
         * Create AbortRequest builder
         */
        fun builder(): Builder = Builder()
    }

    /**
     * AbortRequest Builder
     */
    class Builder {
        private var terminalSn: String? = null
        /** Select a terminal; null uses the last successfully connected terminal. */
        internal fun setTerminalSn(value: String?): Builder = apply { terminalSn = value }

        private var originalTransactionRequestId: String? = null
        private var description: String? = null
        private var attach: String? = null
        private var requestTimeout: Long? = null

        /**
         * Set original transaction request ID
         */
        fun setOriginalTransactionRequestId(originalTransactionRequestId: String): Builder {
            this.originalTransactionRequestId = originalTransactionRequestId
            return this
        }

        /**
         * Set abort reason description
         */
        fun setDescription(description: String?): Builder {
            this.description = description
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
         * Build AbortRequest instance
         *
         * @throws TransactionRequestValidationException If validation fails
         */
        fun build(): AbortRequest {
            val request = AbortRequest(
                originalTransactionRequestId = originalTransactionRequestId,
                description = description,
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