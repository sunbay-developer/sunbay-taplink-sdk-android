package com.sunmi.tapro.taplink.sdk.impl

import com.sunmi.tapro.taplink.communication.util.LogUtil
import com.sunmi.tapro.taplink.sdk.callback.PaymentCallback
import com.sunmi.tapro.taplink.sdk.callback.SurchargeRemovalDecision
import com.sunmi.tapro.taplink.sdk.enums.SurchargeRemovalOutcome
import com.sunmi.tapro.taplink.sdk.enums.SurchargeRemovalSource
import com.sunmi.tapro.taplink.sdk.model.common.PaymentEvent
import com.sunmi.tapro.taplink.sdk.model.common.SurchargeRemovalInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.math.BigDecimal
import java.util.concurrent.ConcurrentHashMap

/**
 * Debit surcharge removal handshake (SPEC-SDK-SURCHARGE-RATE-001 R5–R7).
 *
 * Tapro → SDK `SURCHARGE_REMOVAL_REQUIRED`; the SDK asks the integrator. When the integrator returns
 * true the SDK answers `SURCHARGE_REMOVAL_HANDLING` so Tapro starts the shared window; the one-shot
 * decision is sent as `SURCHARGE_REMOVAL_DECISION`. Tapro → SDK `SURCHARGE_REMOVAL_RESOLVED` closes the
 * handle and is forwarded as [PaymentEvent.SurchargeRemovalResolved].
 */
internal class SurchargeRemovalCoordinator(
    private val scope: CoroutineScope,
    private val isCurrentSession: (Long) -> Boolean,
    private val send: (traceId: String, action: String, payload: JSONObject) -> Unit
) {
    internal data class Association(
        val referenceOrderId: String,
        val traceId: String,
        val callback: PaymentCallback,
        val requestSessionId: Long
    )

    private val payments = ConcurrentHashMap<String, Association>()
    private val gates = ConcurrentHashMap<String, SafDecisionGate>()

    fun register(transactionRequestId: String, association: Association) {
        payments[transactionRequestId] = association
    }

    fun forget(transactionRequestId: String) {
        payments.remove(transactionRequestId)
        gates.entries.removeIf { (_, gate) ->
            (gate.transactionRequestId == transactionRequestId).also { if (it) gate.expire() }
        }
    }

    fun clear() {
        payments.clear()
        gates.values.forEach { it.expire() }
        gates.clear()
    }

    fun onRequired(payload: JSONObject) {
        val transactionRequestId = payload.optString("transactionRequestId")
        val association = payments[transactionRequestId] ?: return
        if (!isCurrentSession(association.requestSessionId)) return
        if (payload.optString("referenceOrderId") != association.referenceOrderId) return
        val confirmationId = payload.optString("confirmationId").takeIf { it.isNotBlank() } ?: return
        val generation = (payload.opt("connectionGeneration") as? Number)?.toLong()?.takeIf { it >= 0 } ?: return
        val surcharge = minorUnits(payload, "surchargeAmount")?.takeIf { it.signum() > 0 } ?: return
        val total = minorUnits(payload, "totalAmount") ?: return
        val withoutSurcharge = minorUnits(payload, "totalAmountWithoutSurcharge") ?: return
        val timeoutSeconds = payload.optInt("timeoutSeconds", DEFAULT_TIMEOUT_SECONDS)
            .takeIf { it in 1..DEFAULT_TIMEOUT_SECONDS } ?: DEFAULT_TIMEOUT_SECONDS
        val gate = SafDecisionGate(transactionRequestId, association.referenceOrderId, generation, timeoutSeconds)
        if (gates.putIfAbsent(confirmationId, gate) != null) return
        val base = JSONObject()
            .put("transactionRequestId", transactionRequestId)
            .put("referenceOrderId", association.referenceOrderId)
            .put("confirmationId", confirmationId)
            .put("connectionGeneration", generation)
        val decision = object : SurchargeRemovalDecision {
            override fun accept() = submit(association, gate, base, ACCEPT)
            override fun reject() = submit(association, gate, base, REJECT)
        }
        val info = SurchargeRemovalInfo(
            transactionRequestId, association.referenceOrderId, surcharge, total, withoutSurcharge, timeoutSeconds
        )
        val handled = runCatching { association.callback.onSurchargeRemovalRequired(info, decision) }
            .onFailure { LogUtil.e(TAG, "onSurchargeRemovalRequired threw; using the terminal dialog only") }
            .getOrDefault(false)
        if (!handled) {
            // Terminal dialog only, without a window; a late accept/reject is ignored.
            if (gates.remove(confirmationId, gate)) gate.expire()
            return
        }
        if (isCurrentSession(association.requestSessionId)) {
            send(association.traceId, ACTION_HANDLING, JSONObject(base.toString()))
        }
        scope.launch {
            delay(timeoutSeconds * 1_000L)
            if (gates.remove(confirmationId, gate)) gate.expire()
        }
    }

    fun onResolved(payload: JSONObject) {
        val confirmationId = payload.optString("confirmationId")
        val gate = gates[confirmationId] ?: return
        val generation = (payload.opt("connectionGeneration") as? Number)?.toLong() ?: return
        val transactionRequestId = payload.optString("transactionRequestId")
        val referenceOrderId = payload.optString("referenceOrderId")
        if (!gate.matchesAck(transactionRequestId, referenceOrderId, generation)) return
        val outcome = enumOrNull<SurchargeRemovalOutcome>(payload.optString("outcome")) ?: return
        val source = enumOrNull<SurchargeRemovalSource>(payload.optString("resolvedBy"))
            ?: SurchargeRemovalSource.TERMINAL
        if (!gates.remove(confirmationId, gate)) return
        gate.expire()
        val association = payments[transactionRequestId] ?: return
        runCatching {
            association.callback.onProgress(
                PaymentEvent.SurchargeRemovalResolved(outcome, source, transactionRequestId, referenceOrderId)
            )
        }.onFailure { LogUtil.e(TAG, "onProgress threw while delivering SurchargeRemovalResolved") }
    }

    private fun submit(association: Association, gate: SafDecisionGate, base: JSONObject, decision: String) {
        if (!isCurrentSession(association.requestSessionId) || !gate.trySubmit()) return
        if (payments[gate.transactionRequestId] !== association) return
        send(association.traceId, ACTION_DECISION, JSONObject(base.toString()).put("decision", decision))
    }

    /** Amounts arrive as integer minor units (number or decimal string); never parsed via Double. */
    private fun minorUnits(payload: JSONObject, key: String): BigDecimal? =
        payload.opt(key)?.toString()?.toBigDecimalOrNull()?.takeIf { it.signum() >= 0 }

    private inline fun <reified T : Enum<T>> enumOrNull(value: String): T? =
        enumValues<T>().firstOrNull { it.name.equals(value, ignoreCase = true) }

    companion object {
        private const val TAG = "SurchargeRemoval"
        const val EVENT_REQUIRED = "SURCHARGE_REMOVAL_REQUIRED"
        const val EVENT_RESOLVED = "SURCHARGE_REMOVAL_RESOLVED"
        const val ACTION_HANDLING = "SURCHARGE_REMOVAL_HANDLING"
        const val ACTION_DECISION = "SURCHARGE_REMOVAL_DECISION"
        const val ACCEPT = "ACCEPT"
        const val REJECT = "REJECT"
        const val DEFAULT_TIMEOUT_SECONDS = 60
    }
}
