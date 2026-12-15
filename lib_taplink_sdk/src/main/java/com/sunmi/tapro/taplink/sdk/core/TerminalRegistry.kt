package com.sunmi.tapro.taplink.sdk.core

/** Owns verified terminal sessions; transport and Android resources stay in the session value. */
internal class TerminalRegistry<S : Any> {
    data class Target<S>(val terminalSn: String, val session: S)

    private val terminals = linkedMapOf<String, S>()
    private var defaultTerminalSn: String? = null

    /** Caller validates the peer identity before registering; repeated discovery keeps its owner. */
    @Synchronized
    fun registerVerified(terminalSn: String, session: S): S {
        require(terminalSn.isNotBlank())
        return terminals.getOrPut(terminalSn) { session }
    }

    @Synchronized
    fun release(terminalSn: String, owner: S) {
        if (terminals[terminalSn] === owner) terminals.remove(terminalSn)
    }

    /** Only the registered instance can promote a terminal to the default target. */
    @Synchronized
    fun connected(terminalSn: String, session: S): Boolean {
        if (terminals[terminalSn] !== session) return false
        defaultTerminalSn = terminalSn
        return true
    }

    /** Resolves once; later connection successes cannot change an already returned target. */
    @Synchronized
    fun resolve(terminalSn: String?): Target<S>? {
        val selected = terminalSn ?: defaultTerminalSn ?: return null
        val session = terminals[selected] ?: return null
        return Target(selected, session)
    }

    @Synchronized
    fun targets(): List<Target<S>> = terminals.map { Target(it.key, it.value) }

    @Synchronized
    fun sessions(): List<S> = terminals.values.toList()

    /** Used by init; disconnect preserves registration and the default target for later recovery. */
    @Synchronized
    fun clear(): List<S> {
        val previous = terminals.values.toList()
        terminals.clear()
        defaultTerminalSn = null
        return previous
    }
}
