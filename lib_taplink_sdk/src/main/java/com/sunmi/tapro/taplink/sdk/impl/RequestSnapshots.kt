package com.sunmi.tapro.taplink.sdk.impl

import com.sunmi.tapro.taplink.sdk.config.TaplinkConfig
import com.sunmi.tapro.taplink.sdk.model.request.PaymentRequest

/** Capture caller-owned mutable fields at SDK ownership boundaries, not at each later read. */
internal fun TaplinkConfig.snapshotForInitialization(): TaplinkConfig = copy(
    defaultStaffInfo = defaultStaffInfo?.copy(),
    defaultDeviceInfo = defaultDeviceInfo?.copy()
)

internal fun PaymentRequest.snapshotForExecution(): PaymentRequest = copy(
    amount = amount?.copy(),
    paymentMethod = paymentMethod?.copy(),
    staffInfo = staffInfo?.copy(),
    deviceInfo = deviceInfo?.copy(),
    goodsDetail = goodsDetail?.map { it.copy() },
    signatureConfig = signatureConfig?.copy(),
    tipConfig = tipConfig?.let { config ->
        val suggestions = config.suggestions
        if (suggestions == null) config.copy() else config.copy(
            suggestions = suggestions.copy(values = suggestions.values.toList(), names = suggestions.names?.toList())
        )
    }
).also { it.setSurchargeConfig(surchargeConfig?.copy()) }

/** Query fluent setters must not change a request already accepted by the SDK. */
internal fun com.sunmi.tapro.taplink.sdk.model.request.QueryRequest.snapshotForExecution():
    com.sunmi.tapro.taplink.sdk.model.request.QueryRequest =
    com.sunmi.tapro.taplink.sdk.model.request.QueryRequest().also { snapshot ->
        transactionId?.let(snapshot::setTransactionId)
        transactionRequestId?.let(snapshot::setTransactionRequestId)
        snapshot.setTerminalSn(terminalSn)
    }
