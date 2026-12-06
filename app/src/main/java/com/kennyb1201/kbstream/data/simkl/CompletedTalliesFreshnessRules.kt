package com.kennyb1201.kbstream.data.simkl

/**
 * When the completed-shows tallies may answer from their cache after a watched
 * write (2026-12-06, the request cut).
 *
 * Every watched write drops these tallies, because a finished show moves into
 * Simkl's `completed` list and the Continue Watching rail reads that list to
 * decide whether a show has aired episodes left. Dropping them is correct; doing
 * it *per episode* was not. The tallies are the whole completed library, 1-10
 * paged reads, and a binge marked one episode every few minutes - so a session
 * that watched four episodes paid for the same walk four times, on a figure only
 * a *finished show* moves.
 *
 * The rule: a write marks the answer stale, but the answer keeps answering for
 * [WRITE_GRACE_MS]. A binge collapses to one walk per grace window, and a show
 * finished inside the window reaches the rail one window later instead of
 * immediately. That delay is the whole cost, and it is invisible next to a
 * request budget the entire account shares.
 *
 * The DISK copy is still deleted on a write (see the repository): a restart must
 * not come back with tallies older than the write. Only the in-process answer is
 * trusted through the window, which is exactly the window in which this process
 * performed the write and therefore knows what it changed.
 *
 * Pure, so the arithmetic is pinned by a test rather than read off the caller.
 */
internal object CompletedTalliesFreshnessRules {

    /**
     * How long after a watched write the previous tallies may still answer.
     *
     * Five minutes: long enough that a binge's several episode marks cost one
     * walk between them, short enough that a show finished during the credits is
     * on the rail before the next episode ends.
     */
    const val WRITE_GRACE_MS = 5L * 60L * 1_000L

    /**
     * Whether an answer fetched at [fetchedAtMs] may be served at [nowMs].
     *
     * [staleSinceMs] is when the last watched write marked it stale, or 0 when
     * nothing has. An answer past its own [ttlMs] is never served - the write
     * grace only ever SHORTENS a life that the TTL already allowed, never
     * extends one.
     */
    fun mayServeCached(
        staleSinceMs: Long,
        fetchedAtMs: Long,
        nowMs: Long,
        ttlMs: Long
    ): Boolean {
        if (nowMs - fetchedAtMs >= ttlMs) return false
        if (staleSinceMs <= 0L) return true
        return nowMs - staleSinceMs < WRITE_GRACE_MS
    }
}
