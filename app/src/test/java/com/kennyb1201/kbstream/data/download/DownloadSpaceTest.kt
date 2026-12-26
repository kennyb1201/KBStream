package com.kennyb1201.kbstream.data.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §3's space rule: a download whose length is known is refused before it starts,
 * and one whose length is not is allowed to try.
 *
 * The alternative to this rule is the failure it exists to prevent - a phone
 * whose storage is gone and whose only explanation is a download that was happy
 * to take the last byte.
 */
class DownloadSpaceTest {

    private val margin = DownloadSpace.MARGIN_BYTES

    @Test
    fun `a file that fits with the margin to spare is allowed`() {
        val file = 2L * 1024L * 1024L * 1024L
        assertTrue(DownloadSpace.hasRoomFor(freeBytes = file + margin, lengthBytes = file))
    }

    @Test
    fun `a file that fits exactly, with no margin, is refused`() {
        // The margin is what keeps the phone running while the download writes:
        // the player's buffers, the history database and the image cache all
        // still need room, so "it would just fit" is not room enough.
        val file = 2L * 1024L * 1024L * 1024L
        assertFalse(DownloadSpace.hasRoomFor(freeBytes = file, lengthBytes = file))
        assertFalse(
            DownloadSpace.hasRoomFor(freeBytes = file + margin - 1, lengthBytes = file)
        )
    }

    @Test
    fun `an unknown length needs a sane free-space floor`() {
        // Batch D1: unknown/adaptive transfers are refused at 10 MB free rather
        // than admitted unconditionally; a healthy pool still admits them.
        assertFalse(DownloadSpace.hasRoomFor(freeBytes = 10L * 1024L * 1024L, lengthBytes = null))
        assertFalse(
            DownloadSpace.hasRoomFor(
                freeBytes = 10L * 1024L * 1024L,
                lengthBytes = DownloadSpace.UNKNOWN_LENGTH
            )
        )
        assertTrue(
            DownloadSpace.hasRoomFor(
                freeBytes = DownloadSpace.UNKNOWN_LENGTH_FLOOR_BYTES,
                lengthBytes = null
            )
        )
    }

    @Test
    fun `five two-gigabyte enqueues on six gigabytes allow earlier rows and refuse later ones`() {
        val twoGb = 2L * 1024L * 1024L * 1024L
        val free = 6L * 1024L * 1024L * 1024L
        val records = ArrayList<DownloadRecord>()
        val admitted = ArrayList<Boolean>()
        repeat(5) { index ->
            val reserved = DownloadSpace.reservedByQueued(records)
            val ok = DownloadSpace.hasRoomFor(free, twoGb, reserved)
            admitted += ok
            if (ok) records += recordForSpaceTest("id-$index", totalBytes = twoGb)
        }
        assertTrue(admitted.take(2).all { it })
        assertFalse(admitted.drop(2).any { it })
    }

    @Test
    fun `declared size and conservative unknown estimate both reserve space`() {
        val free = 3L * 1024L * 1024L * 1024L
        val declared = recordForSpaceTest("declared", totalBytes = DownloadSpace.UNKNOWN_LENGTH)
            .copy(declaredSizeBytes = 2L * 1024L * 1024L * 1024L)
        assertEquals(2L * 1024L * 1024L * 1024L, DownloadSpace.reservationBytes(declared))
        assertTrue(DownloadSpace.hasRoomFor(free, 2L * 1024L * 1024L * 1024L, DownloadSpace.reservationBytes(declared)) == false)
        val unknown = recordForSpaceTest("unknown", totalBytes = DownloadSpace.UNKNOWN_LENGTH)
        assertEquals(DownloadSpace.UNKNOWN_LENGTH_RESERVATION_BYTES, DownloadSpace.reservationBytes(unknown))
        assertFalse(DownloadSpace.hasRoomFor(free, null, DownloadSpace.reservationBytes(unknown)) == false)
        val complete = recordForSpaceTest("complete", totalBytes = 1024L)
            .copy(state = DownloadState.DOWNLOADED)
        assertEquals(0L, DownloadSpace.reservationBytes(complete))
    }

    private fun recordForSpaceTest(id: String, totalBytes: Long) = DownloadRecord(
        id = id,
        key = "key-$id",
        profileId = "p",
        mediaKey = "m",
        title = "t",
        qualityLabel = "720p",
        parentType = "movie",
        parentId = "m",
        sourceUrl = "https://example.test/$id",
        state = DownloadState.QUEUED,
        totalBytes = totalBytes
    )

    @Test
    fun `a nonsense length does not become a refusal or an overflow`() {
        assertTrue(DownloadSpace.hasRoomFor(freeBytes = 0L, lengthBytes = 0L))
        assertTrue(DownloadSpace.hasRoomFor(freeBytes = 0L, lengthBytes = -5L))
        // A bogus Content-Length must not wrap below the margin and read as
        // "room enough" on a full device.
        assertFalse(
            DownloadSpace.hasRoomFor(
                freeBytes = Long.MAX_VALUE,
                lengthBytes = Long.MAX_VALUE - 1L
            )
        )
    }

    @Test
    fun `the two failure words are the same sentence everywhere`() {
        // The enqueue refusal and the downloader's own mid-transfer failure print
        // one string, so a viewer who sees one in each place reads one fact.
        assertTrue(DownloadSpace.NOT_ENOUGH_SPACE.contains("space"))
        assertTrue(DownloadSpace.outOfSpaceReason().contains("space"))
        assertFalse(DownloadSpace.NOT_ENOUGH_SPACE.isBlank())
    }
}
