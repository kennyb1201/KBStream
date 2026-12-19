package com.kennyb1201.kbstream.data.reporting

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The one record that outlives a process killed under playback.
 *
 * Reported as "after clicking play on different episodes it kicks me back to the
 * launcher with no Sentry error recorded", and the reason there is no Sentry
 * error is structural: every other playback record the app keeps lives in the
 * process that dies. What has to be right, then, is not an error path but two
 * things a JVM test can check without a device:
 *
 *  - the sentence must say which engine, which episode, and whether the death
 *    came before a picture or under a running session, because those are the
 *    facts that separate a broken launch from the system reclaiming a player;
 *  - the wiring must be present in all three engines and read at the next
 *    launch, since a marker nobody writes is indistinguishable from a clean
 *    exit, and a marker nobody reads answers nothing.
 */
class PlaybackDeathMarkerTest {

    private val death = PlaybackDeathMarker.Death(
        engine = PlaybackDeathMarker.ENGINE_EXO,
        label = "Severance S2E5",
        stage = PlaybackDeathMarker.STAGE_LOADING,
        positionMs = 0L,
        openForMs = 2_000L,
        sourceHost = "cdn.example.com"
    )

    // ── the sentence ───────────────────────────────────────────────────────

    @Test
    fun `still loading says there was no picture yet`() {
        assertEquals(
            "a death on the way in must not read like a session that stopped",
            "exo playback: the process died with the player still loading " +
                "(no picture yet) — \"Severance S2E5\" at 0:00, open 0:02, " +
                "source cdn.example.com",
            death.sentence()
        )
    }

    @Test
    fun `a running session reports its playhead and how long the player was open`() {
        val playing = death.copy(
            stage = PlaybackDeathMarker.STAGE_PLAYING,
            positionMs = 754_000L,
            openForMs = 780_000L
        )

        assertEquals(
            "exo playback: the process died with the player playing — " +
                "\"Severance S2E5\" at 12:34, open 13:00, source cdn.example.com",
            playing.sentence()
        )
    }

    @Test
    fun `a backgrounded session is not an on-screen death`() {
        assertTrue("still loading is a death in front of the viewer", death.wasOnScreen)
        assertFalse(
            "the system reclaiming a paused player must not read as a crash",
            death.copy(stage = PlaybackDeathMarker.STAGE_BACKGROUND).wasOnScreen
        )
    }

    @Test
    fun `a death the platform explained says why, and an unexplained one reads as it always did`() {
        val playing = death.copy(stage = PlaybackDeathMarker.STAGE_PLAYING)

        assertEquals(
            "the cause is the fact that decides what to do about the death",
            "exo playback: the process died with the player playing — " +
                "\"Severance S2E5\" at 0:00, open 0:02, source cdn.example.com" +
                " — exit: native crash (signal 11)",
            playing.sentence(ProcessExit("native crash (signal 11)", deliberate = false))
        )
        assertEquals(
            "with no record the sentence must not gain an empty tail",
            playing.sentence(),
            playing.sentence(null)
        )
    }

    @Test
    fun `a session with no source host still says source unknown`() {
        assertTrue(death.copy(sourceHost = "").sentence().endsWith("source unknown"))
    }

    // ── the splash's three waits ────────────────────────────────────────────

    @Test
    fun `a splash death names the wait it died in`() {
        val splash = death.copy(
            engine = PlaybackDeathMarker.ENGINE_SPLASH,
            phase = PlaybackDeathMarker.PHASE_SOURCES,
            sourceHost = ""
        )

        assertEquals(
            "all three waits of a hand-off report as `splash playback` unless the " +
                "phase rides the engine's own name (Sentry ANDROID-1S)",
            "splash (finding sources) playback: the process died with the player " +
                "still loading (no picture yet) — \"Severance S2E5\" at 0:00, " +
                "open 0:02, source unknown",
            splash.sentence()
        )
        assertEquals(
            "and an attempt that never had a phase reads exactly as it did before",
            splash.copy(phase = "").sentence(),
            "splash playback: the process died with the player still loading " +
                "(no picture yet) — \"Severance S2E5\" at 0:00, open 0:02, " +
                "source unknown"
        )
    }

    @Test
    fun `each splash phase is armed with its own name, and the tag can filter them`() {
        val handoff = read("com/kennyb1201/kbstream/MainActivity.kt")
            .substringAfter("val handoffAttemptKey = when {")
            .substringBefore("// The one host in the window")
        val application = read("com/kennyb1201/kbstream/MainApplication.kt")

        listOf(
            "PHASE_TITLE",
            "PHASE_SOURCES",
            "PHASE_PLAYER_LAUNCH"
        ).forEach { phase ->
            assertTrue(
                "$phase has to reach the marker, or the wait it names is not in the report",
                handoff.contains("phase = PlaybackDeathMarker.$phase")
            )
        }
        assertTrue(
            "a Sentry tag is what makes the phases comparable across issues",
            application.contains("\"phase\" to death.phase.ifBlank { \"none\" }")
        )
    }

    @Test
    fun `clock reads mm-ss and h-mm-ss, and never goes negative`() {
        assertEquals("0:00", PlaybackDeathMarker.clock(0L))
        assertEquals("0:00", PlaybackDeathMarker.clock(-5_000L))
        assertEquals("1:05", PlaybackDeathMarker.clock(65_999L))
        assertEquals("1:02:05", PlaybackDeathMarker.clock(3_725_000L))
    }

    @Test
    fun `a running session checkpoints its position on a cadence, at most`() {
        assertTrue(
            "the first tick a running session offers must land, or the position stays 0:00",
            PlaybackDeathMarker.progressCheckpointDue(0L, 1_000L)
        )
        assertFalse(
            "a player's own tick is not a write",
            PlaybackDeathMarker.progressCheckpointDue(10_000L, 39_999L)
        )
        assertTrue(
            "half a minute is the cadence",
            PlaybackDeathMarker.progressCheckpointDue(10_000L, 40_000L)
        )
    }

    // ── the wiring ─────────────────────────────────────────────────────────

    @Test
    fun `every engine arms and clears its own marker, under its own name`() {
        ENGINE_SOURCES.forEach { (engine, path) ->
            val source = read(path)
            assertTrue(
                "$engine must arm the marker at play, or a kill leaves no record",
                source.contains("PlaybackDeathMarker.arm(")
            )
            assertTrue(
                "$engine must name itself, or the report cannot say which player died",
                source.contains("PlaybackDeathMarker.ENGINE_${engine.uppercase()},")
            )
            assertTrue(
                "$engine must clear it on a clean exit, or every exit reports a death",
                source.contains("PlaybackDeathMarker.clear(this, it)")
            )
        }
    }

    @Test
    fun `both in-app engines record the moment the first picture arrives`() {
        listOf(ENGINE_SOURCES.getValue("exo"), ENGINE_SOURCES.getValue("mpv")).forEach { path ->
            val source = read(path)
            assertTrue(
                "$path must move the marker past loading once a picture exists",
                source.contains("PlaybackDeathMarker.STAGE_PLAYING")
            )
            assertTrue(
                "$path must record the screen being left, which is the ordinary reclaim",
                source.contains("PlaybackDeathMarker.STAGE_BACKGROUND")
            )
        }
    }

    @Test
    fun `the launch asks the platform why, and a deliberate exit is no death`() {
        val application = read("com/kennyb1201/kbstream/MainApplication.kt")

        assertTrue(
            "the marker cannot say why the process ended; the platform keeps that answer",
            application.contains("ProcessExitRecord.previous(applicationContext)")
        )
        assertTrue(
            "an app the installer replaced mid-session leaves the same marker a crash " +
                "does, and must not raise a playback death",
            application.contains("exit?.deliberate == true")
        )
        assertTrue(
            "but it must still explain a session that stopped mid-episode",
            application.contains("\"playback_process_death_deliberate\"")
        )
        assertTrue(
            "the cause travels with the event, so the feed can be read by it",
            application.contains("\"process_exit\" to (exit?.label ?: \"unknown\")")
        )
    }

    @Test
    fun `a death the crash reporter already has is not reported twice`() {
        val application = read("com/kennyb1201/kbstream/MainApplication.kt")

        assertTrue(
            "a Java crash, native signal or ANR arrives with a stack of its own, so the " +
                "marker must not file a second issue for the same death",
            application.contains("exit?.alreadyReported == true")
        )
        assertTrue(
            "but the session facts no crash event carries still belong in the export",
            application.contains("\"playback_process_death_reported\"")
        )
    }

    @Test
    fun `the three deaths the reporter captures are marked, and a kill is not`() {
        val record = read("com/kennyb1201/kbstream/data/reporting/ProcessExitRecord.kt")

        listOf("REASON_CRASH_NATIVE", "REASON_CRASH", "REASON_ANR").forEach { reason ->
            assertTrue(
                "$reason is a death Sentry captures with a stack; the marker only duplicates it",
                Regex("ApplicationExitInfo\\.$reason\\s*->[\\s\\S]{0,160}?alreadyReported = true")
                    .containsMatchIn(record)
            )
        }
        assertEquals(
            "a kill by the system (signal, low memory, AM) leaves nothing behind, so the " +
                "marker is its only report and must not be suppressed",
            3,
            record.split("alreadyReported = true").size - 1
        )
    }

    @Test
    fun `a launch the system gave up on is named, not filed under other`() {
        val record = read("com/kennyb1201/kbstream/data/reporting/ProcessExitRecord.kt")

        assertTrue(
            "REASON_OTHER + \"2nd-crash\" is AOSP's `appDied(\"2nd-crash\")` after a " +
                "launch failed twice - a launch failure, not the benign system-kill " +
                "bucket (Sentry ANDROID-1S, 2026-12-08)",
            record.contains("private const val LAUNCH_FAILED_TWICE = \"2nd-crash\"") &&
                record.contains("text == LAUNCH_FAILED_TWICE -> LAUNCH_FAILED_TWICE_LABEL")
        )
        assertTrue(
            "and the sentence has to say what it means, because the platform has " +
                "already overwritten the kill or crash behind it on Android 12",
            record.contains(
                "\"the launch failed twice (the process died while it was starting)\""
            )
        )
        assertEquals(
            "the label reads at the end of the death sentence",
            "exo playback: the process died with the player still loading " +
                "(no picture yet) — \"Severance S2E5\" at 0:00, open 0:02, " +
                "source cdn.example.com — exit: the launch failed twice " +
                "(the process died while it was starting)",
            death.sentence(
                ProcessExit(
                    "the launch failed twice (the process died while it was starting)",
                    deliberate = false
                )
            )
        )
    }

    @Test
    fun `the next launch reports the surviving marker and only for a death on screen`() {
        val application = read("com/kennyb1201/kbstream/MainApplication.kt")

        assertTrue(
            "the marker is only worth writing if the next launch reads it",
            application.contains("PlaybackDeathMarker.consume(applicationContext)")
        )
        assertTrue(
            "an on-screen death goes to Sentry, or the report stays invisible",
            application.contains("\"source\" to \"playback_process_death\"")
        )
        assertTrue(
            "a background reclaim is a diagnostics line, not a crash event",
            application.contains("death.wasOnScreen")
        )
        assertTrue(
            "the background case must still be readable in the diagnostics export",
            application.contains("\"playback_process_death_background\"")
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

    private companion object {
        /** Engine name → its activity, keyed so the name in the report is checked. */
        val ENGINE_SOURCES = linkedMapOf(
            "exo" to "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt",
            "mpv" to "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt",
            "external" to "com/kennyb1201/kbstream/ui/player/ExternalPlayerActivity.kt"
        )
    }
}
