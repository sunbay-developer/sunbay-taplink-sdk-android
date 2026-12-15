package com.sunmi.tapro.taplink.sdk.model


/** Read-only snapshot of a terminal whose terminal identity has been verified. */
internal data class ConnectedTerminal @JvmOverloads constructor(
    val terminalSn: String,
    val state: TerminalConnectionState,
    val availability: TerminalAvailability,
    val connections: List<TerminalConnection>,
    val networkStatus: TerminalNetworkStatus = TerminalNetworkStatus.UNKNOWN
)

internal enum class TerminalConnectionState { CONNECTED, RECOVERING }

internal enum class TerminalAvailability { READY, BUSY, RECOVERING, NOT_READY }

internal data class TerminalConnection(val mode: String, val primary: Boolean)

/** Tapro Internet connectivity reported by the current terminal session. */
internal enum class TerminalNetworkStatus { ONLINE, OFFLINE, UNKNOWN }
