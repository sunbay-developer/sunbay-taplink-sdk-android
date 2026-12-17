package com.sunmi.tapro.taplink.sdk.callback

import com.sunmi.tapro.taplink.sdk.error.PaymentError
import com.sunmi.tapro.taplink.sdk.model.response.PaymentResult
import com.sunmi.tapro.taplink.sdk.model.response.saf.OfflineModeResult
import com.sunmi.tapro.taplink.sdk.model.response.saf.SafConfigResult
import com.sunmi.tapro.taplink.sdk.model.response.saf.SafUploadModeResult
import com.sunmi.tapro.taplink.sdk.model.response.saf.SafPendingPage
import com.sunmi.tapro.taplink.sdk.model.response.saf.SafTransactionsPage
import com.sunmi.tapro.taplink.sdk.model.response.saf.SafUploadTaskResult

/** Callbacks may run on a background thread. Dispatch UI changes to the main thread. */
interface SafCallback<T> {
    fun onSuccess(result: T)
    fun onFailure(error: PaymentError)
}

interface OfflineModeCallback : SafCallback<OfflineModeResult>
interface SafConfigCallback : SafCallback<SafConfigResult>
interface SafUploadModeCallback : SafCallback<SafUploadModeResult>
interface SafPendingCallback : SafCallback<SafPendingPage>
interface SafTransactionsCallback : SafCallback<SafTransactionsPage>
interface SafUploadCallback : SafCallback<PaymentResult>
interface SafUploadTaskCallback : SafCallback<SafUploadTaskResult>

/** Receives one final result per original transaction ID. Callbacks may run on a background thread. */
interface SafResultCallback {
    fun onFinalResult(result: PaymentResult)
}
