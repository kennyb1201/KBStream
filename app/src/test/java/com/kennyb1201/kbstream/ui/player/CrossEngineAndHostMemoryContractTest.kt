package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.player.HostFailureMemory
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Autoplay first-try failures (spec 2026-12-14).
 *
 * The field report: "nothing hardly ever plays first try in autoplay anymore",
 * and "at first it says it can't play on exo but then it does" - and the same on
 * a manual press. The 15:03 paste prices it: picks that are English, cached and
 * rank 1, a collection that closed `reason=fast-good waited=7100ms addons=2/4
 * debridOutstanding=1` on an AIOSInstant HASH head, then an open failure and a
 * cycle before the eventual play.
 *
 * What is tested by behaviour here is the two pure halves: the cross-engine rule
 * (F1) and the host-family memory (F5). The wiring that has to honour them is
 * pinned below, because both engines build a real player and neither can be
 * driven off-device.
 */
class CrossEngineAndHostMemoryContractTest {

    // ── F1: the same link, the other engine ────────────────────────────────

    @Test
    fun `an engine that has not had the link may hand it over`() {
        assertTrue(
            "an ordinary launch: nothing has been tried, so MPV's failure may go to Exo",
            CrossEngineRetry.mayCross(PlaybackEngineKind.MPV, alreadyTried = null)
        )
        assertTrue(
            "and an Exo failure may go to MPV",
            CrossEngineRetry.mayCross(PlaybackEngineKind.EXO, alreadyTried = null)
        )
    }

    @Test
    fun `the engine that already refused the link is never asked twice`() {
        // The marker names the engine that ALREADY refused the link, so the
        // engine that arrives carrying it is the other one - and its own failure
        // must walk on rather than hand the same row back there.
        assertFalse(
            "MPV must not hand the row back to an Exo that already failed on it",
            CrossEngineRetry.mayCross(PlaybackEngineKind.MPV, PlaybackEngineKind.EXO)
        )
        assertFalse(
            "and Exo must not hand it back to an MPV that already failed on it",
            CrossEngineRetry.mayCross(PlaybackEngineKind.EXO, PlaybackEngineKind.MPV)
        )
        assertTrue(
            "the rule reads the OTHER engine, never the caller's own past: an MPV " +
                "session carrying an MPV marker is not blocked from trying Exo",
            CrossEngineRetry.mayCross(PlaybackEngineKind.MPV, PlaybackEngineKind.MPV)
        )
    }

    @Test
    fun `the attempt line names the engine, the outcome and the ms`() {
        assertEquals(
            "the paste's own spelling",
            "engine=mpv fail ms=1716",
            CrossEngineRetry.attempt(PlaybackEngineKind.MPV, ok = false, ms = 1716)
        )
        assertEquals(
            "and the save reads as one line of the same story",
            "engine=mpv fail ms=1716 -> engine=exo ok ms=980",
            CrossEngineRetry.line(
                listOf(
                    CrossEngineRetry.attempt(PlaybackEngineKind.MPV, ok = false, ms = 1716),
                    CrossEngineRetry.attempt(PlaybackEngineKind.EXO, ok = true, ms = 980)
                )
            )
        )
        assertEquals(
            "a negative duration is a clock that moved, not a number to print",
            "engine=exo fail ms=0",
            CrossEngineRetry.attempt(PlaybackEngineKind.EXO, ok = false, ms = -5)
        )
    }

    @Test
    fun `the extra's value parses, and anything else means nothing was tried`() {
        assertEquals(PlaybackEngineKind.EXO, PlaybackEngineKind.parse("exo"))
        assertEquals(PlaybackEngineKind.MPV, PlaybackEngineKind.parse(" MPV "))
        assertEquals(null, PlaybackEngineKind.parse(null))
        assertEquals(null, PlaybackEngineKind.parse(""))
        assertEquals(null, PlaybackEngineKind.parse("vlc"))
    }

    // ── F5: a CDN family is remembered past the press ──────────────────────

    @Test
    fun `a family that refused inside the window is remembered`() {
        val store = HashMap<String, Long>()
        assertEquals(
            "the registrable domain, not the edge name",
            "tb-cdn.io",
            HostFailureMemory.noteIn(store, "nexus-302.snam.tb-cdn.io", nowMs = 1_000L)
        )
        assertTrue(
            "a different edge of the same service is the same refusal",
            HostFailureMemory.recentlyFailedIn(store, "nexus-298.snam.tb-cdn.io", nowMs = 2_000L)
        )
        assertFalse(
            "another service is not tarred with it",
            HostFailureMemory.recentlyFailedIn(store, "pengu.uk", nowMs = 2_000L)
        )
    }

    @Test
    fun `the memory expires, and a wrong clock cannot keep it alive`() {
        val store = HashMap<String, Long>()
        HostFailureMemory.noteIn(store, "vps.ovh.ca", nowMs = 0L)
        assertTrue(
            "a minute later it is still worth avoiding",
            HostFailureMemory.recentlyFailedIn(store, "vps.ovh.ca", nowMs = 60_000L)
        )
        assertFalse(
            "fifteen minutes later it is a CDN that came back",
            HostFailureMemory.recentlyFailedIn(
                store,
                "vps.ovh.ca",
                nowMs = HostFailureMemory.TTL_MS
            )
        )
        assertFalse(
            "a stamp in the future is a clock that moved, not a permanent blacklist",
            HostFailureMemory.recentlyFailedIn(store, "vps.ovh.ca", nowMs = -5_000L)
        )
    }

    @Test
    fun `a host that is not named is not evidence`() {
        val store = HashMap<String, Long>()
        assertEquals(null, HostFailureMemory.noteIn(store, null, nowMs = 1_000L))
        assertEquals(null, HostFailureMemory.noteIn(store, "   ", nowMs = 1_000L))
        assertTrue("nothing was counted", store.isEmpty())
        assertFalse(HostFailureMemory.recentlyFailedIn(store, null, nowMs = 1_000L))
    }

    // ── the wiring: one attempt per link, in both directions ───────────────

    @Test
    fun `MPV hands the same link to Exo before the walk moves on`() {
        val mpv = source(MPV)
        val ladder = mpv
            .substringAfter("private fun walkPastOpenFailure(")
            .substringBefore("private fun showSourceRetryProgress()")
        val cross = ladder.indexOf("if (crossEngineAllowed()) {")
        val walk = ladder.indexOf("tryNextSource(tab = null)")
        assertTrue("the crossing must be asked at all", cross >= 0)
        assertTrue("and before the walk spends another row on it", walk > cross)
        assertTrue(
            "MPV names itself as the engine that already refused the link",
            mpv.contains("putExtra(CrossEngineRetry.EXTRA_ENGINE_ALREADY_TRIED, PlaybackEngineKind.MPV.id)")
        )
        assertTrue(
            "the marker is per link, so a switch clears it",
            mpv.contains("crossEngineTried = null")
        )
        assertFalse(
            "no failure verdict is shown on the way: the card belongs to an exhausted walk",
            ladder.substring(cross, walk).contains("showError(")
        )
    }

    @Test
    fun `Exo hands the same link to MPV before the walk moves on`() {
        val exo = source(EXO)
        val retry = exo
            .substringAfter("private fun scheduleRetry() {")
            .substringBefore("private fun handOffToMpv(")
        assertTrue(
            "the crossing is asked before the unopenable walk",
            retry.indexOf("crossEngineHandOff()") in
                0 until retry.indexOf("tryNextSource(", retry.indexOf("crossEngineHandOff()"))
        )
        val helper = exo
            .substringAfter("private fun crossEngineHandOff(): Boolean {")
            .substringBefore("private fun handOffToMpv(")
        assertTrue(
            "one shot per link, and never for live TV or DRM",
            helper.contains("CrossEngineRetry.mayCross(PlaybackEngineKind.EXO, crossEngineTried)") &&
                helper.contains("if (isLiveChannel || drmLicenseUrl != null) return false")
        )
        assertFalse(
            "and no error card while the other engine still has a turn",
            helper.contains("showError(")
        )
        assertTrue(
            "Exo names itself in the extra it hands over",
            exo.contains("putExtra(CrossEngineRetry.EXTRA_ENGINE_ALREADY_TRIED, PlaybackEngineKind.EXO.id)")
        )
        assertTrue("and clears the marker on a source switch", exo.contains("crossEngineTried = null"))
    }

    @Test
    fun `both engines remember the family that refused`() {
        assertTrue(
            "MPV notes it on every open failure",
            source(MPV).contains("HostFailureMemory.noteFailure(failedHost, \"mpv\", android.os.SystemClock.elapsedRealtime())")
        )
        assertTrue(
            "Exo notes it where an unopenable source is judged",
            source(EXO).contains("HostFailureMemory.noteFailure(hostOf(currentUrl), \"exo\"")
        )
    }

    // ── F4: an unprobed hash head may not close the press ──────────────────

    @Test
    fun `a hash head does not release the debrid hold, a live link does`() {
        assertTrue(
            "the 15:03 close: debrid outstanding, head is a hash with no link yet",
            com.kennyb1201.kbstream.domain.streamengine.AutoplayDebridWait.holdOpen(
                debridOutstanding = 1,
                hasDebridHead = true,
                headIsProbed = false
            )
        )
        assertFalse(
            "a head with a link that could be opened is what the press was waiting for",
            com.kennyb1201.kbstream.domain.streamengine.AutoplayDebridWait.holdOpen(
                debridOutstanding = 1,
                hasDebridHead = true,
                headIsProbed = true
            )
        )
        assertTrue(
            "the collection passes the head's own answer, not a guess",
            source(VIEW_MODEL).contains("headIsProbed = headUrl != null && headProbeResult == true")
        )
    }

    // ── helpers ────────────────────────────────────────────────────────────

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private val sourceRoot: File by lazy { findSourceRoot() }

    private companion object {
        const val MPV = "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt"
        const val EXO = "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt"
        const val VIEW_MODEL = "com/kennyb1201/kbstream/ui/streams/StreamsViewModel.kt"
    }
}
