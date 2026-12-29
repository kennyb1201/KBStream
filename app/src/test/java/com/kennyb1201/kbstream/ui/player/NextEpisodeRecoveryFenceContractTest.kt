package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch B: a suspended next-episode recovery must not overwrite a destination
 * that landed while it awaited the already-watched lookup.
 */
class NextEpisodeRecoveryFenceContractTest {

    private val main: String by lazy { normalized(MAIN) }
    private val navSeam: String by lazy { normalized(NAV_SEAM) }
    private val actor: String by lazy { normalized(ACTOR_HANDOFF) }

    @Test
    fun `the recovery fence aborts only when a newer destination or intent exists`() {
        val start = Any()
        assertFalse(
            "unchanged screen, generation and pending state route as before",
            NextEpisodeHandoffRules.recoverySuperseded(
                startScreen = start,
                currentScreen = start,
                startGeneration = 3L,
                currentGeneration = 3L,
                pendingByw = false,
                pendingActor = false,
                pendingAutoPlaySet = false
            )
        )
        assertTrue(
            "a different screen instance is a landed destination",
            NextEpisodeHandoffRules.recoverySuperseded(
                startScreen = start,
                currentScreen = Any(),
                startGeneration = 3L,
                currentGeneration = 3L,
                pendingByw = false,
                pendingActor = false,
                pendingAutoPlaySet = false
            )
        )
        assertTrue(
            "a bumped nav generation supersedes even when the screen compares equal",
            NextEpisodeHandoffRules.recoverySuperseded(
                startScreen = start,
                currentScreen = start,
                startGeneration = 3L,
                currentGeneration = 4L,
                pendingByw = false,
                pendingActor = false,
                pendingAutoPlaySet = false
            )
        )
        assertTrue(
            "a BYW ticket pending is a newer explicit press",
            NextEpisodeHandoffRules.recoverySuperseded(
                startScreen = start,
                currentScreen = start,
                startGeneration = 3L,
                currentGeneration = 3L,
                pendingByw = true,
                pendingActor = false,
                pendingAutoPlaySet = false
            )
        )
        assertTrue(
            "an actor ticket pending is a newer explicit press",
            NextEpisodeHandoffRules.recoverySuperseded(
                startScreen = start,
                currentScreen = start,
                startGeneration = 3L,
                currentGeneration = 3L,
                pendingByw = false,
                pendingActor = true,
                pendingAutoPlaySet = false
            )
        )
        assertTrue(
            "a pending autoplay owns the next launch",
            NextEpisodeHandoffRules.recoverySuperseded(
                startScreen = start,
                currentScreen = start,
                startGeneration = 3L,
                currentGeneration = 3L,
                pendingByw = false,
                pendingActor = false,
                pendingAutoPlaySet = true
            )
        )
    }

    @Test
    fun `routeRecoveredNextEpisodeHandoff captures before its yield and checks before both screen writes`() {
        val route = main
            .substringAfter("suspend fun routeRecoveredNextEpisodeHandoff(")
            .substringBefore("// Resume watchdog for a handoff")
        val captureScreen = route.indexOf("val startScreen = screen")
        val captureGeneration = route.indexOf("val startGeneration = navSeam.generation")
        val yield = route.indexOf(
            "val alreadyWatched = recoveredEpisodeAlreadyWatched(context, showId, pending)"
        )
        val guard = route.indexOf("NextEpisodeHandoffRules.recoverySupersedeReason(")
        val abortTrace = route.indexOf(
            "\"handoff: recovery aborted-superseded source=\$source id=\${pending.streamId}\""
        )
        val claim = route.indexOf("NextEpisodeResult.consumeIfStillPending(context, pending)")
        val writes = Regex(Regex.escape("screen = Screen.Detail(")).findAll(route).toList()

        assertTrue("the recovery must snapshot the screen", captureScreen >= 0)
        assertTrue("the recovery must snapshot the nav generation", captureGeneration >= 0)
        assertTrue("both snapshots are taken before the suspension", yield > captureGeneration && yield > captureScreen)
        assertTrue("the fence runs after the yield", guard > yield)
        assertTrue("the abort trace names the source and stream", abortTrace > guard)
        assertEquals("the fence precedes both Detail writes", 2, writes.size)
        assertTrue("the fence must run before the first screen write", guard < writes.first().range.first)
        assertTrue(
            "A1 consumes only after the fence, not before the lookup",
            claim > guard && claim < writes.first().range.first
        )
        assertTrue(
            "A4 compares ticket timestamps and pending-autoplay target",
            route.contains("pendingBywAt = bywAt") &&
                route.contains("pendingActorAt = actorAt") &&
                route.contains("autoPlayTargetMatchesAdvance(") &&
                route.contains("pendingAutoPlayMatches = autoPlayMatches")
        )
    }

    @Test
    fun `the nav seam bumps its generation on actual navigation only`() {
        assertTrue(navSeam.contains("var generation: Long = 0L private set"))
        val navigate = navSeam.substringAfter("private fun navigate(value: Screen, countGeneration: Boolean) {")
        val earlyReturn = navigate.indexOf("if (NavRoutes.screenOfEntry(current) == value) return")
        val bump = navigate.indexOf("if (countGeneration) generation += 1", earlyReturn)
        assertTrue("a completed navigation must bump the generation after the drop check", earlyReturn >= 0 && bump > earlyReturn)
        assertTrue(
            "a queued flush uses countGeneration = false",
            navSeam.contains("navigate(waiting, countGeneration = false)")
        )
    }

    @Test
    fun `actor and BYW stores expose a non-consuming peek for the fence`() {
        val peek = actor
            .substringAfter("fun peekPersisted(context: Context): PendingActor? = synchronized(this) {")
            .substringBefore("Startup safety net")
        assertTrue(peek.contains("pendingActor ?: decode(prefs(context).getString(KEY_PENDING, null))"))
        assertFalse("a peek must not clear the stored actor ticket", peek.contains("clearPrefs("))
        assertTrue(main.contains("BywHandoff.peekPersisted(context) != null"))
        assertTrue(main.contains("ActorHandoff.peekPersisted(context) != null"))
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
        const val ACTOR_HANDOFF = "com/kennyb1201/kbstream/ui/player/ActorHandoff.kt"
    }
}
