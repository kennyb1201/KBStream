package com.kennyb1201.kbstream.ui.home

import android.content.Context
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.domain.streamengine.EpisodeMatch
import com.kennyb1201.kbstream.data.tmdb.TmdbDetailLookup
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository

/**
 * B1/B2/B3: name healing for the handoff, recovery/drop routes and picker
 * header.
 *
 * A launch that started nameless carries [UNKNOWN_SHOW_NAME] (or an internal
 * raw id) as its display name. That placeholder is never a real show name, and
 * it must not become the expected title a matcher compares releases against,
 * nor the title printed by every episode after it. The shell therefore asks the
 * show's own history row and TMDB detail (by parentId) for a real name before
 * building the next target or the picker header, and only falls back to the
 * placeholder when nothing names the show.
 */
internal fun showNameDisplayClass(raw: String?): String {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty() || upNextNameIsPlaceholder(trimmed)) return "placeholder"
    if (looksLikeRawMediaId(trimmed, hasArtwork = false) ||
        EpisodeMatch.matchableShowTitle(trimmed) == null
    ) {
        return "raw-id"
    }
    return "real"
}

/** A real, non-placeholder, non-raw-id show name, or null. */
internal fun usableShowName(raw: String?, hasArtwork: Boolean = true): String? {
    val candidate = upNextDisplayTitleOrNull(raw, hasArtwork) ?: return null
    return candidate.takeIf { !upNextNameIsPlaceholder(it) }
}

/** The id flavors one show's history can be filed under. */
internal fun showHistoryParentIdForms(parentId: String?): List<String> {
    val id = parentId?.trim().orEmpty()
    if (id.isEmpty()) return emptyList()
    val forms = linkedSetOf(id)
    val lower = id.lowercase()
    when {
        lower.startsWith("tmdb:") -> {
            val number = id.substringAfter(':').substringBefore(':').trim()
            if (number.isNotEmpty()) forms += number
        }
        id.all { it.isDigit() } -> forms += "tmdb:$id"
    }
    return forms.toList()
}

/**
 * The fast, synchronous half of [healShowName]: prefers [preferred] when it is
 * already a real name, then checks TMDB's in-memory detail cache. Used for the
 * non-suspend drop route and as the picker header's first paint so a cached
 * title does not flash the placeholder.
 */
internal fun cachedHealedShowName(
    context: Context,
    parentId: String?,
    preferred: String?,
    hasArtwork: Boolean = true
): String {
    usableShowName(preferred, hasArtwork)?.let { return it }
    val id = parentId?.trim().orEmpty()
    if (id.isNotEmpty()) {
        val cached = runCatching {
            TmdbRepository.getInstance(context).peekCachedDetail(id, "series")
        }.getOrNull()
        usableShowName(cached?.name, true)?.let { return it }
        usableShowName(cached?.title, true)?.let { return it }
    }
    return UNKNOWN_SHOW_NAME
}

/**
 * The shell's one healing rule for a next-episode handoff / recovery target:
 * keep [preferred] when it is real; otherwise read the show's local history
 * rows and then TMDB by parentId. The answer is either a real name or
 * [UNKNOWN_SHOW_NAME] - a raw id can never escape this function.
 */
internal suspend fun healShowName(
    context: Context,
    parentId: String?,
    preferred: String?,
    hasArtwork: Boolean = true
): String {
    usableShowName(preferred, hasArtwork)?.let { return it }
    val id = parentId?.trim().orEmpty()
    if (id.isNotBlank()) {
        val forms = showHistoryParentIdForms(id)
        val fromHistory = runCatching {
            WatchHistoryDatabase.getInstanceScoped(context)
                .watchHistoryDao()
                .getAllForParents(forms)
                .sortedByDescending { it.updatedAt }
                .firstNotNullOfOrNull { row -> usableShowName(row.name, hasArtwork) }
        }.getOrNull()
        if (fromHistory != null) return fromHistory
        val fromTmdb = runCatching {
            val lookup = TmdbRepository.getInstance(context).lookupDetailForRawId(id, "series")
            val detail = (lookup as? TmdbDetailLookup.Found)?.detail
            usableShowName(detail?.name, true) ?: usableShowName(detail?.title, true)
        }.getOrNull()
        if (fromTmdb != null) return fromTmdb
    }
    return UNKNOWN_SHOW_NAME
}
