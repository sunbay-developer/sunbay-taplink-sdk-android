package com.sunmi.tapro.taplink.sdk.model.request.transaction

/**
 * Validation Error Class
 *
 * Defines all possible validation error types
 *
 * @param message Error message
 *
 * @author Tapro Team
 * @since 2025-01-XX
 */
sealed class ValidationError(val message: String) {
    
    // Basic field validation errors
    object MissingTransactionRequestId : ValidationError("transactionRequestId is required")
    object MissingReferenceOrderId : ValidationError("referenceOrderId is required")
    object MissingAmount : ValidationError("amount is required")
    object MissingDescription : ValidationError("description is required")
    
    // Amount validation errors
    object InvalidAmount : ValidationError("amount must be positive")
    object InvalidTipAmount : ValidationError("tipAmount must be non-negative")
    
    // Original transaction reference validation errors
    object MissingOriginalTransaction : ValidationError("Either originalTransactionId or originalTransactionRequestId is required")
    
    // Tip configuration validation errors
    object TipConfigConflict : ValidationError("tipConfig cannot be used when tipAmount is set")
    object TipConfigEmptySuggestionValues : ValidationError("tipConfig.suggestions.values must not be empty")
    object TipConfigNegativeSuggestionValues : ValidationError("tipConfig.suggestions.values must contain only non-negative values")

    // Surcharge rate configuration validation errors
    object SurchargeConfigConflict :
        ValidationError("surchargeConfig cannot be used when amount.surchargeAmount is set")
    object SurchargeConfigNotSale : ValidationError("surchargeConfig is only supported for SALE")
    object MissingSurchargeRate :
        ValidationError("surchargeConfig.surchargeRate is required when useHostConfig is false")
    object InvalidSurchargeRate : ValidationError("surchargeConfig.surchargeRate must be greater than 0")

    // Signature configuration validation errors
    object MissingSignatureEntryLocation :
        ValidationError("signatureConfig.entryLocation is required when useHostConfig is false")
    object InvalidSignatureThreshold : ValidationError("signatureConfig.threshold must be non-negative")
    object NonIntegerSignatureThreshold : ValidationError("signatureConfig.threshold must be an integer")
    object SignatureThresholdWithNone :
        ValidationError("signatureConfig.threshold must be null when entryLocation is NONE")

    // Refund mode validation errors
    object InvalidRefundMode : ValidationError("Refund must be either referenced or non-referenced, not both")
    
    // Custom validation errors
    data class CustomError(val customMessage: String) : ValidationError(customMessage)
}