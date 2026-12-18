package com.kennyb1201.kbstream.ui.components.touch

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.theme.KBStreamTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The phone long-press sheet's rows must respond to real finger taps.
 *
 * The old source-scan tests could not press anything, so a dead tap shipped.
 * Every case here injects real touch events through the gesture arena
 * (`performTouchInput`) - never semantics `performClick`, which bypasses the
 * sheet drag/scroll/tap competition the field failure came from.
 */
// Height/density only: a width qualifier above Robolectric's 320dp default makes
// a Compose Dialog's measure/layout pass loop forever (Robolectric #8460), and
// ModalBottomSheet hosts its content in a Dialog window. 320dp is still a phone.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "h891dp-xhdpi")
class PhoneLongPressSheetTapTest {

    @get:Rule
    val compose = createComposeRule()

    private fun showMenu(
        actions: List<PosterContextAction>,
        onDismiss: () -> Unit = {}
    ) {
        if (watchdogStarted.compareAndSet(false, true)) {
            Thread {
                try {
                    Thread.sleep(15_000)
                } catch (_: InterruptedException) {
                    return@Thread
                }
                System.err.println("PHONE_HANG_STACK_BEGIN")
                Thread.getAllStackTraces().forEach { (thread, frames) ->
                    System.err.println("THREAD ${thread.name} ${thread.state}")
                    frames.take(30).forEach { System.err.println("  at $it") }
                }
                System.err.println("PHONE_HANG_STACK_END")
                System.err.flush()
            }.apply {
                isDaemon = true
                name = "phone-hang-watchdog"
                start()
            }
        }
        System.err.println("PHONE_STEP setContent")
        compose.setContent {
            KBStreamTheme {
                PosterContextMenu(
                    title = "Test title",
                    actions = actions,
                    onDismiss = onDismiss
                )
            }
        }
        System.err.println("PHONE_STEP waitForIdle")
        compose.waitForIdle()
        System.err.println("PHONE_STEP shown")
    }

    private companion object {
        val watchdogStarted = java.util.concurrent.atomic.AtomicBoolean(false)
    }

    @Test
    fun sheetRowTapFiresActionExactlyOnce() {
        var taps = 0
        showMenu(listOf(PosterContextAction(label = "Mark watched") { taps++ }))

        compose.onNodeWithText("Mark watched").performTouchInput { click() }
        compose.waitForIdle()

        assertEquals(1, taps)
    }

    @Test
    fun sheetRowTapWithSlightDriftStillFires() {
        var taps = 0
        showMenu(listOf(PosterContextAction(label = "Mark watched") { taps++ }))

        compose.onNodeWithText("Mark watched").performTouchInput {
            down(center)
            moveBy(Offset(4f, 4f))
            up()
        }
        compose.waitForIdle()

        assertEquals(1, taps)
    }

    @Test
    fun scrimTapDismissesWithoutFiringRowAction() {
        var taps = 0
        var dismissed = 0
        showMenu(
            actions = listOf(PosterContextAction(label = "Mark watched") { taps++ }),
            onDismiss = { dismissed++ }
        )

        val sheetRoot = compose.onNode(
            isRoot() and hasAnyDescendant(hasText("Mark watched"))
        )
        sheetRoot.performTouchInput { click(Offset(20f, 20f)) }
        compose.waitUntil(timeoutMillis = 5_000) { dismissed > 0 }
        compose.waitForIdle()

        assertTrue(dismissed >= 1)
        assertEquals(0, taps)
    }

    @Test
    fun swipeDownOnPlateDismisses() {
        var taps = 0
        var dismissed = 0
        showMenu(
            actions = listOf(PosterContextAction(label = "Mark watched") { taps++ }),
            onDismiss = { dismissed++ }
        )

        compose.onNodeWithText("Mark watched").performTouchInput {
            swipe(
                start = center,
                end = center + Offset(0f, 500f),
                durationMillis = 250
            )
        }
        compose.waitUntil(timeoutMillis = 5_000) { dismissed > 0 }
        compose.waitForIdle()

        assertTrue(dismissed >= 1)
        assertEquals(0, taps)
    }

    @Test
    fun longMenuScrollsToLastRowAndTapFires() {
        val tapped = mutableListOf<String>()
        val actions = (1..10).map { index ->
            val label = "Custom action $index"
            PosterContextAction(label = label) { tapped += label }
        }
        showMenu(actions)

        compose.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        compose.waitForIdle()
        compose.onNodeWithText("Custom action 10").performTouchInput { click() }
        compose.waitForIdle()

        assertEquals(listOf("Custom action 10"), tapped)
    }

    @Test
    fun disabledRowTapDoesNothingAndSheetStaysOpen() {
        var taps = 0
        var dismissed = 0
        showMenu(
            actions = listOf(
                PosterContextAction(
                    label = "Unavailable",
                    description = "This action cannot run here.",
                    isEnabled = false
                ) { taps++ }
            ),
            onDismiss = { dismissed++ }
        )

        compose.onNodeWithText("Unavailable").performTouchInput { click() }
        compose.waitForIdle()

        assertEquals(0, taps)
        assertEquals(0, dismissed)
        compose.onNodeWithText("Unavailable").fetchSemanticsNode()
    }
}
