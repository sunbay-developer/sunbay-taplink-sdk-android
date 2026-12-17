package com.sunmi.tapro.taplink.sdk.impl

import android.content.Context
import android.util.Log
import com.sunmi.tapro.taplink.sdk.BuildConfig
import com.sunmi.tapro.taplink.sdk.api.TaplinkApi
import com.sunmi.tapro.taplink.sdk.callback.ConnectionListener
import com.sunmi.tapro.taplink.sdk.callback.PaymentCallback
import com.sunmi.tapro.taplink.sdk.callback.TerminalInfoCallback
import com.sunmi.tapro.taplink.sdk.callback.*
import com.sunmi.tapro.taplink.sdk.model.response.TerminalInfo
import com.sunmi.tapro.taplink.sdk.config.ConnectionConfig
import com.sunmi.tapro.taplink.sdk.config.TaplinkConfig
import com.sunmi.tapro.taplink.sdk.enums.LogLevel
import com.sunmi.tapro.taplink.sdk.manager.SubScreenPlayer
import com.sunmi.tapro.taplink.sdk.model.request.PaymentRequest
import com.sunmi.tapro.taplink.sdk.model.request.QueryRequest
import com.sunmi.tapro.taplink.sdk.model.request.saf.*
import com.sunmi.tapro.taplink.sdk.manager.ConnectionManager
import com.sunmi.tapro.taplink.sdk.manager.PaymentManager
import com.sunmi.tapro.taplink.communication.enums.InnerErrorCode
import com.sunmi.tapro.taplink.communication.util.ErrorStringHelper
import com.sunmi.tapro.taplink.communication.logstore.SdkLogStore
import com.sunmi.tapro.taplink.communication.util.LogUtil
import com.sunmi.tapro.taplink.sdk.enums.ConnectionStatus
import com.sunmi.tapro.taplink.sdk.enums.ConnectionMode
import com.sunmi.tapro.taplink.sdk.error.PaymentError
import com.sunmi.tapro.taplink.sdk.error.ConnectionError
import com.sunmi.tapro.taplink.sdk.model.common.PaymentEvent
import com.sunmi.tapro.taplink.sdk.model.response.PaymentResult
import com.sunmi.tapro.taplink.sdk.core.TerminalRegistry

/**
 * Taplink API implementation class
 *
 * Main entry point for Taplink SDK operations.
 * Delegates specific responsibilities to specialized manager classes:
 * - ConnectionManager: Handles connection operations
 * - PaymentManager: Handles payment and query operations
 * - ResponseProcessor: Handles response processing
 *
 * @author Tapro Team
 * @since 2025-01-XX
 */
class TaplinkApiImpl internal constructor(
    private val sessionFactory: (Context, TaplinkConfig, SafResultCallback?) -> TerminalSession
) : TaplinkApi {
    constructor() : this({ context, config, listener -> TerminalSession(context, config, listener) })

    private val TAG = "TaplinkApiImpl"

    internal companion object {
        /** Longest delay of `onConnected` while waiting for the screen player to open. */
        const val SCREEN_PLAYER_TIMEOUT_MS = SubScreenPlayer.TIMEOUT_MS

        /**
         * Error code returned when Tapro does not support [openUsbScreenPlayer].
         * This replaces misleading error codes from legacy Tapro versions.
         */
        const val ERROR_CODE_USB_SCREEN_PLAYER_UNSUPPORTED = "350"

        /**
         * Error code returned when Sub_Screen mode fails to open the USB screen
         * player on the remote Tapro device. In this mode, the screen player is mandatory
         * — failure means the connection is aborted.
         */
        const val ERROR_CODE_SUB_SCREEN_OPEN_FAILED = SubScreenPlayer.CONNECTION_ERROR

        /**
         * Minimum Tapro version that supports the OPEN_USB_SCREEN_PLAYER action.
         * Versions below this will be rejected locally without sending a request.
         */
        const val MIN_TAPRO_VERSION_FOR_USB_SCREEN_PLAYER = SubScreenPlayer.MIN_VERSION

        /**
         * Error codes that indicate the legacy Tapro does not support the
         * OPEN_USB_SCREEN_PLAYER action (rather than a genuine transactional error).
         *
         * - 307: "System is processing another transaction" — Tapro was on a transaction
         *   page and rejected the unknown action.
         * - 305: "Transaction in progress" — similar busy state.
         * - 303: "Unsupported transaction type" — Tapro explicitly doesn't recognize the action.
         * - 309: "Transaction terminated" — Tapro terminated the unknown request.
         */
        val LEGACY_TAPRO_UNSUPPORTED_ERROR_CODES = setOf("307", "305", "303", "309")

        /**
         * Returns true if the error code suggests Tapro does not support
         * OPEN_USB_SCREEN_PLAYER (legacy version incompatibility).
         */
        fun isLegacyTaproUnsupportedError(code: String): Boolean {
            return code in LEGACY_TAPRO_UNSUPPORTED_ERROR_CODES
        }

        /**
         * Compare Tapro version against the minimum required for USB screen player.
         * Returns true if the version is >= [MIN_TAPRO_VERSION_FOR_USB_SCREEN_PLAYER].
         *
         * Uses semantic versioning comparison (major.minor.patch).
         * If version cannot be parsed, returns true (optimistic — let the request go through
         * and rely on the error-code fallback).
         */
        fun isTaproVersionSupported(version: String) = SubScreenPlayer.supportsVersion(version)
    }

    /**
     * SDK configuration
     */
    private var config: TaplinkConfig? = null

    /**
     * Connection manager
     */
    private val connectionManager: ConnectionManager?
        get() = (defaultSession ?: terminalRegistry.resolve(null)?.session ?: session)?.connectionManager

    /**
     * Payment manager
     */
    private val paymentManager: PaymentManager?
        get() = (defaultSession ?: terminalRegistry.resolve(null)?.session ?: session)?.paymentManager

    private val safSubscriptions = SafResultSubscriptions<TerminalSession> { owner, callback ->
        if (callback == null) owner.paymentManager.removeSafResultCallback()
        else owner.paymentManager.registerSafResultCallback(callback)
    }

    /**
     * Response processor
     */
    private val responseProcessor: ResponseProcessor?
        get() = (defaultSession ?: terminalRegistry.resolve(null)?.session ?: session)?.responseProcessor

    private val initializationGeneration = java.util.concurrent.atomic.AtomicLong()
    @Volatile private var defaultSession: TerminalSession? = null
    private var applicationContext: Context? = null
    private val pendingConnections = java.util.concurrent.ConcurrentHashMap<TerminalSession, ConnectionConfig>()
    private val ownedSessions = java.util.concurrent.CopyOnWriteArrayList<TerminalSession>()
    private val terminalEventExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { task ->
        Thread(task, "TaplinkTerminalEvents").apply { isDaemon = true }
    }
    private val terminalEvents = com.sunmi.tapro.taplink.sdk.core.TerminalConnectionEvents(terminalEventExecutor)

    private fun createSession(context: Context, config: TaplinkConfig, saf: SafResultCallback?): TerminalSession =
        sessionFactory(context, config, saf).also { owned ->
            owned.connectionManager.dispatchRecoveredResult = { task -> terminalEventExecutor.execute(task) }
            owned.connectionManager.protectedSwitchTargets = {
                terminalRegistry.targets().filter { it.session !== owned && it.session.hasProtectedWork() }
                    .map { it.terminalSn }.toSet()
            }
            ownedSessions.add(owned)
        }
    private var session: TerminalSession? = null
    // Transport adapters register only identities confirmed by the session-control handshake.
    private val terminalRegistry = TerminalRegistry<TerminalSession>()

    private fun selectSession(terminalSn: String?, fail: (PaymentError) -> Unit): TerminalSession? {
        if (terminalSn == null) return defaultSession ?: terminalRegistry.resolve(null)?.session ?: session
        if (terminalSn.isBlank()) {
            fail(PaymentError.create(InnerErrorCode.E302.code, "terminalSn must not be blank"))
            return null
        }
        val selected = terminalRegistry.resolve(terminalSn)?.session
        if (selected == null) fail(PaymentError.create(InnerErrorCode.E212.code, "Terminal is not registered"))
        return selected
    }

    private fun selectPaymentManager(terminalSn: String?, fail: (PaymentError) -> Unit): PaymentManager? =
        selectSession(terminalSn, fail)?.paymentManager

    init {
        LogUtil.d(TAG, "TaplinkApiImpl initialized")
    }

    // ==================== Initialization ====================

    override fun init(context: Context, config: TaplinkConfig) {
        // SPEC-SDK-LOG-PULL-001 R4: attach log retention first so early init logs are retained (idempotent, no disk IO).
        SdkLogStore.attach(context)
        synchronized(terminalRegistry) {
            initializationGeneration.incrementAndGet()
            safSubscriptions.reinitialize()
        }
        // Caller-owned setters remain mutable; all managers use this initialization snapshot.
        val initializedConfig = config.snapshotForInitialization()
        LogUtil.d(TAG, "Initializing SDK with appId: ${initializedConfig.appId}")

        // Re-init safety: if init() is called again (e.g. Application recreated, or the host app
        // re-initializes), tear down the previous connection and its callbacks first. Otherwise the
        // old ConnectionManager/PaymentManager would linger while still holding listeners on the
        // singleton service kernel, causing ghost callbacks and a stale live connection that the
        // freshly created managers are unaware of.
        if (connectionManager != null) {
            LogUtil.w(TAG, "SDK re-initialized; tearing down the previous connection and callbacks first")
            (terminalRegistry.clear() + ownedSessions.toList() + listOfNotNull(session)).distinct().forEach {
                it.clearForReinitialization()
            }
        }

        defaultSession = null
        ownedSessions.clear()
        pendingConnections.clear()
        terminalEvents.clear()
        this.applicationContext = context.applicationContext
        this.config = initializedConfig

        // Initialize specialized managers within their owning terminal session.
        session = createSession(context, initializedConfig, null)

        // ServiceKernel is initialized and owned by the terminal session.

        // Configure log level
        if (initializedConfig.logEnabled) {
            when (initializedConfig.logLevel) {
                LogLevel.VERBOSE -> LogUtil.setLevel(Log.VERBOSE)
                LogLevel.DEBUG -> LogUtil.setLevel(Log.DEBUG)
                LogLevel.INFO -> LogUtil.setLevel(Log.INFO)
                LogLevel.WARN -> LogUtil.setLevel(Log.WARN)
                LogLevel.ERROR -> LogUtil.setLevel(Log.ERROR)
            }
        } else {
            LogUtil.setLevel(9999)
        }
        // SPEC-SDK-LOG-PULL-001 R20 ①：init 成功与配置摘要（不含凭证）
        LogUtil.i(
            TAG,
            "SDK initialized: sdkVersion=${com.sunmi.tapro.taplink.sdk.BuildConfig.VERSION_NAME}, " +
                "logEnabled=${initializedConfig.logEnabled}, logLevel=${initializedConfig.logLevel}, " +
                "timeout=${initializedConfig.timeout}s, resultDisplay=${initializedConfig.resultDisplay}"
        )
    }

    // ==================== Connection Management ====================

    override fun connect(config: ConnectionConfig?, listener: ConnectionListener) {
        val connectionMgr = connectionManager
        if (connectionMgr == null) {
            LogUtil.e(TAG, "SDK not initialized, please call init() first")
            listener.onError(
                com.sunmi.tapro.taplink.sdk.error.ConnectionError(
                    "T01",
                    "SDK not initialized, please call init() first"
                )
            )
            return
        }

        val conflictingEndpoint = terminalRegistry.sessions().firstOrNull { owned ->
            val status = owned.connectionManager.getConnectionStatus()
            val stillActive = (status != ConnectionStatus.DISCONNECTED && status != ConnectionStatus.ERROR) ||
                owned.connectionManager.isTerminalRecovering() ||
                pendingConnections.containsKey(owned) ||
                owned.hasProtectedWork()
            val active = owned.verifiedConnectionConfig
            stillActive && active?.connectionMode == ConnectionMode.LAN && config?.connectionMode == ConnectionMode.LAN &&
                active.host != null && active.host == config.host && active.port == config.port &&
                !active.isEquivalentTo(config)
        }
        // SPEC-SDK-LOG-PULL-001 R20 ②：connect 入口（ConnectionConfig.toString 不含凭证，含 host/port）
        val connectionSummary = config?.toString() ?: "default"
        LogUtil.i(TAG, "connect requested: $connectionSummary")
        if (conflictingEndpoint != null) {
            LogUtil.w(TAG, "connect rejected: CONNECTION_CONFIG_CONFLICT (214), $connectionSummary")
            listener.onError(ConnectionError("214", "CONNECTION_CONFIG_CONFLICT"))
            return
        }
        val selected = synchronized(terminalRegistry) {
            val previous = if (config == null) defaultSession ?: terminalRegistry.resolve(null)?.session ?: session else ownedSessions.firstOrNull {
                (pendingConnections[it] ?: it.verifiedConnectionConfig ?: it.connectionManager.currentConnectionConfigForRecovery())?.isEquivalentTo(config) == true
            }
            val base = requireNotNull(session)
            val baseIsOwned = base !in ownedSessions || base in terminalRegistry.sessions() || pendingConnections.containsKey(base)
            val target = previous ?: if (baseIsOwned) {
                createSession(requireNotNull(applicationContext), requireNotNull(this.config), null)
            } else base
            config?.let { pendingConnections[target] = it.snapshotForSession() }
            target
        }
        val generation = initializationGeneration.get()
        val operationId = java.util.UUID.randomUUID().toString()
        val resultListener = object : ConnectionListener by listener {
            override fun onDisconnected(reason: String) {
                if (generation != initializationGeneration.get()) return
                val sn = terminalRegistry.targets().firstOrNull { it.session === selected }?.terminalSn
                terminalEvents.enqueue(com.sunmi.tapro.taplink.sdk.model.TerminalConnectionEvent(sn, operationId,
                    com.sunmi.tapro.taplink.sdk.model.TerminalConnectionEventType.DISCONNECTED, reason = reason),
                    terminalRegistry.targets().firstOrNull { it.session === defaultSession }?.terminalSn, listOf(listener), legacyDefault = selected === defaultSession && sn == null)
            }
            override fun onError(error: ConnectionError) {
                if (generation != initializationGeneration.get()) return
                pendingConnections.remove(selected)
                if (selected !== session && selected !in terminalRegistry.sessions()) {
                    selected.clearForReinitialization()
                    ownedSessions.remove(selected)
                }
                val sn = terminalRegistry.targets().firstOrNull { it.session === selected }?.terminalSn
                terminalEvents.enqueue(com.sunmi.tapro.taplink.sdk.model.TerminalConnectionEvent(sn, operationId,
                    com.sunmi.tapro.taplink.sdk.model.TerminalConnectionEventType.ERROR, code = error.code, reason = error.message),
                    terminalRegistry.targets().firstOrNull { it.session === defaultSession }?.terminalSn, listOf(listener), legacyDefault = selected === defaultSession && sn == null)
            }
            override fun onConnected(deviceId: String, taproVersion: String) {
                if (generation != initializationGeneration.get()) return
                if (selected !in ownedSessions) {
                    listener.onError(ConnectionError("214", "CONNECTION_CONFIG_CONFLICT", deviceId = deviceId))
                    return
                }
                val control = selected.connectionManager.terminalControl
                if (control != null) {
                    val sn = control.terminalSn
                    var retired: TerminalSession? = null
                    val owner = synchronized(terminalRegistry) {
                        if (generation != initializationGeneration.get()) return
                        val prior = terminalRegistry.resolve(sn)?.session
                        val switch = selected.connectionManager.getConnectionMode() != ConnectionMode.LAN.name
                        val priorStatus = prior?.connectionManager?.getConnectionStatus()
                        if (prior != null && prior !== selected && !pendingConnections.containsKey(prior) &&
                            (switch || priorStatus == ConnectionStatus.DISCONNECTED || priorStatus == ConnectionStatus.ERROR) &&
                            !prior.hasProtectedWork() && prior.paymentManager.retireIdleAdmission()) {
                            terminalRegistry.release(sn, prior)
                            safSubscriptions.retired(prior)
                            ownedSessions.remove(prior)
                            if (session === prior) session = selected
                            if (prior.connectionManager.getConnectionStatus() != ConnectionStatus.DISCONNECTED) retired = prior
                        }
                        terminalRegistry.registerVerified(sn, selected).also { registered ->
                            if (registered === selected) {
                                defaultSession = selected
                                terminalRegistry.connected(sn, selected)
                                safSubscriptions.connected(selected, sn)
                                pendingConnections.remove(selected)?.let { selected.verifiedConnectionConfig = it }
                            }
                        }
                    }
                    retired?.connectionManager?.disconnectReplacedTransport()
                    if (owner !== selected) {
                        if (selected.connectionManager.getConnectionMode() != ConnectionMode.LAN.name) {
                            selected.connectionManager.afterSwitchAvailable(sn) { onConnected(deviceId, taproVersion) }
                            return
                        }
                        selected.clearForReinitialization()
                        synchronized(terminalRegistry) {
                            pendingConnections.remove(selected)
                            ownedSessions.remove(selected)
                        }
                        listener.onError(ConnectionError("214", "CONNECTION_CONFIG_CONFLICT", deviceId = sn))
                        return
                    }
                    terminalEvents.enqueue(com.sunmi.tapro.taplink.sdk.model.TerminalConnectionEvent(sn, operationId,
                        com.sunmi.tapro.taplink.sdk.model.TerminalConnectionEventType.CONNECTED, taproVersion = taproVersion), sn,
                        listOf(listener))
                } else {
                    synchronized(terminalRegistry) {
                        if (generation != initializationGeneration.get()) return
                        defaultSession = selected
                        safSubscriptions.connected(selected, null)
                        pendingConnections.remove(selected)
                    }
                    val legacySn = deviceId.takeUnless { it == "unknown" || it.isBlank() }
                    terminalEvents.enqueue(com.sunmi.tapro.taplink.sdk.model.TerminalConnectionEvent(legacySn, operationId,
                        com.sunmi.tapro.taplink.sdk.model.TerminalConnectionEventType.CONNECTED, taproVersion = taproVersion),
                        legacySn, listOf(listener), legacyDefault = true)
                }
            }
        }
        selected.connectionManager.connect(config, resultListener)
    }

    override fun discoverLanServices(listener: com.sunmi.tapro.taplink.sdk.callback.DiscoveryListener) {
        val connectionMgr = connectionManager
        if (connectionMgr == null) {
            LogUtil.e(TAG, "SDK not initialized, please call init() first")
            listener.onError(
                com.sunmi.tapro.taplink.sdk.error.ConnectionError(
                    "T01",
                    "SDK not initialized, please call init() first"
                )
            )
            return
        }
        connectionMgr.discoverLanServices(listener)
    }

    override fun autoDiscoverAndConnect(listener: ConnectionListener) {
        val connectionMgr = connectionManager
        if (connectionMgr == null) {
            LogUtil.e(TAG, "SDK not initialized, please call init() first")
            listener.onError(
                com.sunmi.tapro.taplink.sdk.error.ConnectionError(
                    "T01",
                    "SDK not initialized, please call init() first"
                )
            )
            return
        }
        connectionMgr.autoDiscoverAndConnect(listener, ::connect)
    }

    override fun scanAndConnect(listener: ConnectionListener) {
        val connectionMgr = connectionManager
        if (connectionMgr == null) {
            LogUtil.e(TAG, "SDK not initialized, please call init() first")
            listener.onError(
                com.sunmi.tapro.taplink.sdk.error.ConnectionError(
                    "T01",
                    "SDK not initialized, please call init() first"
                )
            )
            return
        }
        connectionMgr.scanAndConnect(listener, ::connect)
    }

    override fun scanLanQrCode(listener: com.sunmi.tapro.taplink.sdk.callback.DiscoveryListener) {        val connectionMgr = connectionManager
        if (connectionMgr == null) {
            LogUtil.e(TAG, "SDK not initialized, please call init() first")
            listener.onError(
                com.sunmi.tapro.taplink.sdk.error.ConnectionError(
                    "T01",
                    "SDK not initialized, please call init() first"
                )
            )
            return
        }
        connectionMgr.scanLanQrCode(listener)
    }

    override fun disconnect() {
        LogUtil.d(TAG, "Manual disconnect")
        (ownedSessions.toList() + terminalRegistry.sessions() + listOfNotNull(session)).distinct().forEach { owned ->
            publishManualDisconnect(owned)
            owned.connectionManager.disconnect()
            // D08: submitted callbacks keep their original result/deadline; only unsent work is failed.
            owned.paymentManager.onTransportDisconnected()
        }
    }

    override fun isConnected(): Boolean {
        return connectionManager?.isConnected() ?: false
    }

    override fun getConnectedDeviceId(): String? {
        return connectionManager?.getConnectedDeviceId()
    }

    override fun getConnectionMode(): String? {
        return connectionManager?.getConnectionMode()
    }

    override fun getTaproVersion(): String? {
        return connectionManager?.getTaproVersion()
    }

    // ==================== Payment Operations ====================

    override fun execute(request: PaymentRequest, callback: PaymentCallback) {
        val captured = request.snapshotForExecution()
        val paymentMgr = selectPaymentManager(captured.terminalSn) { error ->
            callback.onFailure(PaymentError.create(error.code, error.message,
                transactionRequestId = captured.transactionRequestId))
        }
        if (captured.terminalSn != null && paymentMgr == null) return
        if (paymentMgr == null) {
            LogUtil.e(TAG, "SDK not initialized, please call init() first")
            val errorCode = InnerErrorCode.E201
            callback.onFailure(
                PaymentError.create(
                    code = errorCode.code,
                    message = errorCode.description,
                    suggestion = ErrorStringHelper.getSolution(errorCode.code) ?: "",
                    transactionRequestId = request.transactionRequestId
                )
            )
            return
        }

        paymentMgr.execute(captured, callback)
    }

    override fun query(request: QueryRequest, callback: PaymentCallback) {
        val captured = request.snapshotForExecution()
        val paymentMgr = selectPaymentManager(captured.terminalSn) { error ->
            callback.onFailure(PaymentError.create(error.code, error.message,
                transactionRequestId = captured.transactionRequestId))
        }
        if (captured.terminalSn != null && paymentMgr == null) return
        if (paymentMgr == null) {
            LogUtil.e(TAG, "SDK not initialized, please call init() first")
            val errorCode = InnerErrorCode.E201
            callback.onFailure(
                PaymentError.create(
                    code = errorCode.code,
                    message = errorCode.description,
                    suggestion = ErrorStringHelper.getSolution(errorCode.code) ?: "",
                    transactionRequestId = request.transactionRequestId
                )
            )
            return
        }

        paymentMgr.query(captured, callback)
    }

    // ==================== Listener Management ====================

    override fun setConnectionListener(listener: ConnectionListener?) {
        terminalEvents.setLegacy(listener)
    }

    override fun removeConnectionListener() {
        terminalEvents.setLegacy(null)
        (ownedSessions.toList() + terminalRegistry.sessions()).distinct().forEach { it.connectionManager.removeConnectionListener() }
    }

    // ==================== Utility Methods ====================

    override fun isInitialized(): Boolean = connectionManager != null

    override fun getConnectionStatus(): ConnectionStatus {
        return connectionManager?.getConnectionStatus() ?: ConnectionStatus.DISCONNECTED
    }

    override fun getVersion(): String {
        return config?.version ?: BuildConfig.VERSION_NAME
    }

    override fun clearDeviceCache() {
        LogUtil.d(TAG, "Clearing device cache")
        connectionManager?.clearDeviceCache()
    }

    override fun getConnectionConfig(): ConnectionConfig? {
        return connectionManager?.getAutoConnectConfig()
    }



    // ==================== Headless Mode APIs ====================

    override fun cancelTransaction(transactionRequestId: String?, callback: PaymentCallback) {
        LogUtil.d(TAG, "cancelTransaction: transactionRequestId=$transactionRequestId")

        if (!isConnected()) {
            LogUtil.e(TAG, "cancelTransaction: Not connected")
            callback.onFailure(
                PaymentError.create(
                    code = InnerErrorCode.E303.code,
                    message = "Not connected to payment terminal",
                    suggestion = ErrorStringHelper.getSolution(InnerErrorCode.E303.code) ?: ""
                )
            )
            return
        }

        // 发送 ABORT 请求到 Tapro（复用现有的 ABORT action 机制）
        val abortRequest = PaymentRequest(
            action = com.sunmi.tapro.taplink.sdk.enums.TransactionAction.ABORT.name,
            transactionRequestId = transactionRequestId
        )
        paymentManager?.execute(abortRequest, callback)
    }

    override fun queryTransactionStatus(transactionRequestId: String, callback: PaymentCallback) {
        LogUtil.d(TAG, "queryTransactionStatus: transactionRequestId=$transactionRequestId")

        if (!isConnected()) {
            LogUtil.e(TAG, "queryTransactionStatus: Not connected")
            callback.onFailure(
                PaymentError.create(
                    code = InnerErrorCode.E303.code,
                    message = "Not connected to payment terminal",
                    suggestion = ErrorStringHelper.getSolution(InnerErrorCode.E303.code) ?: ""
                )
            )
            return
        }

        // 使用 QUERY action 查询交易状态
        val queryRequest = QueryRequest.byTransactionRequestId(transactionRequestId)
        paymentManager?.query(queryRequest, callback)
    }

    override fun switchToManualEntry(transactionRequestId: String?, callback: PaymentCallback) {
        LogUtil.d(TAG, "switchToManualEntry: transactionRequestId=$transactionRequestId")

        if (!isConnected()) {
            LogUtil.e(TAG, "switchToManualEntry: Not connected")
            callback.onFailure(
                PaymentError.create(
                    code = InnerErrorCode.E303.code,
                    message = "Not connected to payment terminal",
                    suggestion = ErrorStringHelper.getSolution(InnerErrorCode.E303.code) ?: ""
                )
            )
            return
        }

        // 发送 SWITCH_TO_MANUAL_ENTRY 控制请求到 Tapro。
        // 请求会由 Tapro 按当前在途交易状态（必须 WAITING_CARD）做最终门控。
        val switchRequest = PaymentRequest(
            action = com.sunmi.tapro.taplink.sdk.enums.TransactionAction.SWITCH_TO_MANUAL_ENTRY.name,
            originalTransactionRequestId = transactionRequestId
        )
        paymentManager?.execute(switchRequest, callback)
    }

    override fun openUsbScreenPlayer(callback: PaymentCallback) =
        openUsbScreenPlayer(defaultSession ?: terminalRegistry.resolve(null)?.session ?: session, callback)

    internal fun openUsbScreenPlayer(terminalSn: String, callback: PaymentCallback) {
        val target = selectSession(terminalSn, callback::onFailure) ?: return
        openUsbScreenPlayer(target, callback)
    }

    private fun openUsbScreenPlayer(selected: TerminalSession?, callback: PaymentCallback) {
        LogUtil.d(TAG, "openUsbScreenPlayer requested")

        if (selected == null || !selected.connectionManager.isConnected()) {
            LogUtil.e(TAG, "openUsbScreenPlayer: Not connected")
            callback.onFailure(
                PaymentError.create(
                    code = InnerErrorCode.E303.code,
                    message = "Not connected to payment terminal",
                    suggestion = ErrorStringHelper.getSolution(InnerErrorCode.E303.code) ?: ""
                )
            )
            return
        }

        // If Tapro version is already known and below the minimum that supports this action,
        // skip sending the request entirely to avoid unnecessary error responses and log noise.
        val knownVersion = selected.connectionManager.getTaproVersion()
        if (knownVersion != null && knownVersion != "unknown" && !isTaproVersionSupported(knownVersion)) {
            LogUtil.d(TAG, "openUsbScreenPlayer: Tapro $knownVersion does not support this action, skipping")
            callback.onFailure(
                PaymentError.create(
                    code = ERROR_CODE_USB_SCREEN_PLAYER_UNSUPPORTED,
                    message = "Tapro $knownVersion does not support USB screen player control " +
                        "(requires Tapro $MIN_TAPRO_VERSION_FOR_USB_SCREEN_PLAYER+)",
                    suggestion = "This is non-fatal. The secondary display can still " +
                        "be launched locally via Intent if the device supports it."
                )
            )
            return
        }

        // Send OPEN_USB_SCREEN_PLAYER control request to Tapro.
        // The generated id must stay within the 32-character transactionRequestId limit,
        // so it uses a short prefix instead of the (22-character) action name.
        val request = SubScreenPlayer.request()

        // Wrap callback to handle legacy Tapro versions that do not recognize this action.
        // Older Tapro treats OPEN_USB_SCREEN_PLAYER as an unknown transaction request and
        // returns misleading errors (E307 "System is processing another transaction",
        // E305 "Transaction in progress", or E303 "Unsupported transaction type").
        // We intercept these and convert them to a clear "unsupported" error so integrators
        // are not confused by false "transaction in progress" reports.
        val wrappedCallback = object : PaymentCallback {
            override fun onSuccess(result: PaymentResult) = callback.onSuccess(result)
            override fun onProgress(event: PaymentEvent) = callback.onProgress(event)
            override fun onFailure(error: PaymentError) {
                if (isLegacyTaproUnsupportedError(error.code)) {
                    LogUtil.w(
                        TAG,
                        "openUsbScreenPlayer: Tapro does not support this action " +
                            "(received ${error.code}: ${error.message}). " +
                            "This is expected on older Tapro versions."
                    )
                    callback.onFailure(
                        PaymentError.create(
                            code = ERROR_CODE_USB_SCREEN_PLAYER_UNSUPPORTED,
                            message = "Tapro does not support USB screen player control " +
                                "(openUsbScreenPlayer requires Tapro $MIN_TAPRO_VERSION_FOR_USB_SCREEN_PLAYER+)",
                            suggestion = "This is non-fatal. The secondary display can still " +
                                "be launched locally via Intent if the device supports it."
                        )
                    )
                } else {
                    callback.onFailure(error)
                }
            }
        }

        selected.paymentManager.execute(request, wrappedCallback)
    }

    override fun getTerminalInfo(callback: TerminalInfoCallback) {
        LogUtil.d(TAG, "getTerminalInfo requested")

        val paymentMgr = paymentManager
        if (paymentMgr == null) {
            val errorCode = InnerErrorCode.E201
            LogUtil.e(TAG, "getTerminalInfo: SDK not initialized")
            callback.onFailure(
                PaymentError.create(
                    code = errorCode.code,
                    message = errorCode.description,
                    suggestion = ErrorStringHelper.getSolution(errorCode.code) ?: ""
                )
            )
            return
        }

        // Tapro owns GET_TERMINAL_INFO support and returns actionable error details. Do not infer
        // support from the Tapro app version or rewrite a real failure as synthetic error 352.
        paymentMgr.getTerminalInfo(callback)
    }

    fun getOfflineMode(terminalSn: String, callback: OfflineModeCallback) =
        executeSaf("GET_OFFLINE_MODE", EmptySafRequest, callback, SafJsonCodec::offlineMode, terminalSn)

    fun getOfflineMode(callback: OfflineModeCallback) =
        executeSaf("GET_OFFLINE_MODE", EmptySafRequest, callback, SafJsonCodec::offlineMode)

    fun setOfflineMode(request: SetOfflineModeRequest, callback: OfflineModeCallback) =
        executeSaf("SET_OFFLINE_MODE", request, callback, SafJsonCodec::offlineMode)

    fun getSafConfig(terminalSn: String, callback: SafConfigCallback) =
        executeSaf("GET_SAF_CONFIG", EmptySafRequest, callback, SafJsonCodec::config, terminalSn)

    fun getSafConfig(callback: SafConfigCallback) =
        executeSaf("GET_SAF_CONFIG", EmptySafRequest, callback, SafJsonCodec::config)

    fun saveSafConfig(request: SaveSafConfigRequest, callback: SafConfigCallback) =
        executeSaf("SAVE_SAF_CONFIG", request, callback, SafJsonCodec::config)

    fun getSafUploadMode(terminalSn: String, callback: SafUploadModeCallback) =
        executeSaf("GET_SAF_UPLOAD_MODE", EmptySafRequest, callback, SafJsonCodec::uploadMode, terminalSn)

    fun getSafUploadMode(callback: SafUploadModeCallback) =
        executeSaf("GET_SAF_UPLOAD_MODE", EmptySafRequest, callback, SafJsonCodec::uploadMode)

    fun setSafUploadMode(request: SetSafUploadModeRequest, callback: SafUploadModeCallback) =
        executeSaf("SET_SAF_UPLOAD_MODE", request, callback, SafJsonCodec::uploadMode)

    fun listSafPending(request: SafPageRequest, callback: SafPendingCallback) =
        executeSaf("LIST_SAF_PENDING", request, callback, SafJsonCodec::pendingPage)

    fun listSafTransactions(request: SafTransactionsQuery, callback: SafTransactionsCallback) =
        executeSaf("LIST_SAF_TRANSACTIONS", request, callback, SafJsonCodec::transactionsPage)

    fun uploadSafTransaction(request: UploadSafTransactionRequest, callback: SafUploadCallback) =
        executeSaf("UPLOAD_SAF_TRANSACTION", request, callback, SafJsonCodec::uploadResult)

    fun startSafUploadAll(request: SafUploadAllRequest, callback: SafUploadTaskCallback) =
        executeSaf("START_SAF_UPLOAD_ALL", request, callback, SafJsonCodec::uploadTask)

    fun getSafUploadTask(request: SafUploadTaskQuery, callback: SafUploadTaskCallback) {
        if (!request.hasExactlyOneIdentifier()) {
            val error = InnerErrorCode.E301
            callback.onFailure(
                PaymentError.create(
                    code = error.code,
                    message = "Exactly one of uploadTaskId or operationId must be provided",
                    suggestion = ErrorStringHelper.getSolution(error.code) ?: ""
                )
            )
            return
        }
        executeSaf("GET_SAF_UPLOAD_TASK", request, callback, SafJsonCodec::uploadTask)
    }

    fun registerSafResultCallback(callback: SafResultCallback) = safSubscriptions.register(callback)

    fun registerSafResultCallback(terminalSn: String, callback: SafResultCallback) =
        safSubscriptions.register(terminalSn, callback)

    fun removeSafResultCallback() = safSubscriptions.remove()

    fun removeSafResultCallback(terminalSn: String) = safSubscriptions.remove(terminalSn)

    private fun <T> executeSaf(
        action: String,
        request: Any,
        callback: SafCallback<T>,
        parser: (String) -> T,
        requestedTerminalSn: String? = null
    ) {
        val terminalSn = requestedTerminalSn ?: when (request) {
            is SetOfflineModeRequest -> request.terminalSn
            is SaveSafConfigRequest -> request.terminalSn
            is SetSafUploadModeRequest -> request.terminalSn
            is SafPageRequest -> request.terminalSn
            is SafTransactionsQuery -> request.terminalSn
            is UploadSafTransactionRequest -> request.terminalSn
            is SafUploadAllRequest -> request.terminalSn
            is SafUploadTaskQuery -> request.terminalSn
            else -> null
        }
        val requestId = (request as? UploadSafTransactionRequest)?.transactionRequestId
        val manager = selectPaymentManager(terminalSn) {
            callback.onFailure(it.withRequestContext(requestId, terminalSn))
        }
        if (terminalSn != null && manager == null) return
        if (manager == null) {
            val error = InnerErrorCode.E201
            callback.onFailure(
                PaymentError.create(
                    code = error.code,
                    message = error.description,
                    suggestion = ErrorStringHelper.getSolution(error.code) ?: ""
                )
            )
            return
        }
        manager.executeSafControl(action, request, callback, parser)
    }

    private object EmptySafRequest

    private fun targetConnection(terminalSn: String): ConnectionManager? {
        require(terminalSn.isNotBlank()) { "terminalSn must not be blank" }
        return terminalRegistry.resolve(terminalSn)?.session?.connectionManager
    }
    internal fun getConnectionStatus(terminalSn: String) = targetConnection(terminalSn)?.getConnectionStatus() ?: ConnectionStatus.DISCONNECTED
    internal fun isConnected(terminalSn: String) = targetConnection(terminalSn)?.isConnected() ?: false
    internal fun getConnectedDeviceId(terminalSn: String) = targetConnection(terminalSn)?.getConnectedDeviceId()
    internal fun getConnectionMode(terminalSn: String) = targetConnection(terminalSn)?.getConnectionMode()
    internal fun getTaproVersion(terminalSn: String) = targetConnection(terminalSn)?.getTaproVersion()
    internal fun getConnectionConfig(terminalSn: String) = targetConnection(terminalSn)?.getAutoConnectConfig()
    internal fun clearDeviceCache(terminalSn: String) { targetConnection(terminalSn)?.clearDeviceCache() }
    private fun publishManualDisconnect(owned: TerminalSession) {
        if (!owned.connectionManager.isConnected()) return
        val sn = terminalRegistry.targets().firstOrNull { it.session === owned }?.terminalSn
        val defaultSn = terminalRegistry.targets().firstOrNull { it.session === defaultSession }?.terminalSn
        terminalEvents.enqueue(com.sunmi.tapro.taplink.sdk.model.TerminalConnectionEvent(sn,
            java.util.UUID.randomUUID().toString(), com.sunmi.tapro.taplink.sdk.model.TerminalConnectionEventType.DISCONNECTED,
            reason = "Manual disconnect"), defaultSn, legacyDefault = owned === defaultSession && sn == null)
    }
    internal fun disconnect(terminalSn: String) {
        targetConnection(terminalSn)
        terminalRegistry.resolve(terminalSn)?.session?.let(::publishManualDisconnect)
        targetConnection(terminalSn)?.disconnect()
        terminalRegistry.resolve(terminalSn)?.session?.paymentManager?.onTransportDisconnected()
    }
    internal fun addTerminalConnectionListener(listener: TerminalConnectionListener) = terminalEvents.add(listener)
    internal fun removeTerminalConnectionListener(listener: TerminalConnectionListener) = terminalEvents.remove(listener)
    internal fun getConnectedTerminals(listener: ConnectedTerminalsListener) {
        if (!isInitialized()) { listener.onError(ConnectionError("T01", "SDK not initialized, please call init() first")); return }
        val snapshots = terminalRegistry.targets().mapNotNull { target ->
            val manager = target.session.connectionManager
            val recovering = manager.isTerminalRecovering()
            if (!manager.isConnected() && !recovering) return@mapNotNull null
            val state = manager.terminalControl?.state
            val fresh = state != null && state.revision >= 0 &&
                android.os.SystemClock.elapsedRealtime() - state.receivedAtMs in 0 until 30_000L
            val availability = com.sunmi.tapro.taplink.sdk.core.terminalAvailability(
                recovering, target.session.paymentManager.isTerminalTransactionBusy(),
                fresh,
                state?.canAccept)

            /* availability is a current snapshot, never an implicit transaction route. */
            com.sunmi.tapro.taplink.sdk.model.ConnectedTerminal(target.terminalSn, if (recovering) com.sunmi.tapro.taplink.sdk.model.TerminalConnectionState.RECOVERING else com.sunmi.tapro.taplink.sdk.model.TerminalConnectionState.CONNECTED, availability,
                listOf(com.sunmi.tapro.taplink.sdk.model.TerminalConnection(manager.getConnectionMode().orEmpty(), true)),
                com.sunmi.tapro.taplink.sdk.core.terminalNetworkStatus(recovering, fresh, state?.networkStatus))
        }
        listener.onResult(snapshots)
    }
    internal fun cancelTransaction(terminalSn: String, transactionRequestId: String?, callback: PaymentCallback) { execute(PaymentRequest(action = "ABORT", transactionRequestId = transactionRequestId).also { it.bindTerminalSn(terminalSn) }, callback) }
    internal fun switchToManualEntry(terminalSn: String, transactionRequestId: String?, callback: PaymentCallback) { execute(PaymentRequest(action = "SWITCH_TO_MANUAL_ENTRY", originalTransactionRequestId = transactionRequestId).also { it.bindTerminalSn(terminalSn) }, callback) }
    internal fun queryTransactionStatus(terminalSn: String, transactionRequestId: String, callback: PaymentCallback) { query(QueryRequest.byTransactionRequestId(transactionRequestId).setTerminalSn(terminalSn), callback) }
    internal fun getTerminalInfo(terminalSn: String, callback: TerminalInfoCallback) { selectPaymentManager(terminalSn, callback::onFailure)?.getTerminalInfo(callback) }
}
