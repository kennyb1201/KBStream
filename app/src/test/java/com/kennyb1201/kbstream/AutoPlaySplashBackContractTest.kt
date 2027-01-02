package com.kennyb1201.kbstream

import com.kennyb1201.kbstream.ui.components.splashBackConsumes
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Back on the "Finding sources" splash exits it in ONE press (spec 2026-12-01).
 *
 * Field report, build 0.9.610: "hitting back on the load splash screen loading
 * a show or movie u have to hit back twice to exit it".
 *
 * The splash is painted by `renderScreen` over the current screen, not pushed as
 * a destination, so it had no Back handling of its own. The first press reached
 * the screen underneath - Detail's drill-down handler - which navigated away
 * unconditionally and never touched `pendingAutoPlay`; because that state is
 * activity-level, the splash stayed up over Home with the resolve still running,
 * and the viewer saw nothing happen. The second press then reached Home's
 * handler, which cancels the pending resolve, and only then did the splash drop.
 *
 * The fix is one handler, enabled only while the `pendingAutoPlay` arm is what
 * is painted, that clears the state and does not navigate. Cancelling that state
 * is also what cancels the resolve: the effect that does the work is keyed on it.
 *
 * Two behaviours that already worked are pinned here so the handler cannot take
 * them over:
 *
 *  - the Continue Watching / Up Next deep-link arm (`detailAutoPlay`), where a
 *    press already falls through to Detail's handler and exits both in one press
 *    (V3). A handler that cleared the - already null - pending state would
 *    swallow that press and leave the splash up forever;
 *  - no splash at all, where Back belongs to the screen.
 */
class AutoPlaySplashBackContractTest {

    private val mainRoot: File by lazy {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main")
                if (candidate.isDirectory) return@lazy candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "src/main not found walking up from " + System.getProperty("user.dir")
        )
    }

    private fun source(path: String): String {
        val file = File(mainRoot, "java/$path")
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private val activity by lazy { source("com/kennyb1201/kbstream/MainActivity.kt") }

    // ── T1: the bug - the splash arm consumes the press ───────────────────

    @Test
    fun `T1 a pending autoplay owns Back`() {
        assertTrue(
            "while the resolve's splash is painted, Back belongs to it - not to " +
                "the screen underneath, which is what made the first press " +
                "invisible and the second one necessary",
            splashBackConsumes(pending = true, detailAutoPlay = false)
        )
    }

    @Test
    fun `T1b the handler clears the pending autoplay and does not navigate`() {
        val handler = activity.substringAfter("BackHandler(\n" +
            "        enabled = splashBackConsumes(shellPending != null, shellDetailAutoPlay != null)\n" +
            "    ) {", missingDelimiterValue = "")
        assertTrue(
            "the splash must register one shell-level Back handler",
            handler.isNotEmpty()
        )
        val body = handler.substringBefore("}")
        assertTrue(
            "clearing the state is the whole action: it is what drops the " +
                "splash AND what cancels the resolve (the effect is keyed on it), " +
                "got: $body",
            body.contains("pendingAutoPlay = null")
        )
        assertFalse(
            "and it must NOT navigate: the screen underneath is where the " +
                "viewer already was, so press 1 leaving Detail would be the " +
                "bug this fixes, got: $body",
            body.contains("screen =") ||
                body.contains("onNavigate") ||
                body.contains("navSeam")
        )
    }

    @Test
    fun `T1c the handler composes after the destination and wins the press`() {
        val splash = activity.indexOf("        pending != null -> AutoPlayLoadSplash(")
        val handler = activity.indexOf(
            "BackHandler(\n" +
                "        enabled = splashBackConsumes(shellPending != null, " +
                "shellDetailAutoPlay != null)"
        )
        val host = activity.indexOf("com.kennyb1201.kbstream.ui.navigation.NavShell(")
        assertTrue("the splash arm exists", splash >= 0)
        assertTrue("the splash's Back handler exists", handler >= 0)
        assertTrue(
            "it composes after the splash arm",
            splash < handler
        )
        assertTrue(
            "the one shell-level handler composes after the host so LIFO dispatch " +
                "gives it the press first, without per-destination copies",
            handler > host &&
                handler > activity.indexOf("} // closes renderScreen( current )")
        )
        assertFalse(
            "the splash composable is shared by all three arms, so the handler " +
                "does not live in it",
            source("com/kennyb1201/kbstream/ui/components/AutoPlayLoadSplash.kt")
                .contains("BackHandler")
        )
        assertFalse(
            "and it is not gated on interceptBack - that is false exactly while " +
                "a resolve is pending, which is the press this is for",
            activity.contains("BackHandler(enabled = interceptBack &&")
        )
    }

    // ── T2: the deep link keeps its one-press fall-through ────────────────

    @Test
    fun `T2 a deep-link cover does not consume the press`() {
        assertFalse(
            "the Continue Watching / Up Next arm is cleared by popping Detail, " +
                "so its press must fall through to Detail's handler - a handler " +
                "here would swallow it and the splash would never drop",
            splashBackConsumes(pending = false, detailAutoPlay = true)
        )
        assertFalse(
            "and with both arms painted the 'when' chooses the deep link, so " +
                "that is the behaviour Back must see",
            splashBackConsumes(pending = true, detailAutoPlay = true)
        )
    }

    @Test
    fun `T2b the deep-link arm is painted before the pending arm`() {
        val detail = activity.indexOf("        detailAutoPlay != null -> AutoPlayLoadSplash(")
        val pending = activity.indexOf("        pending != null -> AutoPlayLoadSplash(")
        assertTrue("the deep-link arm exists", detail >= 0)
        assertTrue("the pending arm exists", pending >= 0)
        assertTrue(
            "splashBackConsumes is written against this order: the deep link " +
                "wins the paint, so it also owns the press",
            detail < pending
        )
    }

    @Test
    fun `T2c the deep-link cover is derived from the shell attempt`() {
        assertTrue(
            "the cover reads the taken arrival in the shell, not the route's " +
                "stripped one-shot",
            activity.contains("val detailAutoPlay = detailPrephaseCover(") &&
                activity.contains("attempt = detailArrivalAttempt") &&
                activity.contains("current = current")
        )
        assertFalse(
            "the old always-null route derivation is gone",
            activity.contains("val detailAutoPlay = (current as? Screen.Detail)?.takeIf")
        )
        assertTrue(
            "delivery clears the attempt before pending is set, keeping " +
                "splashBackConsumes(true, false) for the pending phase",
            activity.contains("clearDetailAttemptDelivered()") &&
                activity.substringAfter("onNavigateStreams = {")
                    .substringBefore("is Screen.Actor -> {")
                    .let { callback ->
                        callback.indexOf("clearDetailAttemptDelivered()") in
                            0 until callback.indexOf("pendingAutoPlay = PendingPlay(")
                    }
        )
        assertTrue(
            "Back during the pre-phase retires the attempt before navigating away",
            activity.contains("retireDetailAttempt(\"back\")") &&
                activity.contains("LaunchedEffect(mirrorDestination, detailAttemptForRetire)") &&
                activity.contains(
                    "shouldRetireDetailAttempt(detailAttemptForRetire, mirrorDestination)"
                )
        )
        assertTrue(
            "timeout expiry cancels delivery by arrival identity",
            activity.contains("cancelledDetailAttempt = attempt") &&
                activity.contains("arrival != null && cancelledDetailAttempt === arrival")
        )
    }

    // ── T3: no splash, no handler ─────────────────────────────────────────

    @Test
    fun `T3 without a splash Back is the screen's own`() {
        assertFalse(
            "no splash is on screen, so a handler of ours would steal a press " +
                "that belongs to the destination",
            splashBackConsumes(pending = false, detailAutoPlay = false)
        )
    }

    // ── F1: the resolve really stops, it is not merely hidden ────────────

    @Test
    fun `the cancelled resolve cannot launch a player afterwards`() {
        val resolveAt = activity.indexOf("val resolved = streamsViewModel.resolve(")
        val walkAt = activity.indexOf("val walkSpentMs = System.currentTimeMillis() - walkStartedAt")
        val handOffAt = activity.indexOf(
            "pendingAutoPlay = null\n        screen = if (start != null) {"
        )
        assertTrue("the resolve call exists", resolveAt >= 0)
        assertTrue("the walk's end exists", walkAt >= 0)
        assertTrue("the hand-off exists", handOffAt >= 0)
        val checks = activity.substring(walkAt, handOffAt)
        assertTrue(
            "the walk itself cannot outlive a cancel - withTimeoutOrNull and the " +
                "preparer's fail-soft catches can let a cancelled attempt answer " +
                "null, so the effect must re-check before acting on the walk: " +
                "otherwise a player launches over the screen the viewer backed out " +
                "to (V4)",
            checks.contains("currentCoroutineContext().ensureActive()")
        )
        assertTrue(
            "and the effect is keyed on the state the handler clears, which is " +
                "what cancels it at all",
            activity.contains("LaunchedEffect(pendingAutoPlay) {")
        )
    }

    @Test
    fun `a cancelled prepare is not mistaken for an unplayable source`() {
        val torbox = source("com/kennyb1201/kbstream/data/debrid/TorBoxResolve.kt")
        // Seven since the created-torrent memo join: the hash resolve, the
        // cached prefetch, the cloud mint, the cloud-file mint, both requestdl
        // retry loops, and rememberCreatedTorrent's post-create fetch.
        assertEquals(
            "every fail-soft block on the prepare path must be cancellable: a " +
                "plain runCatching turns the cancel into a failed source, and the " +
                "walk then spends its budget on rows nobody will see (the hash " +
                "resolve, the cached prefetch, the cloud mint, the cloud-file " +
                "mint, both requestdl retry loops, the created-torrent memo and the bounded hydrate)",
            8,
            Regex("runCatchingCancellable \\{").findAll(torbox).count()
        )
        assertTrue(
            "and it is the repo's own helper, which rethrows the cancellation",
            torbox.contains("import com.kennyb1201.kbstream.data.runCatchingCancellable")
        )
    }

    @Test
    fun `the pure decision is the handler's only condition`() {
        assertEquals(
            "the counting is trivial and pinned; the wiring above is the part " +
                "that was missing",
            "true/false/false/false",
            listOf(
                splashBackConsumes(pending = true, detailAutoPlay = false),
                splashBackConsumes(pending = false, detailAutoPlay = true),
                splashBackConsumes(pending = false, detailAutoPlay = false),
                splashBackConsumes(pending = true, detailAutoPlay = true)
            ).joinToString("/")
        )
    }
}
