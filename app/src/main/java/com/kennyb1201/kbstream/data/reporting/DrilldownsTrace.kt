package com.kennyb1201.kbstream.data.reporting

/**
 * Diagnostics for the drilldown surfaces (Drilldowns G6).
 *
 * One bounded record of counts only: rails painted/failed, paging depth, the
 * genre id sent to each media type, pin scope, and the source fan-out size.
 * Never a title, list name, id or URL - the paste is public and these numbers
 * are all a field report needs to tell a bounded load from an unbounded one.
 */
internal object DrilldownsTrace {

    private const val MAX_GENRES = 64

    private val lock = Any()

    private var folderLine: String? = null
    private var catalogLine: String? = null
    private var studioLine: String? = null
    private var pinLine: String? = null
    private var folderPagingDepth: Int = 0

    private data class GenrePair(var movie: Int? = null, var tv: Int? = null)

    private val genrePairs = LinkedHashMap<Int, GenrePair>()

    fun recordFolder(
        railsPainted: Int,
        railsFailed: Int,
        pagingDepth: Int,
        pinScope: String,
        sourceFanOut: Int
    ) {
        synchronized(lock) {
            folderPagingDepth = pagingDepth.coerceAtLeast(0)
            folderLine = "drilldowns.folder: railsPainted=${railsPainted.coerceAtLeast(0)} " +
                "railsFailed=${railsFailed.coerceAtLeast(0)} " +
                "pagingDepth=${folderPagingDepth.coerceAtLeast(0)} " +
                "pinScope=${pinScope.takeIf { it == "profile-folder" } ?: "manifest"} " +
                "sources=${sourceFanOut.coerceAtLeast(0)}"
        }
    }

    fun recordFolderPaging(pagingDepth: Int) {
        synchronized(lock) {
            folderPagingDepth = maxOf(folderPagingDepth, pagingDepth)
            val line = folderLine ?: return
            folderLine = line.replace(
                Regex("pagingDepth=\\d+"),
                "pagingDepth=$folderPagingDepth"
            )
        }
    }

    fun recordCatalog(pagingDepth: Int, loaded: Int, visible: Int, toolsActive: Boolean) {
        synchronized(lock) {
            catalogLine = "drilldowns.catalog: pagingDepth=${pagingDepth.coerceAtLeast(0)} " +
                "loaded=${loaded.coerceAtLeast(0)} visible=${visible.coerceAtLeast(0)} " +
                "toolsActive=$toolsActive"
        }
    }

    fun recordStudio(railQueries: Int, resolutions: Int) {
        synchronized(lock) {
            studioLine = "drilldowns.studio: rails=${railQueries.coerceAtLeast(0)} " +
                "resolutions=${resolutions.coerceAtLeast(0)}"
        }
    }

    fun recordPinScope(profile: String?, folder: String?, pinned: Boolean) {
        synchronized(lock) {
            val scope = if (profile.isNullOrBlank() || folder.isNullOrBlank()) {
                "profile"
            } else {
                "profile-folder"
            }
            pinLine = "drilldowns.pin: scope=$scope pinned=$pinned"
        }
    }

    /** One mapped id per media type; numbers only, bounded by [MAX_GENRES]. */
    fun noteGenreId(canonicalId: Int, isTv: Boolean, sentId: Int?) {
        synchronized(lock) {
            val pair = genrePairs.getOrPut(canonicalId) {
                if (genrePairs.size >= MAX_GENRES) {
                    val eldest = genrePairs.keys.iterator()
                    if (eldest.hasNext()) {
                        eldest.next()
                        eldest.remove()
                    }
                }
                GenrePair()
            }
            if (isTv) pair.tv = sentId else pair.movie = sentId
        }
    }

    /** The lines for the diagnostics paste, in stable order. */
    fun lines(): List<String> = synchronized(lock) {
        val out = mutableListOf<String>()
        pinLine?.let { out += it }
        folderLine?.let { out += it }
        catalogLine?.let { out += it }
        studioLine?.let { out += it }
        genrePairs.forEach { (canonicalId, pair) ->
            out += "drilldowns.genre: id=$canonicalId " +
                "movie=${pair.movie?.toString() ?: "none"} " +
                "tv=${pair.tv?.toString() ?: "none"}"
        }
        out
    }

    /** Test hook: forget every recorded line. */
    fun resetForTest() {
        synchronized(lock) {
            folderLine = null
            catalogLine = null
            studioLine = null
            pinLine = null
            folderPagingDepth = 0
            genrePairs.clear()
        }
    }
}
