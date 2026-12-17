package com.sunmi.tapro.taplink.sdk.impl

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import android.content.Context
import com.sunmi.tapro.taplink.communication.TaplinkServiceKernel
import com.sunmi.tapro.taplink.sdk.manager.SessionServiceKernelAccess
import com.sunmi.tapro.taplink.communication.util.LogUtil
import com.sunmi.tapro.taplink.sdk.callback.SafResultCallback
import com.sunmi.tapro.taplink.sdk.config.ConnectionConfig
import com.sunmi.tapro.taplink.sdk.config.TaplinkConfig
import com.sunmi.tapro.taplink.sdk.manager.ConnectionManager
import com.sunmi.tapro.taplink.sdk.manager.PaymentManager

/**
 * Owns the cooperating managers for one terminal connection.
 *
 * The initial migration keeps the existing single-terminal entry points and lifecycle order.
 * Configuration is already frozen by the API before constructing this session (SPEC-CONFIG-001).
 * Transport-specific implementations remain behind the connection manager.
 */
internal class TerminalSession(
    context: Context,
    config: TaplinkConfig,
    safResultCallback: SafResultCallback?,
    val transport: TaplinkServiceKernel = TaplinkServiceKernel.createSession(context),
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
) {
    // Identifies the registered session even after a manual disconnect clears retry settings.
    @Volatile var verifiedConnectionConfig: ConnectionConfig? = null

    val connectionManager = ConnectionManager(config, context, SessionServiceKernelAccess(transport), scope)
    val responseProcessor = ResponseProcessor()
    val paymentManager = PaymentManager(config, connectionManager, responseProcessor, context)

    fun hasProtectedWork() = connectionManager.isTerminalRecovering() ||
        paymentManager.isTerminalTransactionBusy() || paymentManager.hasInFlightTransactions()

    init {
        safResultCallback?.let(paymentManager::registerSafResultCallback)
        connectionManager.setPaymentManager(paymentManager)
    }

    /** Preserves D21: disconnect, clear request callbacks, then remove the connection listener. */
    fun clearForReinitialization() {
        try {
            connectionManager.disconnect()
        } catch (e: Exception) {
            LogUtil.e("TaplinkApiImpl", "Error disconnecting previous connection during re-init: ${e.message}")
        }
        try {
            paymentManager.clearAllCallbacks()
        } catch (e: Exception) {
            LogUtil.e("TaplinkApiImpl", "Error clearing previous callbacks during re-init: ${e.message}")
        }
        connectionManager.removeConnectionListener()
    }
}
