package com.kennyb1201.kbstream

import com.kennyb1201.kbstream.ui.components.ManualSourceSelection
import com.kennyb1201.kbstream.ui.detail.DetailPrephaseGateTrace
import com.kennyb1201.kbstream.ui.detail.StreamsTarget
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The CW pre-phase is a real shell-owned state (CW splash fix, Batch A).
 *
 * The old cover derivation read `current.pendingTarget`, but DetailRoute has
 * dropped both one-shots since NavCompose - that branch was dead. These tests
 * pin the replacement: the taken arrival is published, held for re-create,
 * covered and watched from the shell; delivery clears it before pending; Back,
 * navigation and profile switch retire it; expiry cancels delivery permanently
 * and lands on the exact target's picker (or the billboard Detail).
 */
class DetailPrePhaseAttemptContractTest {

    private val main by lazy { read("com/kennyb1201/kbstream/MainActivity.kt") }
    private val detail by lazy { read("com/kennyb1201/kbstream/ui/detail/DetailScreen.kt") }

    // ── pure cover derivation ───────────────────────────────────────────────

    private fun target(
        contentType: String = "series",
        resumePositionMs: Long = 0L,
        startFromBeginning: Boolean = false
    ) = StreamsTarget(
        contentType = contentType,
        streamId = "tt1",
        title = "Show",
        displayName = "Show",
        season = 1,
        episode = 2,
        resumePositionMs = resumePositionMs,
        startFromBeginning = startFromBeginning
    )

    @Test
    fun `cover predicate matches the CW, resume and billboard shapes`() {
        val series = Screen.Detail("series", "tt1", pendingTarget = target())
        assertTrue(detailPrephaseCoverWanted(series, autoSelect = true))
        assertFalse(detailPrephaseCoverWanted(series, autoSelect = false))

        val movieNoResume = Screen.Detail("movie", "tt2", pendingTarget = target("movie"))
        assertFalse(detailPrephaseCoverWanted(movieNoResume, autoSelect = true))

        val movieResume = Screen.Detail(
            "movie",
            "tt2",
            pendingTarget = target("movie", resumePositionMs = 42_000L)
        )
        assertTrue(detailPrephaseCoverWanted(movieResume, autoSelect = true))

        val movieStartOver = Screen.Detail(
            "movie",
            "tt2",
            pendingTarget = target("movie", startFromBeginning = true)
        )
        assertTrue(detailPrephaseCoverWanted(movieStartOver, autoSelect = true))

        val billboard = Screen.Detail("movie", "tt3", autoPlay = true)
        assertTrue(detailPrephaseCoverWanted(billboard, autoSelect = true))
        assertFalse(detailPrephaseCoverWanted(billboard, autoSelect = false))
    }

    @Test
    fun `cover only paints on the matching Detail page`() {
        val attempt = Screen.Detail("series", "tt1", pendingTarget = target())
        val matching = Screen.Detail("series", "tt1")
        assertTrue(detailAttemptMatches(attempt, matching))
        assertEquals(attempt, detailPrephaseCover(attempt, matching, autoSelect = true))

        assertNull(detailPrephaseCover(attempt, Screen.Home, autoSelect = true))
        assertNull(
            detailPrephaseCover(
                attempt,
                Screen.Detail("series", "other"),
                autoSelect = true
            )
        )
        assertNull(
            detailPrephaseCover(
                attempt,
                Screen.Detail("movie", "tt1"),
                autoSelect = true
            )
        )
        assertNull(detailPrephaseCover(attempt, matching, autoSelect = false))
    }

    @Test
    fun `the arrival line names where its play intent came from`() {
        assertEquals(
            "a pending CW target is cw",
            "cw",
            detailArrivalSource(Screen.Detail("series", "tt1", pendingTarget = target()))
        )
        assertEquals(
            "the billboard flag is billboard",
            "billboard",
            detailArrivalSource(Screen.Detail("movie", "tt3", autoPlay = true))
        )
        assertEquals(
            "a plain Detail arrival is detail",
            "detail",
            detailArrivalSource(Screen.Detail("series", "tt1"))
        )
        ManualSourceSelection.request()
        assertEquals(
            "a manual press is manual",
            "manual",
            detailArrivalSource(Screen.Detail("series", "tt1"))
        )
        ManualSourceSelection.consume()
    }

    @Test
    fun `the shell derives the cover from the attempt, not the route`() {
        assertTrue(
            "the cover is attempt-derived and screen-matched",
            main.contains("val detailAutoPlay = detailPrephaseCover(") &&
                main.contains("attempt = detailArrivalAttempt") &&
                main.contains("current = current") &&
                main.contains("autoSelect = AppPreferences.getAutoSelectStream(context)")
        )
        assertFalse(
            "the dead route-derived cover must stay gone",
            main.contains("val detailAutoPlay = (current as? Screen.Detail)?.takeIf")
        )
    }

    // ── attempt publish and re-create ───────────────────────────────────────

    @Test
    fun `the taken one-shot arrival is published and held for re-create`() {
        assertTrue(
            "attempt state lives in the shell beside HandoffMemory",
            main.contains(
                "var detailArrivalAttempt by remember { mutableStateOf<Screen.Detail?>(null) }"
            ) &&
                main.contains(
                    "var cancelledDetailAttempt by remember { mutableStateOf<Screen.Detail?>(null) }"
                )
        )
        val arm = main.substringAfter("is Screen.Detail -> {").substringBefore("is Screen.Actor -> {")
        assertTrue(
            "only a one-shot arrival publishes",
            arm.contains("(arrival.pendingTarget != null || arrival.autoPlay)") &&
                arm.contains("publishedArrival !== arrival") &&
                arm.contains("publishDetailAttempt(arrival, recreatedArrival)")
        )
        assertTrue(
            "publishing holds the arrival for a re-create and writes the re-create marker",
            main.contains("HandoffMemory.hold(arrival)") &&
                main.contains("\"prephase: arrival type=\${arrival.type} id=\${arrival.id} \"") &&
                main.contains("\"autoPlay=\${arrival.autoPlay}\" +") &&
                main.contains("if (recreated) \" recreate=true\" else \"\"") &&
                main.contains("val recreatedArrival = arrival != null && HandoffMemory.arrival === arrival")
        )
        assertTrue(
            "the fallback the re-create reads is still the seam's taken arrival",
            arm.contains("?: HandoffMemory.arrival?.takeIf {") &&
                arm.contains("it.type == current.type && it.id == current.id")
        )
        assertTrue(
            "a clearance only drops phase one",
            main.contains("fun forgetArrival() {") &&
                main.contains("HandoffMemory.forgetArrival()")
        )
    }

    // ── delivery clears before pending ─────────────────────────────────────

    @Test
    fun `delivery clears the attempt before pending is set`() {
        val callback = main.substringAfter("onNavigateStreams = {")
            .substringBefore("is Screen.Actor -> {")
        val clearAt = callback.indexOf("clearDetailAttemptDelivered()")
        val pendingAt = callback.indexOf("pendingAutoPlay = PendingPlay(")
        val pickerAt = callback.indexOf("screen = Screen.Streams(")
        assertTrue("the callback clears the attempt first", clearAt >= 0)
        assertTrue("the pending branch exists after it", pendingAt > clearAt)
        assertTrue("the picker branch exists after it", pickerAt > clearAt)
        assertTrue(
            "the delivered trace is written on delivery with the elapsed milliseconds",
            main.contains("\"prephase: delivered ms=\$ms\"")
        )
    }

    // ── watchdog expiry, suppression and landing ───────────────────────────

    @Test
    fun `expiry is identity guarded and cancels delivery permanently`() {
        val watchdog = main.substringAfter("// The pre-phase cover has the same cap")
            .substringBefore("// One routing table for launch-intent extras")
        assertTrue(
            "armed only when the cover predicate holds",
            watchdog.contains(
                "if (!detailPrephaseCoverWanted(attempt, AppPreferences.getAutoSelectStream(context))) {"
            ) &&
                watchdog.contains(
                    "val capMs = NextEpisodeHandoffRules.splashCapMs(\n" +
                        "            AppPreferences.getAutoPlayWaitMs(context)\n" +
                        "        )"
                )
        )
        assertTrue(
            "expiry is guarded by same instance, no pending, matching Detail",
            watchdog.contains("watchdogOwnsPending(attempt, detailArrivalAttempt)") &&
                watchdog.contains("if (pendingAutoPlay != null) return@LaunchedEffect") &&
                watchdog.contains("val onDetail = screen as? Screen.Detail ?: return@LaunchedEffect") &&
                watchdog.contains("detailAttemptMatches(attempt, onDetail)")
        )
        assertTrue(
            "the timeout trace names the last gate, cap and no-suppression verdict",
            watchdog.contains(
                "\"prephase: timeout gate=\$lastGate capMs=\$capMs timeoutSuppress=none\""
            )
        )
        assertTrue(
            "expiry cancels this arrival identity and clears the shell/HandoffMemory state",
            watchdog.contains("cancelledDetailAttempt = attempt") &&
                watchdog.contains("detailArrivalAttempt = null") &&
                watchdog.contains("HandoffMemory.forgetArrival()")
        )
        assertTrue(
            "the Detail arm passes null and false for the cancelled identity",
            main.contains("val arrivalSuppressed =") &&
                main.contains("arrival != null && cancelledDetailAttempt === arrival") &&
                main.contains("initialTarget = if (arrivalSuppressed) {") &&
                main.contains("autoPlay = if (arrivalSuppressed) {")
        )
        assertTrue(
            "the target landing opens Streams with stable Detail return and no auto-select suppression",
            !watchdog.contains("autoPlayedStreamKeys") &&
                watchdog.contains("autoSelectSuppress=none") &&
                watchdog.contains("returnTo = attempt.copy(pendingTarget = null, autoPlay = false)") &&
                watchdog.contains("parentType = attempt.type")
        )
        assertTrue(
            "the pending watchdog and its cap rule are untouched",
            main.contains("\"handoff: timeout stage=\$last capMs=\$capMs\"") &&
                main.contains("handoff: picker reason=timeout")
        )
    }

    // ── navigation-away retirement and Back ─────────────────────────────────

    @Test
    fun `a retiring Home instance never eats a fresh Detail attempt`() {
        val attempt = Screen.Detail("series", "tt1", pendingTarget = target())
        val enteringDetail = Screen.Detail("series", "tt1")
        assertFalse(
            "the mirror is the entering Detail, so the fresh attempt stays alive",
            shouldRetireDetailAttempt(attempt, enteringDetail)
        )
        assertTrue(
            "the mirror showing Home still retires an attempt for another page",
            shouldRetireDetailAttempt(attempt, Screen.Home)
        )
        assertFalse(
            "no attempt means nothing to retire",
            shouldRetireDetailAttempt(null, Screen.Home)
        )
    }

    @Test
    fun `navigate-retire never suppresses a live press while Back and profile still do`() {
        assertFalse(
            "a navigate-retire only means the attempt is no longer on screen",
            retireSuppressesDelivery("navigate")
        )
        assertTrue("Back cancels delivery", retireSuppressesDelivery("back"))
        assertTrue(
            "profile switch keeps its current suppressing intent",
            retireSuppressesDelivery("profile")
        )
        val retire = main.substringAfter("fun retireDetailAttempt(reason: String) {")
            .substringBefore("fun clearDetailAttemptDelivered()")
        assertTrue(
            "the retire helper only sets cancelledDetailAttempt for a suppressing reason",
            retire.contains(
                "if (retireSuppressesDelivery(reason)) cancelledDetailAttempt = attempt"
            )
        )
        val watchdog = main.substringAfter("// The pre-phase cover has the same cap")
            .substringBefore("// One routing table for launch-intent extras")
        assertTrue(
            "timeout still cancels delivery by arrival identity",
            watchdog.contains("cancelledDetailAttempt = attempt")
        )
    }

    @Test
    fun `handoff bookkeeping and splash Back are single-judged at shell level`() {
        val renderStart = main.indexOf("val renderScreen:")
        val renderEnd = main.indexOf("} // closes renderScreen( current )")
        val renderBody = main.substring(renderStart, renderEnd)
        assertFalse(
            "the per-destination handoff DisposableEffect must be gone",
            renderBody.contains("DisposableEffect(handoffAttemptKey)")
        )
        assertFalse(
            "per-destination instances must not hold or forget the attempt",
            renderBody.contains("HandoffMemory.hold(") ||
                renderBody.contains("HandoffMemory.forget()")
        )
        assertFalse(
            "the per-destination splash BackHandler must be gone",
            renderBody.contains("enabled = splashBackConsumes(")
        )
        val shell = main.substringAfter("} // closes renderScreen( current )")
        assertTrue(
            "one shell DisposableEffect is keyed on mirror + handoff attempt",
            shell.contains("DisposableEffect(shellMirror, handoffAttemptKey)")
        )
        assertTrue(
            "auto-select OFF still holds the taken arrival across re-create",
            shell.contains("detailArrivalAttempt != null -> HandoffMemory.hold(detailArrivalAttempt!!)")
        )
        assertTrue(
            "one shell-level splash BackHandler uses the existing predicate",
            shell.contains(
                "enabled = splashBackConsumes(shellPending != null, " +
                    "shellDetailAutoPlay != null)"
            )
        )
        assertEquals(
            "exactly one splash BackHandler",
            1,
            Regex("enabled = splashBackConsumes\\(").findAll(main).count()
        )
    }

    @Test
    fun `the retire judge is at shell level and renderScreen never judges the attempt`() {
        val renderStart = main.indexOf("val renderScreen:")
        val renderEnd = main.indexOf("} // closes renderScreen( current )")
        assertTrue("renderScreen exists", renderStart >= 0 && renderEnd > renderStart)
        val renderBody = main.substring(renderStart, renderEnd)
        assertFalse(
            "no per-destination retire effect may run against its own current",
            renderBody.contains("LaunchedEffect(current, detailArrivalAttempt)")
        )
        assertFalse(
            "renderScreen must not judge the shell attempt against its own current",
            renderBody.contains("if (!detailAttemptMatches(attempt, current))")
        )
        val shellEffect = main.substringAfter("val mirrorDestination = navSeam.mirrorDestination")
            .substringBefore("// The pre-phase cover has the same cap")
        assertTrue(
            "the one retire judge is a shell effect keyed on the snapshot pair",
            shellEffect.contains("LaunchedEffect(mirrorDestination, detailAttemptForRetire)") &&
                shellEffect.contains(
                    "if (shouldRetireDetailAttempt(detailAttemptForRetire, mirrorDestination))"
                ) &&
                shellEffect.contains("retireDetailAttempt(\"navigate\")")
        )
        assertTrue(
            "the mirror read does not substitute the player overlay",
            read("com/kennyb1201/kbstream/ui/navigation/NavSeam.kt")
                .contains("val mirrorDestination: Screen get() = mirror.value")
        )
    }

    @Test
    fun `navigation away retires the attempt with the right reason`() {
        assertTrue(
            "profile switch",
            main.contains("retireDetailAttempt(\"profile\")")
        )
        assertTrue(
            "the shell mirror away from the matching Detail retires it",
            main.contains("LaunchedEffect(mirrorDestination, detailAttemptForRetire)") &&
                main.contains(
                    "if (shouldRetireDetailAttempt(detailAttemptForRetire, mirrorDestination)) {"
                )
        )
        assertTrue(
            "Back retires before the navigation is handed to the seam",
            main.contains("retireDetailAttempt(\"back\")") &&
                main.contains("\"prephase: retired reason=\$reason\"")
        )
        val onNavigate = main.substringAfter("onNavigate = { destination ->")
            .substringBefore("viewModelOwner =")
        assertTrue(
            "the Back retirement precedes navSeam.navigateTo",
            onNavigate.indexOf("retireDetailAttempt(\"back\")") in
                0 until onNavigate.indexOf("navSeam.navigateTo(destination)")
        )
    }

    // ── gate trace dedupe ───────────────────────────────────────────────────

    @Test
    fun `waiting gates are deduped and named`() {
        val lines = mutableListOf<String>()
        val gates = mutableListOf<String>()
        val trace = DetailPrephaseGateTrace { lines += it }
        trace.note("loading") { gates += it }
        trace.note("loading") { gates += it }
        trace.note("meta") { gates += it }
        trace.note("meta") { gates += it }
        trace.note("episodes") { gates += it }
        trace.note("resume") { gates += it }
        trace.note("root-id") { gates += it }
        assertEquals(
            listOf(
                "prephase: waiting gate=loading",
                "prephase: waiting gate=meta",
                "prephase: waiting gate=episodes",
                "prephase: waiting gate=resume",
                "prephase: waiting gate=root-id"
            ),
            lines
        )
        assertEquals(listOf("loading", "meta", "episodes", "resume", "root-id"), gates)
        trace.reset()
        trace.note("episodes") { gates += it }
        assertEquals("prephase: waiting gate=episodes", lines.last())

        val shaped = mutableListOf<String>()
        val shapedTrace = DetailPrephaseGateTrace { shaped += it }
        shapedTrace.detail("episodes=0 shape=read-parked timeoutSuppress=none")
        shapedTrace.note("episodes")
        assertEquals(
            "prephase: waiting gate=episodes episodes=0 shape=read-parked timeoutSuppress=none",
            shaped.last()
        )
    }

    @Test
    fun `Detail's delivery effect reports every holding gate`() {
        assertTrue(
            detail.contains("val prephaseGateTrace = rememberDetailPrephaseGateTrace(type, id)")
        )
        listOf("loading", "meta", "episodes", "resume", "root-id").forEach { gate ->
            assertTrue(
                "gate $gate must be traced",
                detail.contains("prephaseGateTrace.note(\"$gate\", onPrephaseWaitingGate)")
            )
        }
        assertTrue(
            "the shell receives the last gate for timeout",
            main.contains("onPrephaseWaitingGate = { gate ->") &&
                main.contains("lastDetailPrephaseGate = gate")
        )
    }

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
