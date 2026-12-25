package com.kennyb1201.kbstream.data.anime

/**
 * One anime on a viewer's list, and what one leg's read produced (spec
 * 2026-11-13, F2).
 *
 * Pure - no JSON, no Android - so the rail's mapping rules can be tested on the
 * JVM, and so the readers in [AnimeTrackerLegs] only have to translate wire
 * shapes into these.
 */
internal enum class AnimeTrackerStatus {
    /**
     * Being watched now: a Continue Watching candidate, and - since spec
     * 2026-11-29 - an Upcoming candidate for its next UNAIRED episode (the CW
     * card keeps offering the next unwatched aired one).
     */
    IN_PROGRESS,

    /** All aired episodes watched: an Upcoming candidate, never a CW card. */
    COMPLETED,

    /** Planning, paused or dropped: not this rail's business. */
    OTHER
}

/** One anime on a viewer's list, as the legs hand it to the rail. */
internal data class AnimeTrackerEntry(
    /** Every name the service carries, best first; the TMDB bridge tries them all. */
    val titles: List<String>,
    /** Episodes watched, as the service counts them (absolute, from episode 1). */
    val progress: Int,
    /** Total episodes the service lists, or null when it does not know. */
    val episodes: Int?,
    val status: AnimeTrackerStatus,
    /** The next airing episode's epoch seconds, when the service has one. */
    val nextAiringAtSeconds: Long? = null,
    /** The next airing episode number AniList names (absolute), when present. */
    val nextAiringEpisode: Int? = null
)

/** What one leg's read produced. */
internal sealed interface AnimeTrackerRead {
    /**
     * A readable answer, and whether it is the WHOLE answer.
     *
     * [complete] is false when the read stopped on its page budget with more
     * rows behind it (spec 2026-11-29, audit G14): the entries are a first paint,
     * never the slice. Callers that paint fast treat an incomplete answer as
     * "show these now, complete it in the background", and a caller that needs
     * completeness asks for the larger budget instead. Every other leg answers
     * true by default - one response, or a snapshot - so the flag costs them
     * nothing.
     */
    data class Ok(
        val entries: List<AnimeTrackerEntry>,
        val complete: Boolean = true
    ) : AnimeTrackerRead

    /**
     * A username is saved but nothing was readable: no such user, a private
     * profile, or a body this client cannot parse. Never reported as an empty
     * list - "we could not read it" and "it is empty" are different facts, and
     * only the second may clear a leg's cards.
     */
    data class Unreadable(val reason: String) : AnimeTrackerRead

    /** No username saved: the leg is dormant and the Settings row says so. */
    data object NotConfigured : AnimeTrackerRead

    /** The read itself failed (transport, 429). The previous cards stand. */
    data class Failed(val error: Throwable) : AnimeTrackerRead
}
