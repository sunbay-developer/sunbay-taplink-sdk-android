package com.sunmi.tapro.taplink.sdk.model.common

import java.math.BigDecimal

/**
 * Shown when Tapro detects a Debit card on a SALE carrying a surcharge.
 *
 * Debit cards normally may not be surcharged. The cardholder (or merchant) chooses to remove the
 * surcharge and continue, or to cancel the transaction. All amounts are in the smallest currency unit.
 *
 * @property surchargeAmount surcharge that would be removed
 * @property totalAmount current total including the surcharge
 * @property totalAmountWithoutSurcharge total if the surcharge is removed
 * @property timeoutSeconds confirmation window shared with the terminal dialog; no answer cancels
 */
data class SurchargeRemovalInfo(
    val transactionRequestId: String,
    val referenceOrderId: String,
    val surchargeAmount: BigDecimal,
    val totalAmount: BigDecimal,
    val totalAmountWithoutSurcharge: BigDecimal,
    val timeoutSeconds: Int = 60
)
