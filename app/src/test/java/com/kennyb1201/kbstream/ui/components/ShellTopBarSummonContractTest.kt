package com.kennyb1201.kbstream.ui.components

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bar's summon from the shell: a Left or Up press that has nowhere to go.
 *
 * The bar is over every TV screen that does not own one (`hostsAppTopBar`), and
 * the gesture has to be the same everywhere: Left at the start of a row, Up on
 * the first row of the screen. Both are dead presses where the viewer is
 * standing - there is no step to preserve - so the key runs the focus search,
 * takes the ordinary step when there is one, and opens the bar when the search
 * answers that there is nothing that way.
 *
 * Asymmetry that must survive: a screen with its own meaning for the key (TV
 * Guide's Left group switch, Library's calendar Left, Spotlight's Up to the
 * hero pills) consumes it first. The shell reads the bubble phase, so those
 * presses never reach this handler - pinned here as the reason the handler is
 * not a preview handler.
 */
class ShellTopBarSummonContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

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

    private fun activity(): String =
        File(sourceRoot, "com/kennyb1201/kbstream/MainActivity.kt").readText()

    private fun field(): String =
        File(sourceRoot, "com/kennyb1201/kbstream/ui/components/KBTextField.kt").readText()

    private fun squash(text: String): String = text.replace(Regex("\\s+"), " ")

    /** The shell's key handler, from the guard to its end. */
    // The shell's screen Box fills the height of the row the navigation rail
    // shares with it (adaptive-layout spec, F2), so the slice starts at the
    // Box's own modifier rather than the width one it carried before the rail.
    // The slice ends where the screen tree begins. Since the host owns the shell
    // (navcompose F3-F5) that is `renderScreen`, the arm table's declaration -
    // there is no `AnimatedContent` here any more, and slicing to a marker that
    // no longer exists would hand this test the whole rest of the activity.
    private fun handler(): String =
        activity().substringAfter("Box(modifier = Modifier.weight(1f).fillMaxHeight()")
            .substringBefore("val renderScreen:")

    @Test
    fun `both dead presses summon, and only those two`() {
        val handler = handler()
        assertTrue(
            "Left must still summon from the head of a row",
            handler.contains("Key.DirectionLeft -> FocusDirection.Left")
        )
        assertTrue(
            "Up must summon from the first row of the screen, which is the ask",
            handler.contains("Key.DirectionUp -> FocusDirection.Up")
        )
        assertTrue(
            "every other key is the focus system's",
            handler.contains("else -> return@onKeyEvent false")
        )
    }

    @Test
    fun `the press only opens the bar when the search has nowhere to go`() {
        val handler = handler()
        assertTrue(
            "the search runs first - an ordinary step must not open the bar",
            handler.contains("if (!appTopBarFocus.moveFocus(direction)) {") &&
                handler.contains("appTopBarVisible = true")
        )
        assertTrue(
            "and the press is consumed after the step, so the focus system does " +
                "not run the same search twice",
            handler.contains("appTopBarVisible = true\n                }\n                true")
        )
    }

    @Test
    fun `the bar is only summonable where it is armed`() {
        val handler = handler()
        assertTrue(
            "no bar, no summon: the same `appTopBarArmed` gate every other path uses",
            handler.contains("if (!appTopBarArmed || event.type != KeyEventType.KeyDown)")
        )
        val activity = activity()
        assertTrue(
            "armed is television, unlocked, and a screen that hosts the bar",
            activity.contains("FormFactor.isTv") &&
                activity.contains("!timeLocked.locked") &&
                activity.contains("!PosterMenuModal.isOpen") &&
                activity.contains("screen.hostsAppTopBar()")
        )
    }

    @Test
    fun `the shell reads the press after the screen, not before it`() {
        val handler = handler()
        assertTrue(
            "the shell has a bubble-phase key handler",
            handler.contains(".onKeyEvent {")
        )
        // The splash cold-floor skip has its own preview handler before this
        // one; the summon handler is the bubble phase that follows it.
        val summon = handler.substringAfter(".onKeyEvent {")
        assertFalse(
            "an onKeyEvent on the shell is the bubble phase; a preview handler " +
                "in the summon handler would take Left from TV Guide and Up from Spotlight",
            summon.contains("onPreviewKeyEvent")
        )
        assertFalse(
            "nothing in the summon handler may gate on a hold or a release: " +
                "the summon is the short press",
            summon.contains("KeyEventType.KeyUp") || summon.contains("KeyEventType.LongPress")
        )
    }

    @Test
    fun `the summon callback is a null-default local provided only while armed`() {
        val field = squash(field())
        assertTrue(
            "the local must default to null so every non-providing surface is inert",
            field.contains(
                "val LocalTopBarSummon: ProvidableCompositionLocal<(() -> Unit)?> = " +
                    "compositionLocalOf { null }"
            )
        )
        val activity = squash(activity())
        assertEquals(
            "only the shell provides the summon callback",
            1,
            activity.split("LocalTopBarSummon provides").size - 1
        )
        assertTrue(
            "the shell provides it from the armed gate and only flips the bar on",
            activity.contains(
                "LocalTopBarSummon provides if (appTopBarArmed) { { appTopBarVisible = true } } " +
                    "else { null }"
            )
        )
    }

    @Test
    fun `dead Up invokes and consumes only when opted in, non-editing, and lent`() {
        val source = squash(field())
        val up = source.substringAfter("Key.DirectionUp ->")
            .substringBefore("// OK on a remote")
        assertTrue(
            "the Up failure path must gate on opt-in, not editing, and a present callback",
            up.contains("summonTopBarOnDeadPress && !editing && topBarSummon != null")
        )
        assertTrue(
            "the dead Up press invokes the callback and consumes it",
            up.contains("topBarSummon() true") && up.contains("} else { false }")
        )
        assertTrue(
            "the multiline caret climb still runs before the dead-press summon",
            up.indexOf("val walked = if (editing && multiline)") in
                0 until up.indexOf("summonTopBarOnDeadPress")
        )
    }

    @Test
    fun `dead Left mirrors the Up arm and tries an ordinary focus step first`() {
        val source = squash(field())
        val left = source.substringAfter("Key.DirectionLeft, Key.DirectionRight ->")
            .substringBefore("Key.DirectionDown ->")
        assertTrue(
            "Left only summons for itself when opted in, not editing, and lent",
            left.contains("event.key == Key.DirectionLeft && summonTopBarOnDeadPress && !editing && topBarSummon != null")
        )
        assertTrue(
            "Left tries the ordinary step first, hides the IME on a move, and summons on failure",
            left.contains("val moved = focusManager.moveFocus(FocusDirection.Left)") &&
                left.contains("if (moved) { keyboardController?.hide() } else { topBarSummon() }") &&
                left.contains("true")
        )
        val down = source.substringAfter("Key.DirectionDown ->")
            .substringBefore("Key.DirectionUp ->")
        assertFalse(
            "Down is never a summon press",
            down.contains("topBarSummon")
        )
        assertFalse(
            "Right does not reach the Left-only summon branch",
            left.contains("Key.DirectionRight && summonTopBarOnDeadPress")
        )
    }

    @Test
    fun `exactly one field opts in and the phone field never knows the local`() {
        val optIns = sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.readText().contains("summonTopBarOnDeadPress = true") }
            .map { it.relativeTo(sourceRoot).path }
            .toList()
        assertEquals(
            "the Search hero field is the only opt-in",
            listOf("com/kennyb1201/kbstream/ui/search/SearchScreenPart2.kt"),
            optIns
        )
        val touch = File(sourceRoot, "com/kennyb1201/kbstream/ui/components/touch/TouchTextField.kt")
            .readText()
        assertFalse(
            "the touch twin must not reference the TV top-bar summon",
            touch.contains("LocalTopBarSummon") ||
                touch.contains("summonTopBarOnDeadPress")
        )
    }
}
