package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.player.PlayerEngine
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Spec kbstream-autoplay-handoff-fix: countdown advances must keep the show
 * identity, ticket ownership, and recovery honest across all three engines.
 */
class AutoplayHandoffFixContractTest {

    private val main: String by lazy { source(MAIN) }
    private val native: String by lazy { source(NATIVE) }
    private val mpv: String by lazy { source(MPV) }
    private val external: String by lazy { source(EXTERNAL) }
    private val result: String by lazy { source(RESULT) }

    @Test
    fun `one shared nextStreamId strips only a numeric episode tail`() {
        assertEquals("tt123:2:3", PlayerEngine.nextStreamId("tt123:1:2", "p", 2, 3))
        assertEquals("tmdb:123:2:3", PlayerEngine.nextStreamId("tmdb:123:1:2", "p", 2, 3))
        assertEquals("tmdb:123:2:3", PlayerEngine.nextStreamId("tmdb:123", "p", 2, 3))
        assertEquals("tt123:2:3", PlayerEngine.nextStreamId("tt123", "p", 2, 3))
        assertEquals("kitsu:123:2:3", PlayerEngine.nextStreamId("kitsu:123", "p", 2, 3))
        assertEquals("anilist:123:2:3", PlayerEngine.nextStreamId("anilist:123", "p", 2, 3))
        assertEquals("parent:2:3", PlayerEngine.nextStreamId("", "parent", 2, 3))
        assertEquals(":2:3", PlayerEngine.nextStreamId("", "", 2, 3))
    }

    @Test
    fun `all three engines use the shared helper with no local stripping copy`() {
        listOf("native" to native, "mpv" to mpv, "external" to external).forEach { (name, src) ->
            assertTrue("$name must call PlayerEngine.nextStreamId", src.contains("PlayerEngine.nextStreamId("))
            assertFalse("$name must not keep its own stripper", src.contains("private fun nextStreamId("))
        }
    }

    @Test
    fun `match honesty never silently lands a finished session on Detail`() {
        assertTrue(
            "blank live parent is not proof of another title",
            PlayerEngine.nextEpisodeHandoffMatches("tt123:1:5", null)
        )
        assertTrue(
            "blank live parent cannot trigger the hijack fence",
            !PlayerEngine.nextEpisodeHandoffIsProvablyOtherTitle("tt123:1:5", null)
        )
        assertTrue(
            "two different shows in one space are provably other",
            PlayerEngine.nextEpisodeHandoffIsProvablyOtherTitle("tt123:1:5", "tt456")
        )
        assertEquals(
            NextEpisodeHandoffRules.DropDestination.STAY_SILENT,
            NextEpisodeHandoffRules.dropDestination(true, "tt123:1:5", "tt456")
        )
        assertEquals(
            NextEpisodeHandoffRules.DropDestination.OPEN_PICKER,
            NextEpisodeHandoffRules.dropDestination(false, "tt123:1:5", "tt456")
        )
        assertEquals(
            NextEpisodeHandoffRules.DropDestination.OPEN_PICKER,
            NextEpisodeHandoffRules.dropDestination(true, "tt123:1:5", null)
        )
        assertTrue(
            "the drop route opens the picker with a named reason, never Detail",
            main.contains("handoff: drop action=picker reason=identity-mismatch") &&
                main.contains("screen = Screen.Streams(")
        )
        val drop = main.substringAfter("fun routeDroppedNextEpisodeHandoff(")
            .substringBefore("// Shared recovery path")
        assertFalse("the drop route must not write Detail", drop.contains("Screen.Detail("))
    }

    @Test
    fun `raising Next Up or firing the countdown takes ticket ownership`() {
        listOf("native" to native, "mpv" to mpv, "external" to external).forEach { (name, src) ->
            assertTrue(
                "$name clears stale BYW and actor tickets on the advance",
                src.contains("BywHandoff.clear(this)") &&
                    src.contains("ActorHandoff.clear(this)")
            )
            assertTrue(
                "$name persists the countdown-fired ownership flag",
                src.contains("countdownFired = fromCountdown")
            )
            assertTrue(
                "$name marks the countdown trigger",
                src.contains("fromCountdown = true")
            )
        }
        assertTrue(
            "the callback captures countdown ownership and guards explicit retirement",
            main.contains("NextEpisodeResult.lastHandoffWasCountdown(context)") &&
                main.contains("!countdownFired &&") &&
                main.contains("handoff: BUG countdown-fired handoff consumed source=")
        )
        assertTrue(
            "persist carries handoff time and countdown metadata",
            result.contains("KEY_HANDOFF_AT") &&
                result.contains("KEY_COUNTDOWN_FIRED") &&
                result.contains("putLong(KEY_HANDOFF_AT") &&
                result.contains("putBoolean(KEY_COUNTDOWN_FIRED")
        )
    }

    @Test
    fun `recovery defers to the callback and starts pending autoplay directly`() {
        assertEquals(
            NextEpisodeHandoffRules.ResumeRouteDecision.DEFER_PLAYER_CALLBACK,
            NextEpisodeHandoffRules.resumeRouteDecision(
                persistedHandoff = true,
                profilePickerOnScreen = false,
                pendingAutoPlaySet = false,
                livePlayerSession = false,
                deliberateDestination = false,
                callbackExpected = true
            )
        )
        assertTrue(main.contains("callbackExpected = screen is Screen.Player"))
        assertTrue(main.contains("delay(NEXT_EPISODE_CALLBACK_GRACE_MS)"))
        val route = main.substringAfter("suspend fun routeRecoveredNextEpisodeHandoff(")
            .substringBefore("// Resume watchdog")
        assertTrue(
            "auto-select ON sets pendingAutoPlay directly instead of Detail",
            route.contains("if (AppPreferences.getAutoSelectStream(context)) {") &&
                route.contains("pendingAutoPlay = handoffPending")
        )
    }

    @Test
    fun `already-watched retirement needs postdating same-space completion`() {
        val pending = "tmdb:123:2:3"
        val handoffAt = 1_000L
        fun verdict(row: NextEpisodeHandoffRules.WatchedEvidenceRow) =
            NextEpisodeHandoffRules.watchedRecoveryVerdict(
                pendingStreamId = pending,
                pendingSeason = 2,
                pendingEpisode = 3,
                handoffAt = handoffAt,
                rows = listOf(row)
            )
        assertTrue(
            "same show, target episode, completed after handoff",
            verdict(
                NextEpisodeHandoffRules.WatchedEvidenceRow(
                    parentId = "tmdb:123",
                    season = 2,
                    episode = 3,
                    completedAt = 2_000L
                )
            ).retire
        )
        assertFalse(
            "old completion before the handoff must not retire",
            verdict(
                NextEpisodeHandoffRules.WatchedEvidenceRow(
                    parentId = "tmdb:123",
                    season = 2,
                    episode = 3,
                    completedAt = 500L
                )
            ).retire
        )
        assertFalse(
            "identity-split watched key must not retire",
            verdict(
                NextEpisodeHandoffRules.WatchedEvidenceRow(
                    parentId = "tt999",
                    season = 2,
                    episode = 3,
                    completedAt = 2_000L
                )
            ).retire
        )
        assertFalse(
            "a different episode must not retire",
            verdict(
                NextEpisodeHandoffRules.WatchedEvidenceRow(
                    parentId = "tmdb:123",
                    season = 2,
                    episode = 4,
                    completedAt = 2_000L
                )
            ).retire
        )
        assertTrue(
            "recovery logs watched evidence and consults the pure verdict",
            main.contains("NextEpisodeHandoffRules.watchedRecoveryVerdict(") &&
                main.contains("handoff: recovery watched retire=")
        )
    }

    @Test
    fun `external enters PlaybackPresence and every advance emits one full diagnostic line`() {
        assertTrue(
            "external claims playback presence on start and exit on stop",
            external.contains("PlaybackPresence.enter()") &&
                external.contains("PlaybackPresence.exit()")
        )
        assertTrue(
            "callback emits the one-line advance summary with every field",
            main.contains("handoff: advance episodeStreamId=") &&
                main.contains("parentId=\${current.parentId}") &&
                main.contains("nextId=\${next.streamId}") &&
                main.contains("ticketSource=\$consumedSource") &&
                main.contains("match=\${if (nextMatches) \"match\" else \"drop\"}") &&
                main.contains("route=\$persistedRoute") &&
                main.contains("route=\$extrasRoute")
        )
        listOf("native" to native, "mpv" to mpv, "external" to external).forEach { (name, src) ->
            assertTrue(
                "$name next trace names episodeStreamId, parentId and countdown",
                src.contains(
                    "episodeStreamId=\${episodeStreamId.orEmpty()} " +
                        "parentId=\$parentId countdown=\$fromCountdown"
                )
            )
        }
    }

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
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
        const val MAIN = "com/kennyb1201/kbstream/MainActivity.kt"
        const val NATIVE = "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt"
        const val MPV = "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt"
        const val EXTERNAL = "com/kennyb1201/kbstream/ui/player/ExternalPlayerActivity.kt"
        const val RESULT = "com/kennyb1201/kbstream/ui/player/NextEpisodeResult.kt"
    }
}
