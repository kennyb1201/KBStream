package com.kennyb1201.kbstream.data.tvdb

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.sync.ProfileManager

/**
 * TVDB series artwork gap-fill (spec 2026-12-14, F4).
 *
 * LAST rung only: callers reach here after TMDB and Fanart both answered
 * nothing. URLs are cached with the order TTL; there is no new image pipeline.
 * Language preference and the kids-profile art rule are applied when picking.
 */
internal object TvdbArtworkRepository {

    private const val TAG = "TvdbArtwork"

    private fun preferredLanguage(context: Context): String {
        val audio = AppPreferences.getPreferredAudioLanguage(context)
        return tvdbArtLanguage(audio) ?: "eng"
    }

    private fun kidsProfile(context: Context): Boolean =
        ProfileManager.activeProfile.value?.kidsMaxAge != null

    /** Raw artwork rows (cached), or null on failure. */
    suspend fun artworks(
        context: Context,
        tvdbId: Int?,
        background: Boolean = false
    ): List<TvdbArtwork>? {
        val id = tvdbId?.takeIf { it > 0 } ?: return null
        if (!TvdbConfig.isConfigured(context)) return null
        TvdbOrderStore.artworks(context, id)?.let { return it }
        if (TvdbApiClient.isParked()) return null
        val fetched = TvdbApiClient.seriesArtworks(context, id, background) ?: return null
        runCatching { TvdbOrderStore.putArtworks(context, id, fetched) }
        return fetched
    }

    /**
     * The three series artwork URLs from TVDB, picked for this profile's
     * language preference and kids rule. Null when TVDB has nothing usable.
     */
    suspend fun art(
        context: Context,
        tvdbId: Int?,
        background: Boolean = false
    ): TvdbArt? {
        val rows = artworks(context, tvdbId, background) ?: return null
        val art = pickTvdbArt(
            artworks = rows,
            preferred = preferredLanguage(context),
            kidsProfile = kidsProfile(context)
        )
        return art.takeIf { !it.isEmpty }
    }

    /**
     * F16/F17: picks art from already-fetched artwork rows (a movie's extended
     * record carries them, and the series extended record may too), applying
     * the same language preference and kids-profile rules.
     */
    internal fun pickForProfile(
        context: Context,
        artworks: List<TvdbArtwork>,
        movie: Boolean = false
    ): TvdbArt? {
        if (artworks.isEmpty()) return null
        return pickTvdbArt(
            artworks = artworks,
            preferred = preferredLanguage(context),
            kidsProfile = kidsProfile(context),
            movie = movie
        ).takeIf { !it.isEmpty }
    }

    /** Background URL only, for the hero's last-rung fallback. */
    suspend fun backdrop(
        context: Context,
        tvdbId: Int?,
        background: Boolean = false
    ): String? = art(context, tvdbId, background)?.background

    /** Poster URL only, for the poster's last-rung fallback. */
    suspend fun poster(
        context: Context,
        tvdbId: Int?,
        background: Boolean = false
    ): String? = art(context, tvdbId, background)?.poster

    /** A structured log line with ids only - never a credential. */
    internal fun noteUsed(tvdbId: Int?, hasPoster: Boolean, hasBackground: Boolean) {
        if (tvdbId == null) return
        Log.i(TAG, "tvdb art used tvdbId=$tvdbId poster=$hasPoster background=$hasBackground")
    }
}
