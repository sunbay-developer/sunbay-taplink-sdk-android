package com.sunmi.tapro.taplink.sdk.core

import com.sunmi.tapro.taplink.communication.util.LogUtil
import com.sunmi.tapro.taplink.sdk.callback.ConnectionListener
import com.sunmi.tapro.taplink.sdk.callback.TerminalConnectionListener
import com.sunmi.tapro.taplink.sdk.error.ConnectionError
import com.sunmi.tapro.taplink.sdk.model.TerminalConnectionEvent
import com.sunmi.tapro.taplink.sdk.model.TerminalConnectionEventType
import com.sunmi.tapro.taplink.sdk.util.SdkLogFormat
import java.util.concurrent.Executor

/** Receives outcomes from the owning serial state sequence; executor must enqueue asynchronously. */
internal class TerminalConnectionEvents(private val executor: Executor) {
    private companion object {
        const val TAG = "TerminalConnectionEvents"
    }
    private class Registration<T>(val listener: T, var active: Boolean = true)

    private val lock = Any()
    private val registrations = mutableListOf<Registration<TerminalConnectionListener>>()
    private var legacy: Registration<ConnectionListener>? = null
    private var generation = 0L

    fun add(listener: TerminalConnectionListener) = synchronized(lock) {
        if (registrations.none { it.listener === listener }) registrations.add(Registration(listener))
        Unit
    }

    fun remove(listener: TerminalConnectionListener) = synchronized(lock) {
        registrations.firstOrNull { it.listener === listener }?.let {
            it.active = false
            registrations.remove(it)
        }
        Unit
    }

    fun setLegacy(listener: ConnectionListener?) = synchronized(lock) {
        if (legacy?.listener === listener) return@synchronized
        legacy?.active = false
        legacy = listener?.let { Registration(it) }
    }

    fun clear() = synchronized(lock) {
        generation++
        registrations.forEach { it.active = false }
        registrations.clear()
        legacy?.active = false
        legacy = null
    }

    /** The caller invokes this in the same serial sequence which changes the default terminal. */
    fun enqueue(
        event: TerminalConnectionEvent,
        defaultTerminalSn: String?,
        operationListeners: List<ConnectionListener> = emptyList(),
        legacyDefault: Boolean = false
    ) {
        // SPEC-SDK-LOG-PULL-001 R20 ⑧：终端连接事件入队
        LogUtil.i(TAG, SdkLogFormat.connectionEvent(event) + ", defaultTerminalSn=${defaultTerminalSn ?: "-"}")
        // Identity, not equals(): distinct application listener objects can compare equal.
        val attempts = mutableListOf<ConnectionListener>()
        operationListeners.forEach { listener ->
            if (attempts.none { it === listener }) attempts.add(listener)
        }
        val task = synchronized(lock) {
            val eventGeneration = generation
            val globals = registrations.toList()
            val selectedLegacy = legacy?.takeIf {
                (legacyDefault || (event.terminalSn != null && event.terminalSn == defaultTerminalSn)) &&
                    attempts.none { attempt -> attempt === it.listener }
            }
            Runnable {
                val delivered = mutableListOf<Any>()
                attempts.forEach { listener ->
                    deliver(eventGeneration, listener, delivered) { notifyLegacy(listener, event) }
                }
                selectedLegacy?.let { registration ->
                    deliver(eventGeneration, registration.listener, delivered, registration) {
                        notifyLegacy(registration.listener, event)
                    }
                }
                globals.forEach { registration ->
                    deliver(eventGeneration, registration.listener, delivered, registration) {
                        registration.listener.onConnectionEvent(event)
                    }
                }
            }
        }
        // Never run consumer code while holding the state/registration lock.
        executor.execute(task)
    }

    private fun deliver(
        eventGeneration: Long,
        listener: Any,
        delivered: MutableList<Any>,
        registration: Registration<*>? = null,
        invoke: () -> Unit
    ) {
        // This check is the start of delivery. A callback already started may finish after removal.
        val canDeliver = synchronized(lock) {
            eventGeneration == generation && (registration == null || registration.active) &&
                delivered.none { it === listener }
        }
        if (!canDeliver) return
        // One object may implement both listener interfaces. An expired role does not consume it.
        delivered.add(listener)
        try {
            invoke()
        } catch (_: Exception) {
            // A consumer exception must not suppress another recipient or connection outcome.
        }
    }

    private fun notifyLegacy(listener: ConnectionListener, event: TerminalConnectionEvent) {
        when (event.type) {
            TerminalConnectionEventType.CONNECTED -> listener.onConnected(event.terminalSn ?: "unknown", event.taproVersion.orEmpty())
            TerminalConnectionEventType.DISCONNECTED -> listener.onDisconnected(event.reason.orEmpty())
            TerminalConnectionEventType.ERROR -> listener.onError(
                ConnectionError(event.code.orEmpty(), event.reason.orEmpty(), deviceId = event.terminalSn)
            )
        }
    }
}
