package com.sunmi.tapro.taplink.sdk.model.request.saf

import com.sunmi.tapro.taplink.sdk.enums.SafUploadMode
import java.math.BigDecimal

data class SetOfflineModeRequest private constructor(
    val enabled: Boolean,
    @Transient internal val terminalSn: String? = null
) {
    class Builder {
        private var terminalSn: String? = null
        internal fun setTerminalSn(value: String?): Builder = apply { terminalSn = value }

        private var enabled: Boolean? = null
        fun setEnabled(enabled: Boolean) = apply { this.enabled = enabled }
        fun build() = SetOfflineModeRequest(requireNotNull(enabled) { "enabled is required" }, terminalSn = terminalSn)
    }

    companion object {
        @JvmStatic fun builder() = Builder()
    }
}

data class SaveSafConfigRequest private constructor(
    val singleTransactionLimit: BigDecimal?,
    val cumulativeAmountLimit: BigDecimal?,
    val cumulativeCountLimit: Int?,
    @Transient internal val terminalSn: String? = null
) {
    init {
        validateAmount("singleTransactionLimit", singleTransactionLimit)
        validateAmount("cumulativeAmountLimit", cumulativeAmountLimit)
        require(cumulativeCountLimit == null || cumulativeCountLimit > 0) {
            "cumulativeCountLimit must be greater than zero"
        }
        require(singleTransactionLimit == null || cumulativeAmountLimit == null ||
            cumulativeAmountLimit >= singleTransactionLimit) {
            "cumulativeAmountLimit must not be lower than singleTransactionLimit"
        }
    }

    class Builder {
        private var terminalSn: String? = null
        internal fun setTerminalSn(value: String?): Builder = apply { terminalSn = value }

        private var singleTransactionLimit: BigDecimal? = null
        private var cumulativeAmountLimit: BigDecimal? = null
        private var cumulativeCountLimit: Int? = null
        fun setSingleTransactionLimit(value: BigDecimal?) = apply { singleTransactionLimit = value }
        fun setCumulativeAmountLimit(value: BigDecimal?) = apply { cumulativeAmountLimit = value }
        fun setCumulativeCountLimit(value: Int?) = apply { cumulativeCountLimit = value }
        fun build() = SaveSafConfigRequest(
            singleTransactionLimit,
            cumulativeAmountLimit,
            cumulativeCountLimit,
            terminalSn = terminalSn
        )
    }

    companion object {
        @JvmStatic fun builder() = Builder()

        private fun validateAmount(name: String, value: BigDecimal?) {
            require(value == null || value.signum() > 0) { "$name must be greater than zero" }
            require(value == null || value.stripTrailingZeros().scale() <= 0) {
                "$name must use the smallest currency unit and be an integer"
            }
        }
    }
}

data class SetSafUploadModeRequest private constructor(
    val mode: SafUploadMode,
    @Transient internal val terminalSn: String? = null
) {
    class Builder {
        private var terminalSn: String? = null
        internal fun setTerminalSn(value: String?): Builder = apply { terminalSn = value }

        private var mode: SafUploadMode? = null
        fun setMode(mode: SafUploadMode) = apply { this.mode = mode }
        fun build() = SetSafUploadModeRequest(requireNotNull(mode) { "mode is required" }, terminalSn = terminalSn)
    }
    companion object { @JvmStatic fun builder() = Builder() }
}

data class SafPageRequest private constructor(
    val pageNo: Int, val pageSize: Int,
    @Transient internal val terminalSn: String? = null
) {
    init {
        require(pageNo > 0) { "pageNo must be greater than zero" }
        require(pageSize > 0) { "pageSize must be greater than zero" }
    }
    class Builder {
        private var terminalSn: String? = null
        internal fun setTerminalSn(value: String?): Builder = apply { terminalSn = value }

        private var pageNo = 1
        private var pageSize = 20
        fun setPageNo(value: Int) = apply { pageNo = value }
        fun setPageSize(value: Int) = apply { pageSize = value }
        fun build() = SafPageRequest(pageNo, pageSize, terminalSn = terminalSn)
    }
    companion object { @JvmStatic fun builder() = Builder() }
}

data class SafTransactionsQuery private constructor(
    val pageNo: Int,
    val pageSize: Int,
    val fromTime: Long?,
    val toTime: Long?,
    val transactionStatus: String?,
    @Transient internal val terminalSn: String? = null
) {
    init {
        require(pageNo > 0) { "pageNo must be greater than zero" }
        require(pageSize > 0) { "pageSize must be greater than zero" }
        require(fromTime == null || fromTime >= 0) { "fromTime must not be negative" }
        require(toTime == null || toTime >= 0) { "toTime must not be negative" }
        require(fromTime == null || toTime == null || fromTime <= toTime) {
            "fromTime must not be later than toTime"
        }
        require(transactionStatus == null || transactionStatus in setOf("PROCESSING", "SUCCESS", "FAILED")) {
            "transactionStatus must be PROCESSING, SUCCESS or FAILED"
        }
    }
    class Builder {
        private var terminalSn: String? = null
        internal fun setTerminalSn(value: String?): Builder = apply { terminalSn = value }

        private var pageNo = 1
        private var pageSize = 20
        private var fromTime: Long? = null
        private var toTime: Long? = null
        private var transactionStatus: String? = null
        fun setPageNo(value: Int) = apply { pageNo = value }
        fun setPageSize(value: Int) = apply { pageSize = value }
        fun setFromTime(value: Long?) = apply { fromTime = value }
        fun setToTime(value: Long?) = apply { toTime = value }
        fun setTransactionStatus(value: String?) = apply { transactionStatus = value }
        fun build() = SafTransactionsQuery(pageNo, pageSize, fromTime, toTime, transactionStatus, terminalSn = terminalSn)
    }
    companion object { @JvmStatic fun builder() = Builder() }
}

data class UploadSafTransactionRequest private constructor(
    val transactionRequestId: String,
    @Transient internal val terminalSn: String? = null
) {
    init { require(transactionRequestId.isNotBlank()) { "transactionRequestId is required" } }
    class Builder {
        private var terminalSn: String? = null
        internal fun setTerminalSn(value: String?): Builder = apply { terminalSn = value }

        private var transactionRequestId: String? = null
        fun setTransactionRequestId(value: String) = apply { transactionRequestId = value }
        fun build() = UploadSafTransactionRequest(
            requireNotNull(transactionRequestId) { "transactionRequestId is required" },
            terminalSn = terminalSn
        )
    }
    companion object { @JvmStatic fun builder() = Builder() }
}

data class SafUploadAllRequest private constructor(
    val operationId: String,
    @Transient internal val terminalSn: String? = null
) {
    init { require(operationId.isNotBlank()) { "operationId is required" } }
    class Builder {
        private var terminalSn: String? = null
        internal fun setTerminalSn(value: String?): Builder = apply { terminalSn = value }

        private var operationId: String? = null
        fun setOperationId(value: String) = apply { operationId = value }
        fun build() = SafUploadAllRequest(requireNotNull(operationId) { "operationId is required" }, terminalSn = terminalSn)
    }
    companion object { @JvmStatic fun builder() = Builder() }
}

data class SafUploadTaskQuery private constructor(
    val uploadTaskId: String?,
    val operationId: String?,
    @Transient internal val terminalSn: String? = null
) {
    internal fun hasExactlyOneIdentifier(): Boolean =
        uploadTaskId.isNullOrBlank() xor operationId.isNullOrBlank()

    class Builder {
        private var terminalSn: String? = null
        internal fun setTerminalSn(value: String?): Builder = apply { terminalSn = value }

        private var uploadTaskId: String? = null
        private var operationId: String? = null
        fun setUploadTaskId(value: String?) = apply { uploadTaskId = value }
        fun setOperationId(value: String?) = apply { operationId = value }
        fun build() = SafUploadTaskQuery(uploadTaskId, operationId, terminalSn = terminalSn)
    }
    companion object { @JvmStatic fun builder() = Builder() }
}
