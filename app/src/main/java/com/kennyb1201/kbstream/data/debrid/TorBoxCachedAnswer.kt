package com.kennyb1201.kbstream.data.debrid

/** One file inside a cached torrent, as checkcached's list_files returns it. */
data class TorBoxCachedFile(
    val id: Int,
    val name: String,
    val size: Long = 0L
)

/**
 * What [TorBoxClient.checkCached] could say about a hand of hashes.
 *
 * The chip pass does not care which of these came back - no answer means no
 * chip either way - and neither does the resolver, which plays only what it was
 * told is cached. The picker's cached-only filter does care, and this type is
 * why: "the account holds none of these" has to hide the hash rows, while "we
 * could not ask" has to leave the list exactly as it was. One `emptySet()` for
 * both made the first failed check empty someone's picker, which is the failure
 * the filter exists not to ship (spec §2).
 */
internal sealed class TorBoxCachedAnswer {

    /**
     * The service answered. [cached] is what it holds for the hashes it was
     * asked about - possibly nothing, which is a real answer: "none of these are
     * cached yet". [filesByHash] is the file-level proof when the check asked
     * for it; an absent entry means the service gave hash-level truth only.
     */
    data class Answered(
        val cached: Set<String>,
        val filesByHash: Map<String, List<TorBoxCachedFile>> = emptyMap(),
        /** Batch D1: the hashes this answer actually judged (fresh memo or returned batch). */
        val judged: Set<String> = cached,
        /** Batch D1: hashes whose batch failed, so they are neither cached nor uncached. */
        val unjudged: Set<String> = emptySet(),
        /** Batch D1: at least one batch failed; the answer is partial, never authoritative. */
        val partial: Boolean = unjudged.isNotEmpty()
    ) : TorBoxCachedAnswer()

    /**
     * Nothing is known: no key, no hash the check could look up, or no batch
     * came back with an answer at all. Not evidence of anything - the caller
     * keeps today's behaviour.
     */
    data object Unavailable : TorBoxCachedAnswer()
}
