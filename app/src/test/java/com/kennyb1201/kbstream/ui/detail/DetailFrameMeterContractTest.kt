package com.kennyb1201.kbstream.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Detail writes frame lines of its own (F5, 2026-12-04).
 *
 * The field has complained about laggy NAVIGATION for days and every `frame:`
 * line in the paste was about somewhere else: the meter is wired on home,
 * library, guide and catalog, and Detail - the page you navigate TO - had none.
 * So the one report a fix should have been argued from ("opening Detail is
 * slow") was unmeasurable, and the walk line that looked close (`home-walk`) is
 * the rail the viewer LEFT, not the page arriving.
 *
 * Two sessions, the same shapes and label as every other surface:
 *
 *  - `frame: detail` - the active tab's list, for a real scroll;
 *  - `frame: detail-walk` - the page's D-pad steps, and one step on first
 *    composition so the OPEN's own frames (which have no press on this screen)
 *    are sampled at all.
 *
 * Pins, not behaviour: the meter is a side-effect composable and the paste is
 * the assertion. What is checked here is that the page still calls it, on the
 * list the viewer is actually looking at, with a step source that exists.
 */
class DetailFrameMeterContractTest {

    private val detail by lazy { source(DETAIL) }
    private val meter by lazy { source(METER) }

    @Test
    fun `the active tab's list is metered`() {
        assertTrue(
            "the scroll meter takes the tab's own state - `detailListState` is the",
            detail.contains("TrackScrollFrames(label = \"detail\", state = detailListState)")
        )
        assertTrue(
            "one metered list per page: the state the meter reads is the `when` over",
            detail.contains("val detailListState = when (activeTab) {")
        )
        assertTrue(
            "the meter sits AFTER that choice, so it never meters another tab's list",
            detail.indexOf("val detailListState = when (activeTab) {") <
                detail.indexOf("TrackScrollFrames(label = \"detail\", state = detailListState)")
        )
    }

    @Test
    fun `the walk and the open are both sampled`() {
        assertTrue(
            "a walk line, fed by the page's own step counter",
            detail.contains("TrackFocusSteps(label = \"detail\", step = { detailWalkStep })")
        )
        assertTrue(
            "the counter is page state, so the session can span steps",
            detail.contains("var detailWalkStep by remember { mutableStateOf(0) }")
        )
        assertTrue(
            "and the OPEN contributes one step: its frames land on this screen with " +
                "no press of their own, which is exactly the report being chased",
            detail.contains("LaunchedEffect(Unit) { detailWalkStep++ }")
        )
        assertEquals(
            "both lines carry the `detail` label - one surface, two lines, the way " +
                "home writes its scroll and its walk",
            2,
            Regex("""label = "detail"""").findAll(detail).count()
        )
    }

    @Test
    fun `a step is counted where a step is seen`() {
        assertTrue(
            "Detail's focus moves are commanded by the chain and no card publishes " +
                "its focus to the page, so the step comes from the root's key handler",
            detail.contains("if (event.key.isWalkDirectionKey()) detailWalkStep++")
        )
        assertTrue(
            "the bump rides the handler the screensaver already owns, so it adds no " +
                "second listener to the page",
            detail.contains("screensaver.onActivity()") &&
                detail.indexOf("screensaver.onActivity()") <
                detail.indexOf("if (event.key.isWalkDirectionKey()) detailWalkStep++")
        )
        assertTrue(
            "directions only - SELECT and BACK move no focus, and counting them " +
                "would sample a session for a press that changes nothing",
            detail.contains("private fun Key.isWalkDirectionKey(): Boolean =") &&
                listOf("DirectionUp", "DirectionDown", "DirectionLeft", "DirectionRight")
                    .all { detail.contains("Key.$it") }
        )
        assertEquals(
            "and the helper is one expression, not four hand-written call sites",
            1,
            Regex("""isWalkDirectionKey""").findAll(detail).count() - 1
        )
    }

    @Test
    fun `the meter is unchanged for every other surface`() {
        assertTrue(
            "the shared helper still opens on the scroll flip and on a step - a " +
                "Detail line must not be what teaches it a third trigger",
            meter.contains("snapshotFlow { state.isScrollInProgress }") &&
                meter.contains("snapshotFlow(step)")
        )
        assertTrue(
            "and the walk label suffix is still applied in one place",
            meter.contains("fun walkLabel(")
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
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private companion object {
        const val DETAIL = "com/kennyb1201/kbstream/ui/detail/DetailScreen.kt"
        const val METER = "com/kennyb1201/kbstream/ui/components/ScrollFrameMeter.kt"
    }
}
