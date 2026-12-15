package com.sunmi.tapro.taplink.communication.local.kernel

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.sunmi.tapro.taplink.communication.TaplinkServiceKernel
import com.sunmi.tapro.taplink.communication.enums.InnerConnectionStatus
import com.sunmi.tapro.taplink.communication.interfaces.AsyncServiceKernel
import com.sunmi.tapro.taplink.communication.interfaces.ConnectionCallback
import com.sunmi.tapro.taplink.communication.interfaces.InnerCallback
import com.sunmi.tapro.taplink.communication.local.ITransaction
import com.sunmi.tapro.taplink.communication.local.ITransactionCallback
import com.sunmi.tapro.taplink.communication.enums.InnerErrorCode
import com.sunmi.tapro.taplink.communication.util.LogUtil
import com.sunmi.tapro.taplink.communication.protocol.ProtocolParseResult
import org.json.JSONObject

/**
 * Local service kernel class
 *
 * Provides local communication functionality, implements IServiceKernel interface
 * Supports starting and binding services via action and packageName
 *
 * @param appId Application ID
 * @param appSecretKey Application secret key
 * @param taproAppWidthRatio Width ratio for Tapro application (0.0 to 1.0, optional)
 *
 * @author Tapro Team
 * @since 2025-01-01
 */
class LocalServiceKernel private constructor(
    appId: String,
    appSecretKey: String,
    private val taproAppWidthRatio: Float?,
    private val contextProvider: () -> Context?
) : AsyncServiceKernel(appId, appSecretKey) {

    constructor(appId: String, appSecretKey: String, taproAppWidthRatio: Float? = null) :
        this(appId, appSecretKey, taproAppWidthRatio, { TaplinkServiceKernel.getInstance()?.getContext() })

    constructor(appId: String, appSecretKey: String, taproAppWidthRatio: Float?, context: Context) :
        this(appId, appSecretKey, taproAppWidthRatio, { context.applicationContext })

    companion object {
        private const val TAG = "LocalServiceKernel"
        
        // Intent extra keys
        private const val EXTRA_APP_ID = "app_id"
        private const val EXTRA_SECRET_KEY = "secret_key"
        private const val EXTRA_TAPRO_APP_WIDTH_RATIO = "tapro_app_width_ratio"
    }

    override fun getTag(): String = TAG

    /**
     * Currently connected service Intent
     */
    private var currentIntent: Intent? = null

    /**
     * Service connection object
     */
    private var serviceConnection: ServiceConnection? = null

    /**
     * Service binding status
     */
    private var isServiceBound: Boolean = false

    /**
     * Whether service was started (for Android 14+ compatibility)
     */
    private var isServiceStarted: Boolean = false

    /**
     * ITransaction interface instance
     */
    private var iTransaction: ITransaction? = null

    /**
     * SPEC-ESTABLISHED-RECOVERY-001 R8: the bound package name is the local-AIDL terminal anchor.
     * Recovery only rebinds the SAME package/component; process death restores the response channel
     * only (never "resumable execution").
     */
    @Volatile
    private var boundPackageName: String? = null

    // ==================== AsyncServiceKernel Abstract Method Implementation ====================

    override fun getServiceType(): String = "Local Service"

    override fun getExpectedProtocolType(): String = "local protocol"

    override fun isValidProtocolType(parseResult: ProtocolParseResult): Boolean {
        return parseResult is ProtocolParseResult.LocalProtocol
    }

    override fun performConnect(parseResult: ProtocolParseResult, connectionCallback: ConnectionCallback) {
        // Cancel old connection task to avoid concurrent connections
        connectJob?.cancel()
        connectJob = launchInScope {
            val localProtocol = parseResult as ProtocolParseResult.LocalProtocol
            val packageName = localProtocol.packageName
            val action = localProtocol.action

            LogUtil.d(TAG, "Connecting to package: $packageName, action: $action")

            val context = contextProvider()
            if (context == null) {
                LogUtil.e(TAG, "Application context is null")
                notifyConnectionError("Application context is null", InnerErrorCode.E201)
                return@launchInScope
            }

            // Create Intent
            val intent = Intent(action)
            intent.setPackage(packageName)
            intent.putExtra(EXTRA_APP_ID, appId)
            intent.putExtra(EXTRA_SECRET_KEY, appSecretKey)
            
            // Add taproAppWidthRatio if provided (0.0 to 1.0)
            taproAppWidthRatio?.let {
                intent.putExtra(EXTRA_TAPRO_APP_WIDTH_RATIO, it)
            }


            // Check if target application is installed
            try {
                context.packageManager.getPackageInfo(packageName, 0)
            } catch (e: Exception) {
                LogUtil.e(TAG, "Target app not installed: ${e.message}")
                notifyConnectionError("packageName=$packageName", InnerErrorCode.E231)
                return@launchInScope
            }

            // Check if service exists
            val resolveInfoList = context.packageManager.queryIntentServices(intent, 0)

            val matchService = resolveInfoList.find {
                it.serviceInfo.packageName == packageName
            }

            if (matchService == null) {
                LogUtil.e(TAG, "No matching service found for package: $packageName, action: $action")
                notifyConnectionError(
                    "Service not found packageName=$packageName, action=$action",
                    InnerErrorCode.E231
                )
                return@launchInScope
            }


            // Save current Intent
            currentIntent = intent
            // R8: record the bound package as the recovery identity anchor.
            boundPackageName = packageName

            // Create service connection
            serviceConnection = createServiceConnection(connectionCallback)

            // Android 14+ compatibility: start service first, then bind
            try {
                val bindFlags = Context.BIND_AUTO_CREATE or
                        Context.BIND_IMPORTANT or
                        Context.BIND_ABOVE_CLIENT

                val bindResult = context.bindService(intent, serviceConnection!!, bindFlags)
                if (!bindResult) {
                    LogUtil.e(TAG, "bindService failed")
                    notifyConnectionError("Bind service result false", InnerErrorCode.E232)
                }
            } catch (e: Exception) {
                LogUtil.e(TAG, "Exception during bindService: ${e.message}")
                notifyConnectionError("${e.message}", InnerErrorCode.E232)
            }
        }
    }

    override suspend fun performSendData(traceId: String, data: ByteArray, callback: InnerCallback?) {
        if (iTransaction == null) {
            LogUtil.e(TAG, "ITransaction is null, cannot send data")
            callback?.onError(InnerErrorCode.E304.code, InnerErrorCode.E304.description)
            return
        }

        // Convert ByteArray to String (assume UTF-8 encoding)
        val requestData = String(data, Charsets.UTF_8)

        // Capture the request receive route: disconnect/rebind must not redirect an old Binder reply.
        val requestReceiver = dataReceiver

        // Create callback object
        // Note: Don't directly call the passed callback, instead pass response through dataReceiver
        // This allows unified callback invocation and removal management in TaplinkApiImpl
        val transactionCallback = object : ITransactionCallback.Stub() {
            override fun callback(responseData: String?) {
                val response = responseData ?: "SUCCESS"
                LogUtil.d(TAG, "==========LocalSrviceKernel:$response")

//                callback?.onResponse(response)
//                // Pass response through dataReceiver (for TaplinkApiImpl use)
//                // This allows unified callback invocation and removal management through processReceivedResponse
                requestReceiver?.invoke(response.toByteArray(Charsets.UTF_8))
            }

            override fun onError(code: String?, msg: String?) {
                // Build error response JSON containing traceId so TaplinkApiImpl can match callback
                val errorCode = code ?: "UNKNOWN_ERROR"
                val errorMsg = msg ?: "Unknown error"
                val errorResponse = try {
                    val escapedMsg = JSONObject.quote(errorMsg)
                    """{"traceId":"$traceId","eventCode":"ERROR","errorCode":"$errorCode","eventMsg":$escapedMsg}"""
                } catch (e: Exception) {
                    "ERROR: $errorCode - $errorMsg"
                }

//                callback?.onError(errorCode, errorResponse)

                // Error information also passed through dataReceiver
                requestReceiver?.invoke(errorResponse.toByteArray(Charsets.UTF_8))
            }
        }

        // Call ITransaction's onTransaction method (asynchronous)
        iTransaction?.onTransaction(requestData, transactionCallback)
    }

    override fun performDisconnect() {
        val context = contextProvider()
        // Unbind service
        if (isServiceBound && serviceConnection != null && context != null) {
            try {
                context.unbindService(serviceConnection!!)
            } catch (e: Exception) {
                LogUtil.e(TAG, "Failed to unbind service: ${e.message}")
            }
            isServiceBound = false
        }

        // If service was started via startService, need to stop service
        if (isServiceStarted && currentIntent != null && context != null) {
            try {
                context.stopService(currentIntent)
            } catch (e: Exception) {
                LogUtil.e(TAG, "Failed to stop service: ${e.message}")
            }
            isServiceStarted = false
        }

        // Clean up resources
        serviceConnection = null
        currentIntent = null
        iTransaction = null
    }

    /**
     * Create service connection object
     *
     * @param connectionCallback Connection callback
     * @return ServiceConnection Service connection object
     */
    private fun createServiceConnection(connectionCallback: ConnectionCallback): ServiceConnection {
        return object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                LogUtil.d(TAG, "Service connected: $name")
                isServiceBound = true

                if (binder != null) {
                    try {
                        iTransaction = ITransaction.Stub.asInterface(binder)
                        if (iTransaction != null) {
                            try {
                                val extraInfos = iTransaction!!.getExtraInfos()
                                notifyConnectionSuccess(extraInfos)
                            } catch (e: Exception) {
                                LogUtil.e(TAG, "Failed to get extra infos: ${e.message}")
                                notifyConnectionSuccess(mutableMapOf())
                            }
                        } else {
                            LogUtil.e(TAG, "Failed to convert binder to ITransaction")
                            notifyConnectionError("Failed to convert binder to ITransaction", InnerErrorCode.E232)
                        }
                    } catch (e: Exception) {
                        LogUtil.e(TAG, "Exception while converting binder: ${e.message}")
                        notifyConnectionError("Exception while converting binder: ${e.message}", InnerErrorCode.E232)
                    }
                } else {
                    LogUtil.e(TAG, "Service binder is null")
                    notifyConnectionError("Service binder is null", InnerErrorCode.E232)
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                LogUtil.w(TAG, "Service disconnected: $name (process crashed)")
                safeUnbind()
                isServiceBound = false
                iTransaction = null

                updateStatus(InnerConnectionStatus.DISCONNECTED)
                val packageName = name?.packageName ?: "unknown"
                val errorMessage = "Target application crashed: $packageName. " +
                        "The service disconnected unexpectedly, which usually means the service process crashed or was killed."
                notifyConnectionDisconnected(InnerErrorCode.E213.code, errorMessage)
            }

            override fun onBindingDied(name: ComponentName?) {
                LogUtil.w(TAG, "Service binding died: $name (target process crashed)")
                safeUnbind()
                isServiceBound = false
                iTransaction = null

                updateStatus(InnerConnectionStatus.ERROR)
                val packageName = name?.packageName ?: "unknown"
                val errorMessage = "Target application crashed: $packageName. " +
                        "The service binding died, which usually means the target process crashed during or after binding. " +
                        "Common causes: service crashed in onCreate()/onBind(), process killed by system, or AIDL interface mismatch."
                notifyConnectionDisconnected(InnerErrorCode.E213.code, errorMessage)
            }

            override fun onNullBinding(name: ComponentName?) {
                LogUtil.e(TAG, "Service null binding: $name")
                isServiceBound = false
                iTransaction = null

                updateStatus(InnerConnectionStatus.ERROR)
                notifyConnectionError("Service returned null binding", InnerErrorCode.E213)
            }
        }
    }

    private fun safeUnbind() {
        try {
            contextProvider()?.unbindService(serviceConnection!!)
        } catch (_: IllegalArgumentException) {
            // already unbound / not registered
        } catch (_: Exception) {
        }
    }

    // SPEC-ESTABLISHED-RECOVERY-001 R8/R14 — Local AIDL recovery identity + non-interactive prerequisite.

    /** The bound package name is the local-AIDL terminal anchor; null => fail closed (R8). */
    override fun captureTerminalIdentity():
        com.sunmi.tapro.taplink.communication.interfaces.recovery.TerminalIdentity? {
        val pkg = boundPackageName
        return if (pkg.isNullOrBlank()) null
        else com.sunmi.tapro.taplink.communication.interfaces.recovery.TerminalIdentity(pkg)
    }

    /** Recovery only rebinds the SAME package/component; a different/absent target fails closed (R8). */
    override suspend fun validateRecoveredIdentity(
        expected: com.sunmi.tapro.taplink.communication.interfaces.recovery.TerminalIdentity
    ): Boolean {
        if (!expected.isReliable) return false
        val current = boundPackageName
        return !current.isNullOrBlank() && current == expected.anchor
    }

    /**
     * Non-interactive prerequisite (R14): local AIDL needs no USB permission. Recovery is possible
     * only if a bound package/target is still available; otherwise the prerequisite is Denied.
     */
    override fun evaluateRecoveryPrerequisite():
        com.sunmi.tapro.taplink.communication.interfaces.recovery.RecoveryPrereqResult {
        val pkg = boundPackageName
            ?: return com.sunmi.tapro.taplink.communication.interfaces.recovery.RecoveryPrereqResult.Denied(
                "No bound AIDL target for recovery"
            )
        val context = contextProvider()
            ?: return com.sunmi.tapro.taplink.communication.interfaces.recovery.RecoveryPrereqResult.Denied(
                "No application context for recovery"
            )
        return try {
            context.packageManager.getPackageInfo(pkg, 0)
            com.sunmi.tapro.taplink.communication.interfaces.recovery.RecoveryPrereqResult.Available
        } catch (e: Exception) {
            com.sunmi.tapro.taplink.communication.interfaces.recovery.RecoveryPrereqResult.Denied(
                "AIDL target not available: ${e.message}"
            )
        }
    }
}
