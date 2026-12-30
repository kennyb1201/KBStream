package com.kennyb1201.kbstream.data.sync

/**
 * Rotating refresh-token parity for the account-shared tracker sessions
 * (release blocker spec 2026-12-11, F6).
 *
 * Trakt, Kitsu and MAL share ONE session per account through sync, and all three
 * rotate the refresh token on every refresh: the old token is consumed by the
 * call that used it. Two devices that refresh before the winner's pair reaches
 * them therefore race, and the loser presents a token that no longer exists -
 * which the server answers with `invalid_grant`, a verdict on the TOKEN and not
 * on the grant.
 *
 * BingeCat already carries the three rules that survive this (generation
 * counter, adopt the sibling's pair instead of refreshing, recover from
 * `invalid_grant`). These are their pure halves, shared so the three other
 * trackers cannot drift into three different orderings:
 *
 *  - a **generation** orders pairs. It only moves forward, so a pair arriving
 *    with an older generation is one this device has already replaced, and
 *    adopting it would undo its own refresh;
 *  - a **refused device never publishes**: a refresh that failed must not put
 *    its dead pair over the account's live one;
 *  - an **expired pair is never adopted**: a sibling's expired pair cannot
 *    authenticate anything, and taking it would turn a recoverable refusal into
 *    a reconnect.
 *
 * Pure, so the cases are JVM tests; [TrackerRefreshTrace] is the diagnostics
 * half.
 */
internal object TrackerRefreshRules {

    /** The pair was refreshed here. */
    const val REFRESHED = "refreshed"

    /** The pair was the sibling's newer one, so nothing was refreshed. */
    const val ADOPTED = "adopted"

    /** The refresh was refused (`invalid_grant` and friends). */
    const val REFUSED = "refused"

    /** The refresh could not reach the service. */
    const val TRANSIENT = "transient"

    /** Nothing was due. */
    const val UNCHANGED = "unchanged"

    /** Recovery after a refused refresh waited for a sibling's pair. */
    const val RECOVERY_WAITED = "waited"

    /** Recovery adopted a sibling's newer pair instead of latching. */
    const val RECOVERY_ADOPTED = "adopted"

    /** Recovery failed and the refusal stands. */
    const val RECOVERY_REFUSED = "refused"

    /** A bounded wait adopted a sibling's newer pair before latching. */
    const val RECOVERY_WAITED_ADOPTED = "waited-adopted"

    /** A bounded wait expired and the refusal stands. */
    const val RECOVERY_WAITED_REFUSED = "waited-refused"

    /** The minted pair reached the account row. */
    const val PUBLISHED = "published"

    /** The publish was attempted and failed. */
    const val PUBLISH_FAILED = "publish-failed"

    /** The publish was not attempted because the publish gate refused it. */
    const val GATED = "gated"

    /**
     * The generation the next mint takes: one past everything this device has
     * seen. Minting on top of the account's generation is what makes the value
     * monotonic across devices, so a pair cannot be "newer" and "older" at once.
     */
    fun nextGeneration(localGeneration: Long, accountGeneration: Long): Long =
        maxOf(localGeneration, accountGeneration.coerceAtLeast(0L)) + 1L

    /**
     * Whether the pair read under the refresh lock is the sibling's rotated one,
     * which must be ADOPTED rather than refreshed.
     *
     * A higher generation is the only evidence: the access token differs on
     * every refresh anyway, and a same-generation pair that differs was already
     * handled by the caller's own "did another waiter refresh" check.
     */
    fun shouldAdopt(
        before: Long,
        after: Long,
        usable: Boolean
    ): Boolean = after > before && usable

    /**
     * Whether a refresh's verdict is a statement about the GRANT - the only
     * shape allowed to end the session once the one recovery re-read has been
     * tried.
     */
    fun isGrantRefusal(outcome: String): Boolean = outcome == REFUSED

    /**
     * Whether this device may publish its pair.
     *
     * A refused refresh leaves a pair the server has already rejected; putting
     * it over the account's copy is how one device's failed race signs every
     * other device out. A device that ADOPTED a pair publishes nothing either -
     * it did not mint anything.
     */
    fun shouldPublish(hasUsablePair: Boolean, adopted: Boolean, generation: Long): Boolean =
        hasUsablePair && !adopted && generation >= 0L

    /**
     * The one diagnostics line per tracker refresh (spec F6). Words and numbers
     * only - never a token, a code, or an account name.
     *
     * The extra fields are optional so older callers keep the exact base line.
     * [generationBefore] names the pair this attempt started from, [recovery]
     * the bounded recovery verdict, [publish] names the publish outcome and its
     * generation, and [publishDeclined] why a push was refused.
     */
    fun line(
        tracker: String,
        generation: Long,
        adopted: Boolean,
        outcome: String,
        generationBefore: Long? = null,
        recovery: String? = null,
        publishDeclined: String? = null,
        publish: String? = null,
        publishGeneration: Long? = null
    ): String = buildString {
        append("tracker.refresh $tracker gen=$generation adopted=$adopted outcome=$outcome")
        if (generationBefore != null) {
            append(" genBefore=$generationBefore genAfter=$generation")
        }
        if (recovery != null) append(" recovery=$recovery")
        if (publish != null) {
            append(" publish=$publish")
            if (publishGeneration != null) append(" publishGen=$publishGeneration")
        }
        if (publishDeclined != null) append(" publish=declined:$publishDeclined")
    }
}
