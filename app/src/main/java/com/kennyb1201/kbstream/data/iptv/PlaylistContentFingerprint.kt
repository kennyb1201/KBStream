package com.kennyb1201.kbstream.data.iptv

import android.content.Context
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import java.security.MessageDigest

/**
 * A content fingerprint for one cached playlist, persisted beside the cache.
 *
 * The fingerprint changes whenever a same-URL refresh changes the channel
 * lineup, so caches that key only on playlist URLs (the sports prewarm bundle)
 * cannot adopt a stale lineup inside their TTL. It carries no names or URLs.
 */
internal object PlaylistContentFingerprint {

    private const val PREFS_BASE = "iptv_prefs"
    private const val KEY_PREFIX = "playlist_content_fp_"

    fun read(context: Context, playlistUrl: String, profileId: String? = null): String =
        prefs(context, profileId).getString(key(playlistUrl), "").orEmpty()

    fun record(
        context: Context,
        playlistUrl: String,
        channels: List<IptvChannel>,
        profileId: String? = null
    ) {
        val raw = buildString {
            channels.forEach { channel ->
                append(channel.id).append('|')
                append(channel.name).append('|')
                append(channel.displayName).append('|')
                append(channel.streamUrl).append('|')
                append(channel.groupTitle.orEmpty()).append('|')
                append(channel.tvgId.orEmpty()).append('|')
                append(channel.tvgName.orEmpty()).append('|')
                append(channel.providerChannelId.orEmpty()).append('\n')
            }
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
        prefs(context, profileId).edit().putString(key(playlistUrl), digest).apply()
    }

    fun clear(context: Context, playlistUrl: String, profileId: String? = null) {
        prefs(context, profileId).edit().remove(key(playlistUrl)).apply()
    }

    private fun key(playlistUrl: String): String =
        KEY_PREFIX + playlistUrl.trim().lowercase().hashCode().toUInt().toString(16)

    private fun prefs(context: Context, profileId: String? = null) =
        Prefs.file(
            context.applicationContext,
            when {
                profileId == null -> ProfileStorage.prefsName(context.applicationContext, PREFS_BASE)
                profileId == ProfileStorage.activeProfileId(context.applicationContext) ->
                    ProfileStorage.prefsName(context.applicationContext, PREFS_BASE)
                else -> ProfileStorage.prefsName(profileId, PREFS_BASE)
            }
        )
}
