package com.kennyb1201.kbstream.ui.settings

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodes
import androidx.compose.ui.test.onNode
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.ComposeHostActivityRule
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBSecretField
import com.kennyb1201.kbstream.ui.sync.ChangePasswordControl
import com.kennyb1201.kbstream.ui.theme.KBStreamTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * TV click-to-edit for inline secret/password fields (2026-12-21).
 *
 * D-pad focus must cross an inline field silently; OK starts editing and asks
 * for the IME; Done ends editing, hides the IME and keeps focus. Deliberate
 * open prompts keep their auto-open default, and the phone/shared defaults are
 * unchanged.
 */
@RunWith(AndroidJUnit4::class)
@Config(
    application = SecretClickToEditTest.NoopApplication::class,
    sdk = [35],
    qualifiers = "w1280dp-h720dp-mdpi"
)
class SecretClickToEditTest {

    class NoopApplication : Application()

    @get:Rule(order = 0)
    val composeHostActivity = ComposeHostActivityRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    private class FakeKeyboard : SoftwareKeyboardController {
        var shows = 0
        var hides = 0
        override fun show() {
            shows++
        }
        override fun hide() {
            hides++
        }
    }

    @Test
    fun `sync change-password walk lands silently and OK opens the keyboard on New`() {
        val keyboard = FakeKeyboard()
        val above = FocusRequester()
        composeRule.setContent {
            CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                KBStreamTheme {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        Column(modifier = Modifier.width(560.dp).padding(16.dp)) {
                            KBButton(
                                label = "ABOVE",
                                modifier = Modifier.focusRequester(above),
                                onClick = {}
                            )
                            ChangePasswordControl(
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                openKeyboardOnFocus = false
                            )
                            KBButton(label = "BELOW", onClick = {})
                        }
                    }
                }
            }
        }
        landFocus(above)
        composeRule.onNode(hasText("ABOVE") and hasClickAction()).assertIsFocused()

        press(Key.DirectionDown)
        val current = focusedField("Current")
        val currentTop = current.boundsInRoot.top
        assertEquals("focusing Current must stay silent", 0, keyboard.shows)

        press(Key.DirectionDown)
        val newField = focusedField("New")
        val newTop = newField.boundsInRoot.top
        assertTrue("New password field must sit below Current", newTop > currentTop)
        assertEquals("focusing New must stay silent", 0, keyboard.shows)

        press(Key.DirectionCenter)
        composeRule.waitUntil(timeoutMillis = 3_000) { keyboard.shows == 1 }

        press(Key.Enter)
        composeRule.waitUntil(timeoutMillis = 3_000) { keyboard.hides >= 1 }
        val afterDone = focusedField("New after Done")
        assertEquals(newTop, afterDone.boundsInRoot.top, 0.5f)

        press(Key.DirectionDown)
        composeRule.onNode(hasText("BELOW") and hasClickAction()).assertIsFocused()

        press(Key.DirectionUp)
        focusedField("New after re-entry")
        composeRule.waitForIdle()
        assertEquals("blur must re-arm inert so re-entry is silent", 1, keyboard.shows)
    }

    @Test
    fun `integrations key-field walk crosses two inline fields without requesting the IME`() {
        val keyboard = FakeKeyboard()
        val above = FocusRequester()
        composeRule.setContent {
            CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                KBStreamTheme {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        Column(modifier = Modifier.width(720.dp).padding(16.dp)) {
                            KBButton(
                                label = "ABOVE",
                                modifier = Modifier.focusRequester(above),
                                onClick = {}
                            )
                            TvdbKeyFieldCard(
                                title = "TheTVDB key",
                                description = "Used for episode metadata",
                                placeholder = "Paste key",
                                savedNote = "Saved",
                                input = "",
                                saved = false,
                                revealable = true,
                                onInput = {},
                                onCommit = {}
                            )
                            TvdbKeyFieldCard(
                                title = "TheTVDB PIN",
                                description = "Subscriber PIN",
                                placeholder = "Paste PIN",
                                savedNote = "Saved",
                                input = "",
                                saved = false,
                                revealable = true,
                                onInput = {},
                                onCommit = {}
                            )
                            KBButton(label = "BELOW", onClick = {})
                        }
                    }
                }
            }
        }
        landFocus(above)
        composeRule.onNode(hasText("ABOVE") and hasClickAction()).assertIsFocused()

        val fieldTops = mutableSetOf<Float>()
        var presses = 0
        while (presses < 40 && !belowFocused()) {
            press(Key.DirectionDown)
            presses++
            assertEquals("IME must stay closed while walking ($presses presses)", 0, keyboard.shows)
            focusedFields().forEach { field -> fieldTops += field.boundsInRoot.top }
        }

        assertTrue("walk must reach BELOW after $presses presses", belowFocused())
        assertTrue(
            "walk must focus at least two inline API-key fields, saw $fieldTops",
            fieldTops.size >= 2
        )
        assertEquals(0, keyboard.shows)
        composeRule.onNode(hasText("BELOW") and hasClickAction()).assertIsFocused()
    }

    @Test
    fun `deliberate-open secret field still auto-opens the keyboard on focus`() {
        val keyboard = FakeKeyboard()
        val fieldFocus = FocusRequester()
        composeRule.setContent {
            CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                KBStreamTheme {
                    KBSecretField(
                        value = "",
                        onValueChange = {},
                        placeholder = "Unlock password",
                        focusRequester = fieldFocus,
                        modifier = Modifier.width(360.dp)
                    )
                }
            }
        }
        landFocus(fieldFocus)
        composeRule.waitUntil(timeoutMillis = 3_000) { keyboard.shows >= 1 }
        assertTrue("a default secret field opens the IME on focus", keyboard.shows >= 1)
    }

    @Test
    fun `phone default change-password control keeps auto-open behavior`() {
        val keyboard = FakeKeyboard()
        val above = FocusRequester()
        composeRule.setContent {
            CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                KBStreamTheme {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        Column(modifier = Modifier.width(560.dp).padding(16.dp)) {
                            KBButton(
                                label = "ABOVE",
                                modifier = Modifier.focusRequester(above),
                                onClick = {}
                            )
                            ChangePasswordControl(modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                        }
                    }
                }
            }
        }
        landFocus(above)
        press(Key.DirectionDown)
        focusedField("Phone current password")
        composeRule.waitUntil(timeoutMillis = 3_000) { keyboard.shows >= 1 }
        assertTrue("the default shared control keeps auto-open", keyboard.shows >= 1)
    }

    // ── helpers ───────────────────────────────────────────────────────────

    private fun focusedNodes(): List<SemanticsNode> =
        composeRule.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes()

    private fun focusedFields(): List<SemanticsNode> =
        focusedNodes().filter { node ->
            node.config.contains(SemanticsProperties.EditableText) ||
                node.config.contains(SemanticsActions.SetText)
        }

    private fun focusedField(what: String): SemanticsNode {
        val fields = focusedFields()
        assertEquals("$what must be the focused field; focused=$fields", 1, fields.size)
        return fields.single()
    }

    private fun belowFocused(): Boolean =
        composeRule.onAllNodes(isFocused() and hasText("BELOW"))
            .fetchSemanticsNodes()
            .isNotEmpty()

    private fun press(key: Key) {
        composeRule.onRoot(useUnmergedTree = true).performKeyInput {
            keyDown(key)
            keyUp(key)
        }
        composeRule.waitForIdle()
    }

    private fun landFocus(requester: FocusRequester) {
        var landed = false
        var attempts = 0
        while (!landed && attempts < 20) {
            composeRule.waitForIdle()
            landed = composeRule.runOnIdle {
                runCatching { requester.requestFocus() }.getOrDefault(false)
            }
            attempts++
        }
        assertTrue("focus requester never landed", landed)
        composeRule.waitForIdle()
    }
}
