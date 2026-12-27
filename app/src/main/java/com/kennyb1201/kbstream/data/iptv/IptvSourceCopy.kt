package com.kennyb1201.kbstream.data.iptv

import android.content.Context
import com.kennyb1201.kbstream.data.addon.AddonCopyGate
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage

/**
 * Batch G3: copy Live TV sources from another profile.
 *
 * Consumes the Addons copy rule: a PIN-protected source profile is verified
 * through [AddonCopyGate] BEFORE its IPTV store is read. The Guest destination
 * is untouched, and callers only ever receive a draft snapshot - nothing here
 * writes or syncs the destination profile.
 */
object IptvSourceCopy {

    private const val PREFS = "iptv_prefs"

    data class Snapshot(val fields: IptvSetupRules.Fields) {
        val playlistLabels: List<String> = labelsOf(
            fields.playlistUrl,
            fields.extraPlaylistUrls
        )

        val guideLabels: List<String> = labelsOf(
            fields.epgUrl,
            fields.extraEpgUrls
        )

        val hasSources: Boolean
            get() = fields.playlistUrl.isNotBlank() ||
                fields.epgUrl.isNotBlank() ||
                fields.extraPlaylistUrls.isNotBlank() ||
                fields.extraEpgUrls.isNotBlank()

        private fun labelsOf(primary: String, extras: String): List<String> = buildList {
            primary.trim().takeIf { it.isNotEmpty() }?.let { add(safeLabel(it)) }
            IptvSetupRules.splitEntries(extras).forEach { entry ->
                val url = IptvSetupRules.urlOf(entry)
                if (url.isNotEmpty()) add(safeLabel(url))
            }
        }

        private fun safeLabel(url: String): String =
            IptvLocalImportRules.labelOf(url).ifBlank {
                GuideRefreshStatus.sourceLabel(url)
            }
    }

    fun requiresPin(source: ProfileManager.Profile): Boolean =
        AddonCopyGate.requiresPin(source)

    fun verify(source: ProfileManager.Profile, pin: String?): Boolean =
        AddonCopyGate.verify(source, pin)

    /** Guest (and kids, whose setup is locked) destinations are never written. */
    fun canCopyInto(destination: ProfileManager.Profile?): Boolean =
        destination != null && !destination.guest && destination.kidsMaxAge == null

    /**
     * Reads the source profile's IPTV fields only after PIN verification.
     * Null means the PIN was refused (or the source does not exist); an empty
     * snapshot is an unlocked profile with no sources.
     */
    fun readSnapshot(
        context: Context,
        source: ProfileManager.Profile,
        pin: String?
    ): Snapshot? {
        if (!verify(source, pin)) return null
        val prefs = Prefs.file(
            context,
            ProfileStorage.prefsName(source.id, PREFS)
        )
        val raw = IptvSetupRules.Fields(
            playlistUrl = prefs.getString("playlist_url", "").orEmpty(),
            playlistName = prefs.getString("playlist_name", "").orEmpty(),
            epgUrl = prefs.getString("epg_url", "").orEmpty(),
            extraPlaylistUrls = prefs.getString("extra_playlist_urls", "").orEmpty(),
            extraEpgUrls = prefs.getString("extra_epg_urls", "").orEmpty()
        )
        // Managed Free TV lines are profile-local state, never copied as
        // editable text; the destination administers its own Free TV block.
        return Snapshot(IptvSetupRules.displayed(raw))
    }
}
