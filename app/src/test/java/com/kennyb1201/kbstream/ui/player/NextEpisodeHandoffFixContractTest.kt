package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch A of the next-episode handoff fix: the "Finding sources…" splash has a
 * shell-owned watchdog, a paste-visible stage trace, a failure fallback to the
 * Streams picker, and bounded awaits before the watchdog would ever be needed.
 */
class NextEpisodeHandoffFixContractTest {

    private val main: String by lazy { source("com/kennyb1201/kbstream/MainActivity.kt") }

    // ── pure rules ──────────────────────────────────────────────────────────

    @Test
    fun `the splash cap is 60s or the viewer wait plus 45s`() {
        assertEquals(60_000L, NextEpisodeHandoffRules.splashCapMs(10_000L))
        assertEquals(60_000L, NextEpisodeHandoffRules.splashCapMs(15_000L))
        assertEquals(75_000L, NextEpisodeHandoffRules.splashCapMs(30_000L))
        assertEquals(60_000L, NextEpisodeHandoffRules.splashCapMs(0L))
        assertEquals(60_000L, NextEpisodeHandoffRules.splashCapMs(-1L))
    }

    @Test
    fun `a dropped handoff stays silent only against a live other title`() {
        assertEquals(
            NextEpisodeHandoffRules.DropDestination.STAY_SILENT,
            NextEpisodeHandoffRules.dropDestination(
                livePlayerSessionActive = true,
                pendingStreamId = "tt40476444:1:12",
                liveParentId = "tt99999999"
            )
        )
        assertEquals(
            NextEpisodeHandoffRules.DropDestination.OPEN_PICKER,
            NextEpisodeHandoffRules.dropDestination(
                livePlayerSessionActive = false,
                pendingStreamId = "tt40476444:1:12",
                liveParentId = "tt40476444"
            )
        )
        assertEquals(
            "no live player behind Screen.Player falls back to the picker, never silent Detail",
            NextEpisodeHandoffRules.DropDestination.OPEN_PICKER,
            NextEpisodeHandoffRules.dropDestination(
                livePlayerSessionActive = false,
                pendingStreamId = "tt40476444:1:12",
                liveParentId = null
            )
        )
    }

    @Test
    fun `a watchdog only owns the exact pending instance it was armed for`() {
        val first = Any()
        val second = Any()
        assertTrue(NextEpisodeHandoffRules.watchdogOwnsPending(first, first))
        assertFalse(NextEpisodeHandoffRules.watchdogOwnsPending(first, second))
        assertFalse(NextEpisodeHandoffRules.watchdogOwnsPending(first, null))
        assertFalse(NextEpisodeHandoffRules.watchdogOwnsPending(null, first))
    }

    // ── source wiring ───────────────────────────────────────────────────────

    @Test
    fun `the pending effect emits every handoff stage line`() {
        listOf(
            "handoff: pending set s=",
            "\"handoff: resolve start\"",
            "\"handoff: resolve done rows=",
            "\"handoff: walk start candidates=",
            "\"handoff: walk done started=",
            "\"handoff: picker reason=no-start\"",
            "\"handoff: player launched\""
        ).forEach { literal ->
            assertTrue("missing stage trace $literal", main.contains(literal))
        }
        val start = main.indexOf("\"handoff: resolve start\"")
        val done = main.indexOf("\"handoff: resolve done rows=")
        val walkStart = main.indexOf("\"handoff: walk start candidates=")
        val walkDone = main.indexOf("\"handoff: walk done started=")
        val player = main.indexOf("\"handoff: player launched\"", walkDone)
        assertTrue(start >= 0 && start < done && done < walkStart && walkStart < walkDone && walkDone < player)
    }

    @Test
    fun `the sibling watchdog is shell-owned and has an identity guard`() {
        assertEquals(
            "the watchdog is a sibling effect keyed on the same pending state",
            2,
            Regex(Regex.escape("LaunchedEffect(pendingAutoPlay)")).findAll(main).count()
        )
        assertTrue(main.contains("NextEpisodeHandoffRules.splashCapMs("))
        assertTrue(main.contains("NextEpisodeHandoffRules.watchdogOwnsPending(pending, pendingAutoPlay)"))
        assertTrue(main.contains("\"handoff: timeout stage=\$last capMs=\$capMs\""))
        assertTrue(main.contains("\"handoff: picker reason=timeout\""))
        assertTrue(main.contains("pendingAutoPlay = null"))
        assertTrue(main.contains("screen = pending.toStreamsScreen()"))
    }

    @Test
    fun `a failed resolve clears pending and opens the picker`() {
        val failed = main.indexOf("handoff: resolve failed stage=")
        assertTrue(failed >= 0)
        assertTrue(main.contains("catch (cancelled: CancellationException)"))
        assertTrue(main.contains("throw cancelled"))
        assertTrue(main.contains("\"handoff: resolve failed stage=\$last error=\${error.javaClass.simpleName}\""))
        assertTrue(main.contains("\"handoff: picker reason=resolve-failed\""))
        val catchBody = main.substring(failed)
        assertTrue(catchBody.contains("pendingAutoPlay = null"))
        assertTrue(catchBody.contains("screen = pending.toStreamsScreen()"))
    }

    @Test
    fun `the awaited legs before the watchdog are documented or bounded`() {
        assertTrue(main.contains("private const val HANDOFF_PREFETCH_TIMEOUT_MS = 15_000L"))
        assertTrue(main.contains("withTimeoutOrNull(HANDOFF_PREFETCH_TIMEOUT_MS)"))
        assertTrue(main.contains("TorBoxResolve.prefetchCached(context, walkCandidates)"))
        assertTrue(
            "the local binge reorder is documented as synchronous",
            main.contains("BingeGroupResolver.orderedForNextEpisode is synchronous local")
        )
        assertTrue(
            "the local episode match context is documented as synchronous",
            main.contains("episodeMatchContext reads only local scheme/order stores")
        )
        assertTrue(
            "playableStream joins are inside the walk's own budget",
            main.contains("Each playableStream call here is inside AutoplayWalk's per-attempt")
        )
    }

    @Test
    fun `both callback branches trace entry, source, verdict and outcome`() {
        listOf(
            "\"handoff: callback entered resultCode=",
            "\"handoff: consumed source=\$consumedSource\"",
            "\"handoff: match pending=\$pendingShow live=",
            "verdict=\${if (nextMatches) \"match\" else \"drop\"}",
            "\"handoff: match pending=\$extrasPendingShow live=",
            "verdict=\${if (extrasMatches) \"match\" else \"drop\"}",
            "\"handoff: picker opened reason=auto-select-off id=",
            "\"handoff: picker opened reason=auto-select-off \"",
            "\"handoff: recovery routed source=cold "
        ).forEach { literal ->
            assertTrue("missing Batch B trace $literal", main.contains(literal))
        }
        assertEquals(
            "the shared drop route is called from both handoff branches",
            2,
            Regex(Regex.escape("routeDroppedNextEpisodeHandoff("))
                .findAll(
                    main.substring(
                        main.indexOf("val playerResultLauncher"),
                        main.indexOf("\"play_now\" ->")
                    )
                )
                .count()
        )
        val consumed = source("com/kennyb1201/kbstream/ui/player/NextEpisodeResult.kt")
        assertTrue(consumed.contains("Consumed(fromMemory, \"memory\")"))
        assertTrue(consumed.contains("Consumed(fromPrefs, \"prefs\")"))
    }

    // ── Batch C: resume watchdog ────────────────────────────────────────────

    @Test
    fun `resume routes only a persisted handoff with no live player and no pending autoplay`() {
        assertEquals(
            NextEpisodeHandoffRules.ResumeRouteDecision.NONE,
            NextEpisodeHandoffRules.resumeRouteDecision(
                persistedHandoff = false,
                profilePickerOnScreen = false,
                pendingAutoPlaySet = false,
                livePlayerSession = false,
                deliberateDestination = false
            )
        )
        assertEquals(
            NextEpisodeHandoffRules.ResumeRouteDecision.RETIRE_PICKER,
            NextEpisodeHandoffRules.resumeRouteDecision(
                persistedHandoff = true,
                profilePickerOnScreen = true,
                pendingAutoPlaySet = false,
                livePlayerSession = false,
                deliberateDestination = false
            )
        )
        assertEquals(
            NextEpisodeHandoffRules.ResumeRouteDecision.SKIP_LIVE_PLAYER,
            NextEpisodeHandoffRules.resumeRouteDecision(
                persistedHandoff = true,
                profilePickerOnScreen = false,
                pendingAutoPlaySet = false,
                livePlayerSession = true,
                deliberateDestination = false
            )
        )
        assertEquals(
            NextEpisodeHandoffRules.ResumeRouteDecision.SKIP_PENDING_AUTOPLAY,
            NextEpisodeHandoffRules.resumeRouteDecision(
                persistedHandoff = true,
                profilePickerOnScreen = false,
                pendingAutoPlaySet = true,
                livePlayerSession = false,
                deliberateDestination = false
            )
        )
        assertEquals(
            NextEpisodeHandoffRules.ResumeRouteDecision.ROUTE,
            NextEpisodeHandoffRules.resumeRouteDecision(
                persistedHandoff = true,
                profilePickerOnScreen = false,
                pendingAutoPlaySet = false,
                livePlayerSession = false,
                deliberateDestination = false
            )
        )
    }

    @Test
    fun `the shell observes ON_RESUME, peeks without consuming, and routes through the cold path`() {
        listOf(
            "LocalLifecycleOwner.current",
            "LifecycleEventObserver",
            "Lifecycle.Event.ON_RESUME",
            "NextEpisodeResult.peekPersisted(context)",
            "NextEpisodeHandoffRules.resumeRouteDecision(",
            "livePlayerSession = PlaybackPresence.isActive",
            "pendingAutoPlaySet = pendingAutoPlay != null",
            "profilePickerOnScreen = screen is Screen.ProfilePicker",
            "NextEpisodeResult.consumeIfStillPending(context, pending)",
            "routeRecoveredNextEpisodeHandoff(pending, \"resume\")",
            "routeRecoveredNextEpisodeHandoff(pending, \"cold\")",
            "recoveredEpisodeAlreadyWatched(context, showId, pending)",
            "pendingTarget = StreamsTarget(",
            "\"handoff: recovery retired-picker source=resume\"",
            "\"handoff: recovery routed source=resume "
        ).forEach { literal ->
            assertTrue("missing Batch C wiring $literal", main.contains(literal))
        }
        val result = source("com/kennyb1201/kbstream/ui/player/NextEpisodeResult.kt")
        assertTrue(result.contains("fun peekPersisted(context: Context)"))
        val peekBody = result.substringAfter("fun peekPersisted(context: Context)")
            .substringBefore("fun restoreIfDropped")
        assertFalse("peek must not clear the store", peekBody.contains("clearPrefs("))
        assertFalse("peek must not consume the memory copy", peekBody.contains("consume()"))
        val restoreBody = result.substringAfter("fun restoreIfDropped(context: Context)")
            .substringBefore("fun clear(context: Context)")
        assertTrue(
            "restoreIfDropped remains the single consumption point and clears both stores",
            restoreBody.contains("pendingNextEpisode = null") &&
                restoreBody.contains("clearPrefs(context)")
        )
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
        throw AssertionError("main source root not found")
    }
}
