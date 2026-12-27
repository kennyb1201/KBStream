package com.kennyb1201.kbstream.data.iptv

import android.content.Context

/**
 * Batch H1: per-profile playlist validators.
 *
 * The guide has carried ETag / Last-Modified since Guide C; the playlist did
 * not, so every background refresh re-downloaded and re-parsed a full M3U even
 * when nothing had changed. Stored beside the playlist URLs in the profile's
 * `iptv_prefs`, keyed by URL, so a profile switch keeps each profile's own
 * validators and a 304 never suppresses a lineup that has no cached rows.
 */
internal object PlaylistCacheHeaders {

    private const val ETAG_PREFIX = "playlist_etag_"
    private const val LASTMOD_PREFIX = "playlist_last_modified_"

    fun get(context: Context, url: String, profileId: String? = null): GuideCacheValidators? {
        val prefs = GuideFiles.prefsFor(context, profileId)
        val etag = prefs.getString(ETAG_PREFIX + url, null)
        val lastModified = prefs.getString(LASTMOD_PREFIX + url, null)
        if (etag == null && lastModified == null) return null
        return GuideCacheValidators(etag, lastModified)
    }

    fun put(
        context: Context,
        url: String,
        etag: String?,
        lastModified: String?,
        profileId: String? = null
    ) {
        val editor = GuideFiles.prefsFor(context, profileId).edit()
        if (etag.isNullOrBlank()) {
            editor.remove(ETAG_PREFIX + url)
        } else {
            editor.putString(ETAG_PREFIX + url, etag.take(IptvHeaderRules.MAX_VALUE_LENGTH))
        }
        if (lastModified.isNullOrBlank()) {
            editor.remove(LASTMOD_PREFIX + url)
        } else {
            editor.putString(LASTMOD_PREFIX + url, lastModified.take(IptvHeaderRules.MAX_VALUE_LENGTH))
        }
        editor.apply()
    }

    fun clear(context: Context, url: String, profileId: String? = null) {
        GuideFiles.prefsFor(context, profileId).edit()
            .remove(ETAG_PREFIX + url)
            .remove(LASTMOD_PREFIX + url)
            .apply()
    }
}

/** One playlist source's last background refresh, counts only (no URL text). */
internal data class PlaylistSourceStatus(
    val atMs: Long = 0L,
    val outcome: String = "never",
    val channels: Int = 0,
    val bytesRead: Long = 0L
)

/**
 * Durable per-source status for H6's diagnostics line. Keyed by the source
 * URL inside the profile's prefs; only the outcome token and counts are
 * stored, and the line that prints them never includes the URL itself.
 */
internal object PlaylistRefreshStore {

    private const val STATUS_PREFIX = "playlist_source_status_"
    const val KEY_PLAYLIST_UPDATED_AT = "playlist_updated_at"
    const val KEY_PLAYLIST_ATTEMPT_AT = "playlist_attempt_at"

    fun status(context: Context, url: String, profileId: String? = null): PlaylistSourceStatus {
        val raw = GuideFiles.prefsFor(context, profileId).getString(STATUS_PREFIX + url, null)
            ?: return PlaylistSourceStatus()
        val parts = raw.split('|')
        if (parts.size < 4) return PlaylistSourceStatus()
        return PlaylistSourceStatus(
            atMs = parts[0].toLongOrNull() ?: 0L,
            outcome = parts[1].takeIf { it.isNotBlank() } ?: "never",
            channels = parts[2].toIntOrNull() ?: 0,
            bytesRead = parts[3].toLongOrNull() ?: 0L
        )
    }

    fun record(
        context: Context,
        url: String,
        atMs: Long,
        outcome: String,
        channels: Int,
        bytesRead: Long,
        profileId: String? = null
    ) {
        val token = outcome.filter { it.isLetterOrDigit() || it == '-' }.take(24).ifBlank { "failed" }
        GuideFiles.prefsFor(context, profileId).edit()
            .putString(STATUS_PREFIX + url, "$atMs|$token|$channels|$bytesRead")
            .apply()
    }
}
