package com.kennyb1201.kbstream.data.simkl

/**
 * Counts/status-only diagnostics for the Simkl hold/drop and custom-list work
 * (spec 2026-12-16). Never holds tokens, keys, titles or account ids.
 */
object SimklStatusDiagnostics {

    private data class State(
        val to: String = "",
        val queued: Int = 0,
        val landed: Boolean = false
    )

    @Volatile
    private var state: State? = null

    fun record(to: String, queued: Int, landed: Boolean) {
        state = State(to = to, queued = queued.coerceAtLeast(0), landed = landed)
    }

    fun clear() {
        state = null
    }

    /** `simkl.status to=hold queued=1 landed=0` */
    fun line(): String? {
        val current = state ?: return null
        return "simkl.status to=${current.to} queued=${current.queued} " +
            "landed=${if (current.landed) 1 else 0}"
    }
}

object SimklListsDiagnostics {

    private data class State(
        val count: Int = 0,
        val premium: Boolean = false,
        val items: Int = 0
    )

    @Volatile
    private var state: State? = null

    fun record(count: Int, premium: Boolean, items: Int = 0) {
        state = State(
            count = count.coerceAtLeast(0),
            premium = premium,
            items = items.coerceAtLeast(0)
        )
    }

    fun clear() {
        state = null
    }

    /** `simkl.lists n=2 premium=0 items=14` */
    fun line(): String? {
        val current = state ?: return null
        return "simkl.lists n=${current.count} premium=${if (current.premium) 1 else 0} " +
            "items=${current.items}"
    }
}
