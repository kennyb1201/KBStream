package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.Screen
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Autoplay recovery remainder (Batches A/B): destination value comparison,
 * timestamped ticket fences, pending-target matching, cold settle wiring and
 * superseder diagnostics.
 */
class NextEpisodeRecoveryRemainderContractTest {

    private val main: String by lazy { normalized(MAIN) }
    private val seam: String by lazy { normalized(NAV_SEAM) }

    @Test
    fun `A2 compares destinations by value and same-show Detail underneath never supersedes`() {
        val detail = Screen.Detail(type = "series", id = "tt31289994")
        val detailCopy = Screen.Detail(type = "series", id = "tt31289994")
        assertNull(
            "an equal recreated Detail instance is mirror-follow, not navigation",
            NextEpisodeHandoffRules.recoverySupersedeReason(
                startScreen = detail,
                currentScreen = detailCopy,
                startGeneration = 0L,
                currentGeneration = 0L,
                pendingShowId = "tt31289994"
            )
        )
        assertNull(
            "restored same-show Detail underneath is not supersession",
            NextEpisodeHandoffRules.recoverySupersedeReason(
                startScreen = Screen.Home,
                currentScreen = detailCopy,
                startGeneration = 0L,
                currentGeneration = 0L,
                pendingShowId = "tt31289994"
            )
        )
        assertEquals(
            "another title is a real user navigation and supersedes",
            "screen",
            NextEpisodeHandoffRules.recoverySupersedeReason(
                startScreen = detail,
                currentScreen = Screen.Detail(type = "series", id = "tt99999999"),
                startGeneration = 2L,
                currentGeneration = 3L,
                pendingShowId = "tt31289994"
            )
        )
        assertEquals(
            "a real generation bump on another destination supersedes",
            "screen",
            NextEpisodeHandoffRules.recoverySupersedeReason(
                startScreen = Screen.Home,
                currentScreen = Screen.Detail(type = "series", id = "tt99999999"),
                startGeneration = 2L,
                currentGeneration = 3L,
                pendingShowId = "tt31289994"
            )
        )
    }

    @Test
    fun `A4 only tickets written after the handoff supersede`() {
        assertFalse(NextEpisodeHandoffRules.pendingTicketSupersedes(1_000L, 999L))
        assertFalse(NextEpisodeHandoffRules.pendingTicketSupersedes(1_000L, 1_000L))
        assertFalse(NextEpisodeHandoffRules.pendingTicketSupersedes(1_000L, 0L))
        assertFalse(NextEpisodeHandoffRules.pendingTicketSupersedes(1_000L, null))
        assertTrue(NextEpisodeHandoffRules.pendingTicketSupersedes(1_000L, 1_001L))

        val start = Screen.Home
        assertNull(
            "stale BYW/actor tickets older than the handoff must not supersede",
            NextEpisodeHandoffRules.recoverySupersedeReason(
                startScreen = start,
                currentScreen = start,
                startGeneration = 0L,
                currentGeneration = 0L,
                handoffAt = 2_000L,
                pendingBywAt = 1_000L,
                pendingActorAt = 1_500L
            )
        )
        assertEquals(
            "a newer BYW press supersedes",
            "byw",
            NextEpisodeHandoffRules.recoverySupersedeReason(
                startScreen = start,
                currentScreen = start,
                startGeneration = 0L,
                currentGeneration = 0L,
                handoffAt = 2_000L,
                pendingBywAt = 2_001L
            )
        )
        assertEquals(
            "a newer actor press supersedes",
            "actor",
            NextEpisodeHandoffRules.recoverySupersedeReason(
                startScreen = start,
                currentScreen = start,
                startGeneration = 0L,
                currentGeneration = 0L,
                handoffAt = 2_000L,
                pendingActorAt = 2_001L
            )
        )
    }

    @Test
    fun `A4 pending autoplay supersedes only when its target differs`() {
        assertTrue(
            NextEpisodeHandoffRules.autoPlayTargetMatchesAdvance(
                pendingStreamId = "tt31289994:1:7",
                pendingSeason = 1,
                pendingEpisode = 7,
                targetStreamId = "tt31289994:1:7",
                targetSeason = 1,
                targetEpisode = 7
            )
        )
        assertFalse(
            NextEpisodeHandoffRules.autoPlayTargetMatchesAdvance(
                pendingStreamId = "tt31289994:1:7",
                pendingSeason = 1,
                pendingEpisode = 7,
                targetStreamId = "tt31289994:1:8",
                targetSeason = 1,
                targetEpisode = 8
            )
        )
        val start = Screen.Home
        assertNull(
            "the same advance already pending is not a hijack",
            NextEpisodeHandoffRules.recoverySupersedeReason(
                startScreen = start,
                currentScreen = start,
                startGeneration = 0L,
                currentGeneration = 0L,
                pendingAutoPlaySet = true,
                pendingAutoPlayMatches = true
            )
        )
        assertEquals(
            "a different auto-play target supersedes",
            "pending",
            NextEpisodeHandoffRules.recoverySupersedeReason(
                startScreen = start,
                currentScreen = start,
                startGeneration = 0L,
                currentGeneration = 0L,
                pendingAutoPlaySet = true,
                pendingAutoPlayMatches = false
            )
        )
    }

    @Test
    fun `B1 cold recovery waits graph attach and callback grace, then peeks until route claims`() {
        assertTrue(main.contains("private const val NEXT_EPISODE_COLD_GRAPH_WAIT_MS = 1_500L"))
        assertTrue(main.contains("private const val NEXT_EPISODE_COLD_GRACE_MS = NEXT_EPISODE_CALLBACK_GRACE_MS"))
        assertTrue(main.contains("private suspend fun awaitColdNextEpisodeSettle("))
        assertTrue(main.contains("while (navController.currentBackStackEntry == null"))
        assertTrue(main.contains("delay(NEXT_EPISODE_COLD_GRACE_MS)"))
        assertTrue(main.contains("awaitColdNextEpisodeSettle(navController)"))
        assertTrue(
            "callers peek and claim at route decision, never consume before the lookup",
            main.contains("NextEpisodeResult.consumeIfStillPending(context, pending)") &&
                !main.contains("NextEpisodeResult.restoreIfDropped(context)")
        )
        assertTrue(
            "cold recovery only pays the wait when a ticket is pending",
            main.contains("NextEpisodeResult.peekPersisted(context) != null")
        )
    }

    @Test
    fun `B2 diagnostics name superseder and destination fields without token or URL material`() {
        assertEquals(
            "detail:series:tt31289994",
            NextEpisodeHandoffRules.screenDiagnostic(
                Screen.Detail(type = "series", id = "tt31289994")
            )
        )
        assertTrue(
            "abort line carries firing, start/current screens and both generations",
            main.contains("handoff: recovery aborted-superseded source=\$source id=\${pending.streamId}") &&
                main.contains("firing=\$firedBy\$diagnosticTail") &&
                main.contains("start=\${NextEpisodeHandoffRules.screenDiagnostic(startScreen)}") &&
                main.contains("current=\${NextEpisodeHandoffRules.screenDiagnostic(currentScreen)}") &&
                main.contains("genStart=\$startGeneration genNow=\$currentGeneration")
        )
        assertTrue(
            "routed line carries firing=none and the same destination fields",
            main.contains("firing=none\$diagnosticTail")
        )
        assertFalse(
            "diagnostics must not read a player URL or token",
            main.contains("screen.url") || main.contains("pending.url")
        )
    }

    @Test
    fun `A3 generation increments only after the same-destination drop check`() {
        assertTrue(seam.contains("private fun navigate(value: Screen, countGeneration: Boolean) {"))
        val body = seam.substringAfter("private fun navigate(value: Screen, countGeneration: Boolean) {")
        val drop = body.indexOf("if (NavRoutes.screenOfEntry(current) == value) return")
        val bump = body.indexOf("if (countGeneration) generation += 1", drop)
        assertTrue("the generation bump is after the drop early return", drop >= 0 && bump > drop)
        assertTrue(seam.contains("navigate(waiting, countGeneration = false)"))
    }

    private fun normalized(relative: String): String =
        source(relative).replace(Regex("\\s+"), " ")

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
        const val NAV_SEAM = "com/kennyb1201/kbstream/ui/navigation/NavSeam.kt"
    }
}
