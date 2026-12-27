package com.kennyb1201.kbstream.ui.iptv

import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * H3/G2/G4: one-shot handoffs into the guide.
 *
 * [request] opens the setup panel once the lineup has restored (Settings row,
 * kids route never uses it). [sharedPlaylist] carries a shared M3U URL across
 * the Router so the guide can OFFER add-source instead of dropping it into
 * Search. Both are cleared together whenever kids mode locks or the panel is
 * dismissed.
 */
object GuideSetupRequest {
    private val pending = AtomicBoolean(false)
    private val _sharedPlaylist = MutableStateFlow<String?>(null)
    val sharedPlaylist: StateFlow<String?> = _sharedPlaylist.asStateFlow()

    fun request() {
        pending.set(true)
    }

    fun consume(): Boolean = pending.getAndSet(false)

    /** G4: a shared playlist URL is offered, never added or searched blindly. */
    fun offerSharedPlaylist(url: String) {
        val clean = url.trim()
        _sharedPlaylist.value = clean.takeIf { it.isNotEmpty() }
    }

    fun clearSharedPlaylist() {
        _sharedPlaylist.value = null
    }

    fun clear() {
        pending.set(false)
        _sharedPlaylist.value = null
    }
}
