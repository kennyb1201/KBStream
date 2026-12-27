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

    /** Batch D1: cleartext or private/LAN source URLs warn-and-allow at add. */
    fun isHttpOrPrivate(rawUrl: String): Boolean {
        val url = urlOf(rawUrl)
        if (url.isEmpty()) return false
        val scheme = IptvUrlPolicy.schemeOf(url)
        if (scheme == "http") return true
        return scheme == "https" && IptvUrlPolicy.isPrivateOrLan(url)
    }

    fun isValidHttpUrl(rawUrl: String): Boolean {
        val url = urlOf(rawUrl)
        if (url.isEmpty() || url.any { it.isWhitespace() }) return false
        // Batch G4: an imported local file is addressed by its app-private
        // key; typed file:/content:/intent: URLs still fail the URL policy.
        if (IptvLocalImportRules.isLocalKey(url)) return true
        if (!IptvUrlPolicy.allowsAssetUrl(url)) return false
        return IptvUrlPolicy.hostOf(url).isNotBlank()
    }

    /** Batch G5: paste into a one-per-line field appends, never replaces. */
    fun appendPastedLine(existing: String, pasted: String): String {
        val lines = pasted.replace("\r\n", "\n").replace('\r', '\n')
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (lines.isEmpty()) return existing
        val added = lines.joinToString("\n")
        if (existing.isBlank()) return added
        return if (existing.endsWith("\n")) existing + added else existing + "\n" + added
    }

    /** Batch G3/G4: add one playlist source to a draft (primary first, else extras). */
    fun addPlaylistSource(
        draft: Fields,
        rawUrl: String,
        name: String? = null
    ): Fields {
        val url = rawUrl.trim()
        if (url.isEmpty() || hasPlaylistSource(draft, url)) return draft
        val entry = name?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { "$url|$it" }
            ?: url
        return if (draft.playlistUrl.isBlank()) {
            draft.copy(playlistUrl = url)
        } else {
            draft.copy(extraPlaylistUrls = appendPastedLine(draft.extraPlaylistUrls, entry))
        }
    }

    /** Batch G4: add one guide source to a draft (primary first, else extras). */
    fun addGuideSource(draft: Fields, rawUrl: String): Fields {
        val url = rawUrl.trim()
        if (url.isEmpty() || hasGuideSource(draft, url)) return draft
        return if (draft.epgUrl.isBlank()) {
            draft.copy(epgUrl = url)
        } else {
            draft.copy(extraEpgUrls = appendPastedLine(draft.extraEpgUrls, url))
        }
    }

    fun playlistSourceCount(fields: Fields): Int {
        val primary = urlOf(fields.playlistUrl).takeIf { it.isNotEmpty() }.let { if (it == null) 0 else 1 }
        val extras = splitEntries(fields.extraPlaylistUrls)
            .map(::urlOf)
            .count { it.isNotEmpty() }
        return primary + extras
    }

    fun hasPlaylistSource(fields: Fields, rawUrl: String): Boolean {
        val wanted = urlOf(rawUrl)
        if (wanted.isEmpty()) return false
        val urls = buildList {
            urlOf(fields.playlistUrl).takeIf { it.isNotEmpty() }?.let(::add)
            splitEntries(fields.extraPlaylistUrls).map(::urlOf).forEach { url ->
                if (url.isNotEmpty()) add(url)
            }
        }
        return urls.any { it.equals(wanted, ignoreCase = true) }
    }

    fun hasGuideSource(fields: Fields, rawUrl: String): Boolean {
        val wanted = urlOf(rawUrl)
        if (wanted.isEmpty()) return false
        val urls = buildList {
            urlOf(fields.epgUrl).takeIf { it.isNotEmpty() }?.let(::add)
            splitEntries(fields.extraEpgUrls).map(::urlOf).forEach { url ->
                if (url.isNotEmpty()) add(url)
            }
        }
        return urls.any { it.equals(wanted, ignoreCase = true) }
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
