package com.kennyb1201.kbstream.data.mdblist

import kotlinx.serialization.Serializable

/**
 * The MDBList completion queue's shape and arithmetic, with no Android in the file.
 *
 * A deliberately hand-copied sibling of `TraktCompletionQueueRules` (spec
 * 2026-11-29, audit G10): the two queues hold different entry types, and the spec
 * says to copy the existing queues' arithmetic rather than invent a shared one.
 * What is pinned here is the same three things Simkl's rules pin - coalescing,
 * the backoff schedule and the attempt cap - plus what an unmark takes back.
 *
 * Why it exists: `MdbListClient.pushWatched*` returned the POST's success boolean
 * with no queue behind it, so a completed episode written while MDBList was
 * offline or 429-parked was lost with the session. Local history still had it;
 * MDBList never learned it. A MDBList-only viewer was the one losing completions.
 */

/**
 * What an MDBList write answered, as the completion queue needs it.
 *
 * `postSync` used to collapse every answer to `isSuccessful`, which is exactly
 * the distinction the queue turns on (spec 2026-11-29, audit G10 F2):
 *
 *  - [LANDED]: the write is on the account. Never queued.
 *  - [RETRYABLE]: attempted and did not land - a transport failure, a 5xx or the
 *    429 park (including the interceptor's own budget refusal, which is a
 *    429-shaped answer from this device). Queued.
 *  - [REFUSED]: MDBList looked at the write and said no (a 4xx that is not a
 *    429, or a body whose ids resolved nothing). Replaying cannot fix it, so it
 *    is reported and dropped, never queued.
 */
internal enum class MdbListWriteOutcome {
    LANDED,
    RETRYABLE,
    REFUSED
}

/**
 * Which history write a queued completion replays.
 *
 * Only PUSHES are queued - never a removal - for the reason the BingeCat queue's
 * M2 rule states: a late remove could delete a newer play, and a late re-add
 * could resurrect a title the viewer unmarked.
 *
 * The batch kind is MDBList's own write shape: the player posts a season mark as
 * one `/sync/watched` call carrying several episodes, so that is one entry.
 */
enum class MdbListCompletionKind {
    PUSH_MOVIE,
    PUSH_SHOW,
    PUSH_EPISODES;

    companion object {
        /** The kind a stored entry names, or null for a value this build does not know. */
        fun from(value: String?): MdbListCompletionKind? = entries.firstOrNull { it.name == value }
    }
}

/**
 * One watched-history write waiting for MDBList to accept it.
 *
 * Everything the impl needs to re-fire the write verbatim: the id spellings, the
 * season and the episode list. [profileId] is the profile it was queued under -
 * the store is profile-scoped too, so this is a second wall.
 */
@Serializable
data class MdbListCompletionEntry(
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
    /** Key/account identity that enqueued this write; replay is fenced to it. */
    val accountKey: String = ""
) {

    /** The kind this entry names, or null when the blob outlived a rename. */
    val kindOrNull: MdbListCompletionKind? get() = MdbListCompletionKind.from(kind)

    /** True when the entry carries an id a push can use. */
    val hasId: Boolean get() = imdbId.isNotBlank() || (tmdbId != null && tmdbId > 0)

    /** The write this entry replays, as one string (see the Trakt twin). */
    val targetKey: String
        get() = "$kind|$imdbId|${tmdbId ?: 0}|$season|${episodes.sorted().joinToString(",")}"
}

/**
 * The queue's arithmetic, without Android: the Simkl schedule, copied.
 *
 * 1 min, 5 min, 30 min, 2 h, 12 h, dropped at five attempts. A 429 is NOT a
 * failed attempt here either - it is the park talking (`localPauseMs`), and the
 * drain waits it out instead of walking the entry down this schedule.
 */
internal object MdbListCompletionQueueRules {

    /** How many failed attempts an entry may make before it is dropped. */
    const val MAX_ATTEMPTS = 5

    /** The waits between attempts, indexed by attempts ALREADY made. */
    val BACKOFF_MS: List<Long> = listOf(1L, 5L, 30L, 120L, 720L).map { it * 60_000L }

    /** The wait after [attempts] failed attempts. */
    fun backoffFor(attempts: Int): Long =
        BACKOFF_MS[(attempts - 1).coerceIn(0, BACKOFF_MS.lastIndex)]

    /** When [entry] may be tried again: immediately while it has never been tried. */
    fun dueAt(entry: MdbListCompletionEntry): Long =
        if (entry.attempts <= 0) 0L else entry.lastAttemptAt + backoffFor(entry.attempts)

    /** True when [entry] is due at [nowMs]. */
    fun isDue(entry: MdbListCompletionEntry, nowMs: Long): Boolean = nowMs >= dueAt(entry)

    /** True when [entry] has spent its attempts and must be dropped instead. */
    fun isSpent(entry: MdbListCompletionEntry): Boolean = entry.attempts >= MAX_ATTEMPTS

    /** [incoming] placed into [pending], replacing the same write IN PLACE. */
    fun coalesce(
        pending: List<MdbListCompletionEntry>,
        incoming: MdbListCompletionEntry
    ): List<MdbListCompletionEntry> {
        val index = pending.indexOfFirst { it.targetKey == incoming.targetKey }
        if (index < 0) return pending + incoming
        val previous = pending[index]
        return pending.toMutableList().apply {
            this[index] = incoming.copy(attempts = previous.attempts)
        }
    }

    /** [entry] after a failed attempt, or null when the cap drops it instead. */
    fun afterFailure(
        entry: MdbListCompletionEntry,
        nowMs: Long,
        message: String?
    ): MdbListCompletionEntry? =
        if (isSpent(entry)) null
        else entry.copy(
            attempts = entry.attempts + 1,
            lastAttemptAt = nowMs,
            lastError = message
        )

    /**
     * True when [entry] is a write the unmark of [kind]/[season]/[episodes] takes
     * back: a whole-show unmark cancels everything for the show, an episode
     * unmark cancels the queued episode batches it covers.
     */
    fun covers(
        entry: MdbListCompletionEntry,
        kind: MdbListCompletionKind,
        season: Int,
        episodes: List<Int>
    ): Boolean {
        val entryKind = entry.kindOrNull ?: return false
        return when (kind) {
            MdbListCompletionKind.PUSH_MOVIE -> entryKind == MdbListCompletionKind.PUSH_MOVIE
            // A whole show takes back its own push and every queued episode of
            // it - never a MOVIE entry that happens to share a numeric id.
            MdbListCompletionKind.PUSH_SHOW -> entryKind != MdbListCompletionKind.PUSH_MOVIE
            MdbListCompletionKind.PUSH_EPISODES ->
                entry.season == season &&
                    entryKind == MdbListCompletionKind.PUSH_EPISODES &&
                    (episodes.isEmpty() || entry.episodes.any { it in episodes })
        }
    }
}
