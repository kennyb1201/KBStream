package com.kennyb1201.kbstream.data.library

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * One counter that tells Home's pinned-rail loader when its answers changed
 * (spec 2026-12-10, F4).
 *
 * The loader used to key only on the pins list, so a rail that was read before
 * BingeCat was ready - or before a stored-rows refresh landed, or while a park
 * served nothing - stayed absent for the whole session. Nothing re-ran it when
 * the facts it depends on changed; only leaving Home and coming back did.
 *
 * Bumped by the writers of those facts: a snapshot refresh that completed its
 * lists leg, a stored list-rows walk that landed, a BingeCat session or mapping
 * that changed, and a pin edit. Read by the loader as a Compose state, so the
 * bump is the re-run - no polling, and no timer.
 */
object PinnedRailFeed {

    private val _revision = MutableStateFlow(0L)

    /** Monotonic; only "it changed" matters. */
    val revision: StateFlow<Long> = _revision

    fun bump() {
        _revision.value += 1L
    }
}
