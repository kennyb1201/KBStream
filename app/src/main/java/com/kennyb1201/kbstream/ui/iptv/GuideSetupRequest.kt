package com.kennyb1201.kbstream.ui.iptv

import java.util.concurrent.atomic.AtomicBoolean

/**
 * H3: a one-shot handoff from Settings search rows to the guide's setup panel.
 * The guide consumes it once the lineup has restored, where the setup button
 * itself lives. Kids profiles never use it: their settings rows route to the
 * profile lock instead.
 */
object GuideSetupRequest {
    private val pending = AtomicBoolean(false)

    fun request() {
        pending.set(true)
    }

    fun consume(): Boolean = pending.getAndSet(false)

    fun clear() {
        pending.set(false)
    }
}
