package com.sunmi.tapro.taplink.sdk.model.response.saf

import com.sunmi.tapro.taplink.sdk.enums.SafStatus
import com.sunmi.tapro.taplink.sdk.enums.SafUploadMode
import com.sunmi.tapro.taplink.sdk.enums.SafUploadTaskStatus
import com.sunmi.tapro.taplink.sdk.model.common.CardInfo
import com.sunmi.tapro.taplink.sdk.model.common.TransactionAmount
import com.sunmi.tapro.taplink.sdk.model.response.PaymentResult
import java.math.BigDecimal

data class OfflineModeResult(
    val enabled: Boolean,
    val terminalSn: String,
    val updatedAt: Long,
    val riskNotice: String? = null
)

data class SafConfigResult(
    val singleTransactionLimit: BigDecimal? = null,
    val cumulativeAmountLimit: BigDecimal? = null,
    val cumulativeCountLimit: Int? = null,
    val savedAt: Long,
    val terminalSn: String
)

data class SafUploadModeResult(
    val mode: SafUploadMode,
    val terminalSn: String,
    val updatedAt: Long
)

/** A record still eligible for local SAF processing. Only the masked PAN is exposed in cardInfo. */
data class SafPendingItem(
    val transactionRequestId: String,
    val safStatus: SafStatus,
    val referenceOrderId: String? = null,
    val amount: TransactionAmount? = null,
    val createTime: String? = null,
    val cardInfo: CardInfo? = null
)

data class SafPendingPage(
    val items: List<SafPendingItem>,
    val totalCount: Int,
    val totalAmount: BigDecimal,
    val totalTip: BigDecimal? = null,
    val receiveUnknownCount: Int = 0,
    val pageNo: Int = 1,
    val pageSize: Int = items.size
)

data class SafTransactionsPage(
    val items: List<PaymentResult>,
    val totalCount: Int,
    val pageNo: Int,
    val pageSize: Int,
    val totalAmount: BigDecimal? = null
)

data class SafUploadError(
    val transactionRequestId: String,
    val errorCode: String,
    val errorMessage: String
)

data class SafUploadTaskResult(
    val uploadTaskId: String,
    val operationId: String,
    val status: SafUploadTaskStatus,
    val totalCount: Int,
    val finalCount: Int,
    val pendingCount: Int,
    val items: List<PaymentResult>,
    val errors: List<SafUploadError>
)
