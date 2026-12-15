package com.sunmi.tapro.taplink.sdk.manager

import android.os.SystemClock
import com.sunmi.tapro.taplink.communication.interfaces.IServiceKernel
import com.sunmi.tapro.taplink.sdk.protocol.SignedSessionControl
import org.json.JSONObject

/** A receiver bound to exactly one physical connection and its signing context. */
internal class NonLanTerminalControl(
    private val wire: SignedSessionControl,
    private val kernel: IServiceKernel,
    override val generation: String,
    private val ready: (NonLanTerminalControl) -> Unit,
    private val rejected: (String) -> Unit
) : TerminalControl {
    private lateinit var snapshot: SignedSessionControl.Snapshot
    override val terminalSn get() = snapshot.terminalSn
    val hostInstanceId get() = snapshot.hostInstanceId
    @Volatile override lateinit var state: TerminalControlState
        private set
    private var observer: ((Long?, TerminalControlState) -> Unit)? = null

    @Synchronized
    override fun observe(listener: (Long?, TerminalControlState) -> Unit) {
        observer = listener
    }

    fun connect(sn: String?) = send(wire.connect(sn))
    fun recover(sn: String, host: String, request: TerminalRequestReference) =
        send(wire.recover(sn, host, request.traceId, request.transactionRequestId))
    override fun query(operationId: Long) = send(wire.queryState(operationId))
    fun disconnect() = send(wire.disconnect())

    private fun send(frame: String) {
        kernel.sendData(JSONObject(frame).getString("traceId"), frame.toByteArray(Charsets.UTF_8), null)
    }

    @Synchronized
    fun receive(frame: String): Boolean {
        when (val event = wire.receive(frame)) {
            null -> return false
            is SignedSessionControl.Event.Ready -> {
                update(event.state)
                ready(this)
            }
            is SignedSessionControl.Event.State -> {
                update(event.state)
                observer?.invoke(event.operationId, state)
            }
            is SignedSessionControl.Event.Rejected -> rejected(event.reason)
            SignedSessionControl.Event.Ignored -> Unit
        }
        return true
    }

    private fun update(value: SignedSessionControl.Snapshot) {
        snapshot = value
        state = TerminalControlState(value.sequence, value.canAcceptTransaction, SystemClock.elapsedRealtime(), value.networkStatus)
    }
}
