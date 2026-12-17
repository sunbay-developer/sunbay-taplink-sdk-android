package com.sunmi.tapro.taplink.sdk.callback

import com.sunmi.tapro.taplink.sdk.error.PaymentError
import com.sunmi.tapro.taplink.sdk.model.common.PaymentEvent
import com.sunmi.tapro.taplink.sdk.model.common.OfflineAcceptanceInfo
import com.sunmi.tapro.taplink.sdk.model.common.SurchargeRemovalInfo
import com.sunmi.tapro.taplink.sdk.model.response.PaymentResult

/**
 * Payment callback interface
 *
 * Callback lifecycle for a card-present transaction:
 * 1. [onProgress] — fired multiple times as the transaction advances (card read, PIN, online auth, etc.)
 * 2. [onSuccess] — fired when the terminal returns a **final** result. This fires for **all**
 *    terminal-confirmed outcomes: approved, declined, and cancelled. Inspect [PaymentResult] to
 *    determine the actual outcome:
 *    - [PaymentResult.isSuccess] — transaction approved by issuer
 *    - [PaymentResult.isFailed] — transaction declined, cancelled, or failed by issuer/terminal
 *    - [PaymentResult.isProcessing] — gateway still deciding; poll with `client.query()`
 * 3. [onFailure] — fired **only** when a technical or communication error prevents the terminal
 *    from returning any response (connection lost, timeout, invalid request, etc.).
 *    This is NOT a card decline — it means no result was received at all.
 *
 * @author Tapro Team
 * @since 2025-01-XX
 */
interface PaymentCallback {

    /**
     * Requests an optional merchant decision before an online-first sale is stored offline.
     *
     * The default implementation intentionally does nothing, leaving the decision to Tapro's
     * configured default policy. Calls to [OfflineAcceptanceDecision.accept] or
     * [OfflineAcceptanceDecision.reject] are one-shot and expire after [OfflineAcceptanceInfo.timeoutSeconds].
     * This callback may run on a background thread.
     */
    fun onOfflineAcceptanceRequired(
        info: OfflineAcceptanceInfo,
        decision: OfflineAcceptanceDecision
    ) = Unit

    /**
     * Tapro detected a Debit card on a SALE that carries a surcharge (semi-integrated mode).
     *
     * Return `true` only if this app will show its own prompt and answer through [decision]. Tapro then
     * keeps its terminal dialog open as well and starts a shared confirmation window of
     * [SurchargeRemovalInfo.timeoutSeconds]: whichever side answers first is applied, near-simultaneous
     * answers are resolved by the one Tapro receives last, and no answer cancels the transaction.
     * [PaymentEvent.SurchargeRemovalResolved] is delivered through [onProgress] with the applied outcome
     * so the app can close its prompt.
     *
     * The default returns `false`: only the Tapro terminal dialog is used, without a window.
     * `reject()` and a timeout use the same cancellation as the terminal dialog; no new error code.
     *
     * This callback may run on a background thread; switch to the main thread before updating UI.
     */
    fun onSurchargeRemovalRequired(
        info: SurchargeRemovalInfo,
        decision: SurchargeRemovalDecision
    ): Boolean = false

    /**
     * Transaction progress update.
     *
     * Called multiple times during a transaction as it moves through different stages
     * (waiting for card, card detected, PIN entry, online authorization, printing, etc.).
     *
     * In Headless mode, intermediate callbacks may be delivered as
     * [com.sunmi.tapro.taplink.sdk.model.common.PaymentEvent.HeadlessEvent], which carries
     * full metadata (`eventId`, `transactionRequestId`, `referenceOrderId`, `cancelable`,
     * `timestamp`, and `data`) for idempotency and UI recovery.
     *
     * @param event Progress event with stage code and description
     */
    fun onProgress(event: PaymentEvent)

    /**
     * Terminal returned a final transaction response.
     *
     * This callback fires for **all** terminal-confirmed outcomes — approved, declined, and
     * cancelled. Always inspect the result status to determine the actual outcome:
     *
     * ```kotlin
     * override fun onSuccess(result: PaymentResult) {
     *     when {
     *         result.isSuccess()    -> handleApproved(result)
     *         result.isFailed()     -> handleDeclined(result)
     *         result.isProcessing() -> pollForFinalStatus(result)
     *     }
     * }
     * ```
     *
     * Note: Cancelled/aborted transactions arrive as FAILED (transactionStatus = "FAILED").
     *
     * @param result Transaction result; inspect [PaymentResult.isSuccess], [PaymentResult.isFailed],
     *   and [PaymentResult.isProcessing] to determine the outcome
     */
    fun onSuccess(result: PaymentResult)

    /**
     * Transaction failure — technical or communication error.
     *
     * This indicates the transaction **could not be completed** — no response was received from
     * the terminal. This is NOT a card decline; declines arrive via [onSuccess] with
     * [PaymentResult.isFailed] returning `true`.
     *
     * Common causes: connection lost, request timeout (error 306), invalid parameters.
     *
     * See [PaymentError.code], [PaymentError.suggestion], and [PaymentError.canRetryWithSameId]
     * to decide whether to retry or use a new [com.sunmi.tapro.taplink.sdk.model.request.transaction.SaleRequest.transactionRequestId].
     *
     * @param error Error details including code, message, and retry guidance
     */
    fun onFailure(error: PaymentError)

}

/**
 * One-shot response handle for [PaymentCallback.onSurchargeRemovalRequired].
 *
 * Only the first call counts. Calls are ignored once the window has expired or once the terminal
 * dialog has already been answered; in that case [PaymentEvent.SurchargeRemovalResolved] reports the
 * outcome that Tapro applied.
 */
interface SurchargeRemovalDecision {
    /** Remove the surcharge and continue the transaction. */
    fun accept()

    /** Cancel the transaction. The result arrives through [PaymentCallback.onSuccess] as cancelled. */
    fun reject()
}

/** One-shot response handle for [PaymentCallback.onOfflineAcceptanceRequired]. */
interface OfflineAcceptanceDecision {
    fun accept()
    fun reject()
}
