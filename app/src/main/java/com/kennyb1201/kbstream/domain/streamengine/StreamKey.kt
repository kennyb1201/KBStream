package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.AddonIdentity
import com.kennyb1201.kbstream.data.addon.Stream

/**
 * SourcePicker Batch A6: one collision-free, stable identity for a source row.
 *
 * The old identity was `url ?: infoHash ?: title ?: name ?: ""`, so a blank
 * row shared the empty string with every other blank row, a season pack's
 * files shared a hash, and two add-ons serving one URL shared an attribution.
 * The key now names the add-on install (Addons B URL identity), the normalized
 * hash, the file index, the URL, and an ordinal for duplicates/blank rows.
 *
 * Assigned when the row arrives and stored on the row, so ranking, dedupe,
 * add-on memory, language demotion, launch handoff and player skip logic all
 * read one answer. It also never flips between progressive and final publish:
 * both passes read the same stored key.
 */
internal object StreamKey {

    /** Identity used when a row has no attributable add-on install. */
    const val UNKNOWN_ADDON = "unknown"

    /** Credential-free identity of one add-on install, by manifest URL. */
    fun addonIdentity(manifestUrl: String?): String {
        val canonical = AddonIdentity.canonicalUrl(manifestUrl)
        return if (canonical.isEmpty()) UNKNOWN_ADDON else AddonIdentity.keyOf(canonical)
    }

    /** Normalized infohash: trimmed and lowercase; empty when absent. */
    fun normalizeHash(raw: String?): String = raw?.trim()?.lowercase().orEmpty()

    /** The part of the key before the duplicate ordinal. */
    fun baseOf(stream: Stream, addonKey: String?): String {
        val addon = addonKey?.trim()?.takeIf { it.isNotEmpty() } ?: UNKNOWN_ADDON
        val hash = normalizeHash(stream.infoHash)
        val url = stream.url?.trim().orEmpty()
        val fileIdx = stream.fileIdx?.toString() ?: "-"
        val blank = hash.isEmpty() && url.isEmpty()
        val address = if (blank) "blank" else "$hash|$fileIdx|$url"
        return "$addon|$address"
    }

    /** Full key for [stream] at arrival, with [ordinal] for repeated shapes. */
    fun of(stream: Stream, addonKey: String?, ordinal: Int): String =
        "${baseOf(stream, addonKey)}|#$ordinal"

    /** The identity already stored on [stream], or a deterministic fallback. */
    fun of(stream: Stream): String =
        stream.sourceKey?.takeIf { it.isNotBlank() }
            ?: of(
                stream = stream,
                addonKey = stream.addonKey ?: stream.addonName,
                ordinal = 0
            )
}
