package com.sunmi.tapro.taplink.sdk.impl

import com.sunmi.tapro.taplink.communication.util.LogUtil
import com.sunmi.tapro.taplink.sdk.callback.SafResultCallback
import com.sunmi.tapro.taplink.sdk.model.response.PaymentResult

/** Shares one Host subscription between the default slot and each terminal's named slot. */
internal class SafResultSubscriptions<Owner : Any>(private val attach: (Owner, SafResultCallback?) -> Unit) {
    private val named = mutableMapOf<String, SafResultCallback>()
    private val terminals = mutableMapOf<Owner, String?>()
    private val attached = mutableMapOf<Owner, SafResultCallback>()
    private var default: Owner? = null
    private var legacyOwner: Owner? = null
    private var legacy: SafResultCallback? = null

    @Synchronized fun connected(owner: Owner, verifiedSn: String?) {
        terminals[owner] = verifiedSn
        default = owner
        if (legacy != null && legacyOwner == null) legacyOwner = owner
        reconcile(owner)
    }

    @Synchronized fun retired(owner: Owner) {
        terminals.remove(owner)
        attached.remove(owner)
        if (default === owner) default = null
        if (legacyOwner === owner) legacyOwner = null
    }

    @Synchronized fun register(callback: SafResultCallback) {
        val oldOwner = legacyOwner
        legacy = callback
        legacyOwner = default
        oldOwner?.let(::reconcile)
        if (default != oldOwner) default?.let(::reconcile)
    }

    @Synchronized fun register(sn: String, callback: SafResultCallback) {
        require(sn.isNotBlank()) { "terminalSn must not be blank" }
        named[sn] = callback
        terminals.entries.firstOrNull { it.value == sn }?.key?.let(::reconcile)
    }

    @Synchronized fun remove() {
        val oldOwner = legacyOwner
        legacyOwner = null
        legacy = null
        oldOwner?.let(::reconcile)
    }

    @Synchronized fun remove(sn: String) {
        require(sn.isNotBlank()) { "terminalSn must not be blank" }
        named.remove(sn)
        terminals.entries.firstOrNull { it.value == sn }?.key?.let(::reconcile)
    }

    /** Session teardown closes the old wire subscriptions. Fence their retained callbacks first. */
    @Synchronized fun reinitialize() {
        attached.clear()
        terminals.clear()
        named.clear()
        default = null
        legacyOwner = null
    }

    private fun listeners(owner: Owner): List<SafResultCallback> {
        val original = legacy.takeIf { legacyOwner == owner }
        val explicit = terminals[owner]?.let(named::get)
        return listOfNotNull(original, explicit.takeUnless { it === original })
    }

    private fun reconcile(owner: Owner) {
        if (listeners(owner).isEmpty()) {
            if (attached.remove(owner) != null) attach(owner, null)
        } else if (!attached.containsKey(owner)) {
            val receiver = object : SafResultCallback {
                // Wire retries can arrive through both the control response and event receiver.
                private val deliveredIds = mutableSetOf<String>()

                override fun onFinalResult(result: PaymentResult) {
                    val id = result.transactionRequestId ?: return
                    val snapshot = synchronized(this@SafResultSubscriptions) {
                        if (attached[owner] !== this || !deliveredIds.add(id)) return
                        listeners(owner)
                    }
                    snapshot.forEach {
                        try {
                            it.onFinalResult(result)
                        } catch (e: Exception) {
                            LogUtil.e("SafResultSubscriptions", "SAF result listener failed: ${e.javaClass.simpleName}")
                        }
                    }
                }
            }
            attached[owner] = receiver
            attach(owner, receiver)
        }
    }
}
