package com.kennyb1201.kbstream.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The live playback rows of the INFO panel (2026-12-06, extended 2026-12-08).
 *
 * Pinned here because the two activities cannot be driven from a JVM test: what
 * is worth holding still is the shape of each row - a dash instead of a fake
 * zero, a rate beside the dropped count, no rows that would be noise on a
 * healthy session, and an absent row where an engine cannot measure the number
 * at all.
 *
 * The stats-for-nerds rows (2026-12-08) have their own cases: unit scaling
 * (kbps/Mbps, MB/GB, Hz), the null/zero shape of every line, and the fact that
 * the block is composed in one fixed order so the two engines' panels can be
 * read side by side.
 */
class PlayerInfoStatsTest {

    // ── buffer ────────────────────────────────────────────────────────────

    @Test
    fun `buffer is the distance ahead of the playhead`() {
        assertEquals(12_400L, PlayerInfoStats.bufferAheadMs(20_000L, 7_600L))
        assertEquals("Buffer: 12.4s ahead", PlayerInfoStats.bufferLine(12_400L))
    }

    @Test
    fun `a momentary negative buffer reads as a dash, not as a negative number`() {
        assertEquals(0L, PlayerInfoStats.bufferAheadMs(9_000L, 10_000L))
        assertEquals("Buffer: —", PlayerInfoStats.bufferLine(0L))
    }

    @Test
    fun `buffered bytes carry the cache target when one is known`() {
        // 412 MiB and a 64 MiB target, the MPV cache profile's own numbers.
        assertEquals(
            "Buffered: 412 MB / 64 MB target",
            PlayerInfoStats.bufferBytesLine(432_013_312L, 67_108_864L)
        )
        // No target: the byte count alone is still the honest row.
        assertEquals("Buffered: 412 MB", PlayerInfoStats.bufferBytesLine(432_013_312L, null))
    }

    @Test
    fun `a byte count nobody reported is an absent row, not zero buffered`() {
        assertNull(PlayerInfoStats.bufferBytesLine(null, 67_108_864L))
        assertNull(PlayerInfoStats.bufferBytesLine(0L, 67_108_864L))
    }

    @Test
    fun `buffered bytes scale from megabytes to gigabytes`() {
        // 1.2 GiB.
        assertEquals(
            "Buffered: 1.2 GB",
            PlayerInfoStats.bufferBytesLine(1_288_490_188L, null)
        )
    }

    // ── throughput ────────────────────────────────────────────────────────

    @Test
    fun `a measured rate scales between kbps and Mbps`() {
        assertEquals("850 kbps", PlayerInfoStats.rateText(850_000L))
        assertEquals("8.3 Mbps", PlayerInfoStats.rateText(8_300_000L))
        assertEquals("48 Mbps", PlayerInfoStats.rateText(48_000_000L))
    }

    @Test
    fun `throughput shows the measured window and the session average`() {
        assertEquals(
            "Throughput: 48.3 Mbps now • 42.1 Mbps avg",
            PlayerInfoStats.throughputLine(48_300_000L, 42_100_000L)
        )
        // MPV has the window but no session average: one half is honest.
        assertEquals(
            "Throughput: 8 Mbps now",
            PlayerInfoStats.throughputLine(8_000_000L, null)
        )
    }

    @Test
    fun `throughput with nothing measured is a dash, never a zero`() {
        assertEquals("Throughput: —", PlayerInfoStats.throughputLine(null, null))
        assertEquals("Throughput: —", PlayerInfoStats.throughputLine(0L, 0L))
    }

    // ── rebuffers ─────────────────────────────────────────────────────────

    @Test
    fun `a clean session has no rebuffer row`() {
        assertNull(PlayerInfoStats.rebufferLine(count = 0, totalMs = 0L))
        assertNull(PlayerInfoStats.rebufferLine(count = 0, totalMs = 8_000L))
    }

    @Test
    fun `rebuffers carry the count and the time they cost`() {
        assertEquals(
            "Rebuffers: 3 (8.4s total)",
            PlayerInfoStats.rebufferLine(count = 3, totalMs = 8_400L)
        )
    }

    @Test
    fun `a rebuffer shorter than a second still reads as a number`() {
        assertEquals(
            "Rebuffers: 1 (0.4s total)",
            PlayerInfoStats.rebufferLine(count = 1, totalMs = 400L)
        )
    }

    // ── frame health ──────────────────────────────────────────────────────

    @Test
    fun `a clean session has no dropped-frames row`() {
        assertNull(PlayerInfoStats.droppedLine(droppedFrames = 0, positionMs = 600_000L))
    }

    @Test
    fun `dropped frames come with a per-minute rate`() {
        assertEquals(
            "Dropped frames: 30 (15/min)",
            PlayerInfoStats.droppedLine(droppedFrames = 30, positionMs = 120_000L)
        )
    }

    @Test
    fun `dropped frames before any playback report only the count`() {
        assertEquals(
            "Dropped frames: 4",
            PlayerInfoStats.droppedLine(droppedFrames = 4, positionMs = 0L)
        )
    }

    @Test
    fun `speed only appears when it is not normal`() {
        assertNull(PlayerInfoStats.speedLine(1f))
        assertEquals("Speed: 1.25×", PlayerInfoStats.speedLine(1.25f))
        assertEquals("Speed: 2×", PlayerInfoStats.speedLine(2f))
    }

    @Test
    fun `a frame rate the file does not declare is not invented`() {
        assertNull(PlayerInfoStats.frameRateLine(0.0))
        assertNull(PlayerInfoStats.frameRateLine(Double.NaN))
        assertNull(PlayerInfoStats.frameRateLine(null))
        assertEquals("Frame rate: 23.98 fps", PlayerInfoStats.frameRateLine(23.976))
        assertEquals("Frame rate: 25 fps", PlayerInfoStats.frameRateLine(25.0))
    }

    @Test
    fun `the audio offset row only appears when there is an offset`() {
        assertNull(PlayerInfoStats.audioOffsetLine(0))
        assertEquals("A/V offset: +250 ms", PlayerInfoStats.audioOffsetLine(250))
        assertEquals("A/V offset: -400 ms", PlayerInfoStats.audioOffsetLine(-400))
    }

    // ── display and AFR ───────────────────────────────────────────────────

    @Test
    fun `the display row is the mode actually in force`() {
        assertEquals(
            "Display: 3840×2160 • 59.94 Hz",
            PlayerInfoStats.displayLine(3840, 2160, 59.94)
        )
        assertEquals(
            "Display: 1920×1080 • 23.98 Hz",
            PlayerInfoStats.displayLine(1920, 1080, 23.976)
        )
        // A rate with no mode is still a measured fact.
        assertEquals("Display: 60 Hz", PlayerInfoStats.displayLine(0, 0, 60.0))
    }

    @Test
    fun `a display nobody reported is an absent row, not a zero mode`() {
        assertNull(PlayerInfoStats.displayLine(0, 0, null))
        assertNull(PlayerInfoStats.displayLine(0, 0, Double.NaN))
    }

    @Test
    fun `AFR names the matched rate, or why there is none`() {
        assertEquals(
            "AFR: 23.98 Hz matched",
            PlayerInfoStats.afrLine(23.976, null)
        )
        assertEquals("AFR: off", PlayerInfoStats.afrLine(null, PlayerInfoStats.AFR_OFF))
        assertEquals(
            "AFR: no usable fps",
            PlayerInfoStats.afrLine(null, PlayerInfoStats.AFR_NO_RATE)
        )
        assertEquals(
            "AFR: display refused",
            PlayerInfoStats.afrLine(null, PlayerInfoStats.AFR_REFUSED)
        )
        // Nothing asked and nothing to say: no row at all.
        assertNull(PlayerInfoStats.afrLine(null, null))
    }

    @Test
    fun `display HDR is engaged only when the decoder and the panel agree`() {
        // DV content on a DV-capable panel.
        assertEquals(
            "Display HDR: Dolby Vision engaged",
            PlayerInfoStats.displayHdrLine(
                contentHdr = true,
                contentDv = true,
                dvPassthrough = true,
                displayHdrTypes = intArrayOf(1, 2)
            )
        )
        // DV on an HDR10 panel: the platform downconverts, and the row says so.
        assertEquals(
            "Display HDR: Dolby Vision → HDR10",
            PlayerInfoStats.displayHdrLine(true, true, false, intArrayOf(2))
        )
        // DV-shaped by libplacebo on a DV panel is still not DV to the sink.
        assertEquals(
            "Display HDR: Dolby Vision → HDR10",
            PlayerInfoStats.displayHdrLine(true, true, false, intArrayOf(1, 2))
        )
        assertEquals(
            "Display HDR: HDR10 engaged",
            PlayerInfoStats.displayHdrLine(true, false, false, intArrayOf(2, 3))
        )
        // HDR content on an SDR panel is tone-mapped, not engaged.
        assertEquals(
            "Display HDR: HDR tone-mapped to SDR",
            PlayerInfoStats.displayHdrLine(true, false, false, null)
        )
        assertEquals(
            "Display HDR: SDR",
            PlayerInfoStats.displayHdrLine(false, false, false, intArrayOf(2))
        )
        // Transfer unknown yet: no claim either way.
        assertNull(PlayerInfoStats.displayHdrLine(null, false, false, intArrayOf(2)))
    }

    // ── session ───────────────────────────────────────────────────────────

    @Test
    fun `the host row keeps the host and drops the signed query`() {
        assertEquals(
            "Host: cdn.example",
            PlayerInfoStats.hostLine("https://cdn.example/Movie.mkv?token=secret&user=abc")
        )
        assertEquals(
            "Host: cdn.example",
            PlayerInfoStats.hostLine("https://user:pass@cdn.example:8443/x.mkv#t=10")
        )
        assertNull(PlayerInfoStats.hostLine(null))
        assertNull(PlayerInfoStats.hostLine("   "))
    }

    @Test
    fun `fetch lanes only appear when more than one is in use`() {
        assertNull(PlayerInfoStats.lanesLine(0))
        assertNull(PlayerInfoStats.lanesLine(1))
        assertEquals("Fetch lanes: 4", PlayerInfoStats.lanesLine(4))
    }

    @Test
    fun `the receive-window row reports the decision, or its absence`() {
        assertEquals(
            "Receive window: 8 MB (tuned)",
            PlayerInfoStats.receiveWindowLine(used = true, grantedBytes = 8_388_608)
        )
        assertEquals(
            "Receive window: system default",
            PlayerInfoStats.receiveWindowLine(used = false, grantedBytes = 0)
        )
        assertEquals(
            "Receive window: tuned",
            PlayerInfoStats.receiveWindowLine(used = true, grantedBytes = 0)
        )
        // MPV never passes through this stack, so it has no row to claim.
        assertNull(PlayerInfoStats.receiveWindowLine(used = null, grantedBytes = 0))
    }

    @Test
    fun `the device row is one line of RAM, heap and thermal`() {
        assertEquals(
            "Device: 812 MB free RAM • heap 1.2 GB • thermal none",
            PlayerInfoStats.deviceLine(
                freeRamBytes = 851_443_712L,
                heapUsedBytes = 1_288_490_188L,
                thermalStatus = 0
            )
        )
        assertEquals(
            "Device: 812 MB free RAM • thermal severe",
            PlayerInfoStats.deviceLine(851_443_712L, null, 3)
        )
        // A platform below API 29 reports no thermal status: the rest stays.
        assertEquals(
            "Device: 812 MB free RAM • heap 1.2 GB",
            PlayerInfoStats.deviceLine(851_443_712L, 1_288_490_188L, null)
        )
        assertNull(PlayerInfoStats.deviceLine(null, null, null))
    }

    @Test
    fun `the decoder row names the decoder and its path`() {
        assertEquals(
            "Decoder: c2.mtk.hevc.decoder (hardware)",
            PlayerInfoStats.decoderLine("c2.mtk.hevc.decoder", true)
        )
        assertEquals(
            "Decoder: omx.google.hevc.decoder (software)",
            PlayerInfoStats.decoderLine("omx.google.hevc.decoder", false)
        )
        assertEquals(
            "Decoder: mediacodec",
            PlayerInfoStats.decoderLine("mediacodec", null)
        )
        assertNull(PlayerInfoStats.decoderLine(null, true))
        assertNull(PlayerInfoStats.decoderLine("  ", false))
    }

    // ── the whole block ───────────────────────────────────────────────────

    @Test
    fun `the playback block is one fixed order shared by both engines`() {
        val block = PlayerInfoStats.playbackBlock(
            PlayerInfoStats.PlaybackFacts(
                throughputNowBps = 48_300_000L,
                throughputAvgBps = 42_100_000L,
                bufferAheadMs = 12_400L,
                bufferedBytes = 432_013_312L,
                bufferTargetBytes = 67_108_864L,
                rebufferCount = 3,
                rebufferTotalMs = 8_400L,
                frameRate = 23.976,
                audioOffsetMs = 250,
                droppedFrames = 30,
                positionMs = 120_000L,
                speed = 1.25f,
                displayWidth = 3840,
                displayHeight = 2160,
                displayRefreshHz = 59.94,
                afrMatchedHz = 23.976,
                contentHdr = true,
                contentDv = false,
                dvPassthrough = false,
                displayHdrTypes = intArrayOf(2, 3),
                sourceUrl = "https://cdn.example/Movie.mkv?token=secret",
                fetchLanes = 4,
                receiveWindowUsed = true,
                receiveWindowGrantedBytes = 8_388_608,
                freeRamBytes = 851_443_712L,
                heapUsedBytes = 1_288_490_188L,
                thermalStatus = 0
            )
        )
        assertEquals(
            "Throughput: 48.3 Mbps now • 42.1 Mbps avg\n" +
                "Buffer: 12.4s ahead\n" +
                "Buffered: 412 MB / 64 MB target\n" +
                "Rebuffers: 3 (8.4s total)\n" +
                "Frame rate: 23.98 fps\n" +
                "A/V offset: +250 ms\n" +
                "Dropped frames: 30 (15/min)\n" +
                "Speed: 1.25×\n" +
                "Display: 3840×2160 • 59.94 Hz\n" +
                "AFR: 23.98 Hz matched\n" +
                "Display HDR: HDR10 engaged\n" +
                "Host: cdn.example\n" +
                "Fetch lanes: 4\n" +
                "Receive window: 8 MB (tuned)\n" +
                "Device: 812 MB free RAM • heap 1.2 GB • thermal none",
            block
        )
        // The panel is a readout a viewer can paste: a signed URL's query string
        // must not survive into it.
        assertFalse("the block leaked a query string: $block", block.contains("?"))
        assertFalse("the block leaked a token: $block", block.contains("token"))
    }

    @Test
    fun `an engine with nothing to report gets the bare live rows`() {
        // MPV before a file opens: only the rows the formatter can always write
        // (the block's two dash rows), never invented numbers.
        val block = PlayerInfoStats.playbackBlock(PlayerInfoStats.PlaybackFacts())
        assertEquals("Throughput: —\nBuffer: —", block)
    }
}
