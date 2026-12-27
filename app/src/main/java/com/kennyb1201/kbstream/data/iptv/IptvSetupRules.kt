package com.kennyb1201.kbstream.data.iptv

/**
 * Batch C: the pure rules behind setup editing, validation, source state and
 * Free TV managed lines. The composables and the ViewModel call these so TV and
 * phone cannot drift apart.
 *
 * No Android types here: every rule is testable on the JVM.
 */
object IptvSetupRules {

    /** Batch C2: the per-profile playlist source cap (primary + extras). */
    const val MAX_SOURCES = 32

    data class Fields(
        val playlistUrl: String = "",
        val playlistName: String = "",
        val epgUrl: String = "",
        val extraPlaylistUrls: String = "",
        val extraEpgUrls: String = ""
    )

    enum class Error {
        MISSING_SOURCE,
        MALFORMED_URL,
        DUPLICATE_SOURCE,
        TOO_MANY_SOURCES
    }

    data class Validation(
        val error: Error? = null,
        val insecure: Boolean = false
    ) {
        val ok: Boolean get() = error == null
    }

    fun isDirty(applied: Fields, draft: Fields): Boolean =
        applied.playlistUrl != draft.playlistUrl ||
            applied.playlistName != draft.playlistName ||
            applied.epgUrl != draft.epgUrl ||
            manualPlaylistExtras(applied.extraPlaylistUrls) != draft.extraPlaylistUrls ||
            manualGuideExtras(applied.extraEpgUrls) != draft.extraEpgUrls

    /** The draft as the working fields are displayed: managed Free TV lines hidden. */
    fun displayed(applied: Fields): Fields = Fields(
        playlistUrl = applied.playlistUrl,
        playlistName = applied.playlistName,
        epgUrl = applied.epgUrl,
        extraPlaylistUrls = manualPlaylistExtras(applied.extraPlaylistUrls),
        extraEpgUrls = manualGuideExtras(applied.extraEpgUrls)
    )

    /** Re-attaches Free TV managed lines after editing the manual draft fields. */
    fun composed(applied: Fields, draft: Fields): Fields = Fields(
        playlistUrl = draft.playlistUrl,
        playlistName = draft.playlistName,
        epgUrl = draft.epgUrl,
        extraPlaylistUrls = mergeManaged(
            manualDraft = draft.extraPlaylistUrls,
            applied = applied.extraPlaylistUrls,
            managed = FreeLineup::isFreeLineupEntry
        ),
        extraEpgUrls = mergeManaged(
            manualDraft = draft.extraEpgUrls,
            applied = applied.extraEpgUrls,
            managed = FreeLineup::isFreeLineupEpgEntry
        )
    )

    fun validate(fields: Fields): Validation {
        val playlistUrls = buildList {
            urlOf(fields.playlistUrl).takeIf { it.isNotEmpty() }?.let(::add)
            splitEntries(fields.extraPlaylistUrls).forEach { entry ->
                val url = urlOf(entry)
                if (url.isNotEmpty()) add(url)
            }
        }
        val guideUrls = buildList {
            urlOf(fields.epgUrl).takeIf { it.isNotEmpty() }?.let(::add)
            splitEntries(fields.extraEpgUrls).forEach { entry ->
                val url = urlOf(entry)
                if (url.isNotEmpty()) add(url)
            }
        }
        if (playlistUrls.isEmpty()) return Validation(Error.MISSING_SOURCE)
        if (playlistUrls.size > MAX_SOURCES) return Validation(Error.TOO_MANY_SOURCES)
        val allUrls = playlistUrls + guideUrls
        if (allUrls.any { !isValidHttpUrl(it) }) return Validation(Error.MALFORMED_URL)
        val playlistLower = playlistUrls.map { it.lowercase() }
        if (playlistLower.distinct().size != playlistLower.size) {
            return Validation(Error.DUPLICATE_SOURCE)
        }
        val guideLower = guideUrls.map { it.lowercase() }
        if (guideLower.distinct().size != guideLower.size) {
            return Validation(Error.DUPLICATE_SOURCE)
        }
        return Validation(insecure = allUrls.any(::isHttpOrPrivate))
    }

    fun splitEntries(raw: String): List<String> =
        raw.split('\n', ';').map { it.trim() }.filter { it.isNotEmpty() }

    /** The URL half of one `<url>|<name>` entry. */
    fun urlOf(entry: String): String =
        entry.substringBefore('|').trim().ifEmpty { entry.trim() }

    /** The display-name half of one `<url>|<name>` entry, if any. */
    fun nameOf(entry: String): String? =
        entry.substringAfter('|', "").trim().takeIf { it.isNotEmpty() }

    fun manualPlaylistExtras(raw: String): String =
        filterEntries(raw, FreeLineup::isFreeLineupEntry)

    fun manualGuideExtras(raw: String): String =
        filterEntries(raw, FreeLineup::isFreeLineupEpgEntry)

    fun mergeManaged(
        manualDraft: String,
        applied: String,
        managed: (String) -> Boolean
    ): String {
        val appliedEntries = splitEntries(applied)
        val appliedManual = appliedEntries.filterNot(managed)
        val draftEntries = splitEntries(manualDraft)
        if (draftEntries == appliedManual) return applied
        val managedEntries = appliedEntries.filter(managed)
        val merged = (draftEntries + managedEntries).distinct()
        if (merged.isEmpty()) return ""
        val separator = separatorOf(manualDraft).takeIf { manualDraft.contains('\n') || manualDraft.contains(';') }
            ?: separatorOf(applied)
        return merged.joinToString(separator.toString())
    }

    /**
     * Batch C3: enabled extras in paint/merge order. Disabled sources keep their
     * config line and are removed only from the work this returns.
     */
    fun effectiveExtraEntries(
        raw: String,
        disabledUrls: Set<String>,
        sourceOrder: List<String>
    ): List<Pair<String, String?>> {
        val entries = splitEntries(raw)
            .map { entry -> urlOf(entry) to nameOf(entry) }
            .filter { (url, _) -> url.isNotEmpty() }
            .filterNot { (url, _) -> isDisabled(url, disabledUrls) }
        if (sourceOrder.isEmpty()) return entries
        val rank = sourceOrder.withIndex().associate { (index, url) -> url.trim().lowercase() to index }
        return entries.sortedBy { (url, _) -> rank[url.trim().lowercase()] ?: Int.MAX_VALUE }
    }

    fun isDisabled(url: String, disabledUrls: Set<String>): Boolean {
        val wanted = urlOf(url).trim()
        if (wanted.isEmpty()) return false
        return disabledUrls.any { it.trim().equals(wanted, ignoreCase = true) }
    }

    /** Batch C3: moves one URL in the saved source order. */
    fun moveSource(order: List<String>, url: String, direction: Int): List<String> {
        if (direction == 0 || url.isBlank()) return order
        val index = order.indexOfFirst { it.trim().equals(url.trim(), ignoreCase = true) }
        if (index < 0) return order
        val target = index + direction
        if (target !in order.indices) return order
        val out = order.toMutableList()
        val moved = out.removeAt(index)
        out.add(target, moved)
        return out
    }

    /** Batch C3: the saved order with sources that are no longer configured removed. */
    fun configuredSourceOrder(order: List<String>, configuredUrls: Collection<String>): List<String> {
        val live = configuredUrls.map { it.trim().lowercase() }.toSet()
        val seen = HashSet<String>()
        return order.filter { url -> seen.add(url.trim().lowercase()) && url.trim().lowercase() in live }
    }

    fun isHttpOrPrivate(rawUrl: String): Boolean {
        val url = urlOf(rawUrl).lowercase()
        if (url.startsWith("http://")) return true
        val host = url.substringAfter("://", "")
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .substringAfterLast('@')
            .substringBefore(':')
        if (host == "localhost" || host.endsWith(".local") || host == "::1" || host == "[::1]") return true
        val parts = host.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size == 4 && parts.all { it in 0..255 }) {
            return parts[0] == 10 ||
                parts[0] == 127 ||
                (parts[0] == 192 && parts[1] == 168) ||
                (parts[0] == 172 && parts[1] in 16..31) ||
                (parts[0] == 169 && parts[1] == 254)
        }
        return false
    }

    fun isValidHttpUrl(rawUrl: String): Boolean {
        val url = urlOf(rawUrl)
        if (url.isEmpty() || url.any { it.isWhitespace() }) return false
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        val rest = url.substringAfter("://")
        val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        return authority.isNotBlank()
    }

    private fun filterEntries(raw: String, managed: (String) -> Boolean): String {
        val entries = splitEntries(raw)
        val kept = entries.filterNot(managed)
        if (kept.size == entries.size) return raw.trim()
        if (kept.isEmpty()) return ""
        return kept.joinToString(separatorOf(raw).toString())
    }

    private fun separatorOf(raw: String): Char = when {
        raw.contains('\n') -> '\n'
        raw.contains(';') -> ';'
        else -> '\n'
    }
}
