@file:Suppress("DEPRECATION")

package com.sunmi.tapro.taplink.sdk.manager

import com.sunmi.tapro.taplink.sdk.model.request.saf.UploadSafTransactionRequest
import com.sunmi.tapro.taplink.sdk.model.response.PaymentResult
import com.sunmi.tapro.taplink.sdk.core.TransactionAdmission
import android.content.Context
import com.sunmi.tapro.taplink.sdk.R
import com.sunmi.tapro.taplink.sdk.callback.ConnectionListener
import com.sunmi.tapro.taplink.sdk.callback.PaymentCallback
import com.sunmi.tapro.taplink.sdk.callback.TerminalInfoCallback
import com.sunmi.tapro.taplink.sdk.callback.OfflineAcceptanceDecision
import com.sunmi.tapro.taplink.sdk.callback.SafCallback
import com.sunmi.tapro.taplink.sdk.callback.SafResultCallback
import com.sunmi.tapro.taplink.sdk.callback.onFailure
import com.sunmi.tapro.taplink.sdk.error.PaymentError
import com.sunmi.tapro.taplink.sdk.config.ConnectionConfig
import com.sunmi.tapro.taplink.sdk.config.TaplinkConfig
import com.sunmi.tapro.taplink.sdk.enums.TransactionAction
import com.sunmi.tapro.taplink.sdk.enums.SafMode
import com.sunmi.tapro.taplink.sdk.error.ConnectionError
import com.sunmi.tapro.taplink.sdk.model.request.PaymentRequest
import com.sunmi.tapro.taplink.sdk.model.request.QueryRequest
import com.sunmi.tapro.taplink.sdk.protocol.ProtocolRequestBuilder
import com.sunmi.tapro.taplink.communication.enums.InnerErrorCode
import com.sunmi.tapro.taplink.communication.enums.InnerConnectionStatus
import com.sunmi.tapro.taplink.communication.interfaces.InnerCallback
import com.sunmi.tapro.taplink.communication.util.ErrorStringHelper
import com.sunmi.tapro.taplink.communication.util.LocalCallbackManager
import com.sunmi.tapro.taplink.communication.util.LogUtil
import com.sunmi.tapro.taplink.sdk.util.SdkLogFormat
import com.sunmi.tapro.taplink.sdk.enums.ConnectionMode
import com.sunmi.tapro.taplink.sdk.enums.ConnectionStatus
import com.sunmi.tapro.taplink.sdk.enums.ResultDisplay
import com.sunmi.tapro.taplink.sdk.enums.AppToAppMode
import com.sunmi.tapro.taplink.sdk.impl.ResponseProcessor
import com.sunmi.tapro.taplink.sdk.impl.SafJsonCodec
import com.sunmi.tapro.taplink.sdk.impl.SafProtocolVerifier
import com.sunmi.tapro.taplink.sdk.impl.SafDecisionGate
import com.sunmi.tapro.taplink.sdk.impl.SurchargeRemovalCoordinator
import com.sunmi.tapro.taplink.sdk.impl.StructuredErrorCallback
import com.sunmi.tapro.taplink.sdk.model.common.OfflineAcceptanceInfo
import com.sunmi.tapro.taplink.sdk.impl.snapshotForExecution
import com.sunmi.tapro.taplink.sdk.model.request.transaction.TransactionRequestValidator
import com.sunmi.tapro.taplink.sdk.model.request.transaction.ValidationError
import com.sunmi.tapro.taplink.sdk.util.TaplinkJsonBridge
import java.math.BigDecimal
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Payment management class
 *
 * Handles all payment-related operations including:
 * - Payment request execution
 * - Transaction queries
 * - Request/response processing
 * - Callback management
 *
 * @author Tapro Team
 * @since 2025-12-22
 */
class PaymentManager(
    private val config: TaplinkConfig,
    private val connectionManager: ConnectionManager,
    private val responseProcessor: ResponseProcessor,
    private val context: Context
) {
    private val TAG = "PaymentManager"
    private data class SubmittedRequest(val owner: TransactionAdmission.Lease<PaymentCallback>, val reference: TerminalRequestReference)
    private val submittedRequest = java.util.concurrent.atomic.AtomicReference<SubmittedRequest?>()
    internal fun retireIdleAdmission() = transactionAdmission.retireIfIdle()
    internal fun isTerminalTransactionBusy(): Boolean = transactionAdmission.hasOwner()
    internal fun originalRequest(): TerminalRequestReference? =
        submittedRequest.get()?.takeIf { transactionAdmission.isActive(it.owner) &&
            callbackManager.getCallbackByTraceId(it.reference.traceId) != null }?.reference
    private val transactionAdmission = TransactionAdmission<PaymentCallback>()
    @Volatile private var terminalAdmissionSupported = false

    private val a2aPreparation = java.util.concurrent.atomic.AtomicReference<com.sunmi.tapro.taplink.sdk.core.A2aPreparation?>()
    internal var preparationScheduler: (Long, () -> Unit) -> (() -> Unit) = { duration, task ->
        val timer = safScope.launch { kotlinx.coroutines.delay(duration); task() }
        val cancel: () -> Unit = { timer.cancel() }
        cancel
    }

    internal var admissionClock: () -> Long = { android.os.SystemClock.elapsedRealtime() }
    private data class VerifiedRoute(val terminalSn: String, val config: ConnectionConfig)
    @Volatile private var verifiedRoute: VerifiedRoute? = null

    internal fun bindTerminalControl(control: TerminalControl?, connectionConfig: ConnectionConfig? = null) {
        a2aPreparation.get()?.fail("213", "Terminal session changed during initialization")
        val previous = terminalStateGate
        if (control == null) {
            verifiedRoute = null
            terminalStateGate = null
            terminalAdmissionSupported = false
            previous?.disconnected()
            return
        }
        connectionConfig?.let { verifiedRoute = VerifiedRoute(control.terminalSn, it.snapshotForSession()) }
        val gate = com.sunmi.tapro.taplink.sdk.core.TerminalStateGate(
            30_000L, 10_000L, { admissionClock() },
            { duration, task ->
                val timer = safScope.launch { kotlinx.coroutines.delay(duration); task() }
                val cancel: () -> Unit = { timer.cancel() }
                cancel
            }, { _, operation -> control.query(operation) })
        val initial = control.state
        if (initial.revision >= 0) gate.connected(control.generation, initial.revision, initial.canAccept)
        control.observe { operation, state ->
            if (operation == null) gate.update(control.generation, state.revision, state.canAccept)
            else gate.result(control.generation, operation, state.revision, state.canAccept)
        }
        // Include notifications that arrived between the initial read and observer registration.
        val current = control.state
        gate.update(control.generation, current.revision, current.canAccept)
        configureTerminalState(gate)
    }

    /** Set only after the adapter validates the new terminal identity/capabilities contract. */
    internal fun enableTerminalAdmission() { terminalAdmissionSupported = true }
    @Volatile private var terminalStateGate: com.sunmi.tapro.taplink.sdk.core.TerminalStateGate? = null
    internal fun configureTerminalState(gate: com.sunmi.tapro.taplink.sdk.core.TerminalStateGate) {
        a2aPreparation.get()?.fail("213", "Terminal session changed during initialization")
        terminalStateGate?.reset()
        terminalStateGate = gate
        terminalAdmissionSupported = true
    }

    /**
     * Timeout for the pre-transaction liveness probe (ms).
     *
     * A healthy peer replies within a few milliseconds; when the link is dead we wait at most this
     * long before failing fast instead of blocking for the full transaction timeout.
     */
    private val linkAliveTimeoutMs = 3000L

    /**
     * Callback manager for managing multiple async request callbacks
     */
    private val callbackManager = LocalCallbackManager<InnerCallback?>(
        defaultTimeoutMillis = Int.MAX_VALUE * 1L, // Use config timeout as default
        tag = TAG
    )

    /**
     * Flag to track if there's a pending transaction waiting for auto-connect
     * Used to distinguish between auto-connect from execute/query and normal reconnection
     */
    private var hasPendingAutoConnectTransaction = false

    /**
     * Pending transaction waiting for connection (only one at a time)
     * Used when connection is in progress but no auto-connect transaction is pending
     */
    private var pendingTransaction: Pair<PaymentRequest, PaymentCallback>? = null

    @Volatile
    private var safResultCallback: SafResultCallback? = null
    @Volatile
    private var safResultSubscriptionRegistered = false
    private val safResultSubscriptionInFlight = AtomicBoolean(false)
    private var safResultSubscriptionRetryJob: Job? = null

    private val safScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val safPayments = ConcurrentHashMap<String, SafPaymentAssociation>()
    private val safDecisions = ConcurrentHashMap<String, SafDecisionGate>()
    private val surchargeRemoval = SurchargeRemovalCoordinator(
        scope = safScope,
        isCurrentSession = { connectionManager.isCurrentRequestSession(it) },
        send = ::sendControlFrame
    )
    /**
     * SPEC-ESTABLISHED-RECOVERY-001 R11: set by the recovery coordinator while an established-fault
     * recovery episode is active. New requests submitted during recovery are rejected with E213
     * BEFORE serialization/send; they are not queued or replayed.
     */
    @Volatile
    private var establishedRecoveryActive = false

    /** Called by the recovery coordinator (via ConnectionManager) to toggle the recovery gate. */
    internal fun setEstablishedRecoveryActive(active: Boolean) {
        establishedRecoveryActive = active
        if (active) {
            a2aPreparation.get()?.fail("213", "Connection lost during initialization")
            terminalStateGate?.disconnected()
        }
    }

    init {
        LogUtil.d(TAG, "PaymentManager initialized")

        // Set up data receiver for processing responses
        connectionManager.setDataReceiver { data ->
            processReceivedResponse(String(data, Charsets.UTF_8))
        }

        // Set up connection status listener to process pending transaction when connected
        connectionManager.setConnectionStatusListener {
            processPendingTransaction()
            if (safResultCallback != null && !safResultSubscriptionRegistered) {
                updateSafResultSubscription("REGISTER_SAF_RESULT_CALLBACK")
            }
        }

        // Set up connection error listener to handle pending transaction when connection fails
        connectionManager.setConnectionErrorListener { error ->
            handlePendingTransactionError(error)
        }

        // Physical disconnect: must treat app as uninitialized; drop in-flight INIT listener
        // so the next transaction runs INIT again instead of hitting E307 or skipping INIT.
        connectionManager.setConnectionDisconnectedListener {
            onPhysicalDisconnected()
        }

        // When Tapro returns device info (taproVersion/deviceId) in a transaction response
        // (typically from the first transaction after INIT), update ConnectionManager so
        // getTaproVersion() / getConnectedDeviceId() return the real values.
        responseProcessor.onDeviceInfoReceived = { deviceId, taproVersion ->
            connectionManager.updateDeviceInfo(deviceId, taproVersion)
        }
    }

    /**
     * Handle transport disconnect. Clear pending auto-connect state.
     */
    private fun onPhysicalDisconnected() {
        // SPEC-ESTABLISHED-RECOVERY-001 R10/R15 backstop: during an established-fault recovery the
        // terminal-dedup set MUST be preserved so continued payloads are not re-delivered as new
        // events. Even if some path reaches this listener mid-recovery, skip the dedup-set clear.
        if (connectionManager.isEstablishedRecoveryActive()) {
            LogUtil.d(TAG, "Skipping physical-disconnect cleanup during established recovery")
            return
        }
        if (hasPendingAutoConnectTransaction) {
            LogUtil.w(TAG, "Connection disconnected, clearing auto-connect flag")
            hasPendingAutoConnectTransaction = false
        }
        // D08/D12: retain submitted callbacks, SAF associations and terminal dedup across link loss.
        // Only transport subscriptions and unsent requests belong to disconnect cleanup.
        onTransportDisconnected()
    }

    internal fun onTransportDisconnected() {
        a2aPreparation.get()?.fail("213", "Connection lost during initialization")
        terminalStateGate?.disconnected()
        failUnsentTransaction(InnerErrorCode.E213.code, InnerErrorCode.E213.description)
        // Auto-connect work also owns a pending lease even before it enters the legacy queue.
        transactionAdmission.cancelPending()?.let { pending ->
            pending.callback.onFailure(InnerErrorCode.E213, transactionRequestId = pending.requestId)
        }
        // Preserve the existing one-shot confirmation cleanup while retaining payment results.
        safDecisions.values.forEach { it.expire() }
        safDecisions.clear()
        surchargeRemoval.clear()
        safResultSubscriptionRegistered = false
        safResultSubscriptionInFlight.set(false)
        safResultSubscriptionRetryJob?.cancel()
        safResultSubscriptionRetryJob = null
    }

    fun registerSafResultCallback(callback: SafResultCallback) {
        safResultCallback = callback
        LogUtil.d(
            TAG,
            "SAF result callback configured: connected=${connectionManager.isConnected()}, " +
                "registered=$safResultSubscriptionRegistered"
        )
        updateSafResultSubscription("REGISTER_SAF_RESULT_CALLBACK")
    }

    fun removeSafResultCallback() {
        safResultSubscriptionRetryJob?.cancel()
        safResultSubscriptionRetryJob = null
        safResultCallback = null
        safResultSubscriptionRegistered = false
        updateSafResultSubscription("REMOVE_SAF_RESULT_CALLBACK")
    }

    private fun updateSafResultSubscription(action: String) {
        if (!connectionManager.isConnected()) {
            LogUtil.w(TAG, "Skipped $action because the terminal is not connected")
            return
        }
        if (!safResultSubscriptionInFlight.compareAndSet(false, true)) {
            return
        }
        executeSafControl(
            action = action,
            request = EmptySafControlRequest,
            callback = object : SafCallback<Unit> {
                override fun onSuccess(result: Unit) {
                    safResultSubscriptionRetryJob?.cancel()
                    safResultSubscriptionRetryJob = null
                    safResultSubscriptionRegistered =
                        action == "REGISTER_SAF_RESULT_CALLBACK"
                    safResultSubscriptionInFlight.set(false)
                    LogUtil.d(TAG, "$action completed")
                    val shouldBeRegistered = safResultCallback != null
                    if (shouldBeRegistered != safResultSubscriptionRegistered) {
                        updateSafResultSubscription(
                            if (shouldBeRegistered) {
                                "REGISTER_SAF_RESULT_CALLBACK"
                            } else {
                                "REMOVE_SAF_RESULT_CALLBACK"
                            }
                        )
                    }
                }

                override fun onFailure(error: PaymentError) {
                    safResultSubscriptionInFlight.set(false)
                    LogUtil.w(TAG, "$action failed: ${error.code} ${error.message}")
                    if (action == "REGISTER_SAF_RESULT_CALLBACK" &&
                        safResultCallback != null &&
                        connectionManager.isConnected()
                    ) {
                        scheduleSafResultSubscriptionRetry()
                    }
                }
            },
            parser = { Unit },
        )
    }

    private fun scheduleSafResultSubscriptionRetry() {
        if (safResultSubscriptionRetryJob?.isActive == true) return
        safResultSubscriptionRetryJob = safScope.launch {
            delay(SAF_RESULT_SUBSCRIPTION_RETRY_DELAY_MILLIS)
            safResultSubscriptionRetryJob = null
            if (safResultCallback != null &&
                !safResultSubscriptionRegistered &&
                connectionManager.isConnected()
            ) {
                LogUtil.d(TAG, "Retrying REGISTER_SAF_RESULT_CALLBACK")
                updateSafResultSubscription("REGISTER_SAF_RESULT_CALLBACK")
            }
        }
    }

    private fun refreshSafResultSubscription() {
        safResultSubscriptionRetryJob?.cancel()
        safResultSubscriptionRetryJob = null
        safResultSubscriptionRegistered = false
        LogUtil.d(TAG, "Refreshing SAF result subscription after Offline Mode update")
        updateSafResultSubscription("REGISTER_SAF_RESULT_CALLBACK")
    }

    /** Execute a typed SAF control action against the currently connected terminal. */
    internal fun <T> executeSafControl(
        action: String,
        request: Any,
        callback: SafCallback<T>,
        parser: (String) -> T
    ) {
        val requestId = (request as? UploadSafTransactionRequest)?.transactionRequestId
        val terminalSn = connectionManager.getConnectedDeviceId()
        val associatedCallback = object : SafCallback<T> {
            override fun onSuccess(result: T) = callback.onSuccess(result)
            override fun onFailure(error: PaymentError) =
                callback.onFailure(error.withRequestContext(requestId, terminalSn))
        }
        if (!connectionManager.isConnected()) {
            associatedCallback.onFailure(
                PaymentError.create(
                    code = InnerErrorCode.E303.code,
                    message = "Not connected to payment terminal",
                    suggestion = ErrorStringHelper.getSolution(InnerErrorCode.E303.code) ?: ""
                )
            )
            return
        }

        var registeredTraceId: String? = null
        try {
            val basicRequest = ProtocolRequestBuilder.convertToBasicRequest(
                request = request,
                version = config.version,
                appid = config.appId,
                secretKey = config.secretKey,
                appToAppMode = resolveAppToAppModeForRequest(),
                connectionMode = resolveConnectionModeTagForRequest(),
                actionOverride = action
            )
            val delivered = AtomicBoolean(false)
            val internalCallback = object : InnerCallback, StructuredErrorCallback {
                override fun onError(code: String, msg: String) {
                    if (!delivered.compareAndSet(false, true)) return
                    associatedCallback.onFailure(
                        PaymentError.create(code, msg, traceId = basicRequest.traceId)
                    )
                }

                override fun onStructuredError(responseJson: String, code: String, message: String) {
                    if (!delivered.compareAndSet(false, true)) return
                    associatedCallback.onFailure(
                        if (SafProtocolVerifier.verify(responseJson, config.secretKey, action, basicRequest.traceId))
                            SafJsonCodec.structuredError(responseJson, code, message)
                        else PaymentError.create(InnerErrorCode.E302.code, "Unauthenticated SAF response")
                    )
                }

                override fun onResponse(responseData: String) {
                    routeSafControlCallbackResponse(
                        responseData = responseData,
                        delivered = delivered,
                        handleUnsolicitedEvent = ::handleSafControlEvent,
                    ) {
                        val parsed = try {
                            if (!SafProtocolVerifier.verify(
                                    responseData, config.secretKey, action, basicRequest.traceId
                                )) throw IllegalArgumentException("Unauthenticated SAF response")
                            val root = JSONObject(responseData)
                            if (root.optString("eventCode").equals("ERROR", ignoreCase = true)) {
                                associatedCallback.onFailure(SafJsonCodec.structuredError(
                                    responseData,
                                    root.optString("errorCode", "UNKNOWN_ERROR"),
                                    root.optString("eventMsg", "SAF control failed")
                                ))
                                return@routeSafControlCallbackResponse
                            }
                            if (!root.optString("eventCode").equals("COMPLETED", ignoreCase = true)) {
                                throw IllegalArgumentException("Unexpected SAF control event")
                            }
                            val payload = SafJsonCodec.responsePayload(responseData)
                            val businessCode = payload.optString("code")
                            if (businessCode.isNotBlank() && businessCode != "100") {
                                associatedCallback.onFailure(SafJsonCodec.structuredError(
                                    responseData,
                                    businessCode,
                                    payload.optString("message", "SAF control failed")
                                ))
                                return@routeSafControlCallbackResponse
                            }
                            parser(responseData).also { result ->
                                if (requestId != null && (result as? PaymentResult)?.transactionRequestId != requestId) {
                                    throw IllegalArgumentException("SAF response belongs to another transaction")
                                }
                            }
                        } catch (error: Exception) {
                            associatedCallback.onFailure(
                                PaymentError.create(
                                    code = InnerErrorCode.E302.code,
                                    message = "${InnerErrorCode.E302.description}(${error.message})",
                                    traceId = basicRequest.traceId
                                )
                            )
                            return@routeSafControlCallbackResponse
                        }
                        callback.onSuccess(parsed)
                        if (action == "SET_OFFLINE_MODE" && safResultCallback != null) {
                            refreshSafResultSubscription()
                        }
                    }
                }
            }
            // SAF control calls must time out on every transport, including App-to-App.
            val isApp2App = false
            val added = callbackManager.addQueryCallback(
                basicRequest.traceId,
                internalCallback,
                isApp2App,
                null
            )
            if (!added) {
                associatedCallback.onFailure(PaymentError.create(InnerErrorCode.E307.code, "Duplicate SAF trace ID"))
                return
            }
            registeredTraceId = basicRequest.traceId
            val kernel = connectionManager.serviceKernel()
            if (kernel == null) {
                callbackManager.removeCallbackByTraceId(basicRequest.traceId)
                internalCallback.onError(InnerErrorCode.E212.code, "Service kernel not available")
                return
            }
            kernel.sendData(
                basicRequest.traceId,
                TaplinkJsonBridge.toJsonString(basicRequest).toByteArray(Charsets.UTF_8),
                internalCallback
            )
        } catch (error: Exception) {
            registeredTraceId?.let(callbackManager::removeCallbackByTraceId)
            associatedCallback.onFailure(
                PaymentError.create(
                    code = InnerErrorCode.E304.code,
                    message = "${InnerErrorCode.E304.description}(${error.message})"
                )
            )
        }
    }

    /**
     * Execute payment request
     */
    fun execute(request: PaymentRequest, callback: PaymentCallback) {
        executeSnapshot(request.snapshotForExecution(), callback)
    }

    private fun executeSnapshot(request: PaymentRequest, callback: PaymentCallback) {
        LogUtil.i(
            TAG,
            "Executing payment request: action=${request.action}, transactionRequestId=${request.transactionRequestId}, " +
                "referenceOrderId=${request.referenceOrderId}"
        )

        // N03 / SCR-CORE-ADMISSION-ORDER-001: preserve validation failures before new gates.
        // Legacy sessions retain validation at their existing send boundary.
        if (terminalAdmissionSupported && !validateRequestParameters(request, callback)) return

        // SPEC-ESTABLISHED-RECOVERY-001 R11: reject new requests submitted while an established-fault
        // recovery is in progress — before serialization/send, with existing E213, never queued or
        // replayed. Existing in-flight requests keep their own timeout and are untouched here.
        if (establishedRecoveryActive) {
            LogUtil.w(TAG, "Rejecting new request during established recovery (E213)")
            callback.onFailure(
                errorCode = InnerErrorCode.E213,
                errorMessage = "${InnerErrorCode.E213.description}(recovery in progress)",
                transactionRequestId = request.transactionRequestId
            )
            return
        }

        if (request.safMode != null && request.action != TransactionAction.SALE.value) {
            callback.onFailure(
                errorCode = InnerErrorCode.E302,
                errorMessage = "${InnerErrorCode.E302.description}(safMode is only supported for SALE)",
                transactionRequestId = request.transactionRequestId
            )
            return
        }

        val scopedCallback = if (terminalAdmissionSupported && request.action in TRANSACTION_ACTIONS) {
            val lease = transactionAdmission.acquire(request.transactionRequestId, callback)
            if (lease == null) {
                callback.onFailure(InnerErrorCode.E305, transactionRequestId = request.transactionRequestId)
                return
            }
            AdmittedPaymentCallback(lease)
        } else callback
        executeAdmittedRequest(request, scopedCallback)
    }

    private fun executeAdmittedRequest(request: PaymentRequest, callback: PaymentCallback) {
        // Check connection status
        if (connectionManager.isConnected()) {
            // Already connected, verify the link is alive then execute
            if (terminalStateGate != null && callback is AdmittedPaymentCallback) {
                ensureInitAndExecute(request, callback)
            } else {
                ensureLinkAliveThenExecute(request, callback)
            }
        } else if (connectionManager.isConnecting()) {
            // Connection in progress
            if (hasPendingAutoConnectTransaction) {
                // There's already a transaction waiting for auto-connect, reject this one
                LogUtil.w(TAG, "Connection in progress with pending transaction, rejecting new transaction")
                callback.onFailure(
                    errorCode = InnerErrorCode.E307,
                    transactionRequestId = request.transactionRequestId
                )
            } else {
                // No pending transaction, wait for connection to complete
                LogUtil.d(TAG, "Connection in progress, waiting for connection to complete before executing transaction")
                pendingTransaction = Pair(request, callback)
            }
        } else {
            // Not connected, auto-connect first
            LogUtil.d(TAG, "Not connected, attempting auto-connect before executing transaction")
            autoConnectAndExecute(request, callback)
        }
    }

    /** Adapter for the transport-independent owner; completion releases occupancy before user code. */
    private inner class AdmittedPaymentCallback(
        val lease: TransactionAdmission.Lease<PaymentCallback>
    ) : PaymentCallback {
        fun isActive(): Boolean = transactionAdmission.isActive(lease)
        fun submit(): Boolean = transactionAdmission.submit(lease)
        override fun onProgress(event: com.sunmi.tapro.taplink.sdk.model.common.PaymentEvent) {
            if (isActive()) {
                lease.callback.onProgress(event)
            } else {
                LogUtil.w(TAG, "Admission inactive, onProgress dropped: eventCode=${event.eventCode}")
            }
        }
        override fun onOfflineAcceptanceRequired(info: OfflineAcceptanceInfo, decision: OfflineAcceptanceDecision) {
            if (isActive()) lease.callback.onOfflineAcceptanceRequired(info, decision)
        }
        override fun onSurchargeRemovalRequired(
            info: com.sunmi.tapro.taplink.sdk.model.common.SurchargeRemovalInfo,
            decision: com.sunmi.tapro.taplink.sdk.callback.SurchargeRemovalDecision
        ): Boolean = isActive() && lease.callback.onSurchargeRemovalRequired(info, decision)
        private fun complete(): Boolean {
            val submitted = submittedRequest.get()
            if (submitted?.owner === lease) submittedRequest.compareAndSet(submitted, null)
            return transactionAdmission.complete(lease)
        }
        override fun onSuccess(result: com.sunmi.tapro.taplink.sdk.model.response.PaymentResult) {
            if (complete()) {
                lease.callback.onSuccess(result)
            } else {
                LogUtil.w(TAG, "${SdkLogFormat.tx(result.traceId)} | admission already completed, onSuccess dropped: code=${result.code}")
            }
        }
        override fun onFailure(error: PaymentError) {
            if (complete()) {
                lease.callback.onFailure(error)
            } else {
                LogUtil.w(TAG, "${SdkLogFormat.tx(error.traceId)} | admission already completed, onFailure dropped: code=${error.code}")
            }
        }
    }

    /**
     * Get terminal info (GET_TERMINAL_INFO).
     *
     * GET_TERMINAL_INFO is a read-only control action, not a transaction: it does not require a
     * transactionRequestId, is not amount/signature-config validated, does not participate
     * in the auto-connect/pending-transaction queue used for payment requests, and its
     * result is dispatched through [TerminalInfoCallback] rather than [PaymentCallback] so
     * it can never be confused with payment-progress/success semantics.
     */
    fun getTerminalInfo(callback: TerminalInfoCallback) {
        LogUtil.d(TAG, "Executing GET_TERMINAL_INFO request")

        if (connectionManager.isConnected()) {
            ensureLinkAliveThenGetTerminalInfo(callback)
        } else {
            LogUtil.d(TAG, "Not connected, attempting auto-connect before getting terminal info")
            autoConnectThenGetTerminalInfo(callback)
        }
    }

    /**
     * Send GET_TERMINAL_INFO only after the current transport has responded to a liveness probe.
     */
    private fun ensureLinkAliveThenGetTerminalInfo(callback: TerminalInfoCallback) {
        connectionManager.checkLinkAliveAsync(linkAliveTimeoutMs) { alive ->
            if (alive) {
                sendGetTerminalInfoRequest(
                    PaymentRequest(action = TransactionAction.GET_TERMINAL_INFO.value),
                    callback
                )
            } else {
                LogUtil.e(TAG, "Link not alive before GET_TERMINAL_INFO request")
                callback.onFailure(
                    PaymentError.create(
                        code = InnerErrorCode.E213.code,
                        message = "${InnerErrorCode.E213.description}(link unresponsive, connection lost)",
                        suggestion = ErrorStringHelper.getSolution(InnerErrorCode.E213.code) ?: ""
                    )
                )
            }
        }
    }

    /**
     * Join an in-progress connection or establish one using the saved connection configuration
     * before sending GET_TERMINAL_INFO.
     */
    private fun autoConnectThenGetTerminalInfo(callback: TerminalInfoCallback) {
        verifiedRoute?.let { route ->
            quickConnect(route, { ensureLinkAliveThenGetTerminalInfo(callback) }, {
                callback.onFailure(PaymentError.create(InnerErrorCode.E212.code, InnerErrorCode.E212.description))
            })
            return
        }
        val awaitingConnection = AtomicBoolean(true)
        connectionManager.connect(
            connectionManager.getAutoConnectConfig(),
            object : ConnectionListener {
                override fun onConnected(deviceId: String, taproVersion: String) {
                    if (!awaitingConnection.compareAndSet(true, false)) return
                    LogUtil.d(TAG, "Auto-connect successful, getting terminal info")
                    ensureLinkAliveThenGetTerminalInfo(callback)
                }

                override fun onError(error: ConnectionError) {
                    if (!awaitingConnection.compareAndSet(true, false)) return
                    LogUtil.e(TAG, "Auto-connect for GET_TERMINAL_INFO failed: ${error.message}")
                    callback.onFailure(
                        PaymentError.create(
                            code = InnerErrorCode.E214.code,
                            message = InnerErrorCode.E214.description,
                            suggestion = ErrorStringHelper.getSolution(InnerErrorCode.E214.code) ?: ""
                        )
                    )
                }

                override fun onDisconnected(reason: String) {
                    if (!awaitingConnection.compareAndSet(true, false)) return
                    LogUtil.w(TAG, "Auto-connect for GET_TERMINAL_INFO disconnected: $reason")
                    callback.onFailure(
                        PaymentError.create(
                            code = InnerErrorCode.E213.code,
                            message = InnerErrorCode.E213.description,
                            suggestion = ErrorStringHelper.getSolution(InnerErrorCode.E213.code) ?: ""
                        )
                    )
                }
            }
        )
    }

    /**
     * Send GET_TERMINAL_INFO request
     */
    private fun sendGetTerminalInfoRequest(request: PaymentRequest, callback: TerminalInfoCallback) {
        try {
            val appToAppMode = resolveAppToAppModeForRequest()
            val connectionMode = resolveConnectionModeTagForRequest()
            val requestTimeoutMillis = resolveRequestTimeoutMillis(request.requestTimeout, config.timeout)
            val basicRequest = ProtocolRequestBuilder.convertToBasicRequest(
                request = request,
                version = config.version,
                config.appId,
                secretKey = config.secretKey,
                appToAppMode = appToAppMode,
                connectionMode = connectionMode,
                requestTimeoutMillis = requestTimeoutMillis
            )

            val requestJson = TaplinkJsonBridge.toJsonString(basicRequest)
            LogUtil.d(TAG, "Sending GET_TERMINAL_INFO BasicRequest: requestSize=${requestJson.length} bytes")
            // Note: GET_TERMINAL_INFO is a terminal-info probe, not a result-page transaction frame;
            // per SPEC-SDK-RESULT-DISPLAY-001 R3 resultDisplay is only written on the transaction path.

            val internalCallback = createGetTerminalInfoInternalCallback(
                callback,
                request,
                basicRequest.traceId
            )

            val isApp2App = connectionManager.getConnectionMode() == ConnectionMode.APP_TO_APP.name
            val added = callbackManager.addTransactionCallback(
                basicRequest.traceId,
                internalCallback,
                isApp2App,
                requestTimeoutMillis
            )
            if (!added) {
                LogUtil.w(TAG, "Failed to add GET_TERMINAL_INFO callback to manager for traceId: ${basicRequest.traceId}")
            }

            val serviceKernel = connectionManager.serviceKernel()
            if (serviceKernel == null) {
                LogUtil.e(TAG, "Service kernel not available")
                callbackManager.removeCallbackByTraceId(basicRequest.traceId)
                callback.onFailure(
                    PaymentError.create(
                        code = InnerErrorCode.E212.code,
                        message = "${InnerErrorCode.E212.description}(Service kernel not available)",
                        traceId = basicRequest.traceId
                    )
                )
                return
            }

            try {
                serviceKernel.sendData(
                    basicRequest.traceId,
                    requestJson.toByteArray(Charsets.UTF_8),
                    internalCallback
                )
            } catch (e: Exception) {
                LogUtil.e(TAG, "Failed to send GET_TERMINAL_INFO data: traceId=${basicRequest.traceId}, error=${e.message}")
                callbackManager.removeCallbackByTraceId(basicRequest.traceId)
                callback.onFailure(
                    PaymentError.create(
                        code = InnerErrorCode.E304.code,
                        message = "${InnerErrorCode.E304.description}(Failed to send data(${e.message}))",
                        traceId = basicRequest.traceId
                    )
                )
            }
        } catch (e: Exception) {
            LogUtil.e(TAG, "Error processing GET_TERMINAL_INFO request: error=${e.message}")
            callback.onFailure(
                PaymentError.create(
                    code = InnerErrorCode.E304.code,
                    message = "${InnerErrorCode.E304.description}(Failed to send data(${e.message}))"
                )
            )
        }
    }

    /**
     * Create internal callback object for GET_TERMINAL_INFO
     */
    private fun createGetTerminalInfoInternalCallback(
        callback: TerminalInfoCallback,
        request: PaymentRequest,
        traceId: String
    ): InnerCallback {
        return object : InnerCallback {
            override fun onError(code: String, msg: String) {
                LogUtil.e(TAG, "[TAPLINK-GET_TERMINAL_INFO] TraceId=$traceId | SDK received error: code=$code, msg=$msg")
                callback.onFailure(
                    PaymentError.create(
                        code = code,
                        message = msg,
                        traceId = traceId
                    )
                )
            }

            override fun onResponse(responseData: String) {
                // USB Accessory transport reports a local "SUCCESS" acknowledgement after
                // writing bytes. The actual GET_TERMINAL_INFO response arrives later through
                // processReceivedResponse() and is correlated by traceId.
                if (!responseData.trim().startsWith("{")) {
                    LogUtil.d(
                        TAG,
                        "[TAPLINK-GET_TERMINAL_INFO] Ignoring transport acknowledgement"
                    )
                    return
                }
                responseProcessor.handleResponse(responseData, callback, request)
            }
        }
    }

    /**
     * Execute query request
     */
    fun query(request: QueryRequest, callback: PaymentCallback) {
        LogUtil.d(
            TAG,
            "Querying transaction: transactionId=${request.transactionId}, transactionRequestId=${request.transactionRequestId}"
        )

        try {
            // Convert QueryRequest to PaymentRequest
            val paymentRequest = convertQueryRequestToPaymentRequest(request)

            // Check connection status
            if (connectionManager.isConnected()) {
                // Already connected, verify the link is alive then execute
                ensureLinkAliveThenExecute(paymentRequest, callback)
            } else if (connectionManager.isConnecting()) {
                // Connection in progress
                if (hasPendingAutoConnectTransaction) {
                    // There's already a transaction waiting for auto-connect, reject this one
                    LogUtil.w(TAG, "Connection in progress with pending transaction, rejecting new query")
                    callback.onFailure(
                        errorCode = InnerErrorCode.E312,
                        errorMessage = "${InnerErrorCode.E312.description}(${"Connection in progress with pending transaction, rejecting new query"})",
                        transactionRequestId = request.transactionRequestId
                    )

                } else {
                    // No pending transaction, wait for connection to complete
                    LogUtil.d(TAG, "Connection in progress, waiting for connection to complete before querying")
                    pendingTransaction = Pair(paymentRequest, callback)
                }
            } else {
                // Not connected, auto-connect first
                LogUtil.d(TAG, "Not connected, attempting auto-connect before querying transaction")
                autoConnectAndExecute(paymentRequest, callback)
            }
        } catch (e: Exception) {
            LogUtil.e(TAG, "Error converting QueryRequest to PaymentRequest: ${e.message}")
            callback.onFailure(
                InnerErrorCode.E302,
                errorMessage = "${InnerErrorCode.E302.description}(${e.message})"
            )
        }
    }

    /** Shared existing business validation; new-capability admission must follow this check. */
    private fun validateRequestParameters(request: PaymentRequest, callback: PaymentCallback): Boolean {
        if (request.safMode != null && request.action != TransactionAction.SALE.value) {
            callback.onFailure(
                errorCode = InnerErrorCode.E302,
                errorMessage = "${InnerErrorCode.E302.description}(safMode is only supported for SALE)",
                transactionRequestId = request.transactionRequestId
            )
            return false
        }

        if (!validateSignatureConfig(request, callback)) return false

        // New transactions (including compatibility VOID requests) require their own ID.
        // The published AbortRequest identifies its target by originalTransactionRequestId
        // and has no new transactionRequestId; correlation uses its independent traceId.
        val transactionRequestId = request.transactionRequestId
        val abortWithoutNewRequestId = request.action == TransactionAction.ABORT.value &&
            transactionRequestId == null
        if (!abortWithoutNewRequestId &&
            (transactionRequestId.isNullOrBlank() || transactionRequestId.length > 32)) {
            callback.onFailure(
                errorCode = InnerErrorCode.E302,
                errorMessage = "${InnerErrorCode.E302.description}(transactionRequestId must be 1-32 characters)",
                transactionRequestId = request.transactionRequestId
            )
            return false
        }

        // Validate amount (must be integer, no decimal)
        if (!validateAmount(request, callback)) return false
        return true
    }

    /** Send payment request. */
    private fun sendPaymentRequest(request: PaymentRequest, callback: PaymentCallback) {
        if (callback is AdmittedPaymentCallback && !callback.isActive()) return
        try {
            // Validate preconditions
            if (!validateConnection(callback)) return

            if (!validateRequestParameters(request, callback)) return

            // Convert PaymentRequest to BasicRequest
            val appToAppMode = resolveAppToAppModeForRequest()
            val connectionMode = resolveConnectionModeTagForRequest()
            val requestTimeoutMillis =
                resolveRequestTimeoutMillis(request.requestTimeout, config.timeout)
            val basicRequest = ProtocolRequestBuilder.convertToBasicRequest(
                request = request,
                version = config.version,
                config.appId,
                secretKey = config.secretKey,
                appToAppMode = appToAppMode,
                connectionMode = connectionMode,
                requestTimeoutMillis = requestTimeoutMillis,
                resultDisplay = resolveResultDisplayTagForRequest()
            )

            // Serialise BasicRequest to JSON string for transport
            val requestJson = TaplinkJsonBridge.toJsonString(basicRequest)
            // SPEC-SDK-LOG-PULL-001 R20：发送摘要 + 遮蔽后的原始请求帧（R14）
            LogUtil.i(TAG, SdkLogFormat.request(request, basicRequest.traceId, requestTimeoutMillis))
            LogUtil.i(TAG, SdkLogFormat.requestFrame(basicRequest.traceId, requestJson))

            // Create internal callback for receiving raw response
            val internalCallback = createInternalCallback(callback, request, basicRequest.traceId)

            if (request.action.equals(TransactionAction.SALE.value, ignoreCase = true)) {
                val transactionRequestId = request.transactionRequestId
                val referenceOrderId = request.referenceOrderId
                if (!transactionRequestId.isNullOrBlank() && !referenceOrderId.isNullOrBlank()) {
                    surchargeRemoval.register(
                        transactionRequestId,
                        SurchargeRemovalCoordinator.Association(
                            referenceOrderId, basicRequest.traceId, callback, connectionManager.requestSessionId()
                        )
                    )
                }
            }
            if (request.action == TransactionAction.SALE.value && request.safMode != SafMode.ONLINE_ONLY) {
                val transactionRequestId = request.transactionRequestId
                val referenceOrderId = request.referenceOrderId
                if (!transactionRequestId.isNullOrBlank() && !referenceOrderId.isNullOrBlank()) {
                    safPayments[transactionRequestId] = SafPaymentAssociation(
                        referenceOrderId,
                        basicRequest.traceId,
                        callback,
                        request.safMode,
                        connectionManager.requestSessionId()
                    )
                }
            }

            // Add callback to LocalCallbackManager before sending
            val isApp2App = connectionManager.getConnectionMode() == ConnectionMode.APP_TO_APP.name
            val added = when (request.action) {
                "QUERY" -> callbackManager.addQueryCallback(
                    basicRequest.traceId,
                    internalCallback,
                    isApp2App,
                    requestTimeoutMillis
                )

                else -> callbackManager.addTransactionCallback(
                    basicRequest.traceId,
                    internalCallback,
                    isApp2App,
                    requestTimeoutMillis
                )
            }

            if (!added) {
                LogUtil.w(TAG, "Failed to add callback to manager for traceId: ${basicRequest.traceId}")
            }
            LogUtil.d(TAG, "Callback registered with traceId: ${basicRequest.traceId}, action: ${request.action}")

            // Send data through TaplinkServiceKernel
            val serviceKernel = connectionManager.serviceKernel()
            if (serviceKernel == null) {
                LogUtil.e(TAG, "Service kernel not available")
                callbackManager.removeCallbackByTraceId(basicRequest.traceId)
                request.transactionRequestId?.let(::forgetPaymentAssociations)
                callback.onFailure(
                    errorCode = InnerErrorCode.E212,
                    errorMessage = "${InnerErrorCode.E212.description}(${"Service kernel not available"})",
                    traceId = basicRequest.traceId,
                    transactionRequestId = request.transactionRequestId
                )
                return
            }

            // The pending owner may have been cancelled while connection/validation was running.
            if (callback is AdmittedPaymentCallback && !callback.submit()) {
                callbackManager.removeCallbackByTraceId(basicRequest.traceId)
                request.transactionRequestId?.let(::forgetPaymentAssociations)
                return
            }
            if (callback is AdmittedPaymentCallback) submittedRequest.set(SubmittedRequest(
                callback.lease, TerminalRequestReference(basicRequest.traceId, request.transactionRequestId)))
            // Send data
            try {
                serviceKernel.sendData(
                    basicRequest.traceId,
                    requestJson.toByteArray(Charsets.UTF_8),
                    internalCallback // Callback is managed by LocalCallbackManager
                )
            } catch (e: Exception) {
                // Remove callback and notify error on send failure
                LogUtil.e(TAG, "Failed to send data: traceId=${basicRequest.traceId}, error=${e.message}")
                callbackManager.removeCallbackByTraceId(basicRequest.traceId)
                request.transactionRequestId?.let(::forgetPaymentAssociations)
                callback.onFailure(
                    errorCode = InnerErrorCode.E304,
                    errorMessage = "${InnerErrorCode.E304.description}(${"Failed to send data(${e.message})"})",
                    traceId = basicRequest.traceId,
                    transactionRequestId = request.transactionRequestId
                )
            }
        } catch (e: Exception) {
            LogUtil.e(TAG, "Error processing request: action=${request.action}, error=${e.message}")
            callback.onFailure(
                errorCode = InnerErrorCode.E304,
                errorMessage = "${InnerErrorCode.E304.description}(${"Failed to send data(${e.message})"})",
                transactionRequestId = request.transactionRequestId
            )
        }
    }

    /**
     * Resolves the App-to-App processing-mode tag written into outgoing bizData
     * (bizData.appToAppMode).
     *
     * Only the APP_TO_APP connection mode attaches this tag: it carries the configured
     * [AppToAppMode] (CUSTOM by default) so Tapro chooses the foreground (CUSTOM) or headless
     * (HEADLESS) flow. This field is exclusive to App-to-App and must NOT be used to carry any
     * other connection-mode identity (e.g. SUB_SCREEN) — see [resolveConnectionModeTagForRequest].
     *
     * All other connection modes attach no appToAppMode tag (returns null), preserving the
     * default report shape. The tag is written before HMAC signing, so it participates in the
     * signature and stays verifiable on Tapro.
     */
    private fun resolveAppToAppModeForRequest(): String? {
        return when (connectionManager.getConnectionMode()) {
            ConnectionMode.APP_TO_APP.name -> {
                val configuredMode = connectionManager.getAppToAppMode()
                val resolvedMode = configuredMode
                    ?.takeIf { it == AppToAppMode.CUSTOM } ?: AppToAppMode.CUSTOM
                if (configuredMode == null) {
                    LogUtil.d(TAG, "App-to-App mode not configured, using default: ${resolvedMode.name}")
                }
                resolvedMode.name
            }

            else -> null
        }
    }

    /**
     * Resolves the standalone connection-mode tag written into outgoing bizData
     * (bizData.connectionMode).
     *
     * The SDK now tags **every** request with the active connection mode token
     * ([ConnectionManager.getConnectionMode] — e.g. `APP_TO_APP` / `LAN` / `CABLE` / `SUB_SCREEN`),
     * so Tapro can display the connection mode authoritatively from the request itself instead of
     * inferring it from the physical channel. This is especially important for SUB_SCREEN, which
     * travels over the VSP transport (physically normalized to CABLE) and would otherwise be
     * indistinguishable from a regular cable connection.
     *
     * Tapro treats this as the authoritative declaration when present, and falls back to
     * channel-level inference only when it is absent (older SDKs / no request yet).
     *
     * This tag is decoupled from [resolveAppToAppModeForRequest]: the App-to-App processing mode
     * (CUSTOM / HEADLESS) travels in its own bizData.appToAppMode field and is never conflated
     * with the connection-mode identity here.
     *
     * The tag is written before HMAC signing, so it participates in the signature and stays
     * verifiable on Tapro.
     *
     * NOTE: the field name (connectionMode) and the SUB_SCREEN value must stay in sync with
     * Tapro's ConnectionModeResolver (KEY_CONNECTION_MODE / MODE_SUB_SCREEN).
     */
    private fun resolveConnectionModeTagForRequest(): String? {
        val mode = connectionManager.getConnectionMode()
        if (mode.isNullOrBlank()) {
            LogUtil.d(TAG, "No active connection mode, bizData.connectionMode omitted")
            return null
        }
        LogUtil.d(TAG, "Tagging bizData.connectionMode=$mode")
        return mode
    }

    /**
     * Resolves the result-page display tag written into outgoing transaction bizData
     * (bizData.resultDisplay), per SPEC-SDK-RESULT-DISPLAY-001 R3/R4.
     *
     * AUTO → "AUTO" (asks the Host to show its result page); SKIP → "SKIP" (asks the Host to skip
     * its result page). Both are written explicitly so the Host receives a clear intent regardless of
     * its fallback default. Read from the init-time config snapshot like the timeout tag.
     */
    private fun resolveResultDisplayTagForRequest(): String? =
        when (config.resultDisplay) {
            ResultDisplay.SKIP -> "SKIP"
            ResultDisplay.AUTO -> "AUTO"
        }

    /**
     * Convert QueryRequest to PaymentRequest
     */
    private fun convertQueryRequestToPaymentRequest(queryRequest: QueryRequest): PaymentRequest {
        // Validate query request must have one query condition
        if (queryRequest.transactionId == null && queryRequest.transactionRequestId == null) {
            throw IllegalArgumentException("Either transactionId or transactionRequestId must be provided")
        }

        val transactionRequestId = queryRequest.transactionRequestId

        // Build query description
        val description = when {
            queryRequest.transactionId != null -> "Query transaction by transactionId: ${queryRequest.transactionId}"
            queryRequest.transactionRequestId != null -> "Query transaction by transactionRequestId: ${queryRequest.transactionRequestId}"
            else -> "Query transaction"
        }

        // Build PaymentRequest with action as QUERY
        return PaymentRequest(
            action = TransactionAction.QUERY.value,
            transactionRequestId = transactionRequestId,
            description = description,
            // Query conditions: set based on fields in QueryRequest
            originalTransactionId = queryRequest.transactionId,
            originalTransactionRequestId = queryRequest.transactionRequestId,
            // Use default values from configuration
            staffInfo = config.defaultStaffInfo,
            deviceInfo = config.defaultDeviceInfo
        )
    }

    /**
     * Create internal callback object
     */
    private fun createInternalCallback(
        callback: PaymentCallback,
        request: PaymentRequest,
        traceId: String
    ): InnerCallback {
        val requestSessionId = connectionManager.requestSessionId()
        val terminalSn = connectionManager.getConnectedDeviceId()
        return object : InnerCallback, StructuredErrorCallback {
            override fun onError(code: String, msg: String) {
                request.transactionRequestId?.let(::forgetPaymentAssociations)
                LogUtil.e(TAG, SdkLogFormat.failure(traceId, code, msg) + " (SDK error)")
                callback.onFailure(
                    PaymentError.create(
                        code = code,
                        message = msg,
                        suggestion = ErrorStringHelper.getSolution(code) ?: "",
                        traceId = traceId,
                        referenceOrderId = request.referenceOrderId,
                        transactionRequestId = request.transactionRequestId,
                        terminalSn = terminalSn
                    )
                )
            }

            override fun onStructuredError(responseJson: String, code: String, message: String) {
                request.transactionRequestId?.let(::forgetPaymentAssociations)
                val error = if (code == "317" && !SafProtocolVerifier.verify(
                        responseJson, config.secretKey, expectedTraceId = traceId
                    )) PaymentError.create(InnerErrorCode.E302.code, "Unauthenticated SAF batch-close block")
                else SafJsonCodec.structuredError(responseJson, code, message)
                callback.onFailure(
                    error.withRequestContext(
                        request.transactionRequestId, terminalSn, traceId,
                        referenceOrderId = request.referenceOrderId,
                        suggestion = ErrorStringHelper.getSolution(error.code)
                    )
                )
            }

            override fun onResponse(responseData: String) {
                if (responseData.trim().startsWith("{")) {
                    val eventCode = runCatching {
                        TaplinkJsonBridge.stringOrNull(TaplinkJsonBridge.parseObject(responseData), "eventCode")
                    }.getOrNull()
                    if (eventCode.equals("COMPLETED", ignoreCase = true) ||
                        eventCode.equals("CANCEL", ignoreCase = true)) {
                        request.transactionRequestId?.let(::forgetPaymentAssociations)
                    }
                }
                responseProcessor.handleRequestResponse(responseData, callback, request) { deviceId, version ->
                    connectionManager.updateRequestDeviceInfo(requestSessionId, deviceId, version)
                }
            }
        }
    }

    /**
     * Process received response data
     */
    private fun processReceivedResponse(responseJson: String) {
        LogUtil.d(TAG, "PaymentManager received response frame")
        try {
            if (responseJson.isBlank()) {
                return
            }
            if (!handleSafControlEvent(responseJson)) {
                responseProcessor.processResponse(responseJson, callbackManager)
            }
        } catch (e: Exception) {
            LogUtil.e(TAG, "Failed to process received response: ${e.javaClass.simpleName}")
        }
    }

    /**
     * Validate connection status
     */
    private fun validateConnection(callback: PaymentCallback): Boolean {
        if (!connectionManager.isConnected()) {
            LogUtil.e(TAG, "Not connected, please call connect() first")
            callback.onFailure(errorCode = InnerErrorCode.E212)
            return false
        }
        return true
    }

    /**
     * Validate amount fields - all amounts must be integers (no decimal)
     */
    private fun validateAmount(request: PaymentRequest, callback: PaymentCallback): Boolean {
        // Validate AmountInfo fields
        request.amount?.let { amountInfo ->
            if (!isInteger(amountInfo.orderAmount)) {
                LogUtil.e(TAG, "orderAmount must be an integer, got: ${amountInfo.orderAmount}")
                callback.onFailure(
                    errorCode = InnerErrorCode.E302,
                    errorMessage = "${InnerErrorCode.E302.description}(${context.getString(R.string.error_invalid_amount_order)})",
                    transactionRequestId = request.transactionRequestId
                )
                return false
            }

            amountInfo.tipAmount?.let {
                if (!isInteger(it)) {
                    LogUtil.e(TAG, "tipAmount must be an integer, got: $it")
                    callback.onFailure(
                        errorCode = InnerErrorCode.E302,
                        errorMessage = "${InnerErrorCode.E302.description}(${context.getString(R.string.error_invalid_amount_tip)})",
                        transactionRequestId = request.transactionRequestId
                    )
                    return false
                }
            }

            amountInfo.taxAmount?.let {
                if (!isInteger(it)) {
                    LogUtil.e(TAG, "taxAmount must be an integer, got: $it")
                    callback.onFailure(
                        errorCode = InnerErrorCode.E302,
                        errorMessage = "${InnerErrorCode.E302.description}(${context.getString(R.string.error_invalid_amount_tax)})",
                        transactionRequestId = request.transactionRequestId
                    )
                    return false
                }
            }

            amountInfo.surchargeAmount?.let {
                if (!isInteger(it)) {
                    LogUtil.e(TAG, "surchargeAmount must be an integer, got: $it")
                    callback.onFailure(
                        errorCode = InnerErrorCode.E302,
                        errorMessage = "${InnerErrorCode.E302.description}(${context.getString(R.string.error_invalid_amount_surcharge)})",
                        transactionRequestId = request.transactionRequestId
                    )
                    return false
                }
            }

            amountInfo.cashbackAmount?.let {
                if (!isInteger(it)) {
                    LogUtil.e(TAG, "cashbackAmount must be an integer, got: $it")
                    callback.onFailure(
                        errorCode = InnerErrorCode.E302,
                        errorMessage = "${InnerErrorCode.E302.description}(${context.getString(R.string.error_invalid_amount_cashback)})",
                        transactionRequestId = request.transactionRequestId
                    )
                    return false
                }
            }

            amountInfo.serviceFee?.let {
                if (!isInteger(it)) {
                    LogUtil.e(TAG, "serviceFee must be an integer, got: $it")
                    callback.onFailure(
                        errorCode = InnerErrorCode.E302,
                        errorMessage = "${InnerErrorCode.E302.description}(${context.getString(R.string.error_invalid_amount_service_fee)})",
                        transactionRequestId = request.transactionRequestId
                    )
                    return false
                }
            }

            val tipConfigValidation = if (request.action.equals(TransactionAction.SALE.value, ignoreCase = true)) {
                TransactionRequestValidator.validateSaleTipConfig(amountInfo.tipAmount, request.tipConfig)
            } else {
                TransactionRequestValidator.validateTipConfig(amountInfo.tipAmount, request.tipConfig)
            }
            if (!tipConfigValidation.isValid) {
                val validationError = tipConfigValidation.errors.first()
                LogUtil.e(TAG, "Invalid tip configuration: ${validationError.message}")
                callback.onFailure(
                    errorCode = InnerErrorCode.E302,
                    errorMessage = "${InnerErrorCode.E302.description}(${getTipConfigValidationMessage(validationError)})",
                    transactionRequestId = request.transactionRequestId
                )
                return false
            }
        }

        val surchargeValidation = TransactionRequestValidator.validateSurchargeConfig(
            request.action, request.amount?.surchargeAmount, request.surchargeConfig
        )
        if (!surchargeValidation.isValid) {
            val validationError = surchargeValidation.errors.first()
            LogUtil.e(TAG, "Invalid surcharge configuration: ${validationError.message}")
            callback.onFailure(
                errorCode = InnerErrorCode.E302,
                errorMessage = "${InnerErrorCode.E302.description}(${validationError.message})",
                transactionRequestId = request.transactionRequestId
            )
            return false
        }
        // Validate PaymentRequest tipAmount field
        request.tipAmount?.let {
            if (!isInteger(it)) {
                LogUtil.e(TAG, "PaymentRequest tipAmount must be an integer, got: $it")
                callback.onFailure(
                    errorCode = InnerErrorCode.E302,
                    errorMessage = "${InnerErrorCode.E302.description}(${context.getString(R.string.error_invalid_amount_tip)})",
                    transactionRequestId = request.transactionRequestId
                )
                return false
            }
        }

        return true
    }

    private fun validateSignatureConfig(request: PaymentRequest, callback: PaymentCallback): Boolean {
        val signatureConfig = request.signatureConfig ?: return true
        if (!isSignatureConfigSupported(request)) {
            callback.onFailure(
                errorCode = InnerErrorCode.E302,
                errorMessage = "${InnerErrorCode.E302.description}(signatureConfig is only supported for SALE, AUTH and non-referenced REFUND)",
                transactionRequestId = request.transactionRequestId
            )
            return false
        }
        val validationResult = TransactionRequestValidator.validateSignatureConfig(signatureConfig)
        if (!validationResult.isValid) {
            callback.onFailure(
                errorCode = InnerErrorCode.E302,
                errorMessage = "${InnerErrorCode.E302.description}(${validationResult.getErrorMessage()})",
                transactionRequestId = request.transactionRequestId
            )
            return false
        }
        return true
    }

    /**
     * A signature can only be captured when the cardholder is present with a card, i.e. for SALE,
     * AUTH and non-referenced REFUND. A referenced refund reuses the original transaction's card
     * data, so a signature configuration is meaningless there.
     */
    private fun isSignatureConfigSupported(request: PaymentRequest): Boolean = when (request.action) {
        TransactionAction.SALE.value, TransactionAction.AUTH.value -> true
        TransactionAction.REFUND.value ->
            request.originalTransactionId == null && request.originalTransactionRequestId == null
        else -> false
    }

    /**
     * Check if a BigDecimal value is an integer (no decimal part)
     */
    private fun isInteger(amount: BigDecimal): Boolean {
        // Check if the remainder when divided by 1 is zero
        return amount.remainder(BigDecimal.ONE).compareTo(BigDecimal.ZERO) == 0
    }

    private fun getTipConfigValidationMessage(error: ValidationError): String {
        return when (error) {
            ValidationError.TipConfigConflict -> context.getString(R.string.error_invalid_tip_config_conflict)
            ValidationError.TipConfigEmptySuggestionValues ->
                context.getString(R.string.error_invalid_tip_config_empty_suggestions)
            ValidationError.TipConfigNegativeSuggestionValues ->
                context.getString(R.string.error_invalid_tip_config_negative_suggestions)
            else -> error.message
        }
    }

    /**
     * Clear all pending callbacks and queued transactions.
     *
     * Called on reinitialization. Besides clearing the in-flight request callbacks, this also
     * fails and clears any transaction that was still QUEUED waiting for the connection
     * (pendingTransaction) and resets the auto-connect flag. Without this, a transaction that was
     * queued right before disconnect() would linger and be executed on the NEXT successful connect
     * (via processPendingTransaction) as a stale transaction — or its callback would never fire.
     */
    fun clearAllCallbacks() {
        a2aPreparation.get()?.fail("213", "SDK reinitialized during initialization")
        terminalStateGate?.reset()
        callbackManager.clearAll()
        responseProcessor.clearProcessedTerminalEvents()
        clearSafState(clearResultCallback = true)
        failUnsentTransaction(InnerErrorCode.E213.code, InnerErrorCode.E213.description)
        transactionAdmission.cancelPending()?.let { pending ->
            pending.callback.onFailure(InnerErrorCode.E213, transactionRequestId = pending.requestId)
        }
        transactionAdmission.clear()
        submittedRequest.set(null)
    }

    /** Fails only work which has not been submitted. Submitted callbacks keep their deadline. */
    internal fun failUnsentTransaction(errorCode: String, errorMessage: String) {
        val queued = pendingTransaction
        pendingTransaction = null
        hasPendingAutoConnectTransaction = false
        if (queued != null) {
            val (request, callback) = queued
            callback.onFailure(PaymentError.create(errorCode, errorMessage, transactionRequestId = request.transactionRequestId))
        }
    }

    /**
     * Immediately fail all pending transaction callbacks
     * Used when connection is lost or target process crashes
     *
     * @param errorCode Error code
     * @param errorMessage Error message
     */
    fun failAllPendingTransactions(errorCode: String, errorMessage: String) {
        LogUtil.w(TAG, "Failing all pending transactions: $errorCode - $errorMessage")
        hasPendingAutoConnectTransaction = false
        callbackManager.failAllCallbacks(errorCode, errorMessage)
        clearSafState(clearResultCallback = false)
    }

    private fun handleSafControlEvent(responseJson: String): Boolean {
        val root = runCatching { JSONObject(responseJson) }.getOrNull() ?: return false
        val eventCode = root.optString("eventCode").uppercase()
        if (eventCode !in SAF_CONTROL_EVENTS) return false
        if (!SafProtocolVerifier.verify(responseJson, config.secretKey)) {
            LogUtil.w(TAG, "Rejected unauthenticated SAF control event")
            return true
        }
        return when (eventCode) {
            "OFFLINE_ACCEPTANCE_REQUIRED" -> handleOfflineAcceptanceRequired(root)
            "OFFLINE_ACCEPTANCE_ACK" -> handleOfflineAcceptanceAck(root)
            SurchargeRemovalCoordinator.EVENT_REQUIRED -> {
                responsePayload(root)?.let(surchargeRemoval::onRequired)
                true
            }
            SurchargeRemovalCoordinator.EVENT_RESOLVED -> {
                responsePayload(root)?.let(surchargeRemoval::onResolved)
                true
            }
            "SAF_FINAL_RESULT" -> {
                runCatching { SafJsonCodec.uploadResult(responseJson) }
                    .onSuccess {
                        val callback = safResultCallback
                        if (callback == null) {
                            LogUtil.w(TAG, "SAF_FINAL_RESULT received without a registered callback")
                        } else {
                            LogUtil.d(TAG, "Dispatching SAF_FINAL_RESULT: requestId=${it.transactionRequestId}")
                            callback.onFinalResult(it)
                        }
                    }
                    .onFailure { LogUtil.e(TAG, "Failed to parse SAF_FINAL_RESULT: ${it.javaClass.simpleName}") }
                true
            }
            else -> false
        }
    }

    private fun handleOfflineAcceptanceRequired(root: JSONObject): Boolean {
        val payload = responsePayload(root) ?: return true
        val transactionRequestId = payload.optString("transactionRequestId")
        val association = safPayments[transactionRequestId] ?: return true
        if (!connectionManager.isCurrentRequestSession(association.requestSessionId)) return true
        if (association.safMode != null ||
            payload.optString("referenceOrderId") != association.referenceOrderId) return true
        val confirmationId = payload.optString("confirmationId")
        val generation = (payload.opt("connectionGeneration") as? Number)?.toLong()
            ?.takeIf { it >= 0 } ?: return true
        if (confirmationId.isBlank()) return true
        val amount = payload.optString("amount", payload.optString("totalAmount"))
            .toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: return true
        val timeoutSeconds = payload.optInt("timeoutSeconds", 60).takeIf { it in 1..60 } ?: 60
        val decisionGate = SafDecisionGate(
            transactionRequestId,
            association.referenceOrderId,
            generation,
            timeoutSeconds
        )
        if (safDecisions.putIfAbsent(confirmationId, decisionGate) != null) return true
        val info = OfflineAcceptanceInfo(
            transactionRequestId = transactionRequestId,
            referenceOrderId = association.referenceOrderId,
            amount = amount,
            timeoutSeconds = timeoutSeconds
        )
        val decision = object : OfflineAcceptanceDecision {
            override fun accept() = submitOfflineDecision(
                association,
                payload,
                confirmationId,
                decisionGate,
                "ACCEPT"
            )

            override fun reject() = submitOfflineDecision(
                association,
                payload,
                confirmationId,
                decisionGate,
                "REJECT"
            )
        }
        safScope.launch {
            delay(timeoutSeconds * 1_000L)
            safDecisions.remove(confirmationId, decisionGate)
            decisionGate.expire()
        }
        association.callback.onOfflineAcceptanceRequired(info, decision)
        return true
    }

    private fun submitOfflineDecision(
        association: SafPaymentAssociation,
        source: JSONObject,
        confirmationId: String,
        state: SafDecisionGate,
        decision: String
    ) {
        if (!connectionManager.isCurrentRequestSession(association.requestSessionId) ||
            !state.trySubmit() || !connectionManager.isConnected() ||
            safPayments[source.optString("transactionRequestId")] !== association) return
        val payload = OfflineAcceptanceDecisionPayload(
            transactionRequestId = source.optString("transactionRequestId"),
            referenceOrderId = association.referenceOrderId,
            decision = decision,
            confirmationId = confirmationId,
            connectionGeneration = source.optLong("connectionGeneration")
        )
        runCatching {
            val serviceKernel = connectionManager.serviceKernel() ?: return@runCatching
            val transport = serviceKernel.getCurrentServiceKernel() ?: return@runCatching
            if (transport.getConnectionStatus() != InnerConnectionStatus.CONNECTED) return@runCatching
            val request = ProtocolRequestBuilder.convertToBasicRequest(
                request = payload,
                version = config.version,
                appid = config.appId,
                secretKey = config.secretKey,
                appToAppMode = resolveAppToAppModeForRequest(),
                connectionMode = resolveConnectionModeTagForRequest(),
                actionOverride = "OFFLINE_ACCEPTANCE_DECISION",
                traceIdOverride = association.traceId
            )
            if (!connectionManager.isCurrentRequestSession(association.requestSessionId) ||
                !connectionManager.isConnected() ||
                serviceKernel.getCurrentServiceKernel() !== transport ||
                safPayments[source.optString("transactionRequestId")] !== association) return@runCatching
            serviceKernel.sendData(
                request.traceId,
                TaplinkJsonBridge.toJsonString(request).toByteArray(Charsets.UTF_8),
                null
            )
        }.onFailure { LogUtil.e(TAG, "Failed to send SAF acceptance decision") }
    }

    private fun handleOfflineAcceptanceAck(root: JSONObject): Boolean {
        val payload = responsePayload(root) ?: return true
        val confirmationId = payload.optString("confirmationId")
        val gate = safDecisions[confirmationId] ?: return true
        val generation = (payload.opt("connectionGeneration") as? Number)?.toLong() ?: return true
        if (gate.matchesAck(
                payload.optString("transactionRequestId"),
                payload.optString("referenceOrderId"),
                generation
            ) && safDecisions.remove(confirmationId, gate)) gate.expire()
        return true
    }

    private fun responsePayload(root: JSONObject): JSONObject? = when (val value = root.opt("bizData")) {
        is JSONObject -> value
        is String -> runCatching { JSONObject(value) }.getOrNull()
        else -> null
    }

    private fun forgetPaymentAssociations(transactionRequestId: String) {
        safPayments.remove(transactionRequestId)
        surchargeRemoval.forget(transactionRequestId)
    }

    /** Sends a signed control frame (Debit surcharge removal) on the current transport, if any. */
    private fun sendControlFrame(traceId: String, action: String, payload: JSONObject) {
        runCatching {
            if (!connectionManager.isConnected()) return@runCatching
            val serviceKernel = connectionManager.serviceKernel() ?: return@runCatching
            val transport = serviceKernel.getCurrentServiceKernel() ?: return@runCatching
            if (transport.getConnectionStatus() != InnerConnectionStatus.CONNECTED) return@runCatching
            val request = ProtocolRequestBuilder.convertToBasicRequest(
                request = payload,
                version = config.version,
                appid = config.appId,
                secretKey = config.secretKey,
                appToAppMode = resolveAppToAppModeForRequest(),
                connectionMode = resolveConnectionModeTagForRequest(),
                actionOverride = action,
                traceIdOverride = traceId
            )
            if (serviceKernel.getCurrentServiceKernel() !== transport) return@runCatching
            serviceKernel.sendData(
                request.traceId,
                TaplinkJsonBridge.toJsonString(request).toByteArray(Charsets.UTF_8),
                null
            )
        }.onFailure { LogUtil.e(TAG, "Failed to send $action") }
    }

    private fun clearSafState(clearResultCallback: Boolean) {
        surchargeRemoval.clear()
        safPayments.clear()
        safDecisions.values.forEach { it.expire() }
        safDecisions.clear()
        if (clearResultCallback) {
            safResultSubscriptionRetryJob?.cancel()
            safResultSubscriptionRetryJob = null
            safResultCallback = null
            safResultSubscriptionRegistered = false
            safResultSubscriptionInFlight.set(false)
        }
    }

    private data class SafPaymentAssociation(
        val referenceOrderId: String,
        val traceId: String,
        val callback: PaymentCallback,
        val safMode: SafMode?,
        val requestSessionId: Long
    )

    private data class OfflineAcceptanceDecisionPayload(
        val transactionRequestId: String,
        val referenceOrderId: String,
        val decision: String,
        val confirmationId: String,
        val connectionGeneration: Long
    )

    /**
     * Whether a transaction/request is currently in flight (sent and awaiting a response), or one is
     * queued waiting for connection. The connection layer consults this before switching transports
     * (AUTO fallback / hot-switch) so an in-progress transaction is never interrupted mid-flight.
     */
    fun hasInFlightTransactions(): Boolean {
        return pendingTransaction != null ||
            hasPendingAutoConnectTransaction ||
            callbackManager.hasActiveCallbacks()
    }

    /** The connection owner enforces the single budget across physical connect and verification. */
    private fun quickConnect(route: VerifiedRoute, ready: () -> Unit, failed: () -> Unit) {
        val pending = AtomicBoolean(true)
        connectionManager.quickConnect(route.config, object : ConnectionListener {
            override fun onConnected(deviceId: String, taproVersion: String) {
                if (pending.compareAndSet(true, false)) {
                    if (connectionManager.terminalControl?.terminalSn == route.terminalSn) ready() else failed()
                }
            }

            override fun onError(error: ConnectionError) {
                if (pending.compareAndSet(true, false)) failed()
            }

            override fun onDisconnected(reason: String) {
                if (pending.compareAndSet(true, false)) failed()
            }
        }, route.terminalSn)
    }

    /**
     * Auto-connect and execute payment request
     *
     * If not connected, automatically connect first, then execute the transaction
     *
     * @param request Payment request
     * @param callback Payment callback
     */
    private fun autoConnectAndExecute(request: PaymentRequest, callback: PaymentCallback) {
        val route = verifiedRoute
        if (route != null) {
            quickConnect(route, {
                if (callback !is AdmittedPaymentCallback || callback.isActive()) ensureInitAndExecute(request, callback)
            }, { callback.onFailure(InnerErrorCode.E212, transactionRequestId = request.transactionRequestId) })
            return
        }
        // Set flag to indicate there's a pending transaction waiting for auto-connect
        hasPendingAutoConnectTransaction = true

        val autoConnectListener = object : ConnectionListener {
            override fun onConnected(deviceId: String, taproVersion: String) {
                if (callback is AdmittedPaymentCallback && !callback.isActive()) return
                LogUtil.d(TAG, "Auto-connect successful, ensuring init then executing payment request")
                // Clear flag
                hasPendingAutoConnectTransaction = false
                connectionManager.updateConnectionStatus(
                    ConnectionStatus.CONNECTED,
                    deviceId = deviceId,
                    taproVersion = taproVersion
                )
                // Connection successful, ensure init then execute transaction
                ensureInitAndExecute(request, callback)
            }

            override fun onError(error: ConnectionError) {
                if (callback is AdmittedPaymentCallback && !callback.isActive()) return
                LogUtil.e(TAG, "Auto-connect failed: ${error.message}")
                // Clear flag
                hasPendingAutoConnectTransaction = false
                connectionManager.updateConnectionStatus(ConnectionStatus.ERROR)
                // Connection failed, notify callback
                callback.onFailure(
                    errorCode = InnerErrorCode.E214,
                    transactionRequestId = request.transactionRequestId
                )
            }

            override fun onDisconnected(reason: String) {
                if (callback is AdmittedPaymentCallback && !callback.isActive()) return
                if (hasPendingAutoConnectTransaction) {
                    LogUtil.w(TAG, "Auto-connect disconnected: $reason")
                    hasPendingAutoConnectTransaction = false
                    // Do not call updateConnectionStatus(DISCONNECTED) without reason — it used to skip
                    // connectionDisconnectedListener and left INIT state inconsistent.
                    callback.onFailure(
                        errorCode = InnerErrorCode.E213,
                        transactionRequestId = request.transactionRequestId
                    )
                }
            }

            override fun onReconnecting(currentAttempt: Int, maxAttempts: Int) {
                LogUtil.d(TAG, "Auto-connect reconnecting: $currentAttempt/$maxAttempts")
            }
        }

        // Try to use saved connection config or default config
        val connectionConfig = connectionManager.getAutoConnectConfig()
        connectionManager.connect(connectionConfig, autoConnectListener)
    }

    /**
     * Process pending transaction after connection established
     * Called when connection is in progress (reconnecting) and no auto-connect transaction is pending
     */
    private fun processPendingTransaction() {
        val transaction = pendingTransaction
        if (transaction != null) {
            pendingTransaction = null
            val (request, callback) = transaction
            LogUtil.d(TAG, "Executing pending transaction after connection: action=${request.action}")
            ensureInitAndExecute(request, callback)
        }
    }

    /** Prepare an unavailable terminal via one internal INIT before the first payment send. */
    private fun ensureInitAndExecute(request: PaymentRequest, callback: PaymentCallback) {
        val state = terminalStateGate
        if (state == null || callback !is AdmittedPaymentCallback) {
            sendPaymentRequest(request, callback)
            return
        }
        if (!callback.isActive()) return
        state.check(inFlight = false) { result ->
            if (!callback.isActive()) return@check
            when (result) {
                com.sunmi.tapro.taplink.sdk.core.TerminalStateGate.Result.READY -> {
                    if (connectionManager.isConnected()) sendPaymentRequest(request, callback)
                    else callback.onFailure(InnerErrorCode.E212, transactionRequestId = request.transactionRequestId)
                }
                com.sunmi.tapro.taplink.sdk.core.TerminalStateGate.Result.BUSY -> {
                    prepareAppToApp(request, callback, state)
                }
                com.sunmi.tapro.taplink.sdk.core.TerminalStateGate.Result.UNCONNECTED ->
                    callback.onFailure(InnerErrorCode.E212, transactionRequestId = request.transactionRequestId)
            }
        }
    }

    /** Internal INIT has its own trace and callback; it never submits the payment lease. */
    private fun prepareAppToApp(request: PaymentRequest, callback: AdmittedPaymentCallback,
        state: com.sunmi.tapro.taplink.sdk.core.TerminalStateGate) {
        if (!callback.isActive()) return
        val sessionId = connectionManager.requestSessionId()
        val terminalSn = connectionManager.getConnectedDeviceId()
        lateinit var preparation: com.sunmi.tapro.taplink.sdk.core.A2aPreparation
        preparation = com.sunmi.tapro.taplink.sdk.core.A2aPreparation({ admissionClock() }, {
            if (callback.isActive() && terminalStateGate === state &&
                connectionManager.isCurrentRequestSession(sessionId) && connectionManager.isConnected()) {
                sendPaymentRequest(request, callback)
            } else callback.onFailure(InnerErrorCode.E213, transactionRequestId = request.transactionRequestId)
        }, { code, message ->
            callback.onFailure(PaymentError.create(code, message, transactionRequestId = request.transactionRequestId,
                referenceOrderId = request.referenceOrderId, terminalSn = terminalSn))
        })
        if (!a2aPreparation.compareAndSet(null, preparation)) {
            callback.onFailure(InnerErrorCode.E305, transactionRequestId = request.transactionRequestId)
            return
        }
        preparation.addCleanup { a2aPreparation.compareAndSet(preparation, null) }
        preparation.addCleanup { state.cancelConfirmation() }
        preparation.addCleanup(preparationScheduler(preparation.remainingMillis()) { preparation.timeout() })
        try {
            val init = ProtocolRequestBuilder.convertToBasicRequest(
                request = EmptySafControlRequest, version = config.version, appid = config.appId,
                secretKey = config.secretKey, appToAppMode = resolveAppToAppModeForRequest(),
                actionOverride = "INIT", requestTimeoutMillis = 60_000L)
            val initRequest = PaymentRequest(action = "INIT")
            val initResult = object : PaymentCallback {
                override fun onProgress(event: com.sunmi.tapro.taplink.sdk.model.common.PaymentEvent) = Unit
                override fun onFailure(error: PaymentError) { preparation.fail(error.code, error.message) }
                override fun onSuccess(result: com.sunmi.tapro.taplink.sdk.model.response.PaymentResult) {
                    if (!preparation.isActive()) return
                    when {
                        result.isProcessing() -> Unit
                        result.isSuccess() -> {
                            if (!preparation.beginConfirmation()) return
                            state.check(false, forceConfirmation = true, budgetMs = preparation.remainingMillis()) { status ->
                                when (status) {
                                    com.sunmi.tapro.taplink.sdk.core.TerminalStateGate.Result.READY -> preparation.succeed()
                                    com.sunmi.tapro.taplink.sdk.core.TerminalStateGate.Result.BUSY ->
                                        preparation.fail("307", "Terminal not ready after initialization")
                                    com.sunmi.tapro.taplink.sdk.core.TerminalStateGate.Result.UNCONNECTED ->
                                        preparation.fail("212", "Tapro initialization state confirmation failed")
                                }
                            }
                        }
                        else -> preparation.fail(result.code.takeIf { it.isNotBlank() && it != "100" } ?: "T01",
                            result.message ?: "Tapro initialization failed")
                    }
                }
            }
            val internal = object : InnerCallback {
                override fun onError(code: String, msg: String) { preparation.fail(code, msg) }
                override fun onResponse(responseData: String) {
                    if (preparation.isActive()) responseProcessor.handleResponse(responseData, initResult, initRequest)
                }
            }
            // The preparation timer owns this control request, including App-to-App.
            if (!callbackManager.addTransactionCallback(init.traceId, internal, true, 60_000L)) {
                preparation.fail("307", "Duplicate initialization trace ID")
                return
            }
            preparation.addCleanup { callbackManager.removeCallbackByTraceId(init.traceId) }
            if (!preparation.isActive() || !callback.isActive() || terminalStateGate !== state ||
                !connectionManager.isCurrentRequestSession(sessionId)) return
            val transport = connectionManager.serviceKernel()
            if (transport == null || !connectionManager.isConnected()) preparation.fail("213", "Connection lost during initialization")
            else transport.sendData(init.traceId, TaplinkJsonBridge.toJsonString(init).toByteArray(Charsets.UTF_8), internal)
        } catch (error: Exception) {
            LogUtil.e(TAG, "A2A initialization send failed: ${error.javaClass.simpleName}")
            preparation.fail("304", "Failed to send Tapro initialization request")
        }
    }

    /**
     * Actively verify the link is alive before executing, so a stuck/dead connection fails fast
     * (E213) instead of hanging until the transaction timeout.
     *
     * Only probes transports that report CONNECTED; the probe itself is a lightweight round-trip
     * (VSP handshake for cable, passive check otherwise).
     */
    private fun ensureLinkAliveThenExecute(request: PaymentRequest, callback: PaymentCallback) {
        connectionManager.checkLinkAliveAsync(linkAliveTimeoutMs) { alive ->
            if (alive) {
                ensureInitAndExecute(request, callback)
            } else {
                LogUtil.e(TAG, "Link not alive before send, failing fast: action=${request.action}")
                callback.onFailure(
                    errorCode = InnerErrorCode.E213,
                    errorMessage = "${InnerErrorCode.E213.description}(link unresponsive, connection lost)",
                    transactionRequestId = request.transactionRequestId
                )
            }
        }
    }

    /**
     * Handle pending transaction error when connection fails
     * Called when connection fails (ERROR status) and there's a pending transaction
     */
    private fun handlePendingTransactionError(error: ConnectionError) {
        val transaction = pendingTransaction
        if (transaction != null) {
            pendingTransaction = null
            val (request, callback) = transaction
            LogUtil.e(TAG, "Connection failed, notifying pending transaction: ${error.message}")

            callback.onFailure(
                errorCode = InnerErrorCode.E307,
                errorMessage = "${InnerErrorCode.E307.description}(${"Connection failed,pending transaction failed"})",
                transactionRequestId = request.transactionRequestId
            )
        }
    }

    companion object {
        private val TRANSACTION_ACTIONS = setOf(
            "SALE", "REFUND", "VOID", "AUTH", "POST_AUTH", "INCREMENT_AUTH", "FORCED_AUTH",
            "TIP_ADJUST", "BATCH_CLOSE"
        )
        private object EmptySafControlRequest
        private const val SAF_RESULT_SUBSCRIPTION_RETRY_DELAY_MILLIS = 1_000L

        private val SAF_CONTROL_EVENTS = setOf(
            "OFFLINE_ACCEPTANCE_REQUIRED",
            "OFFLINE_ACCEPTANCE_ACK",
            "SAF_FINAL_RESULT",
            SurchargeRemovalCoordinator.EVENT_REQUIRED,
            SurchargeRemovalCoordinator.EVENT_RESOLVED
        )

        /**
         * Resolves request milliseconds first, then converts the global seconds fallback.
         */
        internal fun resolveRequestTimeoutMillis(
            requestTimeoutMillis: Long?,
            configTimeoutSeconds: Int
        ): Long {
            return requestTimeoutMillis?.takeIf { it > 0L }
                ?: configTimeoutSeconds.toLong()
                    .takeIf { it > 0L }
                    ?.let(TimeUnit.SECONDS::toMillis)
                ?: DEFAULT_REQUEST_TIMEOUT_MILLIS
        }

        private const val DEFAULT_REQUEST_TIMEOUT_MILLIS = 180_000L
    }
}
