package com.kennyb1201.kbstream.data.player

/**
 * The pure decisions behind the next-episode head start (2026-12-06), kept in
 * their own file so they can be tested without a player, a socket or Android.
 *
 * The reading itself lives in [NextEpisodeHeadStart]; what it may read, and how
 * much, is decided here.
 */
internal object HeadStartRules {

    /**
     * How much of the next episode is read into the player's disk cache.
     *
     * 24 MB is ~25 s of an 8 Mbps source: the first frame, the decoder's initial
     * fill and the first couple of seeks come off disk, which is the whole point.
     * The cache keeps it only within its own budget (see [StreamDiskCache]), so
     * this is a head start and not a download.
     */
    const val TARGET_BYTES = 24L * 1024 * 1024

    /** How long the read may take before the bytes it has are all it gets. */
    const val WALL_CLOCK_MS = 25_000L

    /**
     * Bytes below which the candidate is treated as dead rather than merely slow.
     *
     * A host that answers and then stalls still wrote its first burst, and those
     * bytes are worth keeping; a link that answers 404/403 writes nothing.
     */
    const val DEAD_LINK_FLOOR_BYTES = 64L * 1024

    /**
     * Whether [url] is a file the head start can actually read ahead of time.
     *
     * Only a direct HTTP(S) file qualifies:
     *
     *  - an entry with an [infoHash] is a torrent. Its playable URL is produced by
     *    the debrid/torrent layer when the handoff resolves it and is not this
     *    URL at all, so bytes read from the add-on's link would sit under a cache
     *    key nothing ever asks for;
     *  - an HLS/DASH playlist is a list of segments, and caching the playlist
     *    caches none of the video (its segments are separate URLs);
     *  - a googlevideo clip is a bounded, signed range the player reads through
     *    its own chunked source, which does not consult this cache.
     *
     * Anything left is the ordinary case the feature exists for: an HTTP add-on
     * handing out a plain MP4/MKV.
     */
    fun isDirectFile(url: String?, infoHash: String?): Boolean {
        if (url.isNullOrBlank() || infoHash != null) return false
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        if (lower.contains(".m3u8") || lower.contains(".mpd")) return false
        if (lower.contains("googlevideo.com")) return false
        return true
    }

    /**
     * Whether [url]/[infoHash] describe a torrent row: a hash to resolve and no
     * URL of its own.
     *
     * This is the row the debrid layer can prepare - and the only kind it is
     * ever asked to (see [isCandidate]). The resolve it performs is CACHED-ONLY
     * by construction (`TorBoxResolve.playableStream` answers null for a hash
     * the account's cache does not hold), so preparing one neither queues a
     * download nor takes one of a plan's active slots; the only thing it spends
     * is the link request the handoff would have spent anyway, which the
     * resolved-link memo then gives back to the handoff.
     */
    fun isTorrentRow(url: String?, infoHash: String?): Boolean =
        url.isNullOrBlank() && !infoHash.isNullOrBlank()

    /**
     * Whether the head start has anything it can prepare for this row, by either
     * of its two routes: reading a direct file ahead, or minting the cached
     * debrid link for a torrent row.
     */
    fun isCandidate(url: String?, infoHash: String?): Boolean =
        isDirectFile(url, infoHash) || isTorrentRow(url, infoHash)
}
