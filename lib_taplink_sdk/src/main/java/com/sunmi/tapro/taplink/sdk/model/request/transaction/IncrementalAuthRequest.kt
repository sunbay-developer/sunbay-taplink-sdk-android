package com.sunmi.tapro.taplink.sdk.model.request.transaction

import com.sunmi.tapro.taplink.sdk.enums.PrintReceipt
import com.sunmi.tapro.taplink.sdk.model.common.StaffInfo
import java.math.BigDecimal

/**
 * Incremental Authorization Transaction Request
 *
 * Used to increase the authorization amount on an existing pre-authorization
 *
 * @param originalTransactionId Original pre-authorization transaction ID (either this or originalTransactionRequestId must be provided)
 * @param originalTransactionRequestId Original pre-authorization transaction request ID (either this or originalTransactionId must be provided)
 * @param transactionRequestId Transaction request ID (required)
 * @param amount Incremental authorization amount information (required, contains only amount and currency)
 * @param description Transaction description (optional, maximum 128 characters)
 * @param attach Additional information (optional)
 * @param notifyUrl Notification URL (optional)
 * @param requestTimeout Request timeout duration (optional, unit: milliseconds)
 * @param staffInfo Staff information (optional)
 *
 * @author Tapro Team
 * @since 2025-01-XX
 */
class IncrementalAuthRequest(
    val originalTransactionId: String? = null,
    val originalTransactionRequestId: String? = null,
    val transactionRequestId: String,
    val amount: AuthAmountInfo,
    val description: String? = null,
    val attach: String? = null,
    val notifyUrl: String? = null,
    val requestTimeout: Long? = null,
    val staffInfo: StaffInfo? = null,
    val printReceipt: PrintReceipt? = PrintReceipt.AUTO
) : BaseTransactionRequest() {

    /** Copies business fields while retaining this request's local destination. */
    fun copy(
        originalTransactionId: String? = this.originalTransactionId,
        originalTransactionRequestId: String? = this.originalTransactionRequestId,
        transactionRequestId: String = this.transactionRequestId,
        amount: AuthAmountInfo = this.amount,
        description: String? = this.description,
        attach: String? = this.attach,
        notifyUrl: String? = this.notifyUrl,
        requestTimeout: Long? = this.requestTimeout,
        staffInfo: StaffInfo? = this.staffInfo,
        printReceipt: PrintReceipt? = this.printReceipt
    ): IncrementalAuthRequest = copyRouteTo(IncrementalAuthRequest(
        originalTransactionId, originalTransactionRequestId, transactionRequestId, amount, description, attach, notifyUrl, requestTimeout, staffInfo, printReceipt
    ))

    // Preserve the published value and destructuring operations.
    operator fun component1(): String? = originalTransactionId
    operator fun component2(): String? = originalTransactionRequestId
    operator fun component3(): String = transactionRequestId
    operator fun component4(): AuthAmountInfo = amount
    operator fun component5(): String? = description
    operator fun component6(): String? = attach
    operator fun component7(): String? = notifyUrl
    operator fun component8(): Long? = requestTimeout
    operator fun component9(): StaffInfo? = staffInfo
    operator fun component10(): PrintReceipt? = printReceipt

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is IncrementalAuthRequest) return false
        return originalTransactionId == other.originalTransactionId &&
            originalTransactionRequestId == other.originalTransactionRequestId &&
            transactionRequestId == other.transactionRequestId &&
            amount == other.amount &&
            description == other.description &&
            attach == other.attach &&
            notifyUrl == other.notifyUrl &&
            requestTimeout == other.requestTimeout &&
            staffInfo == other.staffInfo &&
            printReceipt == other.printReceipt
    }

    override fun hashCode(): Int {
        var result = (originalTransactionId?.hashCode() ?: 0)
        result = 31 * result + (originalTransactionRequestId?.hashCode() ?: 0)
        result = 31 * result + transactionRequestId.hashCode()
        result = 31 * result + amount.hashCode()
        result = 31 * result + (description?.hashCode() ?: 0)
        result = 31 * result + (attach?.hashCode() ?: 0)
        result = 31 * result + (notifyUrl?.hashCode() ?: 0)
        result = 31 * result + (requestTimeout?.hashCode() ?: 0)
        result = 31 * result + (staffInfo?.hashCode() ?: 0)
        result = 31 * result + (printReceipt?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "IncrementalAuthRequest(originalTransactionId=$originalTransactionId, originalTransactionRequestId=$originalTransactionRequestId, transactionRequestId=$transactionRequestId, amount=$amount, description=$description, attach=$attach, notifyUrl=$notifyUrl, requestTimeout=$requestTimeout, staffInfo=$staffInfo, printReceipt=$printReceipt)"


    init {
        require(originalTransactionId != null || originalTransactionRequestId != null) {
            "Either originalTransactionId or originalTransactionRequestId must be provided"
        }
        require(amount.orderAmount > BigDecimal.ZERO) {
            "Increment amount must be positive"
        }
    }

    override fun validate(): ValidationResult {
        return TransactionRequestValidator.combineResults(
            TransactionRequestValidator.validateOriginalTransactionReference(
                originalTransactionId,
                originalTransactionRequestId
            ),
            TransactionRequestValidator.validateTransactionRequestId(transactionRequestId),
            validateIncrementAmount(amount)
        )
    }

    private fun validateIncrementAmount(amount: AuthAmountInfo?): ValidationResult {
        return if (amount == null) {
            ValidationResult.failure(ValidationError.MissingAmount)
        } else if (amount.orderAmount <= BigDecimal.ZERO) {
            ValidationResult.failure(ValidationError.InvalidAmount)
        } else {
            ValidationResult.success()
        }
    }

    companion object {
        /**
         * Create IncrementalAuthRequest builder
         */
        fun builder(): Builder = Builder()
    }

    /**
     * IncrementalAuthRequest Builder
     */
    class Builder {
        private var terminalSn: String? = null
        /** Select a terminal; null uses the last successfully connected terminal. */
        internal fun setTerminalSn(value: String?): Builder = apply { terminalSn = value }

        private var originalTransactionId: String? = null
        private var originalTransactionRequestId: String? = null
        private var transactionRequestId: String? = null
        private var amount: AuthAmountInfo? = null
        private var description: String? = null
        private var attach: String? = null
        private var notifyUrl: String? = null
        private var requestTimeout: Long? = null
        private var staffInfo: StaffInfo? = null
        private var printReceipt: PrintReceipt? = PrintReceipt.AUTO

        /**
         * Set original pre-authorization transaction ID
         */
        fun setOriginalTransactionId(originalTransactionId: String): Builder {
            this.originalTransactionId = originalTransactionId
            return this
        }

        /**
         * Set original pre-authorization transaction request ID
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
         * Set incremental authorization amount information
         */
        fun setAmount(amount: AuthAmountInfo): Builder {
            this.amount = amount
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
         * Set request timeout duration
         */
        fun setRequestTimeout(requestTimeout: Long): Builder {
            this.requestTimeout = requestTimeout
            return this
        }

        /**
         * Set staff information
         */
        fun setStaffInfo(staffInfo: StaffInfo): Builder {
            this.staffInfo = staffInfo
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
         * Build IncrementalAuthRequest instance
         *
         * @throws TransactionRequestValidationException If validation fails
         */
        fun build(): IncrementalAuthRequest {
            val request = IncrementalAuthRequest(
                originalTransactionId = originalTransactionId,
                originalTransactionRequestId = originalTransactionRequestId,
                transactionRequestId = requireNotNull(transactionRequestId) { "transactionRequestId is required" },
                amount = requireNotNull(amount) { "amount is required" },
                description = description,
                attach = attach,
                notifyUrl = notifyUrl,
                requestTimeout = requestTimeout,
                staffInfo = staffInfo,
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