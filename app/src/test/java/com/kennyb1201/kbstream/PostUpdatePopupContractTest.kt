package com.kennyb1201.kbstream

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Source-level pins for the post-update popup (spec 2026-12-17, F3/F5/F6/F7).
 *
 * These are the contracts a compiler cannot see: deleted announcement arms
 * staying deleted, the dialog's exact copy and dismiss wiring, and the
 * diagnostics line being present in the paste.
 */
class PostUpdatePopupContractTest {

    private val activity by lazy { source("com/kennyb1201/kbstream/MainActivity.kt") }
    private val updater by lazy { source("com/kennyb1201/kbstream/data/update/AppUpdater.kt") }
    private val center by lazy {
        source("com/kennyb1201/kbstream/data/notifications/NotificationCenter.kt")
    }
    private val diagnostics by lazy {
        source("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")
    }
    private val ringPrompt by lazy {
        source("com/kennyb1201/kbstream/ui/sync/SyncRingUnlockPrompt.kt")
    }
    private val passwordHost by lazy {
        source("com/kennyb1201/kbstream/ui/sync/SyncPasswordGateHost.kt")
    }

    private fun collapsed(text: String): String = text.replace(Regex("\\s+"), " ")

    private fun block(text: String, startToken: String, endToken: String): String {
        val start = text.indexOf(startToken)
        assertTrue("missing start token: $startToken", start >= 0)
        val end = text.indexOf(endToken, start + startToken.length)
        assertTrue("missing end token: $endToken after $startToken", end > start)
        return text.substring(start, end)
    }

    @Test
    fun `the old announcement arms stay deleted`() {
        val all = listOf(activity, updater, center).joinToString("\n")
        listOf(
            "UPDATE_INSTALLED_DISMISS_MS",
            "EXTRA_UPDATE_INSTALLED",
            "requestsInstalledPrompt",
            "startInstalledPrompt",
            "rearmInstallAnnouncement",
            "UpdateInstalledPrompt",
            "UpdatePhase.Installed",
            "ACTION_UPDATE_ALERT_CLOSE",
            "UPDATE_INSTALLED_ID",
            "LEGACY_UPDATE_INSTALLED_ID",
            "fun updateInstalled(",
            "fun cancelUpdateInstalled("
        ).forEach { token ->
            assertFalse("deleted path came back: $token", all.contains(token))
        }
    }

    @Test
    fun `the receiver only does install bookkeeping on success`() {
        val receiver = block(
            updater,
            "class InstallStatusReceiver",
            "private const val TAG = \"AppUpdater\""
        )
        assertTrue(receiver.contains("finishManualInstall()"))
        val success = block(
            updater,
            "PackageInstaller.STATUS_SUCCESS -> {",
            "PackageInstaller.STATUS_FAILURE_ABORTED -> {"
        )
        assertTrue(success.contains("install session reported success"))
        assertFalse(success.contains("NotificationCenter"))
        assertFalse(success.contains("startActivity"))
        assertFalse(success.contains("startInstalledPrompt"))
    }

    @Test
    fun `the dialog has the exact title and body from BuildConfig`() {
        val dialog = block(
            activity,
            "private fun PostUpdatePopupDialog(",
            "private fun browseShortcutScreen("
        )
        val flat = collapsed(dialog)
        assertTrue(flat.contains("UpdateDialogTitle(\"UPDATE INSTALLED\")"))
        assertTrue(
            flat.contains(
                "UpdateDialogBody( \"KBStream \${BuildConfig.VERSION_NAME} \" + " +
                    "\"(build \${BuildConfig.VERSION_CODE}) is installed.\" )"
            )
        )
        assertTrue(flat.contains("UpdateDialogButton(\"OPEN\", KBAccent, bold = true)"))
        assertTrue(flat.contains("UpdateDialogButton(\"DISMISS\", KBTextHi)"))
        assertTrue(flat.contains("Modifier.weight(1f)"))
        assertTrue(flat.contains("heightIn(min = 48.dp)"))
        assertTrue(flat.contains("focusRequester(openFocus)"))
        assertTrue(flat.contains("openFocus.requestFocus()"))
        assertFalse("no release notes in the confirmation", dialog.contains("UpdateDialogNotes"))
        assertFalse("no auto-dismiss", dialog.contains("delay("))
        assertFalse("no auto-dismiss constant", dialog.contains("UPDATE_INSTALLED_DISMISS_MS"))
        assertFalse("no finish on answer", dialog.contains("finish("))
    }

    @Test
    fun `back and scrim are DISMISS and both plates clear pending without finishing`() {
        val popup = block(
            activity,
            "private fun PostUpdatePopup(",
            "private fun PostUpdatePopupDialog("
        )
        assertTrue(popup.contains("onOpen = { AppUpdater.dismissPostUpdatePopup(context) }"))
        assertTrue(popup.contains("onDismiss = { AppUpdater.dismissPostUpdatePopup(context) }"))
        assertFalse(popup.contains("finish("))

        val dialog = block(
            activity,
            "private fun PostUpdatePopupDialog(",
            "private fun browseShortcutScreen("
        )
        assertTrue(
            "Back and scrim both call onDismiss on TV and phone",
            dialog.contains("Dialog(onDismissRequest = onDismiss)")
        )
        assertFalse(dialog.contains("if (mobile) { { onDismiss() } } else { {} }"))
    }

    @Test
    fun `the popup shows on every screen including Settings and queues during playback`() {
        val shell = block(
            activity,
            "if (!timeLocked.locked) {",
            "if (confirmExit && !timeLocked.locked)"
        )
        val postAt = shell.indexOf("PostUpdatePopup(isPlaying = screen is Screen.Player)")
        assertTrue("the shell must compose PostUpdatePopup", postAt >= 0)
        val offerAt = shell.indexOf("if (screen !is Screen.Settings) {")
        assertTrue("the Offer keeps its Settings exclusion", offerAt > postAt)
        assertTrue(
            "the post-update popup is not behind the Settings exclusion",
            shell.substring(0, offerAt).contains("PostUpdatePopup(")
        )

        val popup = block(
            activity,
            "private fun PostUpdatePopup(",
            "private fun PostUpdatePopupDialog("
        )
        assertTrue(
            "playback returns before admission and never clears pending",
            popup.contains("if (isPlaying) return")
        )
        assertFalse(
            "the playback branch must not clear the pending code",
            popup.substringBefore("if (isPlaying) return").contains("dismissPostUpdatePopup")
        )
    }

    @Test
    fun `the launch gate is wired for every priority`() {
        assertTrue(ringPrompt.contains("LaunchDialogGate.heldAtOrAbove("))
        assertTrue(ringPrompt.contains("LaunchDialogAdmission(LaunchDialogGate.Request.SYNC_UNLOCK)"))
        assertTrue(ringPrompt.contains("LaunchDialogAdmission(LaunchDialogGate.Request.SYNC_RECONNECT)"))
        assertTrue(passwordHost.contains("LaunchDialogAdmission(LaunchDialogGate.Request.SYNC_PASSWORD_GATE)"))
        assertTrue(activity.contains("LaunchDialogGate.Request.SETUP_APPROVAL"))
        assertTrue(activity.contains("LaunchDialogGate.Request.POST_UPDATE_POPUP"))
        assertTrue(activity.contains("LaunchDialogGate.Request.UPDATE_OFFER"))
    }

    @Test
    fun `seen and pending are committed synchronously and diagnostics has the line`() {
        val check = block(
            updater,
            "internal fun checkPostUpdatePopup(",
            "fun dismissPostUpdatePopup("
        )
        assertTrue(check.contains("putLong(KEY_LAST_SEEN_VERSION_CODE, current)"))
        assertTrue(check.contains("putLong(KEY_POST_UPDATE_POPUP_PENDING_CODE, current)"))
        assertTrue(check.contains(".commit()"))
        assertFalse("the show write must not be async", check.contains(".apply()"))

        val dismiss = block(
            updater,
            "fun dismissPostUpdatePopup(",
            "private fun recordPostUpdateDiagnostic("
        )
        assertTrue(dismiss.contains("remove(KEY_POST_UPDATE_POPUP_PENDING_CODE)"))
        assertTrue(dismiss.contains(".commit()"))
        assertFalse(dismiss.contains(".apply()"))

        assertTrue(updater.contains("update.popup: decision="))
        assertTrue(updater.contains("queued="))
        assertTrue(diagnostics.contains("postUpdatePopupDiagnosticLine()"))
    }

    private fun source(path: String): String {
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
