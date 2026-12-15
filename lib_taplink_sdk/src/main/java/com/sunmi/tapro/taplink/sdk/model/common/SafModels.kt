package com.sunmi.tapro.taplink.sdk.model.common

import java.math.BigDecimal

/** Non-sensitive information shown before a default-mode sale is stored offline. */
data class OfflineAcceptanceInfo(
    val transactionRequestId: String,
    val referenceOrderId: String,
    val amount: BigDecimal,
    val timeoutSeconds: Int = 60
)

/** Summary returned when Pending SAF transactions block batch close. */
data class SafPendingSummary(
    val pendingCount: Int,
    val totalAmount: BigDecimal,
    val receiveUnknownCount: Int = 0
)
