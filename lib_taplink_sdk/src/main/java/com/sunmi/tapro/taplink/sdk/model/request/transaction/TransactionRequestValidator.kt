package com.sunmi.tapro.taplink.sdk.model.request.transaction

import com.sunmi.tapro.taplink.sdk.enums.SignatureEntryLocation
import com.sunmi.tapro.taplink.sdk.model.common.AmountInfo
import com.sunmi.tapro.taplink.sdk.model.common.SignatureConfig
import com.sunmi.tapro.taplink.sdk.model.common.SurchargeConfig
import com.sunmi.tapro.taplink.sdk.model.common.TipConfig
import java.math.BigDecimal

/**
 * Transaction Request Validator
 *
 * Provides common validation methods for validating various fields of transaction requests
 *
 * @author Tapro Team
 * @since 2025-01-XX
 */
object TransactionRequestValidator {

    /**
     * Validate transaction request ID
     *
     * @param transactionRequestId Transaction request ID
     * @return ValidationResult validation result
     */
    fun validateTransactionRequestId(transactionRequestId: String?): ValidationResult {
        return if (transactionRequestId.isNullOrBlank()) {
            ValidationResult.failure(ValidationError.MissingTransactionRequestId)
        } else if (transactionRequestId.length > 32) {
            ValidationResult.failure(
                ValidationError.CustomError("transactionRequestId must not exceed 32 characters")
            )
        } else {
            ValidationResult.success()
        }
    }

    /**
     * Validate reference order ID
     *
     * @param referenceOrderId Reference order ID
     * @return ValidationResult validation result
     */
    fun validateReferenceOrderId(referenceOrderId: String?): ValidationResult {
        return if (referenceOrderId.isNullOrBlank()) {
            ValidationResult.failure(ValidationError.MissingReferenceOrderId)
        } else if (referenceOrderId.length < 6 || referenceOrderId.length > 32) {
            ValidationResult.failure(ValidationError.CustomError("referenceOrderId must be 6-32 characters"))
        } else if (!referenceOrderId.matches(Regex("^[a-zA-Z0-9_\\-|*]+$"))) {
            ValidationResult.failure(ValidationError.CustomError("referenceOrderId can only contain letters, numbers, _, -, |, *"))
        } else {
            ValidationResult.success()
        }
    }

    /**
     * Validate amount information
     *
     * @param amount Amount information
     * @return ValidationResult validation result
     */
    fun validateAmount(amount: AmountInfo?): ValidationResult {
        return if (amount == null) {
            ValidationResult.failure(ValidationError.MissingAmount)
        } else if (amount.orderAmount <= BigDecimal.ZERO) {
            ValidationResult.failure(ValidationError.InvalidAmount)
        } else {
            ValidationResult.success()
        }
    }

    /**
     * Validate description information
     *
     * @param description Description information
     * @return ValidationResult validation result
     */
    fun validateDescription(description: String?): ValidationResult {
        return if (description.isNullOrBlank()) {
            ValidationResult.failure(ValidationError.MissingDescription)
        } else if (description.length > 128) {
            ValidationResult.failure(ValidationError.CustomError("description must not exceed 128 characters"))
        } else {
            ValidationResult.success()
        }
    }

    /**
     * Validate original transaction reference
     *
     * @param originalTransactionId Original transaction ID
     * @param originalTransactionRequestId Original transaction request ID
     * @return ValidationResult validation result
     */
    fun validateOriginalTransactionReference(
        originalTransactionId: String?,
        originalTransactionRequestId: String?
    ): ValidationResult {
        return if (originalTransactionId.isNullOrBlank() && originalTransactionRequestId.isNullOrBlank()) {
            ValidationResult.failure(ValidationError.MissingOriginalTransaction)
        } else {
            ValidationResult.success()
        }
    }

    /**
     * Validate original transaction reference
     *
     * @param originalTransactionRequestId Original transaction request ID
     * @return ValidationResult validation result
     */
    fun validateOriginalTransactionReference(
        originalTransactionRequestId: String?
    ): ValidationResult {
        return if (originalTransactionRequestId.isNullOrBlank()) {
            ValidationResult.failure(ValidationError.MissingOriginalTransaction)
        } else {
            ValidationResult.success()
        }
    }

    /** For Sale the adjustment policy can accompany an already collected tip. */
    fun validateSaleTipConfig(tipAmount: BigDecimal?, tipConfig: TipConfig?): ValidationResult =
        validateTipConfig(tipAmount, tipConfig?.takeUnless { it.isAdjustmentOnly })

    /**
     * Validate tip configuration and tip amount.
     * - tipAmount must be non-negative when present
     * - tipConfig is only valid when tipAmount is null
     * - request fields are only validated when tipConfig.useHostConfig is false
     *
     * @param tipAmount Tip amount from AmountInfo
     * @param tipConfig Tip configuration from the transaction request
     * @return ValidationResult validation result
     */
    fun validateTipConfig(tipAmount: BigDecimal?, tipConfig: TipConfig?): ValidationResult {
        // Validate tipAmount is non-negative when present
        if (tipAmount != null && tipAmount < BigDecimal.ZERO) {
            return ValidationResult.failure(ValidationError.InvalidTipAmount)
        }
        if (tipConfig == null) {
            return ValidationResult.success()
        }

        // tipConfig and tipAmount are mutually exclusive
        if (tipAmount != null) {
            return ValidationResult.failure(ValidationError.TipConfigConflict)
        }
        // The host configuration is used as a whole; other request fields are ignored.
        if (tipConfig.useHostConfig) {
            return ValidationResult.success()
        }
        val suggestions = tipConfig.suggestions
        if (suggestions != null) {
            if (suggestions.values.isEmpty()) {
                return ValidationResult.failure(ValidationError.TipConfigEmptySuggestionValues)
            }
            if (suggestions.values.any { it < 0 }) {
                return ValidationResult.failure(ValidationError.TipConfigNegativeSuggestionValues)
            }
        }
        return ValidationResult.success()
    }

    /**
     * Validate the surcharge rate configuration (SPEC-SDK-SURCHARGE-RATE-001 R2/R3).
     * Structure only: no rate cap is enforced here, Tapro is the authority for the limit.
     *
     * @param action Transaction action; only SALE may carry the configuration
     * @param surchargeAmount amount.surchargeAmount; any non-null value (including 0) counts as sent
     */
    fun validateSurchargeConfig(
        action: String?,
        surchargeAmount: BigDecimal?,
        surchargeConfig: SurchargeConfig?
    ): ValidationResult {
        if (surchargeConfig == null) {
            return ValidationResult.success()
        }
        if (!"SALE".equals(action, ignoreCase = true)) {
            return ValidationResult.failure(ValidationError.SurchargeConfigNotSale)
        }
        if (surchargeAmount != null) {
            return ValidationResult.failure(ValidationError.SurchargeConfigConflict)
        }
        if (surchargeConfig.useHostConfig) {
            return ValidationResult.success()
        }
        val rate = surchargeConfig.surchargeRate
            ?: return ValidationResult.failure(ValidationError.MissingSurchargeRate)
        if (rate.signum() <= 0) {
            return ValidationResult.failure(ValidationError.InvalidSurchargeRate)
        }
        return ValidationResult.success()
    }

    /**
     * Validate per-transaction signature configuration.
     *
     * Request fields are only validated when the request configuration is the effective source
     * (see [SignatureConfig.resolvedUseHostConfig]); `entryLocation` is then mandatory, because a
     * missing field must not be interpreted as "no signature".
     */
    fun validateSignatureConfig(signatureConfig: SignatureConfig?): ValidationResult {
        if (signatureConfig == null) {
            return ValidationResult.success()
        }
        if (signatureConfig.resolvedUseHostConfig) {
            return ValidationResult.success()
        }
        val entryLocation = signatureConfig.entryLocation
            ?: return ValidationResult.failure(ValidationError.MissingSignatureEntryLocation)
        val threshold = signatureConfig.threshold
        if (entryLocation == SignatureEntryLocation.NONE && threshold != null) {
            return ValidationResult.failure(ValidationError.SignatureThresholdWithNone)
        }
        if (threshold != null && threshold < BigDecimal.ZERO) {
            return ValidationResult.failure(ValidationError.InvalidSignatureThreshold)
        }
        if (threshold != null && threshold.stripTrailingZeros().scale() > 0) {
            return ValidationResult.failure(ValidationError.NonIntegerSignatureThreshold)
        }
        return ValidationResult.success()
    }

    /**
     * Combine multiple validation results
     *
     * @param results Validation result list
     * @return ValidationResult combined validation result
     */
    fun combineResults(vararg results: ValidationResult): ValidationResult {
        val allErrors = results.flatMap { it.errors }
        return if (allErrors.isEmpty()) {
            ValidationResult.success()
        } else {
            ValidationResult.failure(allErrors)
        }
    }
}
