package com.kennyb1201.kbstream.data.tvdb

import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** Marks one background TVDB call so the client can yield to foreground work (F6). */
internal class TvdbBackgroundCall : AbstractCoroutineContextElement(TvdbBackgroundCall) {
    companion object Key : CoroutineContext.Key<TvdbBackgroundCall>
}

/**
 * The foreground gate that background TVDB work yields to (spec 2026-12-14,
 * F6: "prefetch yields to any foreground call").
 *
 * Foreground reads (Detail opens, order picks, artwork on a screen) enter and
 * leave this gate around their network work. Background work (prefetch, the
 * daily updates round) checks [busy] before each request and stops instead of
 * competing with a screen the viewer is waiting on. A 429 park stays the
 * client's own, unchanged, for both legs.
 */
internal object TvdbForegroundGate {

    private val active = AtomicInteger(0)

    fun enter() {
        active.incrementAndGet()
    }

    fun exit() {
        active.decrementAndGet()
    }

    fun busy(): Boolean = active.get() > 0

    /** Test hook: clears any counter a crashed test left behind. */
    internal fun resetForTest() {
        active.set(0)
    }
}
