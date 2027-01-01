package com.kennyb1201.kbstream.data.reporting

/**
 * What the review rail's two legs did, in one line per Detail load
 * (spec 2026-11-22, F3).
 *
 * The rail is fed by two independent reads - TMDB's paginated reviews and
 * Trakt's comments - and a paste could not tell "the Trakt leg never fired"
 * from "it fired and returned nothing" from "it landed and was overwritten".
 * That is exactly the question the MobLand report needed answered by hand, so
 * each leg records its outcome here.
 *
 * One line, overwritten per load: it is a statement about the title on screen
 * now, not a history. That is why it is not folded into [DetailTrace]'s
 * sixteen-line ring, which is focus history and would evict the walk a trap
 * report exists to show.
 *
 * Counts and reasons only - never a title, an id or review text.
 */
internal object ReviewsTrace {

    private val lock = Any()

    /** Reviews the TMDB leg published, or null before it has answered. */
    private var tmdb: Int? = null

    /** Trakt's count, or `empty:<reason>` for a leg that answered nothing. */
    private var trakt: String? = null

    /** A1/A2: review language sent and how many rows the fence dropped. */
    private var language: String? = null
    private var filtered: Int? = null
    private var targetLanguage: String? = null
    private var englishOnly: Boolean? = null

    /** C1: per-leg counts before and after the language filter. */
    private var tmdbPre: Int? = null
    private var tmdbPost: Int? = null
    private var traktPre: Int? = null
    private var traktPost: Int? = null

    /** C1: anchor index and scroll offset applied on entry/user action. */
    private var anchorIndex: Int? = null
    private var anchorScroll: Int? = null

    /** A new Detail load owns the line: the previous title's legs are not it. */
    fun beginLoad() {
        synchronized(lock) {
            tmdb = null
            trakt = null
            language = null
            filtered = null
            targetLanguage = null
            englishOnly = null
            tmdbPre = null
            tmdbPost = null
            traktPre = null
            traktPost = null
            anchorIndex = null
            anchorScroll = null
        }
    }

    /** The TMDB leg published [count] reviews. */
    fun noteTmdb(count: Int) {
        synchronized(lock) { tmdb = count }
    }

    /** The Trakt leg published [count] comments. */
    fun noteTrakt(count: Int) {
        synchronized(lock) { trakt = count.toString() }
    }

    /**
     * The Trakt leg answered nothing, and why: `no-token`, `none` (zero
     * comments), `guard` (the page was retargeted), or `error:<reason>`.
     */
    fun noteTraktEmpty(reason: String) {
        synchronized(lock) { trakt = "empty:$reason" }
    }

    /** A1/A2/A4: the language fence's request and drop count (counts only). */
    fun noteLanguageFence(
        language: String,
        targetLanguage: String,
        englishOnly: Boolean,
        filtered: Int
    ) {
        synchronized(lock) {
            this.language = language
            this.filtered = filtered
            this.targetLanguage = targetLanguage
            this.englishOnly = englishOnly
        }
    }

    /** C1: leg counts before/after filter, counts only. */
    fun noteLegCounts(tmdbPre: Int, tmdbPost: Int, traktPre: Int, traktPost: Int) {
        synchronized(lock) {
            this.tmdbPre = tmdbPre
            this.tmdbPost = tmdbPost
            this.traktPre = traktPre
            this.traktPost = traktPost
        }
    }

    /** C1: anchor index/scroll applied on entry or a user sort/load-more. */
    fun noteAnchor(index: Int, scroll: Int) {
        synchronized(lock) {
            anchorIndex = index
            anchorScroll = scroll
        }
    }

    /** `reviews: tmdb=3 trakt=12 ...`, or null before a load has answered. */
    fun summary(): String? =
        synchronized(lock) {
            if (tmdb == null && trakt == null) {
                null
            } else {
                "reviews: tmdb=${tmdb ?: "pending"} trakt=${trakt ?: "pending"}" +
                    " lang=${language ?: "pending"} target=${targetLanguage ?: "pending"}" +
                    " englishOnly=${englishOnly?.let { if (it) 1 else 0 } ?: "pending"}" +
                    " filtered=${filtered ?: 0}" +
                    " tmdbPre=${tmdbPre ?: "pending"} tmdbPost=${tmdbPost ?: "pending"}" +
                    " traktPre=${traktPre ?: "pending"} traktPost=${traktPost ?: "pending"}" +
                    " anchor=${anchorIndex ?: "pending"} scroll=${anchorScroll ?: "pending"}"
            }
        }

    /** Clears the line (tests). */
    fun reset() = beginLoad()
}
