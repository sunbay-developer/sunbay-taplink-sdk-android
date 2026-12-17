package com.sunmi.tapro.taplink.sdk

import android.content.Context
import com.sunmi.tapro.taplink.sdk.api.TaplinkApi
import com.sunmi.tapro.taplink.sdk.callback.ConnectionListener
import com.sunmi.tapro.taplink.sdk.callback.PaymentCallback
import com.sunmi.tapro.taplink.sdk.callback.TerminalInfoCallback
import com.sunmi.tapro.taplink.sdk.config.ConnectionConfig
import com.sunmi.tapro.taplink.sdk.config.TaplinkConfig
import com.sunmi.tapro.taplink.sdk.enums.ConnectionStatus
import com.sunmi.tapro.taplink.sdk.impl.TaplinkApiImpl
import com.sunmi.tapro.taplink.sdk.model.request.PaymentRequest
import com.sunmi.tapro.taplink.sdk.model.request.QueryRequest
import kotlin.jvm.JvmStatic

/**
 * Taplink SDK main class
 *
 * Provides SDK basic functionality: initialization, connection management, version information, etc.
 * Main responsibilities:
 * - SDK initialization and configuration
 * - Connection management (connect, disconnect, status query)
 * - Version information management
 * - Device information management
 * - Provide TaplinkClient instance for transaction operations
 *
 * Recommended usage:
 * ```kotlin
 * // 1. Initialize SDK
 * val config = TaplinkConfig.create(appId, secretKey)
 * TaplinkSDK.init(context, config)
 * 
 * // 2. Establish connection
 * TaplinkSDK.connect(connectionConfig) { connected ->
 *     if (connected) {
 *         // 3. Get client for transactions
 *         val client = TaplinkSDK.getClient()
 *         client.quickSale(
 *             totalAmount = BigDecimal("10.00"),
 *             orderId = "ORDER001",
 *             callback = paymentCallback
 *         )
 *     }
 * }
 * 
 * // 4. Disconnect
 * TaplinkSDK.disconnect()
 * ```
 * 
 * Responsibility division:
 * - **TaplinkSDK**: Initialization, connection, disconnect, status management, version information
 * - **TaplinkClient**: Focus on transaction operations (sale, refund, void, etc.)
 *
 * @author Tapro Team
 * @since 2025-01-XX
 */
class TaplinkSDK private constructor() : TaplinkApi {

    /**
     * Internal proxy class, implements specific interface functionality
     */
    private val apiImpl: TaplinkApiImpl = TaplinkApiImpl()
    
    /**
     * TaplinkClient instance (lazy loaded)
     */
    private val clientInstance: TaplinkClient by lazy { TaplinkClient(apiImpl) }

    companion object {
        @Volatile
        private var INSTANCE: TaplinkSDK? = null

        /**
         * Get TaplinkSDK singleton instance
         *
         * @return TaplinkSDK Singleton instance
         */
        @JvmStatic
        fun getInstance(): TaplinkSDK {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: TaplinkSDK().also { INSTANCE = it }
            }
        }

        // ==================== Initialization Functions ====================

        /**
         * Check whether the SDK has been initialized.
         *
         * Use this to guard calls to [connect] or [getClient] before [init] has been called.
         *
         * @return true if [init] has already been called
         */
        @JvmStatic
        @JvmName("isSDKInitialized")
        fun isInitialized(): Boolean {
            return getInstance().isInitialized()
        }

        /**
         * Initialize SDK
         *
         * Initialize Taplink SDK, configure application information and connection parameters. Must be called before using other interfaces.
         *
         * @param context Application or Activity context
         * @param config SDK configuration object
         */
        @JvmStatic
        @JvmName("initSDK")
        fun init(context: Context, config: TaplinkConfig) {
            getInstance().init(context, config)
        }

        // ==================== Connection Management Functions ====================

        /**
         * Establish connection
         *
         * Supports all connection modes:
         * - App-to-app mode: Use empty config, SDK auto-detects
         * - Cable mode: Use empty config for auto-detection, or specify protocol type
         * - LAN mode: Specify IP and port (first time), or use empty config (subsequent auto-connect)
         *
         * @param config Connection configuration object (can be null, uses default config)
         * @param listener Connection listener
         */
        @JvmStatic
        @JvmName("connectSDK")
        fun connect(config: ConnectionConfig?, listener: ConnectionListener) {
            getInstance().connect(config, listener)
        }

        /**
         * Returns the current connection status.
         *
         * More granular than [isConnected]: distinguishes CONNECTING, CONNECTED,
         * WAIT_CONNECTING, DISCONNECTED, and ERROR states.
         *
         * @return [ConnectionStatus] current status
         */
        @JvmStatic
        @JvmName("getSDKConnectionStatus")
        fun getConnectionStatus(): ConnectionStatus {
            return getInstance().getConnectionStatus()
        }

        /**
         * Disconnect
         *
         * Disconnect from payment terminal, release resources.
         */
        @JvmStatic
        @JvmName("disconnectSDK")
        fun disconnect() {
            getInstance().disconnect()
        }

        /**
         * Auto-discover LAN Taplink services and connect to the first available.
         *
         * @param listener Connection result callback
         * @see TaplinkApi.autoDiscoverAndConnect
         */
        @JvmStatic
        @JvmName("autoDiscoverAndConnectSDK")
        fun autoDiscoverAndConnect(listener: ConnectionListener) {
            getInstance().autoDiscoverAndConnect(listener)
        }

        /**
         * Discover LAN Taplink services (mDNS) without connecting.
         *
         * @param listener Discovery result callback
         * @see TaplinkApi.discoverLanServices
         */
        @JvmStatic
        @JvmName("discoverLanServicesSDK")
        fun discoverLanServices(listener: com.sunmi.tapro.taplink.sdk.callback.DiscoveryListener) {
            getInstance().discoverLanServices(listener)
        }

        /**
         * Launch QR scanner and connect using scanned Taplink QR code.
         *
         * @param listener Connection result callback
         * @see TaplinkApi.scanAndConnect
         */
        @JvmStatic
        @JvmName("scanAndConnectSDK")
        fun scanAndConnect(listener: ConnectionListener) {
            getInstance().scanAndConnect(listener)
        }

        /**
         * Launch QR scanner and return the scanned lan:// host/port without connecting.
         *
         * @param listener Scan result callback (single-element list on success)
         * @see TaplinkApi.scanLanQrCode
         */
        @JvmStatic
        @JvmName("scanLanQrCodeSDK")
        fun scanLanQrCode(listener: com.sunmi.tapro.taplink.sdk.callback.DiscoveryListener) {
            getInstance().scanLanQrCode(listener)
        }

        /**
         * Check connection status
         *
         * @return true if connected, false otherwise
         */
        @JvmStatic
        @JvmName("isSDKConnected")
        fun isConnected(): Boolean {
            return getInstance().isConnected()
        }

        /**
         * Set connection status listener
         *
         * Set connection status listener to monitor connection status changes, reconnection events, etc. in real-time.
         *
         * @param listener Connection status listener, null means remove listener
         */
        @JvmStatic
        @JvmName("setSDKConnectionListener")
        fun setConnectionListener(listener: ConnectionListener?) {
            getInstance().setConnectionListener(listener)
        }

        /**
         * Remove connection status listener
         *
         * Remove previously set connection status listener.
         */
        @JvmStatic
        @JvmName("removeSDKConnectionListener")
        fun removeConnectionListener() {
            getInstance().removeConnectionListener()
        }

        // ==================== Device and Version Information ====================

        /**
         * Get connected device ID
         *
         * @return String Device ID, returns null if not connected
         */
        @JvmStatic
        @JvmName("getSDKConnectedDeviceId")
        fun getConnectedDeviceId(): String? {
            return getInstance().getConnectedDeviceId()
        }

        /**
         * Get connection mode
         *
         * @return ConnectionMode Current connection mode, returns null if not connected
         */
        @JvmStatic
        @JvmName("getSDKConnectionMode")
        fun getConnectionMode(): String? {
            return getInstance().getConnectionMode()
        }

        /**
         * Get Tapro version number
         *
         * Returns the Tapro version of the connected payment terminal.
         *
         * **Note:** This value is `null` or `"unknown"` immediately after [connect] fires
         * [ConnectionListener.onConnected]. The real version is populated by Tapro during
         * INIT, which happens on the first transaction. Call this method after the first
         * transaction completes to get the actual version string.
         *
         * @return String Tapro version number, or null/`"unknown"` if not yet available
         */
        @JvmStatic
        @JvmName("getSDKTaproVersion")
        fun getTaproVersion(): String? {
            return getInstance().getTaproVersion()
        }

        /**
         * Get SDK version
         *
         * @return String SDK version number, format: x.y.z
         */
        @JvmStatic
        @JvmName("getSDKVersion")
        fun getVersion(): String {
            return getInstance().getVersion()
        }

        /**
         * Clear cached device information
         *
         * Clear locally cached device connection information, need to re-pair on next connection.
         */
        @JvmStatic
        @JvmName("clearSDKDeviceCache")
        fun clearDeviceCache() {
            getInstance().clearDeviceCache()
        }

        /**
         * Get last used connection configuration.
         *
         * Returns the configuration used for the most recent successful connection,
         * or null if no connection has been established yet.
         *
         * @return [ConnectionConfig] or null
         */
        @JvmStatic
        @JvmName("getSDKConnectionConfig")
        fun getConnectionConfig(): ConnectionConfig? {
            return getInstance().getConnectionConfig()
        }

        // ==================== Get Transaction Client ====================

        /**
         * Get TaplinkClient instance
         * 
         * Used to execute transaction operations, need to establish connection first
         *
         * @return TaplinkClient Transaction client instance
         */
        @JvmStatic
        fun getClient(): TaplinkClient {
            return getInstance().clientInstance
        }

        // ==================== Headless Mode APIs ====================

        /**
         * Cancel the current in-progress transaction.
         *
         * Only effective when the transaction is in a cancelable stage.
         * In Headless mode, use this when you need to abort a transaction
         * that hasn't reached the online processing stage yet.
         *
         * @param transactionRequestId The ID of the transaction to cancel (optional)
         * @param callback Callback to receive the cancellation result
         */
        @JvmStatic
        @JvmName("cancelSDKTransaction")
        fun cancelTransaction(transactionRequestId: String? = null, callback: PaymentCallback) {
            getInstance().cancelTransaction(transactionRequestId, callback)
        }

        /**
         * Query the current transaction status.
         *
         * Used for crash recovery — when the POS app restarts,
         * call this to check if a transaction is still in progress.
         *
         * @param transactionRequestId The transaction request ID to query
         * @param callback Callback to receive the status
         */
        @JvmStatic
        @JvmName("querySDKTransactionStatus")
        fun queryTransactionStatus(transactionRequestId: String, callback: PaymentCallback) {
            getInstance().queryTransactionStatus(transactionRequestId, callback)
        }

        /**
         * Switch the current Headless transaction to manual card entry.
         *
         * This API sends a dedicated control request and is only effective when
         * the current in-progress transaction is at WAITING_CARD stage.
         *
         * @param transactionRequestId The transaction request ID to switch (optional)
         * @param callback Callback to receive the switch result
         */
        @JvmStatic
        @JvmName("switchSDKToManualEntry")
        fun switchToManualEntry(transactionRequestId: String? = null, callback: PaymentCallback) {
            getInstance().switchToManualEntry(transactionRequestId, callback)
        }

        /**
         * Open Tapro USB secondary-screen player application.
         *
         * POS applications should call this before showing Android Presentation content
         * on the secondary display.
         *
         * @param callback Callback to receive control result
         */
        @JvmStatic
        @JvmName("openSDKUsbScreenPlayer")
        fun openUsbScreenPlayer(callback: PaymentCallback) {
            getInstance().openUsbScreenPlayer(callback)
        }

        /**
         * Get the merchant and terminal information for the currently connected Tapro device.
         *
         * Read-only control action — queries only the currently connected Tapro device,
         * not a cloud merchant lookup and not a terminal-list query.
         *
         * @param callback Callback to receive the terminal info result
         */
        @JvmStatic
        @JvmName("getSDKTerminalInfo")
        fun getTerminalInfo(callback: TerminalInfoCallback) {
            getInstance().getTerminalInfo(callback)
        }

        @JvmStatic
        @JvmName("openSDKUsbScreenPlayer")
        internal fun openUsbScreenPlayer(terminalSn: String, callback: PaymentCallback) {
            getInstance().openUsbScreenPlayer(terminalSn, callback)
        }

        @JvmStatic
        @JvmName("getSDKTerminalInfo")
        internal fun getTerminalInfo(terminalSn: String, callback: TerminalInfoCallback) {
            getInstance().getTerminalInfo(terminalSn, callback)
        }




        // ==================== Backward Compatible Interfaces (Deprecated) ====================

        /**
         * Execute transaction asynchronously (recommended)
         *
         * @deprecated Recommend using specific transaction methods of TaplinkSDK.getClient() instead
         */
        @Deprecated(
            message = "Recommend using specific transaction methods of TaplinkSDK.getClient() instead",
            replaceWith = ReplaceWith("TaplinkSDK.getClient().sale() or other specific transaction methods")
        )
        @JvmStatic
        @JvmName("executeSDK")
        fun execute(request: PaymentRequest, callback: PaymentCallback) {
            getInstance().execute(request, callback)
        }

        /**
         * Query transaction status asynchronously
         *
         * @deprecated Recommend using TaplinkSDK.getClient().query() instead
         */
        @Deprecated(
            message = "Recommend using TaplinkSDK.getClient().query() instead",
            replaceWith = ReplaceWith("TaplinkSDK.getClient().query(request, callback)")
        )
        @JvmStatic
        @JvmName("querySDK")
        fun query(request: QueryRequest, callback: PaymentCallback) {
            getInstance().query(request, callback)
        }
    }

    // ==================== Initialization Functions (Instance Methods) ====================

    override fun isInitialized(): Boolean = apiImpl.isInitialized()

    override fun init(context: Context, config: TaplinkConfig) {
        apiImpl.init(context, config)
    }

    // ==================== Connection Management Functions (Instance Methods) ====================

    override fun connect(config: ConnectionConfig?, listener: ConnectionListener) {
        apiImpl.connect(config, listener)
    }

    override fun disconnect() {
        apiImpl.disconnect()
    }

    override fun getConnectionStatus(): ConnectionStatus = apiImpl.getConnectionStatus()

    override fun isConnected(): Boolean {
        return apiImpl.isConnected()
    }

    override fun setConnectionListener(listener: ConnectionListener?) {
        apiImpl.setConnectionListener(listener)
    }

    override fun removeConnectionListener() {
        apiImpl.removeConnectionListener()
    }

    override fun autoDiscoverAndConnect(listener: ConnectionListener) {
        apiImpl.autoDiscoverAndConnect(listener)
    }

    override fun discoverLanServices(listener: com.sunmi.tapro.taplink.sdk.callback.DiscoveryListener) {
        apiImpl.discoverLanServices(listener)
    }

    override fun scanAndConnect(listener: ConnectionListener) {
        apiImpl.scanAndConnect(listener)
    }

    override fun scanLanQrCode(listener: com.sunmi.tapro.taplink.sdk.callback.DiscoveryListener) {
        apiImpl.scanLanQrCode(listener)
    }

    // ==================== Device and Version Information (Instance Methods) ====================

    override fun getConnectedDeviceId(): String? {
        return apiImpl.getConnectedDeviceId()
    }

    override fun getConnectionMode(): String? {
        return apiImpl.getConnectionMode()
    }

    override fun getTaproVersion(): String? {
        return apiImpl.getTaproVersion()
    }

    override fun getVersion(): String {
        return apiImpl.getVersion()
    }

    override fun clearDeviceCache() {
        apiImpl.clearDeviceCache()
    }

    override fun getConnectionConfig(): ConnectionConfig? {
        return apiImpl.getConnectionConfig()
    }

    // ==================== Headless Mode APIs (Instance Methods) ====================

    override fun cancelTransaction(transactionRequestId: String?, callback: PaymentCallback) {
        apiImpl.cancelTransaction(transactionRequestId, callback)
    }

    override fun queryTransactionStatus(transactionRequestId: String, callback: PaymentCallback) {
        apiImpl.queryTransactionStatus(transactionRequestId, callback)
    }

    override fun switchToManualEntry(transactionRequestId: String?, callback: PaymentCallback) {
        apiImpl.switchToManualEntry(transactionRequestId, callback)
    }

    override fun openUsbScreenPlayer(callback: PaymentCallback) {
        apiImpl.openUsbScreenPlayer(callback)
    }

    override fun getTerminalInfo(callback: TerminalInfoCallback) {
        apiImpl.getTerminalInfo(callback)
    }



    // ==================== Backward Compatible Interfaces (Instance Methods, Deprecated) ====================

    override fun execute(request: PaymentRequest, callback: PaymentCallback) {
        apiImpl.execute(request, callback)
    }

    override fun query(request: QueryRequest, callback: PaymentCallback) {
        apiImpl.query(request, callback)
    }

    internal fun getConnectedTerminals(listener: com.sunmi.tapro.taplink.sdk.callback.ConnectedTerminalsListener) = apiImpl.getConnectedTerminals(listener)
    internal fun getConnectionStatus(terminalSn: String): ConnectionStatus = apiImpl.getConnectionStatus(terminalSn)
    internal fun isConnected(terminalSn: String): Boolean = apiImpl.isConnected(terminalSn)
    internal fun getConnectedDeviceId(terminalSn: String): String? = apiImpl.getConnectedDeviceId(terminalSn)
    internal fun getConnectionMode(terminalSn: String): String? = apiImpl.getConnectionMode(terminalSn)
    internal fun getTaproVersion(terminalSn: String): String? = apiImpl.getTaproVersion(terminalSn)
    internal fun getConnectionConfig(terminalSn: String): ConnectionConfig? = apiImpl.getConnectionConfig(terminalSn)
    internal fun disconnect(terminalSn: String) = apiImpl.disconnect(terminalSn)
    internal fun clearDeviceCache(terminalSn: String) = apiImpl.clearDeviceCache(terminalSn)
    internal fun addTerminalConnectionListener(listener: com.sunmi.tapro.taplink.sdk.callback.TerminalConnectionListener) = apiImpl.addTerminalConnectionListener(listener)
    internal fun removeTerminalConnectionListener(listener: com.sunmi.tapro.taplink.sdk.callback.TerminalConnectionListener) = apiImpl.removeTerminalConnectionListener(listener)
    internal fun cancelTransaction(terminalSn: String, transactionRequestId: String?, callback: PaymentCallback) = apiImpl.cancelTransaction(terminalSn, transactionRequestId, callback)
    internal fun switchToManualEntry(terminalSn: String, transactionRequestId: String?, callback: PaymentCallback) = apiImpl.switchToManualEntry(terminalSn, transactionRequestId, callback)
    internal fun queryTransactionStatus(terminalSn: String, transactionRequestId: String, callback: PaymentCallback) = apiImpl.queryTransactionStatus(terminalSn, transactionRequestId, callback)
    internal fun openUsbScreenPlayer(terminalSn: String, callback: PaymentCallback) = apiImpl.openUsbScreenPlayer(terminalSn, callback)
    internal fun getTerminalInfo(terminalSn: String, callback: TerminalInfoCallback) = apiImpl.getTerminalInfo(terminalSn, callback)
}
