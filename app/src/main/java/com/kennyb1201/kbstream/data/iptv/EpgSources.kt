package com.kennyb1201.kbstream.data.iptv

/**
 * Batch B5: the guide sources Playlist Setup lists, and the rule that takes one
 * back out.
 *
 * A view over the existing `epg_url` / `extra_epg_urls` pair plus the managed
 * Xumo adapter flag - nothing here is persisted. Labels are host-only
 * ([GuideRefreshStatus.sourceLabel]) so a credential guide URL never paints.
 */
object EpgSources {

    data class Source(
        val url: String,
        val label: String,
        val isPrimary: Boolean,
        /** True for the built-in Free TV Xumo adapter (not a typed line). */
        val isManaged: Boolean = false,
        /** Batch C3: disabled guide sources keep config, fetch nothing. */
        val enabled: Boolean = true
    )

    fun rows(
        epgUrl: String,
        extraEpgUrls: String,
        xumoApplied: Boolean = false,
        disabledUrls: Set<String> = emptySet(),
        sourceOrder: List<String> = emptyList()
    ): List<Source> {
        val rows = ArrayList<Source>()
        val seen = HashSet<String>()
        fun add(url: String, primary: Boolean, managed: Boolean = false) {
            val trimmed = url.trim()
            if (trimmed.isEmpty()) return
            if (!seen.add(trimmed.lowercase())) return
            rows += Source(
                url = trimmed,
                label = if (trimmed == XumoGuide.SOURCE_KEY) {
                    IptvText.freeTvName()
                } else {
                    GuideRefreshStatus.sourceLabel(trimmed)
                },
                isPrimary = primary,
                isManaged = managed,
                enabled = !IptvSetupRules.isDisabled(trimmed, disabledUrls)
            )
        }
        add(epgUrl, primary = true)
        val extras = entries(extraEpgUrls).distinctBy { it.lowercase() }
        val ordered = if (sourceOrder.isEmpty()) {
            extras
        } else {
            val rank = sourceOrder.withIndex().associate { (index, url) ->
                url.trim().lowercase() to index
            }
            extras.sortedBy { url -> rank[url.lowercase()] ?: Int.MAX_VALUE }
        }
        ordered.forEach { url ->
            add(url, primary = false, managed = FreeLineup.isFreeLineupEpgEntry(url))
        }
        if (xumoApplied) add(XumoGuide.SOURCE_KEY, primary = false, managed = true)
        return rows
    }

    /**
     * The extras blob after removing [url], keeping the blob's own separator
     * and every other line byte-for-byte. The primary slot is the caller's
     * (the ViewModel clears `epg_url` when it matches).
     */
    fun removeEntry(extraEpgUrls: String, url: String): String {
        val wanted = url.trim()
        if (wanted.isEmpty()) return extraEpgUrls
        val raw = extraEpgUrls.trim()
        if (raw.isEmpty()) return extraEpgUrls
        val separator = when {
            raw.contains('\n') -> '\n'
            raw.contains(';') -> ';'
            else -> null
        }
        val parts = if (separator == null) listOf(raw) else raw.split(separator)
        val kept = parts
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filterNot { it.equals(wanted, ignoreCase = true) }
        if (kept.size == parts.count { it.trim().isNotEmpty() }) return extraEpgUrls
        return if (separator == null) "" else kept.joinToString(separator.toString())
    }

    private fun entries(raw: String): List<String> =
        raw.split('\n', ';').map { it.trim() }.filter { it.isNotEmpty() }
}
