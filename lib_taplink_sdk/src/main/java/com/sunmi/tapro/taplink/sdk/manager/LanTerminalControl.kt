package com.sunmi.tapro.taplink.sdk.manager

import com.sunmi.tapro.taplink.communication.interfaces.IServiceKernel
import com.sunmi.tapro.taplink.communication.lan.LanClientKernel
import com.sunmi.tapro.taplink.communication.lan.LanConnectionOptions
import com.sunmi.tapro.taplink.communication.lan.session.LanControlMessage
import com.sunmi.tapro.taplink.communication.lan.session.LanRequestReference
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

internal class LanTerminalControl private constructor(
    private val kernel: LanClientKernel,
    private val grant: LanControlMessage
) : TerminalControl {
    override val terminalSn = requireNotNull(grant.terminalSn)
    override val generation = requireNotNull(grant.connectionId)
    private val pending = AtomicReference<Pair<String, Long>?>()

    override val state: TerminalControlState
        get() {
            val latest = kernel.latestControlState?.takeIf { it.connectionId == generation }
            return TerminalControlState(latest?.stateSeq ?: -1, latest?.canAcceptTransaction == true, kernel.stateReceivedAtMs, latest?.networkStatus)
        }

    override fun observe(listener: (Long?, TerminalControlState) -> Unit) {
        kernel.controlObserver = observer@{ message ->
            if (message.type != "STATE_RESULT" && message.connectionId != generation) return@observer
            when (message.type) {
                "STATE" -> listener(null, state)
                "STATE_RESULT" -> {
                    val request = pending.get() ?: return@observer
                    if (request.first != message.operationId || !pending.compareAndSet(request, null)) return@observer
                    listener(request.second, TerminalControlState(
                        if (message.result == "OK") message.stateSeq ?: -1 else -1,
                        message.canAcceptTransaction == true, kernel.stateReceivedAtMs, message.networkStatus))
                }
            }
        }
    }

    override fun query(operationId: Long) {
        val request = UUID.randomUUID().toString() to operationId
        pending.set(request)
        check(kernel.sendControl(LanControlMessage(type = "STATE_QUERY", operationId = request.first,
            terminalSn = terminalSn, hostInstanceId = grant.hostInstanceId, ownerEpoch = grant.ownerEpoch,
            connectionId = generation)))
    }

    companion object {
        fun from(kernel: IServiceKernel?): TerminalControl? {
            val lan = kernel as? LanClientKernel ?: return null
            return lan.verifiedControl?.let { LanTerminalControl(lan, it) }
        }

        fun serialFromServiceName(name: String) = LanClientKernel.parseServiceSerial(name)
        fun targetSerial(kernel: IServiceKernel?) = (kernel as? LanClientKernel)?.getTargetServiceSerial()

        fun observeAddress(kernel: IServiceKernel?, changed: (String, String, Int, String, Int) -> Boolean) {
            val lan = kernel as? LanClientKernel ?: return
            if (lan.getServiceAddressChangeListener() != null) return
            lan.setServiceAddressChangeListener(object : LanClientKernel.ServiceAddressChangeListener {
                override fun onServiceAddressChanged(serviceName: String, newHost: String, newPort: Int,
                                                     oldHost: String, oldPort: Int) =
                    changed(serviceName, newHost, newPort, oldHost, oldPort)
            })
        }

        fun clearAddressObserver(kernel: IServiceKernel?) {
            (kernel as? LanClientKernel)?.setServiceAddressChangeListener(null)
        }

        fun failure(kernel: IServiceKernel?) = (kernel as? LanClientKernel)?.controlFailure

        fun revoked(kernel: IServiceKernel?) = (kernel as? LanClientKernel)?.revokedReason

        fun options(intent: String, recoveryRequest: () -> TerminalRequestReference?, allowDiscovery: Boolean,
                    deferFailure: Boolean) = LanConnectionOptions(intent, {
            recoveryRequest()?.let { LanRequestReference(it.traceId, it.transactionRequestId) }
        }, allowDiscovery, allowDiscovery, deferFailure)
    }
}
