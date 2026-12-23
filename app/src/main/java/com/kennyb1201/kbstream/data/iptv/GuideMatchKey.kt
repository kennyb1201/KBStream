package com.kennyb1201.kbstream.data.iptv

import android.content.Context
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import java.util.Locale

/**
 * The key a "none of this guide matched this channel" verdict is stored under
 * (spec 2026-12-10, F3).
 *
 * Until now the key carried a per-process nonce, which made every negative row
 * written by the previous process inert by construction. That was deliberate -
 * [GuideRevision] is in-process, so without it a stale "no match" could be
 * believed against a guide that was reimported while the app was closed - but
 * it also made the expensive path routine: every cold process re-resolved every
 * unmatched channel it met. Kenny's lineup has 525 unmatched channels, and his
 * test loop is force-stop, reopen, open the guide.
 *
 * A durable key has to answer the same question the nonce answered: "is this
 * verdict still about these playlist channels and this guide content?". So the
 * key is built from facts that survive a process and only change when a verdict
 * really goes stale:
 *
 *  - the playlist URL and a fingerprint of its channel ids, so a reload that
 *    adds, drops or renames channels invalidates the verdicts that named them;
 *  - each guide source's URL plus its durable import stamp ([GuideImportStamp]),
 *    which moves only when a completed import promoted new rows - a 304 with
 *    unchanged content keeps it, so those verdicts stay trusted.
 *
 * A key that cannot be built honestly is not trusted: a source with no recorded
 * stamp contributes this process's own no-stamp word (see
 * [GuideImportStamp.of]), so the key changes on every process and the old
 * conservative behaviour is back for that install rather than a wrong "no
 * match" being believed.
 */
internal object GuideMatchKey {

    /**
     * The stable prefix every negative row of this shape starts with.
     *
     * It must begin with `no-match:` because that is the DAO's prune predicate
     * (`epgUrl LIKE 'no-match:%'`): a key outside it would never be cleaned up
     * and the match table would collect one dead set per playlist reload.
     */
    const val PREFIX = "no-match:v2:"

    /**
     * The key for "these [guideUrls] matched none of [playlistUrl]'s channels".
     *
     * [guideStamp] answers [GuideImportStamp.of] for a source; the no-stamp word
     * it returns for an install that never recorded one is unique to this
     * process, so the verdict is not trusted across processes.
     */
    fun negative(
        playlistUrl: String,
        playlistFingerprint: String,
        guideUrls: List<String>,
        guideStamp: (String) -> String
    ): String {
        val sources = guideUrls
            .map { it.trim().lowercase(Locale.US) }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
            .joinToString("|") { url -> "$url#${guideStamp(url)}" }
        return PREFIX + playlistUrl.trim() + "#" + playlistFingerprint + ":" + sources
    }

    /**
     * A fingerprint of [channelIds] in the order the playlist holds them.
     *
     * Count first (a channel added AND one dropped still changes it), then an
     * FNV-1a hash over the ids: cheap to compute over an 18k lineup (one pass,
     * no allocation per id beyond the string it already is) and stable across
     * processes, which `String.hashCode` also is but FNV states on purpose.
     */
    fun playlistFingerprint(channelIds: List<String>): String {
        var hash = 0xcbf29ce484222325uL
        channelIds.forEach { id ->
            id.forEach { char ->
                hash = (hash xor char.code.toULong()) * 0x100000001b3uL
            }
            // A separator no channel id contains, so ["ab","c"] and ["a","bc"]
            // are different playlists.
            hash = (hash xor 0x1fuL) * 0x100000001b3uL
        }
        return channelIds.size.toString() + ":" + hash.toString(16)
    }

    /**
     * C5: fingerprint that also covers matcher-input names, so renaming a
     * channel rotates stale no-match verdicts even when its id is unchanged.
     */
    fun playlistMatchFingerprint(channels: List<IptvChannel>): String {
        var hash = 0xcbf29ce484222325uL
        channels.forEach { channel ->
            val fields = listOf(
                channel.id,
                channel.name,
                channel.displayName,
                channel.groupTitle.orEmpty(),
                channel.tvgId.orEmpty(),
                channel.tvgName.orEmpty(),
                channel.providerChannelId.orEmpty()
            ).joinToString("\u001f")
            fields.forEach { char ->
                hash = (hash xor char.code.toULong()) * 0x100000001b3uL
            }
            hash = (hash xor 0x1euL) * 0x100000001b3uL
        }
        return channels.size.toString() + ":" + hash.toString(16)
    }

}

/**
 * When a source's guide channel set changed materially enough to invalidate
 * remembered no-match verdicts.
 *
 * Routine refreshes usually promote the same channel ids with new programs, so
 * keeping the verdict key stable lets the no-match rows survive them. A large
 * channel-id set change is the one thing that can make an old "none of this
 * guide matched" answer wrong, so only then does the stamp move.
 */
internal object GuideMatchRetentionRules {

    /** Symmetric channel-id difference at or above this count is material. */
    const val MATERIAL_CHANNEL_SYMMETRIC_DIFF = 16

    fun isMaterialChannelSetChange(
        previousChannelIds: Set<String>,
        newChannelIds: Set<String>,
    ): Boolean {
        if (previousChannelIds.isEmpty() && newChannelIds.isEmpty()) return false
        if (previousChannelIds.isEmpty() || newChannelIds.isEmpty()) return true
        val changed = (previousChannelIds - newChannelIds).size +
            (newChannelIds - previousChannelIds).size
        return changed >= MATERIAL_CHANNEL_SYMMETRIC_DIFF
    }
}

/**
 * When each guide source last promoted an import, persisted per profile.
 *
 * The stamp is the durable half of [GuideMatchKey]: [GuideRevision] answers
 * "has this source been imported since the process started", which is exactly
 * the question a persisted verdict must not be judged by.
 *
 * Written on the same path that bumps the revision - a completed import that
 * really promoted rows - so a refused empty feed, a 304, or a failed pass
 * leaves the stamp alone and the verdicts that depend on it stay trusted.
 */
internal object GuideImportStamp {

    private const val PREFIX = "guide_import_stamp_"

    private fun prefs(context: Context) =
        Prefs.file(context, ProfileStorage.prefsName(context, GuideFiles.PREFS))

    /**
     * What a source with no recorded stamp answers. Unique to this process, on
     * purpose: a key built from it changes when the app restarts, so an install
     * that has never recorded an import (an older build's guide, a source added
     * but not yet imported) keeps today's conservative behaviour - its negative
     * rows are inert across processes rather than trusted against content
     * nobody can name.
     */
    private val NO_STAMP = "none-" + java.util.UUID.randomUUID().toString()

    /** Whether [url] has a durable recorded stamp. */
    fun hasRecorded(context: Context, url: String): Boolean =
        prefs(context).getString(PREFIX + url.trim(), null)?.isNotBlank() == true

    /** The stamp for [url], or this process's no-stamp word when none was recorded. */
    fun of(context: Context, url: String): String =
        prefs(context).getString(PREFIX + url.trim(), null)
            ?.takeIf { it.isNotBlank() }
            ?: NO_STAMP

    /** Records that [url] promoted an import at [atMs]. */
    fun record(context: Context, url: String, atMs: Long = System.currentTimeMillis()) {
        val normalized = url.trim()
        if (normalized.isEmpty()) return
        prefs(context).edit().putString(PREFIX + normalized, atMs.toString()).apply()
    }

    /** Forgets [url]'s stamp (a source that was removed). */
    fun clear(context: Context, url: String) {
        prefs(context).edit().remove(PREFIX + url.trim()).apply()
    }
}
