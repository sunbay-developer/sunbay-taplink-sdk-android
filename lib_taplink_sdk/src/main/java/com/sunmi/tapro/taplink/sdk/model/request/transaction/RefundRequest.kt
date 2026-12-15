package com.sunmi.tapro.taplink.sdk.model.request.transaction

import com.sunmi.tapro.taplink.sdk.enums.CardNetworkType
import com.sunmi.tapro.taplink.sdk.enums.PrintReceipt
import com.sunmi.tapro.taplink.sdk.model.common.AmountInfo
import com.sunmi.tapro.taplink.sdk.model.common.PaymentMethodInfo
import com.sunmi.tapro.taplink.sdk.model.common.SignatureConfig
import com.sunmi.tapro.taplink.sdk.model.common.StaffInfo

/**
 * Refund Transaction Request
 *
 * Supports two refund modes:
 * 1. Referenced refund: Based on original transaction ID or transaction request ID
 * 2. Non-referenced refund: Independent refund based on reference order ID
 *
 * @param transactionRequestId Transaction request ID (required)
 * @param amount Refund amount information (required)
 * @param description Transaction description (optional, maximum 128 characters)
 * @param originalTransactionId Original transaction ID (used for referenced refund)
 * @param originalTransactionRequestId Original transaction request ID (used for referenced refund)
 * @param referenceOrderId Reference order ID (used for non-referenced refund, 6-32 characters)
 * @param paymentMethod Payment method information (optional for non-referenced refund)
 * @param attach Additional information (optional)
 * @param notifyUrl Notification URL (optional)
 * @param requestTimeout Request timeout duration (optional, unit: milliseconds)
 * @param staffInfo Staff information (optional)
 * @param signatureConfig Per-transaction signature configuration (optional, non-referenced refund only)
 *
 * @author Tapro Team
 * @since 2025-01-XX
 */
class RefundRequest(
    val transactionRequestId: String,
    val amount: AmountInfo,
    val description: String? = null,
    // Referenced refund fields
    val originalTransactionId: String? = null,
    val originalTransactionRequestId: String? = null,
    // Non-referenced refund fields
    val referenceOrderId: String? = null,
    val paymentMethod: PaymentMethodInfo? = null,
    val cardNetworkType: CardNetworkType? = null,
    // Common optional fields
    val attach: String? = null,
    val notifyUrl: String? = null,
    val requestTimeout: Long? = null,
    val staffInfo: StaffInfo? = null,
    val printReceipt: PrintReceipt? = PrintReceipt.AUTO,
    /**
     * Per-transaction signature configuration.
     *
     * Only meaningful for a **non-referenced** refund, where the cardholder presents a card and
     * can therefore be asked for a signature. A referenced refund reuses the original
     * transaction's card data and never collects a signature.
     */
    val signatureConfig: SignatureConfig? = null
) : BaseTransactionRequest() {

    /** Copies business fields while retaining this request's local destination. */
    fun copy(
        transactionRequestId: String = this.transactionRequestId,
        amount: AmountInfo = this.amount,
        description: String? = this.description,
        originalTransactionId: String? = this.originalTransactionId,
        originalTransactionRequestId: String? = this.originalTransactionRequestId,
        referenceOrderId: String? = this.referenceOrderId,
        paymentMethod: PaymentMethodInfo? = this.paymentMethod,
        cardNetworkType: CardNetworkType? = this.cardNetworkType,
        attach: String? = this.attach,
        notifyUrl: String? = this.notifyUrl,
        requestTimeout: Long? = this.requestTimeout,
        staffInfo: StaffInfo? = this.staffInfo,
        printReceipt: PrintReceipt? = this.printReceipt,
        signatureConfig: SignatureConfig? = this.signatureConfig
    ): RefundRequest = copyRouteTo(RefundRequest(
        transactionRequestId, amount, description, originalTransactionId, originalTransactionRequestId, referenceOrderId, paymentMethod, cardNetworkType, attach, notifyUrl, requestTimeout, staffInfo, printReceipt, signatureConfig
    ))

    // Preserve the published value and destructuring operations.
    operator fun component1(): String = transactionRequestId
    operator fun component2(): AmountInfo = amount
    operator fun component3(): String? = description
    operator fun component4(): String? = originalTransactionId
    operator fun component5(): String? = originalTransactionRequestId
    operator fun component6(): String? = referenceOrderId
    operator fun component7(): PaymentMethodInfo? = paymentMethod
    operator fun component8(): CardNetworkType? = cardNetworkType
    operator fun component9(): String? = attach
    operator fun component10(): String? = notifyUrl
    operator fun component11(): Long? = requestTimeout
    operator fun component12(): StaffInfo? = staffInfo
    operator fun component13(): PrintReceipt? = printReceipt
    operator fun component14(): SignatureConfig? = signatureConfig

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RefundRequest) return false
        return transactionRequestId == other.transactionRequestId &&
            amount == other.amount &&
            description == other.description &&
            originalTransactionId == other.originalTransactionId &&
            originalTransactionRequestId == other.originalTransactionRequestId &&
            referenceOrderId == other.referenceOrderId &&
            paymentMethod == other.paymentMethod &&
            cardNetworkType == other.cardNetworkType &&
            attach == other.attach &&
            notifyUrl == other.notifyUrl &&
            requestTimeout == other.requestTimeout &&
            staffInfo == other.staffInfo &&
            printReceipt == other.printReceipt &&
            signatureConfig == other.signatureConfig
    }

    override fun hashCode(): Int {
        var result = transactionRequestId.hashCode()
        result = 31 * result + amount.hashCode()
        result = 31 * result + (description?.hashCode() ?: 0)
        result = 31 * result + (originalTransactionId?.hashCode() ?: 0)
        result = 31 * result + (originalTransactionRequestId?.hashCode() ?: 0)
        result = 31 * result + (referenceOrderId?.hashCode() ?: 0)
        result = 31 * result + (paymentMethod?.hashCode() ?: 0)
        result = 31 * result + (cardNetworkType?.hashCode() ?: 0)
        result = 31 * result + (attach?.hashCode() ?: 0)
        result = 31 * result + (notifyUrl?.hashCode() ?: 0)
        result = 31 * result + (requestTimeout?.hashCode() ?: 0)
        result = 31 * result + (staffInfo?.hashCode() ?: 0)
        result = 31 * result + (printReceipt?.hashCode() ?: 0)
        result = 31 * result + (signatureConfig?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "RefundRequest(transactionRequestId=$transactionRequestId, amount=$amount, description=$description, originalTransactionId=$originalTransactionId, originalTransactionRequestId=$originalTransactionRequestId, referenceOrderId=$referenceOrderId, paymentMethod=$paymentMethod, cardNetworkType=$cardNetworkType, attach=$attach, notifyUrl=$notifyUrl, requestTimeout=$requestTimeout, staffInfo=$staffInfo, printReceipt=$printReceipt, signatureConfig=$signatureConfig)"


    init {
        require(isReferencedRefund() || isNonReferencedRefund()) {
            "Refund must be either referenced (with originalTransactionId/originalTransactionRequestId) or non-referenced (with referenceOrderId)"
        }
        require(!(isReferencedRefund() && isNonReferencedRefund())) {
            "Refund cannot be both referenced and non-referenced"
        }
        require(signatureConfig == null || isNonReferencedRefund()) {
            "signatureConfig is only supported for non-referenced refund"
        }
    }

    /**
     * Check if this is a referenced refund
     */
    fun isReferencedRefund(): Boolean = 
        originalTransactionId != null || originalTransactionRequestId != null

    /**
     * Check if this is a non-referenced refund
     */
    fun isNonReferencedRefund(): Boolean = 
        referenceOrderId != null

    override fun validate(): ValidationResult {
        val baseValidation = TransactionRequestValidator.combineResults(
            TransactionRequestValidator.validateTransactionRequestId(transactionRequestId),
            TransactionRequestValidator.validateAmount(amount)
        )

        val modeValidation = if (isReferencedRefund()) {
            // Referenced refund validation
            ValidationResult.success()
        } else {
            // Non-referenced refund validation
            TransactionRequestValidator.validateReferenceOrderId(referenceOrderId)
        }

        val signatureValidation = signatureConfig
            ?.let { TransactionRequestValidator.validateSignatureConfig(it) }
            ?: ValidationResult.success()

        return TransactionRequestValidator.combineResults(
            baseValidation,
            modeValidation,
            signatureValidation
        )
    }

    companion object {
        /**
         * Create referenced refund builder
         */
        fun referencedBuilder(): ReferencedBuilder = ReferencedBuilder()

        /**
         * Create non-referenced refund builder
         */
        fun nonReferencedBuilder(): NonReferencedBuilder = NonReferencedBuilder()
    }

    /**
     * Referenced Refund Builder
     */
    class ReferencedBuilder {
        private var terminalSn: String? = null
        /** Select a terminal; null uses the last successfully connected terminal. */
        internal fun setTerminalSn(value: String?): ReferencedBuilder = apply { terminalSn = value }

        private var transactionRequestId: String? = null
        private var amount: AmountInfo? = null
        private var description: String? = null
        private var originalTransactionId: String? = null
        private var originalTransactionRequestId: String? = null
        private var cardNetworkType: CardNetworkType? = null
        private var attach: String? = null
        private var notifyUrl: String? = null
        private var requestTimeout: Long? = null
        private var staffInfo: StaffInfo? = null
        private var printReceipt: PrintReceipt? = PrintReceipt.AUTO

        fun setTransactionRequestId(transactionRequestId: String): ReferencedBuilder {
            this.transactionRequestId = transactionRequestId
            return this
        }

        fun setAmount(amount: AmountInfo): ReferencedBuilder {
            this.amount = amount
            return this
        }

        fun setDescription(description: String?): ReferencedBuilder {
            this.description = description
            return this
        }

        fun setOriginalTransactionId(originalTransactionId: String): ReferencedBuilder {
            this.originalTransactionId = originalTransactionId
            return this
        }

        fun setOriginalTransactionRequestId(originalTransactionRequestId: String): ReferencedBuilder {
            this.originalTransactionRequestId = originalTransactionRequestId
            return this
        }

        fun setCardNetworkType(cardNetworkType: CardNetworkType): ReferencedBuilder {
            this.cardNetworkType = cardNetworkType
            return this
        }

        fun setAttach(attach: String): ReferencedBuilder {
            this.attach = attach
            return this
        }

        fun setNotifyUrl(notifyUrl: String): ReferencedBuilder {
            this.notifyUrl = notifyUrl
            return this
        }

        fun setRequestTimeout(requestTimeout: Long): ReferencedBuilder {
            this.requestTimeout = requestTimeout
            return this
        }

        fun setPrintReceipt(printReceipt: PrintReceipt): ReferencedBuilder {
            this.printReceipt = printReceipt
            return this
        }


        fun build(): RefundRequest {
            require(originalTransactionId != null || originalTransactionRequestId != null) {
                "Either originalTransactionId or originalTransactionRequestId must be provided for referenced refund"
            }

            val request = RefundRequest(
                transactionRequestId = requireNotNull(transactionRequestId) { "transactionRequestId is required" },
                amount = requireNotNull(amount) { "amount is required" },
                description = description,
                originalTransactionId = originalTransactionId,
                originalTransactionRequestId = originalTransactionRequestId,
                cardNetworkType = cardNetworkType,
                attach = attach,
                notifyUrl = notifyUrl,
                requestTimeout = requestTimeout,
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

    /**
     * Non-referenced Refund Builder
     */
    class NonReferencedBuilder {
        private var terminalSn: String? = null
        /** Select a terminal; null uses the last successfully connected terminal. */
        internal fun setTerminalSn(value: String?): NonReferencedBuilder = apply { terminalSn = value }

        private var transactionRequestId: String? = null
        private var amount: AmountInfo? = null
        private var description: String? = null
        private var referenceOrderId: String? = null
        private var paymentMethod: PaymentMethodInfo? = null
        private var cardNetworkType: CardNetworkType? = null
        private var attach: String? = null
        private var notifyUrl: String? = null
        private var requestTimeout: Long? = null
        private var printReceipt: PrintReceipt? = PrintReceipt.AUTO
        private var signatureConfig: SignatureConfig? = null

        fun setTransactionRequestId(transactionRequestId: String): NonReferencedBuilder {
            this.transactionRequestId = transactionRequestId
            return this
        }

        fun setAmount(amount: AmountInfo): NonReferencedBuilder {
            this.amount = amount
            return this
        }

        fun setDescription(description: String?): NonReferencedBuilder {
            this.description = description
            return this
        }

        fun setReferenceOrderId(referenceOrderId: String): NonReferencedBuilder {
            this.referenceOrderId = referenceOrderId
            return this
        }

        fun setPaymentMethod(paymentMethod: PaymentMethodInfo): NonReferencedBuilder {
            this.paymentMethod = paymentMethod
            return this
        }

        fun setCardNetworkType(cardNetworkType: CardNetworkType): NonReferencedBuilder {
            this.cardNetworkType = cardNetworkType
            return this
        }

        fun setAttach(attach: String): NonReferencedBuilder {
            this.attach = attach
            return this
        }

        fun setNotifyUrl(notifyUrl: String): NonReferencedBuilder {
            this.notifyUrl = notifyUrl
            return this
        }

        fun setRequestTimeout(requestTimeout: Long): NonReferencedBuilder {
            this.requestTimeout = requestTimeout
            return this
        }

        fun setPrintReceipt(printReceipt: PrintReceipt): NonReferencedBuilder {
            this.printReceipt = printReceipt
            return this
        }

        /**
         * Set the signature configuration for this non-referenced refund.
         *
         * Use [SignatureConfig.useHostConfig] to follow the terminal settings, or one of the
         * request-side factories such as [SignatureConfig.onScreen] to override them.
         */
        fun setSignatureConfig(signatureConfig: SignatureConfig?): NonReferencedBuilder {
            this.signatureConfig = signatureConfig
            return this
        }


        fun build(): RefundRequest {
            val request = RefundRequest(
                transactionRequestId = requireNotNull(transactionRequestId) { "transactionRequestId is required" },
                amount = requireNotNull(amount) { "amount is required" },
                description = description,
                referenceOrderId = requireNotNull(referenceOrderId) { "referenceOrderId is required for non-referenced refund" },
                paymentMethod = paymentMethod,
                cardNetworkType = cardNetworkType,
                attach = attach,
                notifyUrl = notifyUrl,
                requestTimeout = requestTimeout,
                printReceipt = printReceipt,
                signatureConfig = signatureConfig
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