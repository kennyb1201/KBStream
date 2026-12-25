package com.kennyb1201.kbstream.data.trakt

import kotlinx.serialization.Serializable

/**
 * The Trakt completion queue's shape and arithmetic, with no Android in the file.
 *
 * Split from [TraktCompletionQueue] for the reason `SimklCompletionQueueRules` is
 * split from its store: dedup, the backoff schedule and the attempt cap are time
 * and identity behaviour, and the only way to pin them is a plain JVM test that
 * does not need a Context.
 *
 * Why it exists (spec 2026-11-29, audit G10): a Trakt history push answered
 * `false` on a transport failure, a 5xx or a 429 park, and the players' in-session
 * latch was the only retry. When the session ended while Trakt was failing, the
 * completion was gone - local history still had it, Trakt never learned it. Simkl
 * and BingeCat already survive that; this is Trakt's queue on the same terms.
 */

/**
 * Which history write a queued completion replays.
 *
 * Only PUSHES are queued: a removal is fire-and-report (see
 * [TraktCompletionQueue.cancelQueuedPushes]), so there is no REMOVE_* value here
 * on purpose - a late re-add would resurrect a title the viewer unmarked.
 *
 * An episode fan-out is one entry PER EPISODE, exactly as the player posts it: a
 * season mark is a list of single-episode writes, not one call.
 */
enum class TraktCompletionKind {
    PUSH_MOVIE,
    PUSH_SHOW,
    PUSH_EPISODE;

    companion object {
        /** The kind a stored entry names, or null for a value this build does not know. */
        fun from(value: String?): TraktCompletionKind? = entries.firstOrNull { it.name == value }
    }
}

/**
 * One watched-history write waiting for Trakt to accept it.
 *
 * Everything the impl needs to re-fire the write verbatim: the id spellings the
 * push carried (`idsFor` resolves one to the other, and a push may have only one)
 * and, for an episode write, its season and episode.
 *
 * [profileId] is the profile the write was made under. Trakt auth is per profile,
 * and the store itself is profile-scoped (see [TraktCompletionQueue]), so this is
 * a second wall rather than the only one.
 *
 * [attempts] / [lastAttemptAt] / [lastError] are the retry bookkeeping owned by
 * [TraktCompletionQueueRules]; a park is NOT an attempt.
 */
@Serializable
data class TraktCompletionEntry(
    val kind: String = "",
    val imdbId: String = "",
    val tmdbId: Int? = null,
    val title: String? = null,
    val season: Int = 0,
    val episodes: List<Int> = emptyList(),
    val profileId: String = "",
    val enqueuedAt: Long = 0L,
    val attempts: Int = 0,
    val lastAttemptAt: Long = 0L,
    val lastError: String? = null,
    /** Stable account identity that enqueued this write; replay is fenced to it. */
    val accountKey: String = ""
) {

    /** The kind this entry names, or null when the blob outlived a rename. */
    val kindOrNull: TraktCompletionKind? get() = TraktCompletionKind.from(kind)

    /** True when the entry carries an id a push can use. */
    val hasId: Boolean get() = imdbId.isNotBlank() || (tmdbId != null && tmdbId > 0)

    /**
     * The write this entry replays, as one string.
     *
     * Queueing the same (title, season, episode) twice collapses to one entry,
     * and this is what decides "the same": the kind, both id spellings and the
     * episode set. A movie or whole-show write has no season and no episodes, so
     * its key is just its ids.
     */
    val targetKey: String
        get() = "$kind|$imdbId|${tmdbId ?: 0}|$season|${episodes.sorted().joinToString(",")}"
}

/**
 * The queue's arithmetic, without Android.
 *
 * The same schedule the Simkl and ratings queues use - 1 min, 5 min, 30 min, 2 h,
 * 12 h, then dropped at five attempts - because a completion that cannot be
 * delivered must not retry in a tight loop and must not live in the queue for
 * ever either. Copied rather than shared: the two trackers' entries are different
 * types, and one arithmetic over both would be a generic queue neither spec asked
 * for.
 *
 * A 429 is NOT a failed attempt: it is the server saying when to ask again, and
 * walking an entry down this schedule for a park would drop a legitimate
 * completion after five 429s that said nothing about the completion itself.
 */
internal object TraktCompletionQueueRules {

    /** How many failed attempts an entry may make before it is dropped. */
    const val MAX_ATTEMPTS = 5

    /** The waits between attempts, indexed by attempts ALREADY made. */
    val BACKOFF_MS: List<Long> = listOf(1L, 5L, 30L, 120L, 720L).map { it * 60_000L }

    /** The wait after [attempts] failed attempts. */
    fun backoffFor(attempts: Int): Long =
        BACKOFF_MS[(attempts - 1).coerceIn(0, BACKOFF_MS.lastIndex)]

    /** When [entry] may be tried again: immediately while it has never been tried. */
    fun dueAt(entry: TraktCompletionEntry): Long =
        if (entry.attempts <= 0) 0L else entry.lastAttemptAt + backoffFor(entry.attempts)

    /** True when [entry] is due at [nowMs]. */
    fun isDue(entry: TraktCompletionEntry, nowMs: Long): Boolean = nowMs >= dueAt(entry)

    /** True when [entry] has spent its attempts and must be dropped instead. */
    fun isSpent(entry: TraktCompletionEntry): Boolean = entry.attempts >= MAX_ATTEMPTS

    /**
     * [incoming] placed into [pending], replacing anything queued for the same
     * write IN PLACE.
     *
     * In place rather than appended, so the queue's order is the order the viewer
     * watched things in. The attempt count carries over: re-queueing the same
     * write proves nothing about whether Trakt will now accept it.
     */
    fun coalesce(
        pending: List<TraktCompletionEntry>,
        incoming: TraktCompletionEntry
    ): List<TraktCompletionEntry> {
        val index = pending.indexOfFirst { it.targetKey == incoming.targetKey }
        if (index < 0) return pending + incoming
        val previous = pending[index]
        return pending.toMutableList().apply {
            this[index] = incoming.copy(attempts = previous.attempts)
        }
    }

    /** [entry] after a failed attempt, or null when the cap drops it instead. */
    fun afterFailure(
        entry: TraktCompletionEntry,
        nowMs: Long,
        message: String?
    ): TraktCompletionEntry? =
        if (isSpent(entry)) null
        else entry.copy(
            attempts = entry.attempts + 1,
            lastAttemptAt = nowMs,
            lastError = message
        )

    /**
     * True when [entry] is a write the unmark of [kind]/[season]/[episodes] takes
     * back.
     *
     * Deliberately generous where that is the safe direction: removing a WHOLE
     * show cancels every queued write for it, and removing episodes cancels that
     * season's queued episode pushes they cover. Nothing here can cancel a write
     * for a different title or a different season.
     */
    fun covers(
        entry: TraktCompletionEntry,
        kind: TraktCompletionKind,
        season: Int,
        episodes: List<Int>
    ): Boolean {
        val entryKind = entry.kindOrNull ?: return false
        return when (kind) {
            TraktCompletionKind.PUSH_MOVIE -> entryKind == TraktCompletionKind.PUSH_MOVIE
            // A whole show takes back its own push and every queued episode of
            // it - but never a MOVIE entry that happens to share a numeric id.
            TraktCompletionKind.PUSH_SHOW -> entryKind != TraktCompletionKind.PUSH_MOVIE
            TraktCompletionKind.PUSH_EPISODE ->
                entry.season == season &&
                    entryKind == TraktCompletionKind.PUSH_EPISODE &&
                    (episodes.isEmpty() || entry.episodes.any { it in episodes })
        }
    }
}
