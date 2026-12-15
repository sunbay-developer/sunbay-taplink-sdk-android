package com.sunmi.tapro.taplink.sdk.callback

import com.sunmi.tapro.taplink.sdk.error.ConnectionError
import com.sunmi.tapro.taplink.sdk.model.ConnectedTerminal

/** Callbacks may run on a background thread; dispatch UI changes to the main thread. */
internal interface ConnectedTerminalsListener {
    fun onResult(terminals: List<ConnectedTerminal>)
    fun onError(error: ConnectionError)
}
