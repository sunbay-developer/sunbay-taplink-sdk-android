@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package com.sunmi.tapro.taplink.sdk.model.request.transaction

import com.sunmi.tapro.taplink.sdk.enums.CardNetworkType
import com.sunmi.tapro.taplink.sdk.enums.PrintReceipt
import com.sunmi.tapro.taplink.sdk.enums.SafMode
import com.sunmi.tapro.taplink.sdk.model.common.AmountInfo
import com.sunmi.tapro.taplink.sdk.model.common.PaymentMethodInfo
import com.sunmi.tapro.taplink.sdk.model.common.SignatureConfig
import com.sunmi.tapro.taplink.sdk.model.common.StaffInfo
import com.sunmi.tapro.taplink.sdk.model.common.SurchargeConfig
import com.sunmi.tapro.taplink.sdk.model.common.TipConfig

/**
 * Sale Transaction Request
 *
 * Request class for initiating sale transactions, containing all required and optional fields
 *
 * @param referenceOrderId Reference order ID (required, 6-32 characters)
 * @param transactionRequestId Transaction request ID (required)
 * @param amount Amount information (required)
 * @param description Transaction description (optional, maximum 128 characters)
 * @param paymentMethod Payment method information (optional)
 * @param cardNetworkType Card network type (optional, values: CREDIT, DEBIT)
 * @param attach Additional information (optional)
 * @param notifyUrl Notification URL (optional)
 * @param requestTimeout Request timeout duration (optional, unit: milliseconds)
 * @param staffInfo Staff information (optional)
 * @param tipConfig Optional tip collection settings or adjustment policy. Only the adjustment policy can accompany amount.tipAmount.
 * @param signatureConfig Per-transaction signature configuration (optional)
 *
 * @author Tapro Team
 * @since 2025-01-XX
 */
class SaleRequest @kotlin.internal.LowPriorityInOverloadResolution constructor(
    val referenceOrderId: String,
    val transactionRequestId: String,
    val amount: AmountInfo,
    val description: String? = null,
    val paymentMethod: PaymentMethodInfo? = null,
    val cardNetworkType: CardNetworkType? = null,
    val attach: String? = null,
    val notifyUrl: String? = null,
    val requestTimeout: Long? = null,
    val staffInfo: StaffInfo? = null,
    val tipConfig: TipConfig? = null,
    val printReceipt: PrintReceipt? = PrintReceipt.AUTO,
    val signatureConfig: SignatureConfig? = null,
    val safMode: SafMode? = null,
) : BaseTransactionRequest() {

    /**
     * Surcharge rate configuration (optional). Mutually exclusive with amount.surchargeAmount.
     * Kept outside the constructor so the published constructors and copy signatures stay unchanged.
     */
    var surchargeConfig: SurchargeConfig? = null
        private set

    // Keep the published constructor preferred for untyped Kotlin callable references.
    constructor(
        referenceOrderId: String,
        transactionRequestId: String,
        amount: AmountInfo,
        description: String? = null,
        paymentMethod: PaymentMethodInfo? = null,
        cardNetworkType: CardNetworkType? = null,
        attach: String? = null,
        notifyUrl: String? = null,
        requestTimeout: Long? = null,
        staffInfo: StaffInfo? = null,
        tipConfig: TipConfig? = null,
        printReceipt: PrintReceipt? = PrintReceipt.AUTO,
        signatureConfig: SignatureConfig? = null
    ) : this(
        referenceOrderId, transactionRequestId, amount, description, paymentMethod,
        cardNetworkType, attach, notifyUrl, requestTimeout, staffInfo, tipConfig,
        printReceipt, signatureConfig, null
    )

    /** Retains the published Kotlin copy/copy$default descriptors after SAF field additions. */
    fun copy(
        referenceOrderId: String = this.referenceOrderId,
        transactionRequestId: String = this.transactionRequestId,
        amount: AmountInfo = this.amount,
        description: String? = this.description,
        paymentMethod: PaymentMethodInfo? = this.paymentMethod,
        cardNetworkType: CardNetworkType? = this.cardNetworkType,
        attach: String? = this.attach,
        notifyUrl: String? = this.notifyUrl,
        requestTimeout: Long? = this.requestTimeout,
        staffInfo: StaffInfo? = this.staffInfo,
        tipConfig: TipConfig? = this.tipConfig,
        printReceipt: PrintReceipt? = this.printReceipt,
        signatureConfig: SignatureConfig? = this.signatureConfig
    ): SaleRequest = copyRouteTo(SaleRequest(
        referenceOrderId = referenceOrderId,
        transactionRequestId = transactionRequestId,
        amount = amount,
        description = description,
        paymentMethod = paymentMethod,
        cardNetworkType = cardNetworkType,
        attach = attach,
        notifyUrl = notifyUrl,
        requestTimeout = requestTimeout,
        staffInfo = staffInfo,
        tipConfig = tipConfig,
        printReceipt = printReceipt,
        signatureConfig = signatureConfig,
        safMode = this.safMode
    )).also { it.surchargeConfig = surchargeConfig }


    /** Extended copy retains current SAF fields; the published arity remains preferred. */
    @kotlin.internal.LowPriorityInOverloadResolution
    fun copy(
        referenceOrderId: String = this.referenceOrderId,
        transactionRequestId: String = this.transactionRequestId,
        amount: AmountInfo = this.amount,
        description: String? = this.description,
        paymentMethod: PaymentMethodInfo? = this.paymentMethod,
        cardNetworkType: CardNetworkType? = this.cardNetworkType,
        attach: String? = this.attach,
        notifyUrl: String? = this.notifyUrl,
        requestTimeout: Long? = this.requestTimeout,
        staffInfo: StaffInfo? = this.staffInfo,
        tipConfig: TipConfig? = this.tipConfig,
        printReceipt: PrintReceipt? = this.printReceipt,
        signatureConfig: SignatureConfig? = this.signatureConfig,
        safMode: SafMode? = this.safMode
    ): SaleRequest = copyRouteTo(SaleRequest(
        referenceOrderId = referenceOrderId,
        transactionRequestId = transactionRequestId,
        amount = amount,
        description = description,
        paymentMethod = paymentMethod,
        cardNetworkType = cardNetworkType,
        attach = attach,
        notifyUrl = notifyUrl,
        requestTimeout = requestTimeout,
        staffInfo = staffInfo,
        tipConfig = tipConfig,
        printReceipt = printReceipt,
        signatureConfig = signatureConfig,
        safMode = safMode
    )).also { it.surchargeConfig = surchargeConfig }

    // Explicit value operations preserve the published data-class API while copy is overloaded.
    operator fun component1(): String = referenceOrderId
    operator fun component2(): String = transactionRequestId
    operator fun component3(): AmountInfo = amount
    operator fun component4(): String? = description
    operator fun component5(): PaymentMethodInfo? = paymentMethod
    operator fun component6(): CardNetworkType? = cardNetworkType
    operator fun component7(): String? = attach
    operator fun component8(): String? = notifyUrl
    operator fun component9(): Long? = requestTimeout
    operator fun component10(): StaffInfo? = staffInfo
    operator fun component11(): TipConfig? = tipConfig
    operator fun component12(): PrintReceipt? = printReceipt
    operator fun component13(): SignatureConfig? = signatureConfig
    operator fun component14(): SafMode? = safMode

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SaleRequest) return false
        return referenceOrderId == other.referenceOrderId &&
            transactionRequestId == other.transactionRequestId &&
            amount == other.amount &&
            description == other.description &&
            paymentMethod == other.paymentMethod &&
            cardNetworkType == other.cardNetworkType &&
            attach == other.attach &&
            notifyUrl == other.notifyUrl &&
            requestTimeout == other.requestTimeout &&
            staffInfo == other.staffInfo &&
            tipConfig == other.tipConfig &&
            printReceipt == other.printReceipt &&
            signatureConfig == other.signatureConfig &&
            safMode == other.safMode &&
            surchargeConfig == other.surchargeConfig
    }

    override fun hashCode(): Int {
        var result = referenceOrderId.hashCode()
        result = 31 * result + transactionRequestId.hashCode()
        result = 31 * result + amount.hashCode()
        result = 31 * result + (description?.hashCode() ?: 0)
        result = 31 * result + (paymentMethod?.hashCode() ?: 0)
        result = 31 * result + (cardNetworkType?.hashCode() ?: 0)
        result = 31 * result + (attach?.hashCode() ?: 0)
        result = 31 * result + (notifyUrl?.hashCode() ?: 0)
        result = 31 * result + (requestTimeout?.hashCode() ?: 0)
        result = 31 * result + (staffInfo?.hashCode() ?: 0)
        result = 31 * result + (tipConfig?.hashCode() ?: 0)
        result = 31 * result + (printReceipt?.hashCode() ?: 0)
        result = 31 * result + (signatureConfig?.hashCode() ?: 0)
        result = 31 * result + (safMode?.hashCode() ?: 0)
        result = 31 * result + (surchargeConfig?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "SaleRequest(referenceOrderId=$referenceOrderId, transactionRequestId=$transactionRequestId, amount=$amount, description=$description, paymentMethod=$paymentMethod, cardNetworkType=$cardNetworkType, attach=$attach, notifyUrl=$notifyUrl, requestTimeout=$requestTimeout, staffInfo=$staffInfo, tipConfig=$tipConfig, printReceipt=$printReceipt, signatureConfig=$signatureConfig, safMode=$safMode, surchargeConfig=$surchargeConfig)"

    override fun validate(): ValidationResult {
        return TransactionRequestValidator.combineResults(
            TransactionRequestValidator.validateReferenceOrderId(referenceOrderId),
            TransactionRequestValidator.validateTransactionRequestId(transactionRequestId),
            TransactionRequestValidator.validateAmount(amount),
            TransactionRequestValidator.validateSaleTipConfig(amount.tipAmount, tipConfig),
            TransactionRequestValidator.validateSignatureConfig(signatureConfig),
            TransactionRequestValidator.validateSurchargeConfig("SALE", amount.surchargeAmount, surchargeConfig),
        )
    }

    companion object {
        /**
         * Create SaleRequest builder
         */
        @JvmStatic
        fun builder(): Builder = Builder()
    }

    /**
     * SaleRequest Builder
     */
    class Builder {
        private var terminalSn: String? = null
        /** Select a terminal; null uses the last successfully connected terminal. */
        internal fun setTerminalSn(value: String?): Builder = apply { terminalSn = value }

        private var referenceOrderId: String? = null
        private var transactionRequestId: String? = null
        private var amount: AmountInfo? = null
        private var description: String? = null
        private var paymentMethod: PaymentMethodInfo? = null
        private var cardNetworkType: CardNetworkType? = null
        private var attach: String? = null
        private var notifyUrl: String? = null
        private var requestTimeout: Long? = null
        private var staffInfo: StaffInfo? = null
        private var tipConfig: TipConfig? = null
        private var printReceipt: PrintReceipt? = PrintReceipt.AUTO
        private var signatureConfig: SignatureConfig? = null
        private var safMode: SafMode? = null
        private var surchargeConfig: SurchargeConfig? = null

        /**
         * Set reference order ID
         */
        fun setReferenceOrderId(referenceOrderId: String): Builder {
            this.referenceOrderId = referenceOrderId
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
         * Set amount information
         */
        fun setAmount(amount: AmountInfo): Builder {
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
         * Set payment method information
         */
        fun setPaymentMethod(paymentMethod: PaymentMethodInfo): Builder {
            this.paymentMethod = paymentMethod
            return this
        }

        /**
         * Set card network type
         */
        fun setCardNetworkType(cardNetworkType: CardNetworkType): Builder {
            this.cardNetworkType = cardNetworkType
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
         * Set tip configuration
         */
        fun setTipConfig(tipConfig: TipConfig): Builder {
            this.tipConfig = tipConfig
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
         * Set per-transaction signature configuration.
         */
        fun setSignatureConfig(signatureConfig: SignatureConfig): Builder {
            this.signatureConfig = signatureConfig
            return this
        }

        /**
         * Set the surcharge rate configuration. Mutually exclusive with amount.surchargeAmount.
         */
        fun setSurchargeConfig(surchargeConfig: SurchargeConfig): Builder {
            this.surchargeConfig = surchargeConfig
            return this
        }

        /** Set the optional Store-and-Forward routing policy for this sale. */
        fun setSafMode(safMode: SafMode): Builder {
            this.safMode = safMode
            return this
        }

        /**
         * Build SaleRequest instance
         * 
         * @throws TransactionRequestValidationException If validation fails
         */
        fun build(): SaleRequest {
            val request = SaleRequest(
                referenceOrderId = requireNotNull(referenceOrderId) { "referenceOrderId is required" },
                transactionRequestId = requireNotNull(transactionRequestId) { "transactionRequestId is required" },
                amount = requireNotNull(amount) { "amount is required" },
                description = description,
                paymentMethod = paymentMethod,
                cardNetworkType = cardNetworkType,
                attach = attach,
                notifyUrl = notifyUrl,
                requestTimeout = requestTimeout,
                staffInfo = staffInfo,
                tipConfig = tipConfig,
                printReceipt = printReceipt,
                signatureConfig = signatureConfig,
                safMode = safMode,
            )
            request.surchargeConfig = surchargeConfig

            val validationResult = request.validate()
            if (!validationResult.isValid) {
                throw TransactionRequestValidationException(validationResult.errors)
            }

            request.bindTerminalSn(terminalSn)
            return request
        }
    }
}
