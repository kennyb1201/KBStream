package com.kennyb1201.kbstream.data.reporting

/**
 * Batch D (spec 2026-12-18): one bounded `detail.tags:` line for the last
 * Detail open. It names placement vs starvation without ever naming a keyword
 * (kids rule: keyword names never reach diagnostics); counts and controlled
 * tokens only.
 */
internal data class DetailTagsSnapshot(
    val genres: Int,
    val resolved: Int,
    val unresolved: Int,
    val keywords: Int,
    val source: String,
    val completeness: String,
    val tab: String,
    val kids: Boolean,
    val parked: Boolean,
    val synthetic: Boolean,
    val genreSrc: String,
    val detailGenres: Int,
    val metaGenres: Int
)

private val TAGS_SOURCES = setOf("mem", "disk", "net", "shared", "none")
private val TAGS_COMPLETENESS = setOf("full", "rail", "hero", "none")
private val TAGS_TABS = setOf(
    "episodes", "details", "ratings", "cast", "more_like_this", "reviews", "media", "none"
)
private val TAGS_GENRE_SOURCES = setOf("tmdb", "meta", "tvdb", "none")

private fun safeTagsToken(value: String, allowed: Set<String>, fallback: String): String =
    value.trim().lowercase().takeIf { it in allowed } ?: fallback

private fun boundedCount(value: Int): Int = value.coerceIn(0, 999_999)

/** Formats the one bounded, single-line diagnostics record. No names. */
internal fun formatDetailTagsLine(snapshot: DetailTagsSnapshot): String =
    "detail.tags: genres=${boundedCount(snapshot.genres)}" +
        " resolved=${boundedCount(snapshot.resolved)}" +
        " unresolved=${boundedCount(snapshot.unresolved)}" +
        " keywords=${boundedCount(snapshot.keywords)}" +
        " source=${safeTagsToken(snapshot.source, TAGS_SOURCES, "none")}" +
        " completeness=" +
        safeTagsToken(snapshot.completeness, TAGS_COMPLETENESS, "none") +
        " tab=${safeTagsToken(snapshot.tab, TAGS_TABS, "none")}" +
        " kids=${snapshot.kids}" +
        " parked=${snapshot.parked}" +
        " synthetic=${snapshot.synthetic}" +
        " genreSrc=${safeTagsToken(snapshot.genreSrc, TAGS_GENRE_SOURCES, "none")}" +
        " detailGenres=${boundedCount(snapshot.detailGenres)}" +
        " metaGenres=${boundedCount(snapshot.metaGenres)}"

/**
 * The latest Detail open's tag state. Process-wide and overwritten per open so
 * a paste taken from Settings after leaving Detail still describes the page the
 * viewer last saw. Absent until a Detail page has been opened.
 */
internal object DetailTagsDiagnostics {

    private val lock = Any()

    private var last: DetailTagsSnapshot? = null

    fun record(snapshot: DetailTagsSnapshot) {
        synchronized(lock) { last = snapshot }
    }

    /** The formatted line, or null before any Detail page has opened. */
    fun line(): String? {
        val snapshot = synchronized(lock) { last } ?: return null
        return formatDetailTagsLine(snapshot)
    }

    /** Clears the record (tests). */
    fun reset() {
        synchronized(lock) { last = null }
    }
}
