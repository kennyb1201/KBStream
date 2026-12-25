package com.kennyb1201.kbstream.data.notifications

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The launch-time prompt has three wiring facts that a pure rule cannot state:
 * it is asked from the one activity every launch enters, it is spent before the
 * dialog opens, and the "already asked" flag is device-local rather than synced.
 *
 * The last one is the subtle one. [com.kennyb1201.kbstream.data.sync.SyncPrefsPayload]
 * carries behaviour prefs between a viewer's devices; this flag is not a
 * behaviour, it is a record of what this install's system dialog has already
 * said. Syncing it would let a phone that never asked skip its own prompt
 * because a TV answered first.
 */
class NotificationPromptWiringContractTest {

    private fun sourceRoot(): File {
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

    private fun source(relative: String): String =
        File(sourceRoot(), relative).readText()

    private val main = "com/kennyb1201/kbstream/MainActivity.kt"
    private val prefs = "com/kennyb1201/kbstream/data/settings/AppPreferences.kt"
    private val sync = "com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt"

    @Test
    fun `the prompt is asked after onboarding completes, not in onCreate`() {
        val src = source(main)

        assertTrue(
            "MainActivity must implement the ask",
            src.contains("private fun maybeAskForNotificationPermission()")
        )
        val composeAt = src.indexOf("        setContent {")
        assertTrue("onCreate must still compose", composeAt >= 0)
        val preCompose = src.substring(0, composeAt)
        val preComposeCall = preCompose.lines().any { line ->
            line.contains("maybeAskForNotificationPermission()") && !line.contains("fun ")
        }
        assertFalse(
            "the ask must not run over splash and onboarding",
            preComposeCall
        )
        assertTrue(
            "the ask fires from a composed trigger after onboarding completes",
            src.contains("if (onboardingComplete && screen is Screen.Home && !notificationPromptTriggered)")
        )
    }

    @Test
    fun `TV spends the ask before the dialog opens and phone dismiss leaves it unspent`() {
        val src = source(main)
        val start = src.indexOf("private fun maybeAskForNotificationPermission()")
        val body = src.substring(start, start + 2_000)
        val spendAt = body.indexOf("setNotificationPermissionAsked(this, true)")
        val launchAt = body.indexOf("notificationPermissionLauncher.launch(")

        assertTrue("TV writes the flag", spendAt >= 0 && launchAt >= 0)
        assertTrue(
            "the TV system prompt is spent before launch",
            spendAt < launchAt
        )
        val allowAt = src.indexOf("onAllow = {")
        val allowSpend = src.indexOf("setNotificationPermissionAsked(this@MainActivity, true)", allowAt)
        val allowLaunch = src.indexOf("notificationPermissionLauncher.launch(", allowAt)
        assertTrue("phone spends only on Allow", allowSpend >= 0 && allowLaunch >= 0)
        assertTrue("spend precedes phone launch", allowSpend < allowLaunch)
        assertTrue(
            "phone rationale dismiss only closes the dialog",
            src.contains("onDismiss = { notificationRationale = false }")
        )
    }

    @Test
    fun `the flag is device-local and never synced`() {
        assertTrue(
            "AppPreferences owns it",
            source(prefs).contains("fun getNotificationPermissionAsked(context: Context)")
        )
        assertFalse(
            "SyncPrefsPayload must not carry it to a sibling device",
            source(sync).contains("notification_permission_asked")
        )
    }
}
