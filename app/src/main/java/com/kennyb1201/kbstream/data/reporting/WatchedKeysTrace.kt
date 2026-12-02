package com.kennyb1201.kbstream.data.reporting

/**
 * What the Detail page's watched-episode legs and merge last did, in one line
 * per title (spec 2026-12-02).
 *
 * The field report was "the eye on the poster is lit but every episode card is
 * bare on the TV, and the phone on the same account ticks them". Those two
 * marks come from different pipelines: the eye reads the persisted
 * show-level cache, which survives a tracker that cannot answer, while the
 * ticks are built from live per-show leg reads plus this profile's local
 * history rows. So the report is either "a leg went quiet" or "the merge never
 * put the keys on screen", and the diagnostics paste could not say which:
 * [com.kennyb1201.kbstream.ui.detail.DetailViewModel]'s `watched leg` lines
 * are logcat-only (a release APK carries none), and no line said how many keys
 * were published or whether the publish replaced or held.
 *
 * Counts and outcomes only - never a title, an id or an episode.
 *
 * One line, overwritten per load: it describes the title on screen now, not a
 * history, so it does not belong in [DetailTrace]'s focus ring.
 */
internal object WatchedKeysTrace {

    private val lock = Any()

    /** One entry per tracker leg, in the order the load reads them. */
    private val legs = LinkedHashMap<String, String>()

    /** The last publish: what it read, what it published, and how it decided. */
    private var publish: String? = null

    /** The id flavors this load asked the legs with, when the load said. */
    private var ids: String? = null

    /**
     * A new title owns the line. Called from the full load's wipe, never from
     * the freshness gate's fast path - that path is the same title by
     * construction and must keep the legs it already recorded.
     */
    fun beginLoad() {
        synchronized(lock) {
            legs.clear()
            publish = null
            ids = null
        }
    }

    /**
     * The id flavors the legs were asked with, for the same one line.
     *
     * The 16:27 paste reads `watched: simkl=no-answer mdblist=0 trakt=0
     * bingecat=no-answer | local=0 keys=0 swap=yes all-legs=no`, and that line
     * cannot say whether the page asked with two ids that a tracker knows and
     * heard nothing, or with one id nothing knows. Those are different faults
     * with the same symptom, and the next report has to tell them apart instead
     * of sending one more guess at the tick path.
     *
     * Kinds and a count only - never a title, an id or an episode.
     */
    fun noteIds(forms: Collection<String>) {
        val present = forms.filter { it.isNotBlank() }
        val kinds = buildList {
            if (present.any { it.startsWith("tt") }) add("tt")
            if (present.any { it.startsWith("tmdb:") }) add("tmdb")
            if (present.any { !it.startsWith("tt") && !it.startsWith("tmdb:") }) add("route")
        }
        synchronized(lock) {
            ids = "ids=${present.size}" +
                (if (kinds.isEmpty()) "" else "(${kinds.joinToString(",")})")
        }
    }

    /**
     * One leg answered (its episode count), or answered nothing.
     *
     * `no-answer` is the state that matters: it is a leg that could not read
     * this show (a 429 park with no snapshot, no token, a failed fetch), and
     * the merge keeps whatever it already held for it. A `(Cause)` beside it is
     * the throw that caused it.
     */
    fun noteLeg(
        leg: String,
        episodes: Set<Pair<Int, Int>>?,
        cause: Throwable? = null,
        /**
         * Where an answered set came from, when it was not this read - `cached`
         * is the last good set replayed because the leg could not answer
         * (2026-12-02). Without it the line claims a live answer for a
         * parked leg, which is the one thing this trace exists to rule out.
         */
        detail: String? = null
    ) {
        val outcome =
            when {
                episodes != null -> episodes.size.toString() +
                    (detail?.takeIf { it.isNotBlank() }?.let { "($it)" } ?: "")
                cause != null -> "no-answer(${cause.javaClass.simpleName})"
                else -> "no-answer"
            }

        synchronized(lock) { legs[leg] = outcome }
    }

    /**
     * The merge published [mergedKeys] keys from [localRows] local rows.
     *
     * @param replaced whether this publish swapped the set on screen. `held`
     *   means [com.kennyb1201.kbstream.data.watched.WatchedKeysRebuild] kept a
     *   complete set and only took the local slice's new keys.
     * @param complete whether every configured leg had answered for this show
     *   by then.
     */
    fun notePublish(
        localRows: Int,
        mergedKeys: Int,
        replaced: Boolean,
        complete: Boolean
    ) {
        synchronized(lock) {
            publish =
                "local=$localRows keys=$mergedKeys " +
                "swap=${if (replaced) "yes" else "held"} " +
                "all-legs=${if (complete) "yes" else "no"}"
        }
    }

    /**
     * `watched: simkl=780 mdblist=0 trakt=no-answer bingecat=12 | local=1
     * keys=793 swap=yes all-legs=no`, or null before a Detail page has read
     * anything.
     */
    fun summary(): String? =
        synchronized(lock) {
            if (legs.isEmpty() && publish == null) {
                return null
            }

            val legText =
                if (legs.isEmpty()) {
                    "no-legs"
                } else {
                    legs.entries.joinToString(" ") { (leg, outcome) -> "$leg=$outcome" }
                }
            val idText = ids?.let { " | $it" }.orEmpty()

            publish?.let { "watched: $legText$idText | $it" }
                ?: "watched: $legText$idText"
        }

    /** Clears the line (tests). */
    fun reset() = beginLoad()
}
