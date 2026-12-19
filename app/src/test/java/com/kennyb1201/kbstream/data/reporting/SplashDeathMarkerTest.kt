package com.kennyb1201.kbstream.data.reporting

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The attempt that begins at the hand-off splash.
 *
 * Reported 2026-12-07 on a Fire TV Stick: "i tried to play a show from cw it was
 * on loadin splash screen than sent me to launcher ... than after that episode on
 * the next splash loading screen it sent me to launcher again". Nothing reached
 * Sentry for either death, and the reason is structural rather than an error
 * path: [PlaybackDeathMarker] was armed by the player activities' onCreate, and
 * this splash is MainActivity's pre-playback hand-off - the Detail deep link's
 * metadata and season listing, then the add-on walk and the "Finding sources"
 * cover, all before a player exists. A process the box kills there runs no code
 * of ours and leaves no stack, so the marker is the only record that can
 * survive, and it was not being written.
 *
 * The first of those two phases is the one a Continue Watching press spends
 * most of its wait in, and it is not a `PendingPlay` at all: it is a
 * `Screen.Detail` carrying a `pendingTarget`, which resolves the title before it
 * hands a target on. Arming only for the resolve would have left exactly the
 * window the field report came from uncovered, which is why both phases are
 * pinned here.
 *
 * What a JVM test can check without a device: the splash has a name the report
 * reads, the hand-off arms and clears the marker around both phases of the
 * attempt, and each arm carries the episode so the next launch's sentence names
 * what died.
 */
class SplashDeathMarkerTest {

    private val splash = PlaybackDeathMarker.Death(
        engine = PlaybackDeathMarker.ENGINE_SPLASH,
        label = "Severance S2E5",
        stage = PlaybackDeathMarker.STAGE_LOADING,
        positionMs = 0L,
        openForMs = 12_000L,
        sourceHost = ""
    )

    /** The arm/clear block, from the attempt key to the splash it covers. */
    private val handoff by lazy {
        read("com/kennyb1201/kbstream/MainActivity.kt")
            .substringAfter("val handoffAttemptKey = when {")
            .substringBefore("// The one host in the window")
    }

    @Test
    fun `a death on the hand-off splash reads as a load that never became a player`() {
        assertEquals(
            "splash playback: the process died with the player still loading " +
                "(no picture yet) — \"Severance S2E5\" at 0:00, open 0:12, " +
                "source unknown",
            splash.sentence()
        )
        assertTrue(
            "and it is an on-screen death: the viewer was looking at the splash",
            splash.wasOnScreen
        )
    }

    @Test
    fun `every phase of the hand-off arms the marker, and each names its own attempt`() {
        assertTrue(
            "the Detail deep link resolves the target before any PendingPlay exists, " +
                "and that is the phase a Continue Watching press waits in",
            handoff.contains(
                "shellDetailAutoPlay != null -> " +
                    "\"detail:\${shellDetailAutoPlay.type}:\${shellDetailAutoPlay.id}\""
            )
        )
        assertTrue(
            "the resolve is the second phase of the same attempt",
            handoff.contains("shellPending != null -> \"resolve:\${shellPending.target.streamId}\"")
        )
        assertTrue(
            "the picker's own pick and a DVR catch-up reach the player with no " +
                "resolve, so the launch itself is the third",
            handoff.contains(
                "\"player:\${shellPlayerSplash.parentType}:" +
                    "\${shellPlayerSplash.parentId}:\""
            ) &&
                handoff.contains(
                    "\"\${shellPlayerSplash.season}:\${shellPlayerSplash.episode}\""
                )
        )
        assertTrue(
            "a splash no one arms is a death no one reports",
            3 == handoff.split("PlaybackDeathMarker.arm(").size - 1
        )
        assertTrue(
            "the report has to say which attempt died, not which player",
            3 == handoff.split("engine = PlaybackDeathMarker.ENGINE_SPLASH,").size - 1
        )
        assertTrue(
            "and a death in the launch phase still names the title it was opening",
            handoff.contains("title = shellPlayerSplash.itemName,")
        )
        assertTrue(
            "the Detail phase names the episode the deep link is waiting to play",
            handoff.contains(
                "title = shellDetailAutoPlay.pendingTarget?.displayName.orEmpty()"
            )
        )
        assertTrue(
            "and the resolve phase names the one the add-ons were asked for",
            handoff.contains("title = shellPending.target.displayName,") &&
                handoff.contains("season = shellPending.target.season,") &&
                handoff.contains("episode = shellPending.target.episode,")
        )
    }

    @Test
    fun `the marker is cleared whenever the attempt stops being this splash`() {
        assertTrue(
            "the marker has to be cleared on dispose, or every later kill is reported " +
                "as a hand-off that died",
            handoff.contains("onDispose { if (token != null) PlaybackDeathMarker.clear(context, token) }")
        )
        assertTrue(
            "and a screen that is not waiting for a player arms nothing at all",
            handoff.contains("else -> null")
        )
    }

    // ── source access ─────────────────────────────────────────────────────

    private fun read(path: String): String {
        val file = File(findSourceRoot(), path)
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
}
