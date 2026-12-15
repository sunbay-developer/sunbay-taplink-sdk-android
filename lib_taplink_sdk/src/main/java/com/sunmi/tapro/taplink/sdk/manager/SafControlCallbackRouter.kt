package com.sunmi.tapro.taplink.sdk.manager

import java.util.concurrent.atomic.AtomicBoolean

internal inline fun routeSafControlCallbackResponse(
    responseData: String,
    delivered: AtomicBoolean,
    handleUnsolicitedEvent: (String) -> Boolean,
    handleControlResponse: () -> Unit,
) {
    if (!responseData.trim().startsWith("{")) return
    if (handleUnsolicitedEvent(responseData)) return
    if (!delivered.compareAndSet(false, true)) return
    handleControlResponse()
}
