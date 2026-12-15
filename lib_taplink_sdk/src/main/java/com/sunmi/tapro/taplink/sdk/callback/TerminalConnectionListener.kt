package com.sunmi.tapro.taplink.sdk.callback

import com.sunmi.tapro.taplink.sdk.model.TerminalConnectionEvent

/** Receives terminal connection events. Callbacks may run on a background thread. */
internal fun interface TerminalConnectionListener {
    fun onConnectionEvent(event: TerminalConnectionEvent)
}
