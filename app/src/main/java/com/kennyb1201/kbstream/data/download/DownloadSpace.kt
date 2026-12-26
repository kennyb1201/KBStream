package com.kennyb1201.kbstream.data.download

/**
 * The free-space rule, as arithmetic that can be tested without a device.
 *
 * The rule exists because the alternative is a download that silently fills the
 * phone: a 4K remux is tens of gigabytes, and the failure mode of "just start
 * it and see" is a device whose storage is gone with no explanation. So a start
 * whose length is KNOWN is refused before a single byte is written, and a start
 * whose length is unknown (an HLS playlist, a chunked response with no
 * Content-Length) is allowed to begin and then has the downloader's own
 * out-of-space failure translated into the same plain words - see
 * [outOfSpaceReason], which both paths print.
 */
object DownloadSpace {

    /**
     * Headroom kept clear on top of the file itself.
     *
     * 256 MB, not zero: the phone has to keep running while the download writes
     * (the player's own buffers, the watch-history database, Coil's image
     * cache), and a download that consumes the last byte of storage takes those
     * with it. Deliberately not a percentage - a percentage of a nearly-full
     * device is nearly nothing, which is the state the margin exists for.
     */
    const val MARGIN_BYTES: Long = 256L * 1024L * 1024L

    /** Refused before enqueue: the file's known length does not fit with [MARGIN_BYTES] spare. */
    val NOT_ENOUGH_SPACE: String get() = DownloadText.legacyNotEnoughSpace()

    /** The downloader ran the device out of room mid-transfer, or Media3 reports the same. */
    val OUT_OF_SPACE_REASON: String get() = DownloadText.legacyOutOfSpace()

    /**
     * Minimum free room an unknown-length/adaptive start needs (Batch D1).
     * It is the same headroom the phone needs while writing, so a nearly-full
     * device no longer starts an unbounded transfer at 10 MB free.
     */
    const val UNKNOWN_LENGTH_FLOOR_BYTES: Long = MARGIN_BYTES

    /**
     * Conservative reservation for one queued/partial download whose length
     * is still unknown. 1 GiB keeps several unbounded transfers from all being
     * admitted on the same small pool of free space.
     */
    const val UNKNOWN_LENGTH_RESERVATION_BYTES: Long = 1024L * 1024L * 1024L

    /**
     * Whether a download of [lengthBytes] may start with [freeBytes] free,
     * after [reservedBytes] for other queued/partial downloads.
     *
     * A known length must fit with [MARGIN_BYTES] spare. An unknown/adaptive
     * length needs [UNKNOWN_LENGTH_FLOOR_BYTES] spare instead of being admitted
     * unconditionally. Nonsense non-positive lengths keep their old harmless
     * answer (they are not a real file size to refuse on).
     */
    fun hasRoomFor(
        freeBytes: Long,
        lengthBytes: Long?,
        reservedBytes: Long = 0L
    ): Boolean {
        if (lengthBytes != null && lengthBytes != UNKNOWN_LENGTH && lengthBytes <= 0L) {
            return true
        }
        val reserved = reservedBytes.coerceAtLeast(0L)
        if (freeBytes <= reserved) return false
        val available = freeBytes - reserved
        if (lengthBytes == null || lengthBytes == UNKNOWN_LENGTH) {
            return available >= UNKNOWN_LENGTH_FLOOR_BYTES
        }
        if (available < MARGIN_BYTES) return false
        // Overflow-safe: subtract the margin from the available pool rather than
        // adding it to a bogus Content-Length.
        return lengthBytes <= available - MARGIN_BYTES
    }

    /** What one queued/partial/downloading record reserves out of free space. */
    fun reservationBytes(record: DownloadRecord): Long {
        if (record.state.isComplete ||
            record.state == DownloadState.FAILED ||
            record.state == DownloadState.DELETED
        ) {
            return 0L
        }
        val declared = record.totalBytes.takeIf { it > 0L }
            ?: record.declaredSizeBytes?.takeIf { it > 0L }
        if (declared != null) {
            return maxOf(declared, record.bytesDownloaded.coerceAtLeast(0L))
        }
        return UNKNOWN_LENGTH_RESERVATION_BYTES
    }

    /** Sum of every queued/partial record's reservation across all profiles. */
    fun reservedByQueued(records: List<DownloadRecord>): Long =
        records.sumOf { reservationBytes(it) }

    /** What the row says when the downloader reports it could not write any more. */
    fun outOfSpaceReason(): String = DownloadText.outOfSpaceReason()

    /**
     * Media3's own sentinel for "no length reported" (`C.LENGTH_UNSET`), spelled
     * out here so this object stays pure arithmetic with no media3 import: it is
     * the value [DownloadRecord.totalBytes] carries when the length was never
     * known, and the value a caller hands [hasRoomFor] in that case.
     */
    const val UNKNOWN_LENGTH: Long = -1L
}
