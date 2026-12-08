package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.ui.player.MpvPlayerView.FileReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The MPV engine's INFO panel rows, as text.
 *
 * The panel exists so a viewer can read one file's numbers on both engines, and
 * every row here is a mapping from an mpv property that is allowed to be
 * missing. Both failure modes are pinned: a row that comes out empty (or says
 * "null") tells the viewer nothing, and a row that invents a value - "software"
 * decode where mpv simply has not answered yet, "HDR" over an SDR file that
 * reported a peak - is worse, because it reads as an answer.
 */
class MpvInfoLinesTest {

    private fun report(
        videoFormat: String? = "h264",
        width: Int = 1920,
        height: Int = 800,
        hwdec: String? = "mediacodec",
        pixelFormat: String? = null,
        primaries: String? = null,
        gamma: String? = null,
        sigPeak: Double? = null,
        videoBitrate: Int = 0,
        vo: String? = null,
        colorMatrix: String? = null,
        audioCodec: String? = "eac3",
        audioChannels: Int? = 6,
        audioSampleRate: Int? = 48_000,
        audioBitrate: Int? = null,
        subtitle: String? = null,
        cacheDurationSec: Double? = null,
        estimatedFps: Double? = null,
        frameDropCount: Int? = null,
        speed: Double? = null,
        videoDecoder: String? = null,
        dolbyVisionProfile: Int? = null,
        cacheBytes: Long? = null,
        cacheTargetBytes: Int? = null,
        inputRateBps: Double? = null,
        avsyncSec: Double? = null
    ) = FileReport(
        videoFormat = videoFormat,
        width = width,
        height = height,
        hwdec = hwdec,
        pixelFormat = pixelFormat,
        primaries = primaries,
        gamma = gamma,
        sigPeak = sigPeak,
        videoBitrate = videoBitrate,
        vo = vo,
        colorMatrix = colorMatrix,
        audioCodec = audioCodec,
        audioChannels = audioChannels,
        audioSampleRate = audioSampleRate,
        audioBitrate = audioBitrate,
        subtitle = subtitle,
        cacheDurationSec = cacheDurationSec,
        estimatedFps = estimatedFps,
        frameDropCount = frameDropCount,
        speed = speed,
        videoDecoder = videoDecoder,
        dolbyVisionProfile = dolbyVisionProfile,
        cacheBytes = cacheBytes,
        cacheTargetBytes = cacheTargetBytes,
        inputRateBps = inputRateBps,
        avsyncSec = avsyncSec
    )

    // ── the engine row ────────────────────────────────────────────────────

    @Test
    fun `the engine row names this engine`() {
        // The whole point of the row: it is the only place on screen that says
        // whether the picture is coming from mpv or whether the session landed
        // here because the other engine handed the file over.
        assertEquals("MPV (libmpv)", MpvInfoLines.ENGINE_LABEL)
    }

    // ── VIDEO ─────────────────────────────────────────────────────────────

    @Test
    fun `the resolution line carries the pixel size and the main player's tier`() {
        // The tier comes from the shared normalizeResolution, so the same file
        // reads "1080p" on both engines rather than "1080p" on one and
        // "1920x800" on the other.
        assertEquals(
            "Resolution: 1920×800 (1080p)",
            MpvInfoLines.resolutionLine(1920, 800)
        )
        assertEquals("Resolution: 3840×2160 (4K)", MpvInfoLines.resolutionLine(3840, 2160))
    }

    @Test
    fun `a resolution mpv has not reported yet is a dash, not a zero`() {
        // Before the first decoded frame both properties read 0. "Resolution:
        // 0×0" is a number a viewer would try to interpret; the dash is not.
        assertEquals("Resolution: —", MpvInfoLines.resolutionLine(0, 0))
        assertEquals("Resolution: —", MpvInfoLines.resolutionLine(1920, 0))
    }

    @Test
    fun `the codec line goes through the shared normalizer`() {
        assertEquals("Codec: H.264", MpvInfoLines.codecLine("h264"))
        assertEquals("Codec: H.265", MpvInfoLines.codecLine("hevc"))
        // Nothing to normalize is a dash, never a blank or the word null.
        assertEquals("Codec: —", MpvInfoLines.codecLine(null))
        assertEquals("Codec: —", MpvInfoLines.codecLine("   "))
    }

    @Test
    fun `the decoder line names the decoder in use and calls no-decoder software`() {
        assertEquals(
            "Decoder: mediacodec (hardware)",
            MpvInfoLines.decodeLine("mediacodec")
        )
        // The track's own decoder name, when the build reports one.
        assertEquals(
            "Decoder: hevc via mediacodec (hardware)",
            MpvInfoLines.decodeLine("mediacodec", "hevc")
        )
        // mpv's own way of saying hardware decoding is off.
        assertEquals("Decoder: software", MpvInfoLines.decodeLine("no"))
        assertEquals("Decoder: software", MpvInfoLines.decodeLine("none"))
        assertEquals("Decoder: software", MpvInfoLines.decodeLine(null))
        assertEquals("Decoder: software", MpvInfoLines.decodeLine("  "))
    }

    @Test
    fun `HDR is decided by the transfer function and primaries, not by the peak`() {
        assertEquals(
            "HDR: pq • bt.2020 • peak 1000 nits",
            MpvInfoLines.hdrLine("pq", "bt.2020", 1000.0)
        )
        // HLG alone is still HDR.
        assertEquals("HDR: hlg", MpvInfoLines.hdrLine("hlg", null, null))
        // A peak on an SDR transfer is not HDR: printing "HDR" over it would be
        // the panel lying about the one thing it is being read for.
        assertNull(MpvInfoLines.hdrLine("bt.1886", "bt.709", 400.0))
        assertNull(MpvInfoLines.hdrLine(null, null, 1000.0))
        // A peak mpv reports as 0 is not a value: it is the absence of one.
        assertEquals("HDR: pq • bt.2020", MpvInfoLines.hdrLine("pq", "bt.2020", 0.0))
        // And a peak with the fraction mpv reports is rounded, not printed raw.
        assertEquals(
            "HDR: pq • bt.2020 • peak 1000 nits",
            MpvInfoLines.hdrLine("pq", "bt.2020", 999.6)
        )
    }

    @Test
    fun `the video block reads the way the main player's rows read`() {
        val block = MpvInfoLines.videoBlock(
            report(
                videoBitrate = 8_163_000,
                pixelFormat = "yuv420p10",
                gamma = "pq",
                primaries = "bt.2020",
                sigPeak = 1000.0
            )
        )
        assertEquals(
            "Resolution: 1920×800 (1080p)\n" +
                "Codec: H.264\n" +
                "Bitrate: 8163 kbps\n" +
                "Decoder: mediacodec (hardware)\n" +
                "Output: —\n" +
                "Pixel format: yuv420p10\n" +
                "HDR: pq • bt.2020 • peak 1000 nits",
            block
        )
    }

    @Test
    fun `a rate mpv has not measured is left out rather than shown as zero`() {
        // The shared bitrateLabel owns this rule - it returns null below 1 kbps,
        // which is why the panel can omit the row instead of printing it.
        val block = MpvInfoLines.videoBlock(report(videoBitrate = 0))
        assertTrue("no bitrate row without a bitrate: $block", !block.contains("Bitrate:"))
    }

    @Test
    fun `an audio-only file still gets a complete video block`() {
        // A radio stream has no video track at all, so every video property is
        // missing. The block still has to be readable text, not blank rows.
        val block = MpvInfoLines.videoBlock(
            report(videoFormat = null, width = 0, height = 0, hwdec = null)
        )
        assertEquals(
            "Resolution: —\n" +
                "Codec: —\n" +
                "Decoder: software\n" +
                "Output: —",
            block
        )
    }

    // ── output and colour matrix (spec 2026-11-28, F1) ────────────────────

    @Test
    fun `the output row names the vo mpv resolved, dash included`() {
        // The branch this diagnostic exists to separate: `gpu-next` means the
        // Dolby Vision reshape had a GPU output to run on; anything else means
        // it never ran. The row is always present, because "not resolved yet"
        // is also an answer a paste has to be able to read.
        assertEquals("Output: gpu-next", MpvInfoLines.outputLine("gpu-next"))
        assertEquals("Output: mediacodec_embed", MpvInfoLines.outputLine(" mediacodec_embed "))
        assertEquals("Output: —", MpvInfoLines.outputLine(null))
        assertEquals("Output: —", MpvInfoLines.outputLine("  "))
    }

    @Test
    fun `the colour matrix row appears only when mpv reports one`() {
        assertEquals("Matrix: bt.2020nc", MpvInfoLines.colorMatrixLine("bt.2020nc"))
        assertNull(MpvInfoLines.colorMatrixLine(null))
        assertNull(MpvInfoLines.colorMatrixLine("  "))
    }

    @Test
    fun `a file on gpu-next still reports the matrix it is being fed`() {
        // The pair is what names the branch: a P5 file on `gpu-next` whose
        // params still read bt.2020nc is the reshape failing, not the RPU
        // missing - so both rows have to survive into the block together.
        val block = MpvInfoLines.videoBlock(
            report(vo = "gpu-next", colorMatrix = "bt.2020nc", gamma = "pq", primaries = "bt.2020")
        )
        assertTrue("output row missing: $block", block.contains("Output: gpu-next"))
        assertTrue("matrix row missing: $block", block.contains("Matrix: bt.2020nc"))
    }

    // ── AUDIO ─────────────────────────────────────────────────────────────

    @Test
    fun `channel counts become the layouts a viewer recognizes`() {
        assertEquals("mono", MpvInfoLines.channelLayout(1))
        assertEquals("stereo", MpvInfoLines.channelLayout(2))
        assertEquals("5.1", MpvInfoLines.channelLayout(6))
        assertEquals("6.1", MpvInfoLines.channelLayout(7))
        assertEquals("7.1", MpvInfoLines.channelLayout(8))
        // No layout of its own: reported by its number alone.
        assertNull(MpvInfoLines.channelLayout(3))
        assertNull(MpvInfoLines.channelLayout(null))
    }

    @Test
    fun `the channel line keeps the raw count beside the layout`() {
        // Both numbers matter: the layout is what a viewer compares, and the
        // count is what they quote when it sounds wrong.
        assertEquals("Channels: 6 (5.1)", MpvInfoLines.channelLine(6))
        assertEquals("Channels: 2 (stereo)", MpvInfoLines.channelLine(2))
        assertEquals("Channels: 3", MpvInfoLines.channelLine(3))
        assertEquals("Channels: —", MpvInfoLines.channelLine(null))
        assertEquals("Channels: —", MpvInfoLines.channelLine(0))
    }

    @Test
    fun `a sample rate mpv has not reported is a dash`() {
        assertEquals("Sample rate: 48000 Hz", MpvInfoLines.sampleRateLine(48_000))
        assertEquals("Sample rate: —", MpvInfoLines.sampleRateLine(null))
        assertEquals("Sample rate: —", MpvInfoLines.sampleRateLine(0))
    }

    @Test
    fun `the audio block reads the way the main player's rows read`() {
        val block = MpvInfoLines.audioBlock(
            report(audioCodec = "eac3", audioChannels = 6, audioBitrate = 448_000)
        )
        assertEquals(
            "Codec: EAC3\n" +
                "Channels: 6 (5.1)\n" +
                "Sample rate: 48000 Hz\n" +
                "Bitrate: 448 kbps",
            block
        )
    }

    @Test
    fun `a stream with no audio says so rather than going blank`() {
        val block = MpvInfoLines.audioBlock(
            report(audioCodec = null, audioChannels = null, audioSampleRate = null)
        )
        assertEquals(
            "Codec: —\n" +
                "Channels: —\n" +
                "Sample rate: —",
            block
        )
    }

    // ── SUBTITLE ──────────────────────────────────────────────────────────

    @Test
    fun `the subtitle row names the track, the sidecar, or none`() {
        assertEquals(
            "Subtitle: ENG • ASS",
            MpvInfoLines.subtitleLine(embedded = "ENG • ASS", sidecar = null)
        )
        assertEquals(
            "Subtitle: movie.en.srt (sidecar)",
            MpvInfoLines.subtitleLine(embedded = null, sidecar = "movie.en.srt")
        )
        assertEquals("Subtitle: None", MpvInfoLines.subtitleLine(null, null))
        assertEquals("Subtitle: None", MpvInfoLines.subtitleLine("   ", "  "))
    }

    @Test
    fun `a sidecar wins over the track it was added beside`() {
        // The sidecar is the file this app loaded on top of the container, so it
        // is what is on screen - naming the embedded track instead would name
        // the one the viewer is not looking at.
        assertEquals(
            "Subtitle: external.srt (sidecar)",
            MpvInfoLines.subtitleLine(embedded = "ENG • ASS", sidecar = "external.srt")
        )
    }

    // ── the file row ──────────────────────────────────────────────────────

    @Test
    fun `the file row is the URL's own filename, percent-decoded`() {
        assertEquals(
            "File: My Movie.2024.1080p.mkv",
            MpvInfoLines.fileRow(
                "https://cdn.example/My%20Movie.2024.1080p.mkv?token=abc",
                "TorBox"
            )
        )
    }

    @Test
    fun `the file row falls back to the source label, then to a dash`() {
        // A debrid link with no filename in it at all: the source's own label is
        // the honest answer, and only when there is none either is a dash.
        assertEquals(
            "File: TorBox",
            MpvInfoLines.fileRow("https://cdn.example/stream?id=42", "TorBox")
        )
        assertEquals("File: —", MpvInfoLines.fileRow("", null))
        assertEquals("File: —", MpvInfoLines.fileRow("https://cdn.example/stream", "  "))
    }

    // ── PLAYBACK (the live half) ────────────────────────────────────────

    @Test
    fun `a missing cache reads as a dash, not as nothing buffered`() {
        assertEquals("Buffer: —", MpvInfoLines.bufferLine(null))
        assertEquals("Buffer: —", MpvInfoLines.bufferLine(0.0))
        assertEquals("Buffer: 8.2s ahead", MpvInfoLines.bufferLine(8.24))
    }

    @Test
    fun `the frame rate is mpv's measured rate, formatted like the rest`() {
        assertEquals("Frame rate: —", MpvInfoLines.frameRateLine(null))
        assertEquals("Frame rate: 23.98 fps", MpvInfoLines.frameRateLine(23.976))
        assertEquals("Frame rate: 60 fps", MpvInfoLines.frameRateLine(60.0))
    }

    @Test
    fun `a clean session has no dropped-frames row`() {
        // Null, not a zero row: a permanent "Dropped frames: 0" teaches the
        // viewer to ignore the row that matters when it is not zero.
        assertNull(MpvInfoLines.droppedLine(null))
        assertNull(MpvInfoLines.droppedLine(0))
        assertEquals("Dropped frames: 7", MpvInfoLines.droppedLine(7))
    }

    @Test
    fun `speed only appears when it is not normal`() {
        assertNull(MpvInfoLines.speedLine(null))
        assertNull(MpvInfoLines.speedLine(1.0))
        assertEquals("Speed: 1.25×", MpvInfoLines.speedLine(1.25))
        assertEquals("Speed: 2×", MpvInfoLines.speedLine(2.0))
    }

    @Test
    fun `the playback block is the live rows, in a fixed order`() {
        val block = MpvInfoLines.playbackBlock(
            report(
                cacheDurationSec = 8.24,
                estimatedFps = 23.976,
                frameDropCount = 2,
                speed = 1.25
            )
        )
        assertEquals(
            "Throughput: —\n" +
                "Buffer: 8.2s ahead\n" +
                "Frame rate: 23.98 fps\n" +
                "Dropped frames: 2\n" +
                "Speed: 1.25×",
            block
        )
    }

    // ── the stats-for-nerds rows (spec 2026-12-08) ────────────────────────

    @Test
    fun `mpv's measured input rate is the throughput row`() {
        // raw-input-rate is bytes per second; the panel writes bits per second.
        val block = MpvInfoLines.playbackBlock(report(inputRateBps = 6_037_500.0))
        assertTrue("no throughput row: $block", block.contains("Throughput: 48.3 Mbps now"))
    }

    @Test
    fun `the demuxer cache gives buffered bytes and the target`() {
        val block = MpvInfoLines.playbackBlock(
            report(
                cacheDurationSec = 12.4,
                cacheBytes = 432_013_312L,
                cacheTargetBytes = 67_108_864
            )
        )
        assertTrue(
            "the byte row is missing or malformed: $block",
            block.contains("Buffered: 412 MB / 64 MB target")
        )
    }

    @Test
    fun `a session with no cache bytes has no buffered row`() {
        val block = MpvInfoLines.playbackBlock(report(cacheDurationSec = 4.0))
        assertTrue("a byte row was invented: $block", !block.contains("Buffered:"))
    }

    @Test
    fun `rebuffers and A-V drift come from this session's own tally`() {
        val block = MpvInfoLines.playbackBlock(
            report(avsyncSec = -0.04),
            MpvInfoLines.PlaybackSession(rebufferCount = 2, rebufferTotalMs = 5_400L)
        )
        assertTrue("no rebuffer row: $block", block.contains("Rebuffers: 2 (5.4s total)"))
        assertTrue("no measured drift row: $block", block.contains("A/V sync: -40 ms"))
    }

    @Test
    fun `the session half fills the display, AFR, HDR, host and device rows`() {
        val block = MpvInfoLines.playbackBlock(
            report(
                gamma = "pq",
                primaries = "bt.2020",
                dolbyVisionProfile = 8,
                inputRateBps = 6_037_500.0,
                cacheDurationSec = 12.4,
                cacheBytes = 432_013_312L,
                cacheTargetBytes = 67_108_864,
                estimatedFps = 23.976,
                avsyncSec = -0.04
            ),
            MpvInfoLines.PlaybackSession(
                sourceUrl = "https://cdn.example/Movie.mkv?token=secret",
                displayWidth = 3840,
                displayHeight = 2160,
                displayRefreshHz = 59.94,
                afrMatchedHz = 23.976,
                displayHdrTypes = intArrayOf(1, 2),
                rebufferCount = 2,
                rebufferTotalMs = 5_400L,
                freeRamBytes = 851_443_712L,
                heapUsedBytes = 1_288_490_188L,
                thermalStatus = 0
            )
        )
        assertEquals(
            "Throughput: 48.3 Mbps now\n" +
                "Buffer: 12.4s ahead\n" +
                "Buffered: 412 MB / 64 MB target\n" +
                "Rebuffers: 2 (5.4s total)\n" +
                "Frame rate: 23.98 fps\n" +
                "A/V sync: -40 ms\n" +
                "Display: 3840×2160 • 59.94 Hz\n" +
                "AFR: 23.98 Hz matched\n" +
                // mpv reshapes DV to HDR10; it is not passed through.
                "Display HDR: Dolby Vision → HDR10\n" +
                "Host: cdn.example\n" +
                "Device: 812 MB free RAM • heap 1.2 GB • thermal none",
            block
        )
        // The panel is meant to be pasted: the source's signed query must not
        // be in it.
        assertTrue("the block leaked the URL: $block", !block.contains("?"))
        assertTrue("the block leaked a token: $block", !block.contains("token"))
    }

    @Test
    fun `a plain HDR10 file is not labelled Dolby Vision`() {
        val block = MpvInfoLines.playbackBlock(
            report(gamma = "pq", primaries = "bt.2020"),
            MpvInfoLines.PlaybackSession(displayHdrTypes = intArrayOf(2))
        )
        assertTrue("HDR10 was not named: $block", block.contains("Display HDR: HDR10 engaged"))
        assertTrue("a DV row was invented: $block", !block.contains("Dolby Vision"))
    }

    @Test
    fun `no gamma reported means no display-HDR claim`() {
        // mpv has not decoded a frame yet: an unknown transfer is not "SDR".
        val block = MpvInfoLines.playbackBlock(
            report(gamma = null),
            MpvInfoLines.PlaybackSession(displayHdrTypes = intArrayOf(2))
        )
        assertTrue("an HDR claim was invented: $block", !block.contains("Display HDR:"))
    }
}
