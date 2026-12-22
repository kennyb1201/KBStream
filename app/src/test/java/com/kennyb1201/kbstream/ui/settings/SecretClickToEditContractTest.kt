package com.kennyb1201.kbstream.ui.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Click-to-edit TV secret fields (2026-12-21): source guards for the wiring
 * that the Compose walk tests exercise.
 *
 * Every inline TV field on the scrolling Settings/Sync panes must opt out of
 * openKeyboardOnFocus; deliberate-open prompts and the phone must keep the
 * auto-open default. A future inline field added beside them fails the count
 * and per-call assertions here.
 */
class SecretClickToEditContractTest {

    private val kbTextField by lazy { source("ui/components/KBTextField.kt") }
    private val settings by lazy { source("ui/settings/SettingsScreen.kt") }
    private val syncSection by lazy { source("ui/settings/SyncSection.kt") }
    private val recovery by lazy { source("ui/sync/PasswordRecoveryFlow.kt") }
    private val gate by lazy { source("ui/sync/SyncPasswordGateHost.kt") }
    private val unlockPrompt by lazy { source("ui/sync/SyncRingUnlockPrompt.kt") }
    private val mobile by lazy { source("ui/mobile/SettingsScreenMobile.kt") }

    @Test
    fun `KBSecretField forwards openKeyboardOnFocus with a true default`() {
        val secret = kbTextField.substringAfter("fun KBSecretField(")
            .substringBefore("fun KBRevealChip(")
        assertTrue(
            "the secret field gains the parameter with a preserving default",
            secret.contains("openKeyboardOnFocus: Boolean = true")
        )
        assertTrue(
            "and forwards it to the shared text field",
            secret.contains("openKeyboardOnFocus = openKeyboardOnFocus")
        )
    }

    @Test
    fun `every inline TV settings and integrations field opts into click-to-edit`() {
        val secrets = callBlocks(settings, "KBSecretField")
        val texts = callBlocks(settings, "KBTextField")
        assertEquals("the eight TV API-key fields stay on KBSecretField", 8, secrets.size)
        assertTrue("and the badge-pack field stays on KBTextField", texts.size >= 1)
        secrets.forEachIndexed { index, block ->
            assertTrue(
                "API-key field $index must focus silently on TV",
                block.contains("openKeyboardOnFocus = false")
            )
        }
        texts.forEachIndexed { index, block ->
            assertTrue(
                "TV Settings text field $index must focus silently on TV",
                block.contains("openKeyboardOnFocus = false")
            )
        }
    }

    @Test
    fun `every inline TV sync field opts into click-to-edit`() {
        val secrets = callBlocks(syncSection, "KBSecretField")
        val texts = callBlocks(syncSection, "KBTextField")
        assertEquals("delete password and sign-in password", 2, secrets.size)
        assertEquals("delete email and sign-in email", 2, texts.size)
        (secrets + texts).forEachIndexed { index, block ->
            assertTrue(
                "Sync inline field $index must focus silently on TV",
                block.contains("openKeyboardOnFocus = false")
            )
        }
        val change = callBlocks(syncSection, "ChangePasswordControl")
        assertEquals("the TV Sync pane opens the change-password control once", 1, change.size)
        assertTrue(
            "and tells the shared control to use click-to-edit",
            change.single().contains("openKeyboardOnFocus = false")
        )
    }

    @Test
    fun `shared change-password control takes the flag from its caller`() {
        assertTrue(
            "the control's default preserves the phone/shared behavior",
            recovery.contains("fun ChangePasswordControl(") &&
                recovery.contains("openKeyboardOnFocus: Boolean = true")
        )
        val blocks = callBlocks(recovery, "KBSecretField")
        assertEquals("two recovery fields plus two change-password fields", 4, blocks.size)
        blocks.take(2).forEachIndexed { index, block ->
            assertFalse(
                "deliberate-open recovery field $index must keep auto-open",
                block.contains("openKeyboardOnFocus = false")
            )
        }
        blocks.drop(2).forEachIndexed { index, block ->
            assertTrue(
                "change-password field $index must follow the caller's flag",
                block.contains("openKeyboardOnFocus = openKeyboardOnFocus")
            )
        }
    }

    @Test
    fun `deliberate-open password prompts stay auto-open`() {
        callBlocks(gate, "KBSecretField").forEachIndexed { index, block ->
            assertFalse(
                "sync password gate field $index must keep auto-open",
                block.contains("openKeyboardOnFocus = false")
            )
        }
        callBlocks(unlockPrompt, "KBSecretField").forEachIndexed { index, block ->
            assertFalse(
                "unlock prompt field $index must keep auto-open",
                block.contains("openKeyboardOnFocus = false")
            )
        }
    }

    @Test
    fun `phone fields stay on the default touch behavior`() {
        assertFalse(
            "the phone must not opt into TV click-to-edit",
            mobile.contains("openKeyboardOnFocus = false")
        )
        assertFalse(
            "the phone's shared change-password call keeps the default",
            callBlocks(mobile, "ChangePasswordControl").any {
                it.contains("openKeyboardOnFocus = false")
            }
        )
    }

    // ── helpers ───────────────────────────────────────────────────────────

    private fun callBlocks(source: String, callee: String): List<String> {
        val out = mutableListOf<String>()
        var from = 0
        while (true) {
            val start = source.indexOf("$callee(", from)
            if (start < 0) break
            var i = start + callee.length + 1
            var depth = 1
            var inString = false
            var inLineComment = false
            var inBlockComment = false
            while (i < source.length && depth > 0) {
                val c = source[i]
                val next = source.getOrNull(i + 1)
                when {
                    inLineComment -> if (c == '\n') inLineComment = false
                    inBlockComment -> if (c == '*' && next == '/') {
                        inBlockComment = false
                        i++
                    }
                    inString -> when {
                        c == '\\' -> i++
                        c == '"' -> inString = false
                    }
                    c == '/' && next == '/' -> {
                        inLineComment = true
                        i++
                    }
                    c == '/' && next == '*' -> {
                        inBlockComment = true
                        i++
                    }
                    c == '"' -> inString = true
                    c == '(' -> depth++
                    c == ')' -> depth--
                }
                i++
            }
            out += source.substring(start, i)
            from = i
        }
        return out
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val root = File(dir, "${prefix}src/main/java")
                if (root.isDirectory) {
                    val file = File(root, "com/kennyb1201/kbstream/$relative")
                    if (!file.isFile) throw AssertionError("source missing: $file")
                    return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found walking up from ${System.getProperty("user.dir")}")
    }
}
