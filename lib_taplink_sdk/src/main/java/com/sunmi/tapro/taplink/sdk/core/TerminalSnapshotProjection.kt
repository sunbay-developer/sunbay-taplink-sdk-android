package com.sunmi.tapro.taplink.sdk.core

import com.sunmi.tapro.taplink.sdk.model.TerminalAvailability

/** A false readiness bit describes terminal readiness; local transaction ownership establishes busy. */
internal fun terminalAvailability(recovering: Boolean, transactionBusy: Boolean, fresh: Boolean, canAccept: Boolean?): TerminalAvailability = when {
    recovering -> TerminalAvailability.RECOVERING
    transactionBusy -> TerminalAvailability.BUSY
    fresh && canAccept == true -> TerminalAvailability.READY
    else -> TerminalAvailability.NOT_READY
}

/** A stale or recovering connection has no current network observation. */
internal fun terminalNetworkStatus(recovering: Boolean, fresh: Boolean, status: String?):
    com.sunmi.tapro.taplink.sdk.model.TerminalNetworkStatus {
    val values = com.sunmi.tapro.taplink.sdk.model.TerminalNetworkStatus.values()
    return if (!recovering && fresh) values.firstOrNull { it.name == status }
        ?: com.sunmi.tapro.taplink.sdk.model.TerminalNetworkStatus.UNKNOWN
    else com.sunmi.tapro.taplink.sdk.model.TerminalNetworkStatus.UNKNOWN
}
