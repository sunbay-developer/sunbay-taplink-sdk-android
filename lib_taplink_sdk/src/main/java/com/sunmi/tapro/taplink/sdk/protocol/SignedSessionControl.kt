package com.sunmi.tapro.taplink.sdk.protocol

import android.content.Context
import com.sunmi.tapro.taplink.sdk.util.SignUtil
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import org.json.JSONObject

/** One signed non-LAN control channel per physical generation. Business bytes bypass this codec. */
internal class SignedSessionControl(
    private val appId: String,
    private val secretKey: String,
    private val clientInstanceId: String,
    private val version: String,
    private val generation: Long,
    private val nowMs: () -> Long = android.os.SystemClock::elapsedRealtime
) {
    data class Snapshot(
        val terminalSn: String,
        val hostInstanceId: String,
        val sequence: Long,
        val canAcceptTransaction: Boolean,
        val networkStatus: String? = null
    )

    sealed class Event {
        data class Ready(val state: Snapshot) : Event()
        data class State(val state: Snapshot, val operationId: Long?) : Event()
        data class Rejected(val reason: String) : Event()
        object Ignored : Event()
    }

    private data class Recovery(val host: String, val trace: String, val transaction: String?)
    private var handshakeId: String? = null
    private var expectedSn: String? = null
    private var recovery: Recovery? = null
    private var current: Snapshot? = null
    private data class Query(val id: String, val operation: Long, val startedAt: Long)
    private var query: Query? = null

    @Synchronized
    fun connect(terminalSn: String?): String = begin(terminalSn, null)

    @Synchronized
    fun recover(terminalSn: String, hostInstanceId: String, originalTraceId: String, transactionRequestId: String?): String =
        begin(terminalSn, Recovery(hostInstanceId, originalTraceId, transactionRequestId))

    private fun begin(sn: String?, original: Recovery?): String {
        val id = UUID.randomUUID().toString()
        handshakeId = id
        expectedSn = sn
        recovery = original
        current = null
        query = null
        val body = body(if (original == null) "CONNECT" else "RECOVER", id).put("terminalSn", sn)
        if (original != null) {
            body.put("resumeHostInstanceId", original.host).put("originalTraceId", original.trace)
                .put("transactionRequestId", original.transaction)
        }
        return sign(body)
    }

    @Synchronized
    fun queryState(operationId: Long): String {
        val state = checkNotNull(current)
        val id = UUID.randomUUID().toString()
        query = Query(id, operationId, nowMs())
        return sign(body("STATE_QUERY", id).put("terminalSn", state.terminalSn).put("hostInstanceId", state.hostInstanceId))
    }

    @Synchronized
    fun disconnect(): String {
        val body = body("DISCONNECT", UUID.randomUUID().toString()).put("terminalSn", current?.terminalSn ?: expectedSn)
            .put("hostInstanceId", current?.hostInstanceId)
        current = null
        query = null
        handshakeId = null
        return sign(body)
    }

    private fun body(type: String, id: String) = JSONObject().put("channel", CHANNEL).put("protocolVersion", 1)
        .put("type", type).put("operationId", id).put("appId", appId).put("clientInstanceId", clientInstanceId)
        .put("connectionGeneration", generation)

    private fun signature(raw: String, time: String, trace: String, wireVersion: String) =
        SignUtil.generateHMACSHA256("action=$ACTION&bizData=$raw&timeStamp=$time&traceId=$trace&version=$wireVersion", secretKey)

    private fun sign(body: JSONObject): String {
        val raw = body.toString()
        val trace = body.getString("operationId")
        val time = SimpleDateFormat("yyyyMMddHHmmssSSS", Locale.US).format(Date())
        return JSONObject().put("action", ACTION).put("bizData", raw).put("timeStamp", time).put("traceId", trace)
            .put("version", version).put("appSign", signature(raw, time, trace, version)).toString()
    }

    /** null is ordinary business traffic. Invalid, replayed or unsolicited controls are consumed. */
    @Synchronized
    fun receive(frame: String): Event? {
        val root = try { JSONObject(frame) } catch (_: org.json.JSONException) { return null }
        if (root.opt("action") != ACTION) {
            val candidate = root.opt("bizData") as? String ?: return null
            if (!candidate.contains(CHANNEL)) return null
            val channel = try { JSONObject(candidate).opt("channel") } catch (_: org.json.JSONException) { return null }
            return if (channel == CHANNEL) Event.Ignored else null
        }
        val raw = root.string("bizData") ?: return Event.Ignored
        val time = root.string("timeStamp") ?: return Event.Ignored
        val trace = root.string("traceId") ?: return Event.Ignored
        val wireVersion = root.string("version") ?: return Event.Ignored
        val receivedSign = root.string("appSign") ?: return Event.Ignored
        if (!TIME.matches(time) || !MessageDigest.isEqual(receivedSign.toByteArray(), signature(raw, time, trace, wireVersion).toByteArray())) {
            return Event.Ignored
        }
        val data = try { JSONObject(raw) } catch (_: org.json.JSONException) { return Event.Ignored }
        if (data.opt("channel") != CHANNEL || data.integer("protocolVersion") != 1L ||
            data.opt("operationId") != trace || data.opt("appId") != appId ||
            data.opt("clientInstanceId") != clientInstanceId || data.integer("connectionGeneration") != generation) return Event.Ignored

        return when (data.opt("type")) {
            "STATE" -> state(data, trace)
            if (recovery == null) "CONNECT_RESULT" else "RECOVER_RESULT" ->
                if (trace == handshakeId && current == null) establish(data) else Event.Ignored
            else -> Event.Ignored
        }
    }

    private fun establish(data: JSONObject): Event {
        val original = recovery
        val result = data.string("result")
        if (original != null && (data.string("originalTraceId") != original.trace ||
                data.opt("transactionRequestId") != original.transaction)) return Event.Ignored
        if (result == "REJECTED") {
            val reason = data.string("reason") ?: return Event.Ignored
            if (original != null && (reason !in RECOVERY_REJECTIONS || RECOVERY_REJECTIONS[reason] != data.string("recovery"))) return Event.Ignored
            handshakeId = null
            return Event.Rejected(reason)
        }
        if (result != "ACCEPTED") return Event.Ignored
        if (original != null && (data.opt("recovery") != "RESUMED" || data.opt("hostInstanceId") != original.host)) return Event.Ignored
        val snapshot = snapshot(data) ?: return Event.Ignored
        if (expectedSn != null && snapshot.terminalSn != expectedSn) return Event.Ignored
        val capabilities = data.optJSONArray("capabilities") ?: return Event.Ignored
        val names = (0 until capabilities.length()).map { capabilities.opt(it) }
        if (!names.containsAll(CAPABILITIES)) return Event.Ignored
        current = snapshot
        return Event.Ready(snapshot)
    }

    private fun state(data: JSONObject, id: String): Event {
        val old = current ?: return Event.Ignored
        val answer = query?.takeIf { it.id == id }
        if (answer != null && nowMs() - answer.startedAt >= CONFIRMATION_BUDGET_MS) {
            query = null
            return Event.Ignored
        }
        if (answer == null && id != handshakeId) return Event.Ignored
        val next = snapshot(data) ?: return Event.Ignored
        if (old.terminalSn != next.terminalSn || old.hostInstanceId != next.hostInstanceId ||
            next.sequence < old.sequence) return Event.Ignored
        // A correlated query can confirm an unchanged revision. Replayed pushes cannot refresh it.
        if (next.sequence == old.sequence && (answer == null || next != old)) return Event.Ignored
        current = next
        if (answer != null) query = null
        return Event.State(next, answer?.operation)
    }

    private fun snapshot(data: JSONObject): Snapshot? {
        val sn = data.string("terminalSn") ?: return null
        val host = data.string("hostInstanceId") ?: return null
        val sequence = data.integer("stateSequence")?.takeIf { it >= 0 } ?: return null
        val available = data.opt("canAcceptTransaction") as? Boolean ?: return null
        if (data.has("networkStatus") && data.opt("networkStatus") !is String) return null
        return Snapshot(sn, host, sequence, available, data.string("networkStatus"))
    }

    private fun JSONObject.string(key: String) = (opt(key) as? String)?.takeIf { it.isNotBlank() }
    private fun JSONObject.integer(key: String): Long? = when (val number = opt(key)) {
        is Int -> number.toLong()
        is Long -> number
        else -> null
    }

    companion object {
        private const val ACTION = "SESSION_CONTROL"
        private const val CONFIRMATION_BUDGET_MS = 10_000L
        private const val CHANNEL = "taplink.session.v1"
        private val RECOVERY_REJECTIONS = mapOf(
            "TRANSACTION_COMPLETED" to "COMPLETED",
            "REQUEST_NOT_FOUND" to "NOT_FOUND",
            "REQUEST_MISMATCH" to "REJECTED",
            "HOST_RESTARTED" to "REJECTED"
        )
        private val TIME = Regex("[0-9]{17}")
        private val CAPABILITIES = setOf("terminalIdentity", "terminalState", "requestRecovery")

        /** Shared across processes and excluded from Android backup/restore to another installation. */
        @Synchronized
        fun clientInstanceId(context: Context): String {
            val path = File(context.noBackupFilesDir, "taplink-client-instance")
            return RandomAccessFile(path, "rw").use { file ->
                file.channel.lock().use {
                    val stored = if (file.length() == 36L) file.readLine() else null
                    if (stored != null && runCatching { UUID.fromString(stored).toString() == stored }.getOrDefault(false)) {
                        stored
                    } else {
                        val id = UUID.randomUUID().toString()
                        file.setLength(0)
                        file.seek(0)
                        file.writeBytes(id)
                        file.fd.sync()
                        id
                    }
                }
            }
        }
    }
}
