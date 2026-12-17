package com.sunmi.tapro.taplink.communication.lan

import android.content.Context
import com.sunmi.tapro.taplink.communication.enums.InnerConnectionStatus
import com.sunmi.tapro.taplink.communication.enums.InnerErrorCode
import com.sunmi.tapro.taplink.communication.interfaces.AsyncServiceKernel
import com.sunmi.tapro.taplink.communication.interfaces.ConnectionCallback
import com.sunmi.tapro.taplink.communication.interfaces.InnerCallback
import com.sunmi.tapro.taplink.communication.lan.connection.ConnectionManager
import com.sunmi.tapro.taplink.communication.lan.discovery.ServiceDiscoveryManager
import com.sunmi.tapro.taplink.communication.lan.model.ServiceInfo
import com.sunmi.tapro.taplink.communication.protocol.ProtocolParseResult
import com.sunmi.tapro.taplink.communication.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.URI
import java.util.concurrent.atomic.AtomicLong

/**
 * LAN client service kernel class
 *
 * Refactored architecture:
 * - Correctly inherits AsyncServiceKernel, fully utilizes base functionality
 * - Uses manager pattern to decompose complex responsibilities
 * - Focuses on LAN network communication (mainly WebSocket)
 * - Fixes race condition issues, ensures operation mutex and callback correctness
 *
 * Manager components:
 * - ConnectionManager: WebSocket connection management
 * - ServiceDiscoveryManager: mDNS service discovery
 * - WebSocket callbacks: connection lifecycle management
 *
 * @param appId Application ID
 * @param appSecretKey Application secret key
 * @param context Android context
 *
 * @author Tapro Team
 * @since 2025-01-01
 */
class LanClientKernel(
    appId: String,
    appSecretKey: String,
    private val context: Context
) : AsyncServiceKernel(appId, appSecretKey) {

    @Volatile
    private var connectionOptions = LanConnectionOptions()

    @Volatile var controlFailure: String? = null
        private set
    @Volatile var revokedReason: String? = null
        private set
    private var connectAttemptSeq = 0L
    private var lastGrant: com.sunmi.tapro.taplink.communication.lan.session.LanControlMessage? = null
    @Volatile var controlObserver: ((com.sunmi.tapro.taplink.communication.lan.session.LanControlMessage) -> Unit)? = null
    @Volatile var stateReceivedAtMs: Long = 0L
        private set
    private data class StateQuery(val id: String, val deadline: Long)
    private val pendingStateQuery = java.util.concurrent.atomic.AtomicReference<StateQuery?>()
    fun sendControl(message: com.sunmi.tapro.taplink.communication.lan.session.LanControlMessage): Boolean {
        if (message.type != "STATE_QUERY") return connectionManager.sendControl(message)
        val query = StateQuery(requireNotNull(message.operationId), android.os.SystemClock.elapsedRealtime() + 10_000)
        pendingStateQuery.set(query)
        return connectionManager.sendControl(message).also { sent ->
            if (!sent) pendingStateQuery.compareAndSet(query, null)
        }
    }
    @Volatile var verifiedControl: com.sunmi.tapro.taplink.communication.lan.session.LanControlMessage? = null
        private set
    @Volatile var latestControlState: com.sunmi.tapro.taplink.communication.lan.session.LanControlMessage? = null
        private set

    fun configureConnectionOptions(options: LanConnectionOptions) {
        controlFailure = null
        revokedReason = null
        connectionOptions = options
        connectionManager.configureControl(
            request = {
                val previous = lastGrant
                val original = options.recoveryRequest?.invoke()
                com.sunmi.tapro.taplink.communication.lan.session.LanControlMessage(
                    type = "CONNECT", operationId = java.util.UUID.randomUUID().toString(),
                    terminalSn = previous?.terminalSn ?: targetServiceSerial,
                    intent = if (previous == null) "EXPLICIT" else if (original != null) "RECOVER" else if (options.connectionIntent == "RECOVER") "QUICK" else options.connectionIntent,
                    attemptSeq = ++connectAttemptSeq, resumeHostInstanceId = previous?.hostInstanceId,
                    resumeOwnerEpoch = previous?.ownerEpoch, resumeRequest = original)
            },
            listener = object : ConnectionManager.ControlListener {
                override fun onReady(message: com.sunmi.tapro.taplink.communication.lan.session.LanControlMessage?) {
                    pendingStateQuery.set(null)
                    verifiedControl = message
                    if (message != null) lastGrant = message
                    latestControlState = message
                    stateReceivedAtMs = android.os.SystemClock.elapsedRealtime()
                }
                override fun onControl(message: com.sunmi.tapro.taplink.communication.lan.session.LanControlMessage) {
                    val owner = verifiedControl ?: return
                    if (message.terminalSn != owner.terminalSn || message.hostInstanceId != owner.hostInstanceId) return
                    val rejection = message.type == "STATE_RESULT" && message.result == "REJECTED"
                    if (!rejection && (message.ownerEpoch != owner.ownerEpoch || message.connectionId != owner.connectionId)) return
                    if (message.type == "STATE_RESULT") {
                        val query = pendingStateQuery.get() ?: return
                        if (message.operationId != query.id || !pendingStateQuery.compareAndSet(query, null) ||
                            android.os.SystemClock.elapsedRealtime() >= query.deadline) return
                    }
                    if (message.type == "REVOKED") {
                        val reason = message.reason ?: "TAKEN_OVER"
                        revokedReason = reason
                        pendingStateQuery.set(null)
                        verifiedControl = null
                        latestControlState = null
                        lastGrant = null
                        stopServiceDiscovery()
                        connectionManager.revoke(reason)
                        return
                    }
                    val cached = latestControlState
                    val revision = message.stateSeq ?: -1
                    val newer = revision > (cached?.stateSeq ?: -1)
                    val confirmsCurrent = revision == cached?.stateSeq && message.canAcceptTransaction == cached.canAcceptTransaction &&
                        message.networkStatus == cached.networkStatus
                    if ((message.type == "STATE" && newer) ||
                        (message.type == "STATE_RESULT" && message.result == "OK" && (newer || confirmsCurrent))) {
                        latestControlState = message
                        stateReceivedAtMs = android.os.SystemClock.elapsedRealtime()
                    }
                    controlObserver?.invoke(message)
                }
                override fun onFailure(reason: String, message: com.sunmi.tapro.taplink.communication.lan.session.LanControlMessage?) {
                    controlFailure = reason
                    verifiedControl = null
                    latestControlState = null
                }
            }
        )
        if (!options.enableServiceMonitoring) {
            stopServiceDiscovery()
        }
    }

    companion object {
        private const val TAG = "LanClientKernel"
        private const val NSD_SERVICE_TYPE = "_taplink._tcp"

        // Service discovery retry configuration
        private const val SERVICE_DISCOVERY_MAX_RETRIES = 3  // Maximum retry count
        private const val SERVICE_DISCOVERY_RETRY_DELAY_MS = 1000L  // Initial retry delay (milliseconds)
        private const val SERVICE_DISCOVERY_RETRY_DELAY_MULTIPLIER = 2  // Retry delay multiplier (incremental delay)
        private const val OPERATION_LOCK_TIMEOUT_MS = 3000L

        /**
         * Decide whether a newly advertised service represents a restart of the peer we are
         * already connected to.
         *
         * Tapro embeds a fresh timestamp in its mDNS instance name on every registration, so a
         * restart appears as a *different* instance name advertising the *same* endpoint. A
         * changed endpoint is an ordinary address change and is handled elsewhere.
         */
        internal fun isPeerRestart(
            previousName: String,
            previousHost: String,
            previousPort: Int,
            newName: String,
            newHost: String,
            newPort: Int,
            previousInstanceWasLost: Boolean = false
        ): Boolean {
            if (previousName == newName) return false
            // Same endpoint (host:port) is a necessary condition for a peer restart.
            if (previousHost != newHost || previousPort != newPort) return false
            // The mDNS instance name is "Taplink-Server-<timestamp>-<serial>". A timestamp-only
            // refresh from the same device must not tear down a healthy socket. It is a real
            // replacement only after Android first reported the previous instance lost. A
            // different serial at the same endpoint is always a replacement.
            val previousSerial = parseServiceSerial(previousName)
            val newSerial = parseServiceSerial(newName)
            if (previousSerial != null && newSerial != null) {
                return previousSerial != newSerial || previousInstanceWasLost
            }
            // Fall back to the old name-based heuristic only when a serial cannot be parsed.
            return true
        }

        /**
         * Parse the Tapro serial from a LAN mDNS service name.
         *
         * The service name is "Taplink-Server-<timestamp>-<serial>"; the serial is the trailing
         * '-'-delimited segment. Returns null for names that don't match the expected prefix or
         * carry no serial segment.
         *
         * Exposed so both the instance-level discovery binding and the SDK layer's device-identity
         * match rely on one canonical parse and cannot drift apart. Kept public (not internal)
         * because the SDK module (lib_taplink_sdk) is a separate Gradle module.
         */
        fun parseServiceSerial(serviceName: String): String? {
            if (!serviceName.startsWith("Taplink-Server-", ignoreCase = true)) return null
            return serviceName.substringAfterLast('-').takeIf { it.isNotEmpty() }
        }

        internal fun matchesFailedDirectConnectionHost(
            requestedHost: String?,
            discoveredHost: String
        ): Boolean {
            return !requestedHost.isNullOrBlank() &&
                requestedHost.equals(discoveredHost, ignoreCase = true)
        }

        internal fun previousEndpoint(
            currentServiceHost: String?,
            currentServicePort: Int?,
            requestedHost: String?,
            requestedPort: Int?
        ): Pair<String, Int> {
            return if (!currentServiceHost.isNullOrBlank() && currentServicePort != null) {
                currentServiceHost to currentServicePort
            } else {
                requestedHost.orEmpty() to (requestedPort ?: -1)
            }
        }

        internal fun shouldStartServiceDiscovery(
            isWebSocketConnected: Boolean,
            status: InnerConnectionStatus
        ): Boolean {
            return !isWebSocketConnected && status != InnerConnectionStatus.CONNECTED
        }

        internal fun shouldSkipDiscoveredEndpoint(
            serviceHost: String,
            servicePort: Int,
            currentUriHost: String?,
            currentUriPort: Int?,
            isWebSocketConnected: Boolean,
            currentStatus: InnerConnectionStatus
        ): Boolean {
            val isActualEndpoint = currentUriHost == serviceHost && currentUriPort == servicePort
            val isConnecting = currentStatus == InnerConnectionStatus.CONNECTING ||
                currentStatus == InnerConnectionStatus.WAITING_CONNECT
            return isActualEndpoint && (isWebSocketConnected || isConnecting)
        }

        /**
         * Pure decision for recovery identity validation
         * (SPEC-ESTABLISHED-RECOVERY-001 R8 / §AC8, SCR-LAN-RECOVERY-IDENTITY-TIMING-001).
         *
         * Primary path: when the live mDNS-bound serial is ready, it IS the identity anchor, so
         * compare it to [expected] exactly as before.
         *
         * Fallback path (ONLY when [liveSerial] is null/blank because established recovery's
         * CleanupResources cleared targetServiceSerial and async mDNS has not rebound it yet):
         * confirm identity against a STABLE serial source instead of the cleared/async-rebound
         * live field. The fallback requires ALL of:
         *   1. the WebSocket is actually connected ([webSocketConnected]);
         *   2. the connected endpoint ([connectedHost]:[connectedPort]) is known; and
         *   3. that exact endpoint resolves — via the resolved mDNS services store
         *      ([discoveredServices]) — to a serial equal to [expected].anchor.
         *
         * SECURITY RED LINE (R8 / SRC-6 / §AC8): the fallback NEVER passes on host:port match
         * alone. If no serial evidence equal to the original SN can be obtained for the connected
         * endpoint, it still returns false (fail-closed), so another terminal that took the same
         * IP after the original restarted can never be silently attached.
         *
         * @param expected trusted identity anchor captured at first connect.
         * @param liveSerial current live targetServiceSerial (may be cleared/not-ready in recovery).
         * @param webSocketConnected whether the live WebSocket is actually connected.
         * @param connectedHost host of the endpoint the live socket is connected to (currentUri).
         * @param connectedPort port of the endpoint the live socket is connected to (currentUri).
         * @param discoveredServices resolved mDNS services (stable; independent of targetServiceSerial).
         */
        internal fun resolveRecoveredIdentity(
            expected: com.sunmi.tapro.taplink.communication.interfaces.recovery.TerminalIdentity,
            liveSerial: String?,
            webSocketConnected: Boolean,
            connectedHost: String?,
            connectedPort: Int?,
            discoveredServices: List<ServiceInfo>
        ): Boolean {
            if (!expected.isReliable) return false

            // Primary path: live serial is ready -> it is the identity anchor.
            if (!liveSerial.isNullOrBlank()) return liveSerial == expected.anchor

            // Fallback path: live serial not ready (recovery cleanup + async mDNS rebind race).
            // Require a live socket connected to a known endpoint before trusting any address.
            if (!webSocketConnected) return false
            if (connectedHost.isNullOrBlank() || connectedPort == null || connectedPort <= 0) return false

            // Obtain serial evidence for the ACTUAL connected endpoint from the stable resolved
            // mDNS store. host:port alone is never enough — a matching service must carry a
            // parseable serial, and that serial must equal the original SN.
            val endpointSerial = discoveredServices
                .asSequence()
                .filter { it.host == connectedHost && it.port == connectedPort }
                .mapNotNull { parseServiceSerial(it.name) }
                .firstOrNull()

            return !endpointSerial.isNullOrBlank() && endpointSerial == expected.anchor
        }
    }

    override fun getTag(): String = TAG

    // ==================== Concurrency Control ====================

    /**
     * Operation mutex lock, ensures only one connection operation at a time
     */
    private val operationMutex = Mutex()

    /**
     * Status update mutex lock, protects status update operations
     */
    private val statusMutex = Mutex()

    /**
     * Current operation type being executed
     */
    private var currentOperation: String? = null

    /**
     * Operation identifier generator
     */
    private val operationIdGenerator = AtomicLong(0)

    /**
     * Current operation ID
     */
    private var currentOperationId: String? = null

    /**
     * Service address change listener (independent of connection callback, for persistent monitoring)
     */
    private var serviceAddressChangeListener: ServiceAddressChangeListener? = null

    /** Stable serial suffix of the Tapro mDNS service selected for this connection. */
    private var targetServiceSerial: String? = null

    /** Name of the current mDNS instance after Android reported it lost. */
    private var lostCurrentServiceName: String? = null

    /**
     * Service address change listener interface
     */
    interface ServiceAddressChangeListener {
        /**
         * Called when service address change is detected
         * @param serviceName Service name
         * @param newHost New host address
         * @param newPort New port number
         * @param oldHost Old host address
         * @param oldPort Old port number
         * @return Boolean - true: need to reconnect, false: no need to reconnect
         */
        fun onServiceAddressChanged(
            serviceName: String,
            newHost: String,
            newPort: Int,
            oldHost: String,
            oldPort: Int
        ): Boolean
    }

    /**
     * Set service address change listener
     *
     * @param listener Listener, clears listener when null
     */
    fun setServiceAddressChangeListener(listener: ServiceAddressChangeListener?) {
        synchronized(this) {
            serviceAddressChangeListener = listener
            LogUtil.d(TAG, "Service address change listener ${if (listener != null) "set" else "cleared"}")
        }
    }

    fun getServiceAddressChangeListener(): ServiceAddressChangeListener? = serviceAddressChangeListener

    /**
     * The Tapro serial this LAN discovery is currently bound to, parsed from the mDNS service name
     * (e.g. "Taplink-Server-<ts>-<serial>" -> "<serial>"), or null if not yet bound.
     *
     * In LAN mode the serial is the only reliable device identity available at the transport layer
     * (the AIDL device-id / INIT-response device-id may be absent or already cleared on a passive
     * disconnect). The SDK layer uses it to attribute disconnect errors to the correct device and
     * to make reconnection decisions by exact device identity instead of a conservative fallback.
     */
    fun getTargetServiceSerial(): String? = targetServiceSerial

    // SPEC-ESTABLISHED-RECOVERY-001 R8/R14 — LAN recovery identity + non-interactive prerequisite.

    /** The mDNS-bound serial is the reliable LAN terminal identity anchor (R8). */
    override fun captureTerminalIdentity():
        com.sunmi.tapro.taplink.communication.interfaces.recovery.TerminalIdentity? {
        val serial = targetServiceSerial
        return if (serial.isNullOrBlank()) null
        else com.sunmi.tapro.taplink.communication.interfaces.recovery.TerminalIdentity(serial)
    }

    /**
     * Recovery succeeds only when the rebuilt link is confirmed to be the SAME terminal (R8).
     *
     * The live mDNS-bound serial is the primary anchor. During established recovery, however,
     * CleanupResources clears targetServiceSerial and async mDNS re-discovery rebinds it only
     * later; the recovery-coordinator thread can read it while still null. To avoid mis-killing a
     * reconnect to the ORIGINAL terminal as E213, a fallback confirms identity from the stable
     * resolved mDNS store for the endpoint the live socket is actually connected to.
     *
     * Security red line (SCR-LAN-RECOVERY-IDENTITY-TIMING-001 / R8 / SRC-6 / §AC8): the fallback
     * never trusts host:port alone — it must obtain a serial equal to the original SN, otherwise it
     * fails closed. A missing/absent anchor also fails closed. See [resolveRecoveredIdentity].
     */
    override suspend fun validateRecoveredIdentity(
        expected: com.sunmi.tapro.taplink.communication.interfaces.recovery.TerminalIdentity
    ): Boolean {
        val uri = currentUri
        return resolveRecoveredIdentity(
            expected = expected,
            liveSerial = targetServiceSerial,
            webSocketConnected = isWebSocketConnected(),
            connectedHost = uri?.host,
            connectedPort = uri?.port,
            discoveredServices = serviceDiscoveryManager.getDiscoveredServices()
        )
    }

    /** LAN needs no USB permission; existing authority is always usable for a silent rebuild (R14). */
    override fun evaluateRecoveryPrerequisite():
        com.sunmi.tapro.taplink.communication.interfaces.recovery.RecoveryPrereqResult =
        com.sunmi.tapro.taplink.communication.interfaces.recovery.RecoveryPrereqResult.Available

    private fun serviceSerial(serviceName: String): String? = parseServiceSerial(serviceName)

    private fun isTargetService(service: ServiceInfo): Boolean {
        val serial = serviceSerial(service.name)
        val target = targetServiceSerial

        // The endpoint our live socket is actually connected to is authoritative: a service that
        // advertises that exact host:port defines our bound identity, even if a stale serial is
        // still remembered. This is what lets a manual reconnect to a *different* device (new
        // ip/port that advertises a new serial) rebind discovery to the new serial, while never
        // allowing an unrelated device at some other address to preempt an established binding.
        if (isConnectedEndpoint(service)) return true

        if (target != null) return serial == target

        // A restarted Tapro may advertise a new port after the remembered direct endpoint has
        // already stopped listening. With no serial bound yet, the host is the strongest safe
        // identity available: another active terminal cannot own the same LAN address.
        val uri = currentUri
        return matchesFailedDirectConnectionHost(uri?.host, service.host)
    }

    /**
     * Whether [service] describes the exact endpoint our live WebSocket is currently connected to.
     *
     * Only the endpoint we truly connected to may (re)bind the discovery identity, so a manual
     * switch to another Tapro adopts the new serial while other devices on the subnet can never
     * hijack the connection.
     */
    private fun isConnectedEndpoint(service: ServiceInfo): Boolean {
        val uri = currentUri ?: return false
        return isWebSocketConnected() && service.host == uri.host && service.port == uri.port
    }

    private fun rememberTargetService(service: ServiceInfo) {
        serviceSerial(service.name)?.let {
            targetServiceSerial = it
            LogUtil.i(TAG, "Bound LAN discovery to Tapro serial: $it")
        }
    }

    // ==================== Manager Components ====================

    /**
     * WebSocket connection manager
     */
    private val connectionManager = ConnectionManager()

    /**
     * Service discovery manager
     */
    private val serviceDiscoveryManager = ServiceDiscoveryManager(context)

    private var discoverServices: suspend ((ServiceInfo) -> Boolean) -> List<ServiceInfo> = { stopWhen ->
        serviceDiscoveryManager.discoverServices(serviceType = NSD_SERVICE_TYPE, stopWhen = stopWhen)
    }

    internal constructor(
        appId: String,
        appSecretKey: String,
        context: Context,
        discoverServices: suspend ((ServiceInfo) -> Boolean) -> List<ServiceInfo>
    ) : this(appId, appSecretKey, context) {
        this.discoverServices = discoverServices
    }

    // ==================== State Management ====================

    /**
     * Currently connected URI
     */
    private var currentUri: URI? = null

    /**
     * Currently connected service information
     */
    private var currentService: ServiceInfo? = null

    /**
     * Whether service monitoring is in progress
     */
    private var isServiceMonitoring = false

    /**
     * Whether it's a manual disconnect
     */
    private var isManualDisconnect = false

    /** Distinguishes a failed handshake from a drop of an established LAN link. */
    @Volatile
    private var hasEstablishedConnection = false

    /** Suppresses the close callback that follows a failed connection attempt. */
    @Volatile
    private var suppressNextDisconnect = false

    /**
     * Timestamp of last service address change trigger (for debouncing)
     */
    private var lastServiceAddressChangeTime: Long = 0

    /**
     * Debounce time interval (milliseconds), avoid repeated reconnection triggers in short time
     */
    private val SERVICE_ADDRESS_CHANGE_DEBOUNCE_MS = 2000L

    init {
        setupConnectionManager()
    }

    // ==================== Safe Operation Executor ====================

    /**
     * Safely execute connection operation, ensuring operation mutex
     */
    private suspend fun executeConnectionOperation(
        operationType: String,
        callback: ConnectionCallback,
        operation: suspend (String) -> Unit
    ) {
        // TaplinkServiceKernel cancels the previous operation synchronously before starting an
        // address-change reconnect, but coroutine cancellation and the old operation's finally
        // block may complete on a different dispatcher turn. Wait briefly for that lock to be
        // released instead of rejecting the reconnect during this narrow hand-off window. Keep
        // the wait bounded so a genuinely stuck operation still produces a terminal callback.
        val lockAcquired = withTimeoutOrNull(OPERATION_LOCK_TIMEOUT_MS) {
            operationMutex.lock()
            true
        } ?: false
        if (!lockAcquired) {
            val currentOp = currentOperation
            LogUtil.w(TAG, "Another operation is in progress: $currentOp, rejecting $operationType after lock timeout")
            currentCoroutineContext().ensureActive()
            handleConnectionError(
                "Another connection operation is in progress: $currentOp",
                callback,
                InnerErrorCode.E241.code
            )
            return
        }

        val operationId = generateOperationId()

        try {
            // Set current operation information
            currentOperation = operationType
            currentOperationId = operationId

            // Note: Callback is already managed by AsyncServiceKernel's currentConnectionCallback
            // No need for additional callback manager, because connection operations are mutually exclusive (protected by operationMutex)

            LogUtil.d(TAG, "Starting $operationType operation: $operationId")

            // Execute operation
            operation(operationId)

        } catch (e: CancellationException) {
            LogUtil.d(TAG, "$operationType operation cancelled: $operationId")
            throw e
        } catch (e: Exception) {
            LogUtil.e(TAG, "Error in $operationType operation: ${e.message}")

            currentCoroutineContext().ensureActive()
            if (isOperationValid(operationId) && !isWebSocketConnected()) {
                currentOperationId = null
                // Use the captured callback: a cancelled attempt cannot fail its successor.
                handleConnectionError("${InnerErrorCode.E241.description}:Operation failed: ${e.message}", callback, InnerErrorCode.E241.code)
            }

        } finally {
            // Note: Do not clear currentOperationId here, because connection success callback may be triggered asynchronously after finally
            // currentOperationId will be cleared in connection success/failure callback
            currentOperation = null
            // currentOperationId is retained until cleared in connection success/failure callback

            // Release mutex lock
            operationMutex.unlock()

            LogUtil.d(TAG, "Completed $operationType operation: $operationId")
        }
    }

    /**
     * Generate operation ID
     */
    private fun generateOperationId(): String {
        return "${System.currentTimeMillis()}_${operationIdGenerator.incrementAndGet()}"
    }

    /**
     * Check if operation is still valid
     */
    private fun isOperationValid(operationId: String): Boolean {
        return currentOperationId == operationId
    }

    /**
     * Safely update status
     */
    private suspend fun updateStatusSafely(newStatus: InnerConnectionStatus) {
        statusMutex.withLock {
            if (currentInnerConnectionStatus != newStatus) {
                LogUtil.d(TAG, "Status update: ${currentInnerConnectionStatus} -> $newStatus")
                updateStatus(newStatus)
            }
        }
    }

    /**
     * Check if WebSocket connection is established
     *
     * Prefer using ConnectionManager's actual status over currentInnerConnectionStatus
     * because ConnectionManager's status is more accurate (checks WebSocket's actual status)
     *
     * @return true if WebSocket connection is established, false otherwise
     */
    private fun isWebSocketConnected(): Boolean {
        return connectionManager.isConnected()
    }

    /**
     * Check if should skip service processing (already connected or connecting to same address)
     *
     * @param service Service to check
     * @return true if should skip, false otherwise
     */
    private fun shouldSkipServiceProcessing(service: ServiceInfo): Boolean {
        return shouldSkipDiscoveredEndpoint(
            serviceHost = service.host,
            servicePort = service.port,
            currentUriHost = currentUri?.host,
            currentUriPort = currentUri?.port,
            isWebSocketConnected = isWebSocketConnected(),
            currentStatus = currentInnerConnectionStatus
        )
    }

    // ==================== AsyncServiceKernel Abstract Method Implementation ====================

    override fun getServiceType(): String = "LAN"

    override fun getExpectedProtocolType(): String = "lan protocol"

    override fun isValidProtocolType(parseResult: ProtocolParseResult): Boolean {
        return parseResult is ProtocolParseResult.LanProtocol
    }

    override fun performConnect(parseResult: ProtocolParseResult, connectionCallback: ConnectionCallback) {
        // Cancel old connection task to avoid concurrent connections
        connectJob?.cancel()
        connectJob = launchInScope {
            executeConnectionOperation("CONNECT", connectionCallback) { operationId ->
                try {
                    val lanResult = parseResult as ProtocolParseResult.LanProtocol
                    LogUtil.i(TAG, "Performing LAN connection to: ${lanResult.ip}:${lanResult.port} ($operationId)")

                    // Note: Do not check isOperationValid here, because mutex already protects operation mutex
                    // Normally there won't be multiple operations simultaneously

                    // Build WebSocket URI, use secure field from protocol parse result
                    val uri = try {
                        val scheme = if (lanResult.secure) "wss" else "ws"
                        URI("$scheme://${lanResult.ip}:${lanResult.port}")
                    } catch (e: Exception) {
                        throw IllegalArgumentException("Invalid URI: ${lanResult.ip}:${lanResult.port}", e)
                    }

                    currentUri = uri

                    // Update status to connecting
                    updateStatusSafely(InnerConnectionStatus.CONNECTING)

                    // Note: Do not check isOperationValid here, because mutex already protects operation mutex

                    // Try direct connection
                    val options = connectionOptions
                    val result = connectionManager.connect(
                        uri,
                        deferHandshakeFailureCallbacks = options.allowServiceDiscoveryFallback &&
                            options.deferHandshakeFailureCallbacks
                    )
                    currentCoroutineContext().ensureActive()
                    when (result) {
                        is ConnectionManager.ConnectionResult.Success -> {
                            LogUtil.d(TAG, "Direct connection successful ($operationId)")

                            // Note: Do not check isOperationValid here because:
                            // 1. onOpen callback is asynchronous, may execute before connect() returns
                            // 2. onConnected() callback will clear currentOperationId
                            // 3. If checked here, may misjudge operation as cancelled, causing connection to be disconnected
                            // 4. Connection success handling will be triggered through ConnectionManager's listener
                            // 5. If operation is really cancelled, onConnected() callback will handle disconnect logic

                            // Connection success handling will be triggered through ConnectionManager's listener
                            // Listener will call notifyConnectionSuccess() as unified connection success notification outlet
                        }

                        is ConnectionManager.ConnectionResult.Failure -> {
                            LogUtil.w(TAG, "Direct connection failed: ${result.error} ($operationId)")

                            // Note: Don't check isOperationValid here, because mutex already protects operation mutual exclusivity
                            // Service discovery is a long operation, will check isOperationValid in service discovery logic

                            if (connectionOptions.allowServiceDiscoveryFallback) {
                                tryServiceDiscoveryForOperation(operationId)
                            } else {
                                notifyConnectionError("Direct LAN connection failed: ${result.error}")
                            }
                        }
                    }

                } catch (e: Exception) {
                    LogUtil.e(TAG, "Error in connect operation: ${e.message} ($operationId)")
                    throw e
                }
            }
        }
    }

    /**
     * Try service discovery for specific operation (with retry mechanism)
     */
    private suspend fun tryServiceDiscoveryForOperation(operationId: String) {
        var lastException: Exception? = null
        var retryCount = 0

        // Retry loop
        while (retryCount <= SERVICE_DISCOVERY_MAX_RETRIES) {
            try {
                // Check if operation is still valid
                if (!isOperationValid(operationId)) {
                    LogUtil.w(TAG, "Service discovery cancelled: $operationId")
                    return
                }
                if (!shouldStartServiceDiscovery(isWebSocketConnected(), currentInnerConnectionStatus)) {
                    LogUtil.d(TAG, "Service discovery skipped because LAN is already connected: $operationId")
                    stopServiceDiscovery()
                    return
                }

                if (retryCount > 0) {
                    // Calculate incremental delay: 1 second, 2 seconds, 4 seconds...
                    var delayMs = SERVICE_DISCOVERY_RETRY_DELAY_MS
                    repeat(retryCount - 1) {
                        delayMs *= SERVICE_DISCOVERY_RETRY_DELAY_MULTIPLIER
                    }
                    LogUtil.d(
                        TAG,
                        "Retrying service discovery (attempt ${retryCount + 1}/${SERVICE_DISCOVERY_MAX_RETRIES + 1}) after ${delayMs}ms delay ($operationId)"
                    )
                    delay(delayMs)
                    // Check again if operation is still valid after delay (mode may have switched during delay)
                    if (!isOperationValid(operationId)) {
                        LogUtil.w(TAG, "Service discovery cancelled after delay: $operationId")
                        return
                    }
                    if (!shouldStartServiceDiscovery(isWebSocketConnected(), currentInnerConnectionStatus)) {
                        LogUtil.d(TAG, "Service discovery retry skipped because LAN is already connected: $operationId")
                        stopServiceDiscovery()
                        return
                    }
                } else {
                    LogUtil.d(TAG, "Starting service discovery for operation: $operationId")
                }

                // Try service discovery
                val services = discoverServices { service -> service.isValid() && isTargetService(service) }
                currentCoroutineContext().ensureActive()
                if (!isOperationValid(operationId)) return

                if (services.isNotEmpty()) {
                    LogUtil.d(TAG, "Found ${services.size} services for operation: $operationId (attempt ${retryCount + 1})")

                    // Notify upper layer of discovered services, let upper layer decide if reconnection is needed
                    // Find first valid service and notify upper layer (using persistent listener)
                    var notified = false
                    for (service in services) {
                        if (service.isValid() && isTargetService(service)) {
                            val (oldHost, oldPort) = previousEndpoint(
                                currentServiceHost = currentService?.host,
                                currentServicePort = currentService?.port,
                                requestedHost = currentUri?.host,
                                requestedPort = currentUri?.port
                            )
                            rememberTargetService(service)
                            currentService = service
                            LogUtil.d(
                                TAG,
                                "Notifying upper layer of discovered service: ${service.name} at ${service.getAddress()} ($operationId)"
                            )
                            val listener = serviceAddressChangeListener
                            val shouldReconnect = if (listener != null) {
                                try {
                                    listener.onServiceAddressChanged(
                                        service.name,
                                        service.host,
                                        service.port,
                                        oldHost,
                                        oldPort
                                    )
                                } catch (e: Exception) {
                                    LogUtil.e(TAG, "Error in service address change listener: ${e.message}")
                                    false
                                }
                            } else {
                                LogUtil.w(TAG, "No service address change listener set, cannot notify upper layer")
                                false
                            }
                            notified = true
                            if (shouldReconnect) {
                                LogUtil.d(TAG, "Upper layer decided to reconnect, service discovery completed ($operationId)")
                                // Upper layer will handle reconnection, return directly here
                                return
                            } else {
                                LogUtil.d(
                                    TAG,
                                    "Upper layer decided not to reconnect for this service, trying next service ($operationId)"
                                )
                            }
                        }
                    }

                    if (!notified) {
                        LogUtil.w(TAG, "No valid services found in discovered services ($operationId)")
                        // Continue retrying service discovery
                        if (retryCount < SERVICE_DISCOVERY_MAX_RETRIES) {
                            lastException = Exception("No valid services found (attempt ${retryCount + 1})")
                            retryCount++
                            continue
                        } else {
                            throw Exception("No valid services found after ${SERVICE_DISCOVERY_MAX_RETRIES + 1} attempts")
                        }
                    } else {
                        // Every discovered target was declined by the upper layer this round.
                        // "Upper layer declined a single service" is NOT the same as "the recovery
                        // handoff failed": per SPEC-LAN-RECOVERY-001 R3 we must converge within the
                        // existing bounded discovery budget and only report a single terminal error
                        // once that budget is exhausted — never a one-shot non-retryable abort (which
                        // a message containing "invalid" would trigger via
                        // isRetryableServiceDiscoveryError), and never a bare return that would leave
                        // the attempt silently stuck in CONNECTING (SPEC §4).
                        if (connectionOptions.deferHandshakeFailureCallbacks) {
                            if (retryCount < SERVICE_DISCOVERY_MAX_RETRIES) {
                                LogUtil.d(
                                    TAG,
                                    "All discovered targets declined by upper layer; retrying within recovery budget (attempt ${retryCount + 1}/${SERVICE_DISCOVERY_MAX_RETRIES + 1}) ($operationId)"
                                )
                                lastException =
                                    Exception("Recovery handoff declined by upper layer (attempt ${retryCount + 1})")
                                retryCount++
                                continue
                            }
                            // Budget exhausted: report one terminal failure. The message deliberately
                            // omits "invalid"/"cancelled" and the "service discovery" substring so it is
                            // neither classified as a non-retryable abort nor as a mid-budget retryable
                            // error; at exhausted budget the catch block throws it as the final outcome.
                            LogUtil.e(
                                TAG,
                                "Recovery handoff exhausted: no accepted target after ${SERVICE_DISCOVERY_MAX_RETRIES + 1} attempts ($operationId)"
                            )
                            throw Exception(
                                "Recovery handoff exhausted: no accepted target after ${SERVICE_DISCOVERY_MAX_RETRIES + 1} attempts"
                            )
                        }
                        // Fast transaction recovery retains its immediate error callback path.
                        return
                    }
                } else {
                    // No services discovered
                    LogUtil.w(
                        TAG,
                        "No services found via service discovery (attempt ${retryCount + 1}/${SERVICE_DISCOVERY_MAX_RETRIES + 1}) ($operationId)"
                    )

                    // Check current connection status
                    // Use ConnectionManager's actual status, not currentInnerConnectionStatus
                    val isCurrentlyConnected = isWebSocketConnected()

                    // CONNECTING is not sufficient evidence that another transport attempt is
                    // alive. After a direct WebSocket timeout the kernel can retain CONNECTING
                    // while the socket has already been cleaned up. Returning here would finish
                    // the coroutine without an onError/onDisconnected callback and leave the SDK
                    // stuck in CONNECTING forever. Only a live WebSocket may short-circuit the
                    // discovery fallback.
                    if (isCurrentlyConnected) {
                        LogUtil.d(TAG, "Service discovery found no services, but WebSocket is connected ($operationId)")
                        return
                    }

                    // If there are still retry opportunities, continue retrying
                    if (retryCount < SERVICE_DISCOVERY_MAX_RETRIES) {
                        lastException = Exception("No services found (attempt ${retryCount + 1})")
                        retryCount++
                        continue
                    } else {
                        // All retries failed
                        throw Exception("No available services found after ${SERVICE_DISCOVERY_MAX_RETRIES + 1} attempts")
                    }
                }

            } catch (e: CancellationException) {
                LogUtil.d(TAG, "Service discovery cancelled: $operationId")
                throw e
            } catch (e: Exception) {
                lastException = e
                LogUtil.w(TAG, "Service discovery attempt ${retryCount + 1} failed: ${e.message} ($operationId)")

                // Check current connection status
                // Use ConnectionManager's actual status, not currentInnerConnectionStatus
                val isCurrentlyConnected = isWebSocketConnected()

                // See the no-services branch above: a stale CONNECTING enum value must not hide a
                // terminal discovery failure. A live WebSocket is the only state that proves the
                // connection has recovered concurrently.
                if (isCurrentlyConnected) {
                    LogUtil.d(TAG, "Service discovery failed, but WebSocket is connected ($operationId)")
                    return
                }

                // Check if should retry
                if (retryCount < SERVICE_DISCOVERY_MAX_RETRIES) {
                    // Distinguish different types of errors
                    val isRetryableError = isRetryableServiceDiscoveryError(e)
                    if (isRetryableError) {
                        retryCount++
                        LogUtil.d(TAG, "Retryable error detected, will retry service discovery ($operationId)")
                        continue
                    } else {
                        // Non-retryable errors (such as operation cancelled), throw directly
                        LogUtil.w(TAG, "Non-retryable error detected, aborting service discovery ($operationId)")
                        throw e
                    }
                } else {
                    // All retries failed
                    LogUtil.e(
                        TAG,
                        "Service discovery failed after ${SERVICE_DISCOVERY_MAX_RETRIES + 1} attempts: ${e.message} ($operationId)"
                    )
                    throw Exception(
                        "Service discovery failed after ${SERVICE_DISCOVERY_MAX_RETRIES + 1} attempts: ${e.message}",
                        e
                    )
                }
            }
        }

        // If all retries failed, throw last exception
        throw lastException ?: Exception("Service discovery failed after ${SERVICE_DISCOVERY_MAX_RETRIES + 1} attempts")
    }

    /**
     * Determine if service discovery error is retryable
     *
     * @param e Exception
     * @return true if error is retryable, false otherwise
     */
    private fun isRetryableServiceDiscoveryError(e: Exception): Boolean {
        val errorMessage = e.message?.lowercase() ?: ""

        // Retryable error types
        val retryableErrors = listOf(
            "timeout",
            "network",
            "connection",
            "no available services",
            "discovery failed",
            "nsd",
            "service discovery"
        )

        // Non-retryable error types (such as operation cancelled)
        val nonRetryableErrors = listOf(
            "cancelled",
            "operation cancelled",
            "invalid"
        )

        // Check if it's a non-retryable error
        if (nonRetryableErrors.any { errorMessage.contains(it) }) {
            return false
        }

        // Check if it's a retryable error
        return retryableErrors.any { errorMessage.contains(it) }
    }

    override suspend fun performSendData(traceId: String, data: ByteArray, callback: InnerCallback?) {
        try {
            LogUtil.d(TAG, "Sending data via LAN: traceId=$traceId, size=${data.size} bytes")

            val success = connectionManager.send(data)
            if (success) {
                LogUtil.d(TAG, "Data sent successfully: traceId=$traceId")
//                callback?.onResponse("Data sent successfully")
            } else {
                LogUtil.e(TAG, "Failed to send data: traceId=$traceId")
                callback?.onError(InnerErrorCode.E304.code, InnerErrorCode.E304.description)
            }

        } catch (e: Exception) {
            LogUtil.e(TAG, "Error sending data: traceId=$traceId, error=${e.message}")
            callback?.onError(InnerErrorCode.E304.code, e.message ?: InnerErrorCode.E304.description)
        }
    }

    override fun performDisconnect() {
        pendingStateQuery.set(null)
        verifiedControl = null
        latestControlState = null
        try {
            LogUtil.d(TAG, "Performing LAN disconnect")

            // Mark as manual disconnect
            isManualDisconnect = true

            // Stop service discovery (stop when manual disconnect)
            stopServiceDiscovery()

            // Disconnect WebSocket connection
            connectionManager.disconnect()

            // Clean up resources
            cleanupResources()

            LogUtil.d(TAG, "LAN disconnect completed")

        } catch (e: Exception) {
            LogUtil.e(TAG, "Error during disconnect: ${e.message}")
        }
    }

    // ==================== Manager Setup and Integration ====================

    /**
     * Setup WebSocket connection manager (updated version)
     */
    private fun setupConnectionManager() {
        // Set connection status listener
        connectionManager.setConnectionListener(object : ConnectionManager.ConnectionListener {
            override fun onConnected() {
                hasEstablishedConnection = true
                // Update status SYNCHRONOUSLY first so canSendData() is true
                // before any external callback fires. Notification
                // happen asynchronously afterwards.
                updateStatus(InnerConnectionStatus.CONNECTED)

                launchInScope {
                    LogUtil.i(TAG, "LAN connection established")

                    // If the endpoint we just connected to is a *different* address than the one we
                    // previously bound our discovery identity to, the user reconnected to another
                    // Tapro (manual ip/port change). Forget the stale serial so the connected
                    // endpoint rebinds discovery to whatever serial it advertises. For an ordinary
                    // reconnect/ip-follow to the same device the endpoint re-advertises the same
                    // serial, so this rebind is a harmless no-op; an unrelated device can never
                    // rebind because only the address we actually connected to is honored.
                    val connectedHost = currentUri?.host
                    val connectedPort = currentUri?.port ?: -1
                    val bound = currentService
                    if (bound != null && connectedHost != null &&
                        (bound.host != connectedHost || bound.port != connectedPort)
                    ) {
                        LogUtil.i(
                            TAG,
                            "Connected endpoint changed (${bound.host}:${bound.port} -> $connectedHost:$connectedPort); " +
                                    "forgetting stale serial ($targetServiceSerial) so discovery rebinds to the connected device"
                        )
                        targetServiceSerial = null
                        currentService = null
                    }

                    // Create service information (if needed)
                    if (currentService == null && currentUri != null) {
                        try {
                            val host = currentUri?.host ?: ""
                            val port = currentUri?.port ?: -1
                            if (host.isNotEmpty() && port > 0) {
                                currentService = ServiceInfo(
                                    name = "",
                                    type = NSD_SERVICE_TYPE,
                                    host = host,
                                    port = port,
                                    attributes = emptyMap()
                                )
                                LogUtil.d(TAG, "Created ServiceInfo for direct connection: ${currentService?.getAddress()}")
                            }
                        } catch (e: Exception) {
                            LogUtil.w(TAG, "Failed to create ServiceInfo from URI: ${e.message}")
                        }
                    }

                    // Discovery is a recovery mechanism. Once the WebSocket is connected, stop
                    // every mDNS session and wait for a real disconnect before discovering again.
                    stopServiceDiscovery()

                    // Unified connection success notification outlet: only use base class's notifyConnectionSuccess()
                    // Directly use base class's currentConnectionCallback, no need for additional callback manager
                    val connectionData = mapOf(
                        "uri" to currentUri?.toString(),
                        "deviceId" to verifiedControl?.terminalSn,
                        "taproVersion" to verifiedControl?.taproVersion
                    )
                    val operationIdToClear = currentOperationId

                    // Clear current operation ID
                    if (operationIdToClear != null) {
                        currentOperationId = null
                    }

                    // Unified notification outlet: only use base class's notifyConnectionSuccess()
                    notifyConnectionSuccess(connectionData)
                }
            }

            override fun onDisconnected(code: Int, reason: String, remote: Boolean) {
                launchInScope {
                    LogUtil.i(
                        TAG,
                        "LAN connection closed: code=$code, reason=$reason, remote=$remote, isManual=$isManualDisconnect"
                    )

                    // Build disconnect information. Preserve the real underlying WebSocket close
                    // code so ConnectionManager can correctly distinguish manual disconnect /
                    // normal close / abnormal network close (e.g. 1006) instead of always
                    // reporting a generic E213, which previously masked the real disconnect
                    // reason and broke auto-reconnect classification.
                    val revoked = revokedReason
                    val disconnectCode = when {
                        revoked != null -> InnerErrorCode.E213.code
                        isManualDisconnect -> "MANUAL_DISCONNECT"
                        else -> code.toString()
                    }
                    val disconnectMessage = when {
                        revoked != null -> "${InnerErrorCode.E213.description}:$revoked"
                        isManualDisconnect -> "${InnerErrorCode.E213.description}:Manual disconnect, $reason($code)"
                        else -> "${InnerErrorCode.E213.description}:Passive disconnect, $reason($code)"
                    }

                    val wasManual = isManualDisconnect
                    isManualDisconnect = false

                    if (suppressNextDisconnect) {
                        suppressNextDisconnect = false
                        hasEstablishedConnection = false
                        updateStatusSafely(InnerConnectionStatus.DISCONNECTED)
                        LogUtil.d(TAG, "Suppressing disconnect callback for failed LAN handshake")
                        return@launchInScope
                    }
                    hasEstablishedConnection = false

                    // Determine if it's a connection error
                    val isError = revoked == null && (code == 1006 || code >= 1002)

                    // Safely update status
                    if (isError) {
                        updateStatusSafely(InnerConnectionStatus.ERROR)
                    } else {
                        updateStatusSafely(InnerConnectionStatus.DISCONNECTED)
                    }

                    // Notify connection disconnected: use base class's notifyConnectionDisconnected()
                    notifyConnectionDisconnected(disconnectCode, disconnectMessage)

                    // If not manual disconnect, and currently has connection callback, start service monitoring
                    // Use base class's currentConnectionCallback to determine if there's a pending connection
                    if (revoked == null && connectionOptions.enableServiceMonitoring && !wasManual && currentConnectionCallback != null) {
                        LogUtil.d(TAG, "Passive disconnect detected, starting service monitoring")
                        if (!isServiceMonitoring) {
                            startServiceMonitoring()
                        }
                    }
                }
            }

            override fun onError(exception: Exception) {
                val isHandshakeFailure = !hasEstablishedConnection && !isManualDisconnect
                if (isHandshakeFailure) {
                    suppressNextDisconnect = true
                }
                launchInScope {
                    LogUtil.e(TAG, "LAN connection error: ${exception.message}")

                    if (isHandshakeFailure) {
                        // A failed direct endpoint must be visible to the SDK caller even when
                        // service discovery fallback is still allowed by performConnect().
                        // The next close callback is suppressed separately to avoid delivering
                        // a duplicate disconnect notification for this same failed handshake.
                        updateStatusSafely(InnerConnectionStatus.ERROR)
                        notifyConnectionError(
                            "Connection error: ${exception.message}",
                            InnerErrorCode.E241
                        )
                        LogUtil.d(TAG, "LAN handshake failed; notifying caller and allowing service discovery fallback")
                        return@launchInScope
                    }

                    // Safely update status
                    updateStatusSafely(InnerConnectionStatus.ERROR)

                    // Notify connection error: use base class's notifyConnectionError()
                    notifyConnectionError("Connection error: ${exception.message}", InnerErrorCode.E241)
                }
            }
        })

        // Set message listener
        connectionManager.setMessageListener(object : ConnectionManager.MessageListener {
            override fun onTextMessage(message: String) {
                LogUtil.d(TAG, "Text message received: $message")

                // Pass to data receiver (provided by BaseServiceKernel)
                dataReceiver?.invoke(message.toByteArray(Charsets.UTF_8))
            }

            override fun onBinaryMessage(data: ByteArray) {
                LogUtil.d(TAG, "Binary message received: ${data.size} bytes:$dataReceiver")

                // Pass to data receiver (provided by BaseServiceKernel)
                dataReceiver?.invoke(data)
            }
        })
    }

    // ==================== Service Discovery Functionality ====================

    /**
     * Detect that the target Tapro restarted its LAN server and force the stale socket closed.
     *
     * Tapro embeds a fresh timestamp in its mDNS instance name every time it registers, so a
     * restart shows up as: old instance lost -> new instance found at the *same* host:port.
     * That case is invisible to [handleServiceAddressChange] (the address did not change) and
     * invisible to the WebSocket layer (a peer that restarts without a graceful close leaves the
     * client socket half-open, so no close frame ever arrives). The result is a connection that
     * reports CONNECTED forever while every request silently disappears.
     *
     * Closing the socket here converts the situation into an ordinary disconnect, letting the
     * existing reconnect machinery re-establish the link against the restarted peer.
     *
     * @return true when a restart was detected and handled, false otherwise.
     */
    private fun handleServiceInstanceRestart(service: ServiceInfo): Boolean {
        val previous = currentService ?: return false

        if (!isPeerRestart(
                previousName = previous.name,
                previousHost = previous.host,
                previousPort = previous.port,
                newName = service.name,
                newHost = service.host,
                newPort = service.port,
                previousInstanceWasLost = previous.name == lostCurrentServiceName
            )
        ) {
            // Either the same instance, or a genuine address change that the regular
            // address-change path already handles.
            return false
        }

        LogUtil.w(
            TAG,
            "Target Tapro re-registered at the same address (${previous.name} -> ${service.name} " +
                    "at ${service.getAddress()}); treating existing link as stale"
        )

        // Adopt the new instance identity so subsequent lost/found events compare correctly.
        currentService = service
        lostCurrentServiceName = null
        rememberTargetService(service)

        if (!isWebSocketConnected()) {
            LogUtil.d(TAG, "No live WebSocket to invalidate after peer restart")
            return false
        }

        return try {
            // Not a user-initiated disconnect: the close must surface as a passive disconnect so
            // the SDK layer runs its auto-reconnect logic.
            isManualDisconnect = false
            connectionManager.invalidate("Peer re-registered mDNS service: ${service.name}")
            LogUtil.i(TAG, "Closed stale LAN socket after peer restart, awaiting reconnect")
            true
        } catch (e: Exception) {
            LogUtil.e(TAG, "Failed to close stale LAN socket after peer restart: ${e.message}")
            false
        }
    }

    /**
     * Common method to handle service address changes
     *
     * @param service New service information
     * @param oldHost Old host address
     * @param oldPort Old port number
     * @param logPrefix Log prefix (used to distinguish between onServiceFound and onServiceUpdated)
     * @return Boolean - true: need to reconnect, false: no need to reconnect or processing skipped
     */
    private fun handleServiceAddressChange(
        service: ServiceInfo,
        oldHost: String,
        oldPort: Int,
        logPrefix: String = "Service address change"
    ): Boolean {
        // Check if should skip service processing (already connected or connecting to same address)
        val shouldSkip = shouldSkipServiceProcessing(service)
        if (shouldSkip) {
            LogUtil.d(
                TAG,
                "$logPrefix but already connected/connecting to same address, ignoring: ${service.getAddress()}, " +
                        "currentService=${currentService?.getAddress()}, " +
                        "isWebSocketConnected=${isWebSocketConnected()}, " +
                        "currentStatus=${currentInnerConnectionStatus}"
            )
            return false
        }

        // Debounce check: avoid repeated triggers in short time
        val currentTime = System.currentTimeMillis()
        val timeSinceLastChange = currentTime - lastServiceAddressChangeTime
        if (timeSinceLastChange < SERVICE_ADDRESS_CHANGE_DEBOUNCE_MS) {
            LogUtil.d(
                TAG,
                "$logPrefix debounced, ignoring: ${service.getAddress()}, " +
                        "timeSinceLastChange=${timeSinceLastChange}ms < ${SERVICE_ADDRESS_CHANGE_DEBOUNCE_MS}ms"
            )
            return false
        }
        lastServiceAddressChangeTime = currentTime

        // Notify service address change, SDK layer will automatically handle reconnection decision and execution
        LogUtil.i(
            TAG,
            "Notifying service address changed: ${service.name}, " +
                    "old=$oldHost:$oldPort, " +
                    "new=${service.host}:${service.port}"
        )

        // Use persistent listener to notify service address change
        val listener = serviceAddressChangeListener
        val shouldReconnect = if (listener != null) {
            try {
                listener.onServiceAddressChanged(
                    service.name,
                    service.host,
                    service.port,
                    oldHost,
                    oldPort
                )
            } catch (e: Exception) {
                LogUtil.e(TAG, "Error in service address change listener: ${e.message}")
                false
            }
        } else {
            LogUtil.w(TAG, "No service address change listener set, cannot notify service address change")
            false
        }
        LogUtil.d(TAG, "Service address change notification result: $shouldReconnect")
        return shouldReconnect
    }

    /**
     * Stop service discovery
     */
    private fun stopServiceDiscovery() {
        serviceDiscoveryManager.setServiceNameFilter(null)
        serviceDiscoveryManager.stopServiceMonitoring()
        isServiceMonitoring = false
        LogUtil.d(TAG, "Service discovery stopped")
    }

    /**
     * Start service monitoring (updated version)
     * Monitor service changes, handle server IP/port changes, etc.
     */
    private fun startServiceMonitoring() {
        if (!shouldStartServiceDiscovery(isWebSocketConnected(), currentInnerConnectionStatus)) {
            LogUtil.d(TAG, "Skipping service monitoring while LAN is connected")
            stopServiceDiscovery()
            return
        }
        if (isServiceMonitoring) {
            LogUtil.d(TAG, "Service monitoring already started")
            return
        }

        try {
            LogUtil.d(TAG, "Starting service monitoring")

            val listener = object : ServiceDiscoveryManager.ServiceChangeListener {
                override fun onServiceFound(service: ServiceInfo) {
                    LogUtil.i(TAG, "New service found: ${service.name} at ${service.getAddress()}")
                    if (!isTargetService(service)) {
                        LogUtil.d(TAG, "Ignoring unrelated Tapro service: ${service.name}")
                        return
                    }
                    if (targetServiceSerial == null) {
                        // isTargetService only permits the actual connected endpoint while no
                        // serial is bound. Adopt its identity without restarting a healthy socket.
                        rememberTargetService(service)
                        currentService = service
                        lostCurrentServiceName = null
                        return
                    } else {
                        val serial = serviceSerial(service.name)
                        if (serial != null && serial != targetServiceSerial && isConnectedEndpoint(service)) {
                            // The user manually reconnected to a *different* Tapro (new ip/port that
                            // now advertises a new serial at the endpoint we are connected to).
                            // Adopt the new serial as the discovery identity so subsequent ip
                            // changes follow this device instead of the previously bound one.
                            LogUtil.i(
                                TAG,
                                "Connected endpoint advertises a new serial ($targetServiceSerial -> $serial); rebinding LAN discovery"
                            )
                            rememberTargetService(service)
                            currentService = service
                        }
                    }

                    // Tapro re-registers its mDNS service with a fresh instance name on restart.
                    // If the target device now advertises a *different* instance name at the same
                    // address we were connected to, the peer restarted and our socket is half-open:
                    // the local endpoint still reports ESTABLISHED, so no close callback will ever
                    // fire and the address-change path below would be skipped as "same address".
                    // Force the socket closed so the normal disconnect/reconnect flow can run.
                    if (handleServiceInstanceRestart(service)) {
                        return
                    }

                    // Use current service as old address
                    val addressChangeAccepted = handleServiceAddressChange(
                        service = service,
                        oldHost = currentService?.host ?: "",
                        oldPort = currentService?.port ?: -1,
                        logPrefix = "Service found"
                    )
                    if (addressChangeAccepted) {
                        currentService = service
                        lostCurrentServiceName = null
                        rememberTargetService(service)
                    }
                }

                override fun onServiceLost(service: ServiceInfo) {
                    if (!isTargetService(service)) {
                        LogUtil.d(TAG, "Ignoring lost event for unrelated Tapro service: ${service.name}")
                        return
                    }

                    LogUtil.w(TAG, "Service lost: ${service.name} at ${service.getAddress()}")

                    // A lost service is normally followed by the WebSocket close/error callback.
                    if (currentService != null && service.name == currentService?.name) {
                        lostCurrentServiceName = service.name
                        LogUtil.w(TAG, "Current connected service is lost, waiting for WebSocket disconnect")
                    }
                }

                override fun onServiceUpdated(oldService: ServiceInfo, newService: ServiceInfo) {
                    LogUtil.i(
                        TAG,
                        "Service updated: ${newService.name}, ${oldService.getAddress()} -> ${newService.getAddress()}"
                    )

                    // Check if address really changed
                    val addressChanged = oldService.host != newService.host || oldService.port != newService.port
                    if (!addressChanged) {
                        LogUtil.d(TAG, "Service updated but address unchanged, ignoring")
                        return
                    }
                    if (!isTargetService(newService)) {
                        LogUtil.d(TAG, "Ignoring address change for unrelated Tapro service: ${newService.name}")
                        return
                    }
                    rememberTargetService(newService)

                    // Use old service as old address
                    val addressChangeAccepted = handleServiceAddressChange(
                        service = newService,
                        oldHost = oldService.host,
                        oldPort = oldService.port,
                        logPrefix = "Service updated"
                    )
                    if (addressChangeAccepted) {
                        currentService = newService
                        lostCurrentServiceName = null
                    }
                }

                override fun onDiscoveryStarted(serviceType: String) {
                    LogUtil.d(TAG, "Service monitoring started for: $serviceType")
                    isServiceMonitoring = true
                }

                override fun onDiscoveryStopped(serviceType: String) {
                    LogUtil.d(TAG, "Service monitoring stopped for: $serviceType")
                    isServiceMonitoring = false
                }

                override fun onDiscoveryFailed(serviceType: String, errorCode: Int, error: String) {
                    LogUtil.e(TAG, "Service monitoring failed: $error")
                    isServiceMonitoring = false
                }
            }

            serviceDiscoveryManager.setServiceNameFilter { serviceName ->
                // Only resolve the terminal we are bound to. NsdManager allows a single in-flight
                // resolve, so resolving every Tapro on the subnet makes the calls we actually
                // need fail with FAILURE_ALREADY_ACTIVE (error 3).
                val target = targetServiceSerial
                target == null || serviceSerial(serviceName) == target
            }

            serviceDiscoveryManager.startServiceMonitoring(NSD_SERVICE_TYPE, listener)

        } catch (e: Exception) {
            LogUtil.e(TAG, "Failed to start service monitoring: ${e.message}")
        }
    }


    // ==================== Resource Management ====================

    /**
     * Clean up resources (updated version)
     *
     * Note: This method is used to clean up all states and resources, ensure state is clean before reuse
     */
    private fun cleanupResources() {
        // Clean up callbacks
        // Reset state variables
        currentUri = null
        currentService = null
        targetServiceSerial = null
        lostCurrentServiceName = null
        isServiceMonitoring = false
        isManualDisconnect = false
        lastServiceAddressChangeTime = 0
        currentOperation = null
        currentOperationId = null
        hasEstablishedConnection = false
        suppressNextDisconnect = false

        // Ensure all manager components are completely cleaned up
        try {
            stopServiceDiscovery()
        } catch (e: Exception) {
            LogUtil.e(TAG, "Error during cleanup: ${e.message}")
        }

        LogUtil.d(TAG, "Resources cleaned up")
    }

    // ==================== Override Base Class Methods (if needed) ====================

    override fun cleanupCommonResources() {
        // Execute own cleanup first
        cleanupResources()

        // Then call base class cleanup
        super.cleanupCommonResources()
    }

    // ==================== New Public Methods ====================

    /**
     * Get current operation status
     */
    fun getCurrentOperation(): String? = currentOperation

    /**
     * Get current operation ID
     */
    fun getCurrentOperationId(): String? = currentOperationId

    /**
     * Check if there's an operation in progress
     */
    fun hasOperationInProgress(): Boolean = currentOperation != null
}
