package com.sunmi.tapro.taplink.sdk.model.request.transaction

import com.sunmi.tapro.taplink.sdk.enums.PrintReceipt

/**
 * Void Transaction Request
 *
 * Used to void completed transactions, does not include amount fields
 *
 * @param originalTransactionId Original transaction ID (either this or originalTransactionRequestId must be provided)
 * @param originalTransactionRequestId Original transaction request ID (either this or originalTransactionId must be provided)
 * @param transactionRequestId Transaction request ID (required)
 * @param description Transaction description (optional, up to 128 characters)
 * @param attach Additional information (optional)
 * @param notifyUrl Notification URL (optional)
 *
 * @author Tapro Team
 * @since 2025-01-XX
 */
class VoidRequest(
    val originalTransactionId: String? = null,
    val originalTransactionRequestId: String? = null,
    val transactionRequestId: String,
    val description: String? = null,
    val attach: String? = null,
    val notifyUrl: String? = null,
    val printReceipt: PrintReceipt? = PrintReceipt.AUTO
) : BaseTransactionRequest() {

    /** Copies business fields while retaining this request's local destination. */
    fun copy(
        originalTransactionId: String? = this.originalTransactionId,
        originalTransactionRequestId: String? = this.originalTransactionRequestId,
        transactionRequestId: String = this.transactionRequestId,
        description: String? = this.description,
        attach: String? = this.attach,
        notifyUrl: String? = this.notifyUrl,
        printReceipt: PrintReceipt? = this.printReceipt
    ): VoidRequest = copyRouteTo(VoidRequest(
        originalTransactionId, originalTransactionRequestId, transactionRequestId, description, attach, notifyUrl, printReceipt
    ))

    // Preserve the published value and destructuring operations.
    operator fun component1(): String? = originalTransactionId
    operator fun component2(): String? = originalTransactionRequestId
    operator fun component3(): String = transactionRequestId
    operator fun component4(): String? = description
    operator fun component5(): String? = attach
    operator fun component6(): String? = notifyUrl
    operator fun component7(): PrintReceipt? = printReceipt

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VoidRequest) return false
        return originalTransactionId == other.originalTransactionId &&
            originalTransactionRequestId == other.originalTransactionRequestId &&
            transactionRequestId == other.transactionRequestId &&
            description == other.description &&
            attach == other.attach &&
            notifyUrl == other.notifyUrl &&
            printReceipt == other.printReceipt
    }

    override fun hashCode(): Int {
        var result = (originalTransactionId?.hashCode() ?: 0)
        result = 31 * result + (originalTransactionRequestId?.hashCode() ?: 0)
        result = 31 * result + transactionRequestId.hashCode()
        result = 31 * result + (description?.hashCode() ?: 0)
        result = 31 * result + (attach?.hashCode() ?: 0)
        result = 31 * result + (notifyUrl?.hashCode() ?: 0)
        result = 31 * result + (printReceipt?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "VoidRequest(originalTransactionId=$originalTransactionId, originalTransactionRequestId=$originalTransactionRequestId, transactionRequestId=$transactionRequestId, description=$description, attach=$attach, notifyUrl=$notifyUrl, printReceipt=$printReceipt)"


    init {
        require(originalTransactionId != null || originalTransactionRequestId != null) {
            "Either originalTransactionId or originalTransactionRequestId must be provided"
        }
    }

    override fun validate(): ValidationResult {
        return TransactionRequestValidator.combineResults(
            TransactionRequestValidator.validateOriginalTransactionReference(
                originalTransactionId, 
                originalTransactionRequestId
            ),
            TransactionRequestValidator.validateTransactionRequestId(transactionRequestId)
        )
    }

    companion object {
        /**
         * Create VoidRequest builder
         */
        fun builder(): Builder = Builder()
    }

    /**
     * VoidRequest Builder
     */
    class Builder {
        private var terminalSn: String? = null
        /** Select a terminal; null uses the last successfully connected terminal. */
        internal fun setTerminalSn(value: String?): Builder = apply { terminalSn = value }

        private var originalTransactionId: String? = null
        private var originalTransactionRequestId: String? = null
        private var transactionRequestId: String? = null
        private var description: String? = null
        private var attach: String? = null
        private var notifyUrl: String? = null
        private var printReceipt: PrintReceipt? = PrintReceipt.AUTO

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
         * Set transaction request ID
         */
        fun setTransactionRequestId(transactionRequestId: String): Builder {
            this.transactionRequestId = transactionRequestId
            return this
        }

        /**
         * Set transaction description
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
         * Set notification URL
         */
        fun setNotifyUrl(notifyUrl: String): Builder {
            this.notifyUrl = notifyUrl
            return this
        }

        /**
         * Set print receipt
         */
        fun setPrintReceipt(printReceipt: PrintReceipt): Builder {
            this.printReceipt = printReceipt
            return this
        }

        /**
         * Build VoidRequest instance
         * 
         * @throws TransactionRequestValidationException If validation fails
         */
        fun build(): VoidRequest {
            val request = VoidRequest(
                originalTransactionId = originalTransactionId,
                originalTransactionRequestId = originalTransactionRequestId,
                transactionRequestId = requireNotNull(transactionRequestId) { "transactionRequestId is required" },
                description = description,
                attach = attach,
                notifyUrl = notifyUrl,
                printReceipt = printReceipt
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