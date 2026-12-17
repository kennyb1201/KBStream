package com.kennyb1201.kbstream.ui.home

import android.content.Context
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Which TMDB id each watched-show raw id resolved to, remembered across
 * launches (2026-12-11, F3 of the 6880 report).
 *
 * The Continue Watching walk's first stage resolves a TMDB detail for EVERY
 * distinct raw parent id in the completed history, and the answer it actually
 * needs from that stage is one number per id: the TMDB show id the later
 * candidate selection groups by. The 6880 paste paid it cold on every launch -
 * `flavors=114 flavorMs=8143` - even though a `tt…`/`tmdb:…` id maps to the same
 * show for months. The walk's result cache is keyed on the watched set, so any
 * history change (a new completed episode, which is the normal case) threw the
 * whole flavor pass away with it.
 *
 * So the MAPPING is persisted, profile-scoped, and the cold build asks only for
 * ids this device has never resolved. Nothing else changes: the build below still
 * resolves the details it needs for the cards it builds, and the selection rules
 * still decide everything - this store only answers the identity question the
 * flavor loop was paying a network request for.
 *
 * Deliberately never a verdict: it holds ids, not watched state, not caught-up
 * state, not a card. A profile switch reads a different key, a stale blob is
 * ignored wholesale ([FlavorMapRules.decode]), and a write failure is silent - a
 * cache is never allowed to fail a Home load.
 */
internal object LocalNextUpFlavorMap {

    private const val PREFS = "kbstream_local_nextup_flavors"

    private fun key(profileId: String): String = "profile:$profileId"

    /** Both verdict kinds last written for [profileId], or empty when none. */
    suspend fun load(
        context: Context,
        profileId: String,
        nowMs: Long = System.currentTimeMillis()
    ): FlavorMapRules.FlavorCache = withContext(Dispatchers.IO) {
        if (profileId.isBlank()) return@withContext FlavorMapRules.FlavorCache()
        val blob = runCatching {
            Prefs.file(context, PREFS).getString(key(profileId), null)
        }.getOrNull()
        FlavorMapRules.decodeCache(blob, nowMs)
    }

    /** Replaces [profileId]'s mapping (positive-only helper). Silent on failure. */
    suspend fun save(
        context: Context,
        profileId: String,
        map: Map<String, Int>,
        nowMs: Long = System.currentTimeMillis()
    ) {
        save(
            context = context,
            profileId = profileId,
            cache = FlavorMapRules.FlavorCache(tmdbIds = map, savedAtMs = nowMs)
        )
    }

    /** Replaces [profileId]'s verdicts and section stamps. Silent on failure. */
    suspend fun save(
        context: Context,
        profileId: String,
        cache: FlavorMapRules.FlavorCache
    ) {
        if (profileId.isBlank()) return
        withContext(Dispatchers.IO) {
            runCatching {
                val editor = Prefs.file(context, PREFS).edit()
                val blob = FlavorMapRules.encode(cache)
                if (blob.isEmpty()) {
                    editor.remove(key(profileId))
                } else {
                    editor.putString(key(profileId), blob)
                }
                editor.apply()
            }
        }
    }
}
