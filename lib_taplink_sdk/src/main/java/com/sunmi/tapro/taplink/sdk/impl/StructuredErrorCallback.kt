package com.sunmi.tapro.taplink.sdk.impl

/** SDK-internal extension that retains structured error payloads from signed protocol responses. */
internal interface StructuredErrorCallback {
    fun onStructuredError(responseJson: String, code: String, message: String)
}
