package com.kennyb1201.kbstream.data.iptv

import android.content.Context
import android.content.SharedPreferences
import com.kennyb1201.kbstream.data.sync.IptvOrderedSync
import com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder
import com.kennyb1201.kbstream.data.sync.SupabaseSync

/**
 * Batch F: one store for the profile's favorite order and recents queue, shared
 * by the TV guide, the phone guide and the player.
 *
 * Favorites were an unordered set before F1; the manual order rides beside it in
 * [IptvOrderedSync] state (per item newest-wins) while the set itself keeps the
 * H2 selection sync. Recents (F2) are now recorded from every tune path —
 * guide, zap, number entry, Sports launch and reminder tap all pass through the
 * player, which calls [recordRecent] — and sync per profile through the same
 * per-item state.
 */
object GuideSelectionStore {

    const val FAVORITES_KEY = "favorites"
    const val RECENTS_KEY = "recent_channels_ordered"
    const val RECENTS_LEGACY_SET_KEY = "recent_channels"

    /** How many channels the Recent group keeps. */
    const val RECENT_CAP = 8

    /** Recents after [playedKey] is tuned: first, no duplicate, capped. */
    fun nextRecents(current: List<String>, playedKey: String, cap: Int = RECENT_CAP): List<String> {
        if (playedKey.isBlank()) return current
        return (listOf(playedKey) + current.filterNot { it == playedKey }).take(cap)
    }

    /** Saved manual favorite order (favorite channel keys). */
    fun favoriteOrder(prefs: SharedPreferences): List<String> {
        val state = IptvOrderedSync.decode(
            prefs.getString(IptvOrderedSync.FAVORITE_ORDER_STATE_KEY, null)
        )
        if (state != null) return IptvOrderedSync.applyOrder(state)
        return prefs.getString(IptvOrderedSync.FAVORITE_ORDER_LEGACY_KEY, "")
            .orEmpty()
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    /** Saved recents, newest first. */
    fun recents(prefs: SharedPreferences): List<String> {
        val state = IptvOrderedSync.decode(
            prefs.getString(IptvOrderedSync.RECENT_ORDER_STATE_KEY, null)
        )
        if (state != null) return IptvOrderedSync.applyOrder(state).take(RECENT_CAP)
        val ordered = prefs.getString(RECENTS_KEY, null)
            ?.split('\n')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            .orEmpty()
        if (ordered.isNotEmpty()) return ordered.take(RECENT_CAP)
        return prefs.getStringSet(RECENTS_LEGACY_SET_KEY, emptySet())
            ?.toList().orEmpty().take(RECENT_CAP)
    }

    /** Favorites in manual order; any favorite missing from the order appends in lineup order. */
    fun orderedFavorites(
        favorites: Set<String>,
        order: List<String>,
        lineupKeys: List<String> = emptyList()
    ): List<String> {
        val out = ArrayList<String>(favorites.size)
        order.forEach { key -> if (key in favorites && key !in out) out.add(key) }
        lineupKeys.forEach { key ->
            if (key in favorites && key !in out) out.add(key)
        }
        favorites.forEach { key -> if (key !in out) out.add(key) }
        return out
    }

    /** Move one favorite up (-1) or down (1) in the manual order. */
    fun moveFavorite(order: List<String>, key: String, direction: Int): List<String> {
        if (direction == 0) return order
        val index = order.indexOf(key)
        if (index < 0) return order
        val target = index + direction
        if (target !in order.indices) return order
        val out = order.toMutableList()
        val moved = out.removeAt(index)
        out.add(target, moved)
        return out
    }

    /** Persist manual favorite order (state + legacy list) and enqueue sync. */
    fun writeFavoriteOrder(
        prefs: SharedPreferences,
        context: Context?,
        previous: List<String>,
        next: List<String>,
        now: Long = System.currentTimeMillis()
    ) {
        if (next == previous && prefs.getString(IptvOrderedSync.FAVORITE_ORDER_LEGACY_KEY, null) != null) {
            return
        }
        val previousState = IptvOrderedSync.readState(prefs, IptvOrderedSync.FAVORITE_ORDER_STATE_KEY)
        val nextState = IptvOrderedSync.fromList(next, now, previousState)
        prefs.edit()
            .putString(IptvOrderedSync.FAVORITE_ORDER_LEGACY_KEY, IptvOrderedSync.encodeLegacyNewline(next))
            .putString(
                IptvOrderedSync.FAVORITE_ORDER_STATE_KEY,
                IptvOrderedSync.encode(nextState)
            )
            .apply()
        enqueue(context)
    }

    /** Record one tune in the recents queue and enqueue sync. */
    fun recordRecent(
        prefs: SharedPreferences,
        context: Context?,
        key: String,
        now: Long = System.currentTimeMillis()
    ): List<String> {
        val current = recents(prefs)
        val next = nextRecents(current, key)
        if (next == current) return current
        saveRecents(prefs, context, next, now)
        return next
    }

    fun removeRecent(
        prefs: SharedPreferences,
        context: Context?,
        key: String,
        now: Long = System.currentTimeMillis()
    ): List<String> {
        val current = recents(prefs)
        val next = current.filterNot { it == key }
        if (next == current) return current
        saveRecents(prefs, context, next, now)
        return next
    }

    fun clearRecents(
        prefs: SharedPreferences,
        context: Context?,
        now: Long = System.currentTimeMillis()
    ) {
        if (recents(prefs).isEmpty()) return
        saveRecents(prefs, context, emptyList(), now)
    }

    /** Write a complete recents list (deduped, capped) and enqueue sync. */
    fun saveRecents(
        prefs: SharedPreferences,
        context: Context?,
        next: List<String>,
        now: Long = System.currentTimeMillis()
    ) {
        val clean = next.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(RECENT_CAP)
        val previousState = IptvOrderedSync.readState(prefs, IptvOrderedSync.RECENT_ORDER_STATE_KEY)
        val nextState = IptvOrderedSync.fromList(clean, now, previousState)
        prefs.edit()
            .putString(RECENTS_KEY, clean.joinToString("\n"))
            .putString(IptvOrderedSync.RECENT_ORDER_STATE_KEY, IptvOrderedSync.encode(nextState))
            .remove(RECENTS_LEGACY_SET_KEY)
            .apply()
        enqueue(context)
    }

    /** One IPTV prefs push for a local order/recents edit. */
    fun enqueue(context: Context?) {
        val app = context?.applicationContext ?: return
        SupabaseSync.enqueuePrefs(
            app,
            PrefsPayloadBuilder.KEY_IPTV,
            PrefsPayloadBuilder.buildIptv(app)
        )
    }
}
