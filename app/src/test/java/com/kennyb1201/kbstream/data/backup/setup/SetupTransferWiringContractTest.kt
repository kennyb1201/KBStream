package com.kennyb1201.kbstream.data.backup.setup

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the QR setup transfer must be wired to, once it is wired at all
 * (spec 2026-12-08).
 *
 * The rules are tested directly in [SetupPairingRulesTest]; this file pins the
 * joins that a JVM test can read but not run - which surface draws the QR, which
 * button is the only door to a send, what the payload actually is, and that a
 * scanned link reaches the approval dialog at all. Those are exactly the places a
 * later edit can quietly turn "nothing transfers before approval" into "a scan
 * moves a household's setup".
 */
class SetupTransferWiringContractTest {

    private val packageRoot = "com/kennyb1201/kbstream"
    private val dialog by lazy { read("$packageRoot/ui/settings/SetupFromDeviceDialog.kt") }
    private val transfer by lazy { read("$packageRoot/data/backup/setup/SetupTransfer.kt") }
    private val backup by lazy { read("$packageRoot/data/backup/BackupManager.kt") }
    private val main by lazy { read("$packageRoot/MainActivity.kt") }
    private val manifest by lazy { read("../AndroidManifest.xml") }
    private val tvSettings by lazy { read("$packageRoot/ui/settings/SettingsScreen.kt") }
    private val mobileSettings by lazy { read("$packageRoot/ui/mobile/SettingsScreenMobile.kt") }

    // ── the transfer carries the existing export, not a second format ───────

    @Test
    fun `a LAN transfer round-trips the export document byte for byte`() {
        val export = """
            {"app":"kbstream","version":1,"exportedAt":1765000000000,
             "prefs":{"player":{"player_engine":"mpv"},"addons":"[]",
             "watchedOverrides":["tt1"]},
             "watchHistory":[{"id":"tt1:1:1","parentId":"tt1","positionMs":90000}],
             "watchedStatus":[{"id":"tt1:1:1"}]}
        """.trimIndent().replace("\n", "")

        val code = SetupPairingRules.newCode()
        val device = "kb-4f19c2"
        val sealed = SetupPairingRules.seal(export, code, device)

        assertEquals(
            "the new device restores the same document the file importer would read",
            export,
            SetupPairingRules.open(sealed, code, device)
        )
    }

    @Test
    fun `the transfer is the export and import the app already has`() {
        assertTrue(
            "the sender exports through BackupManager, so there is one serializer",
            transfer.contains("BackupManager.exportJson(")
        )
        assertTrue(
            "and the new device restores through the file importer's own body",
            transfer.contains("BackupManager.importJson(context, payload)")
        )
        assertTrue(
            "which exists in BackupManager and is reached from the file paths too",
            backup.contains("suspend fun exportJson(context: Context): String") &&
                backup.contains("suspend fun importJson(context: Context, text: String)") &&
                backup.contains("return importDocument(context, text)")
        )
        assertFalse(
            "a second backup format would make a QR restore differ from a file one",
            transfer.contains("\"version\" to") || transfer.contains("put(\"app\"")
        )
    }

    // ── nothing transfers before approval ──────────────────────────────────

    @Test
    fun `approve and deny are separate doors, and deny sends nothing`() {
        val denyArm = dialog.substringAfter("label = \"DENY\"")
            .substringBefore("})")
        assertTrue(
            "DENY has to forget the request...",
            denyArm.contains("SetupTransfer.deny()")
        )
        assertFalse(
            "...and must not be able to send one",
            denyArm.contains("SetupTransfer.approve(")
        )
        assertTrue(
            "the payload is built after APPROVE is pressed, not before it",
            dialog.contains("KBButton(label = \"APPROVE\")") &&
                dialog.substringAfter("label = \"APPROVE\"").contains("SetupTransfer.approve(context)")
        )
        assertTrue(
            "and the approval state is what the dialog names the device from",
            dialog.contains("SetupTransfer.approval.collectAsState()")
        )
        assertTrue(
            "the rule lives in the sender: no READY approval, no export at all",
            transfer.contains("if (current.phase != Approval.Phase.READY)")
        )
    }

    @Test
    fun `the code is spent by the payload, before the import runs`() {
        val pay = transfer.substringAfter("internal suspend fun pay(")
            .substringBefore("val payload")
        assertTrue(
            "consume comes first, so two racing pushes cannot both restore",
            pay.contains("consume(deviceId, code)")
        )
        assertTrue(
            "the session stops accepting as soon as it is used",
            transfer.contains("current.phase != Session.Phase.WAITING")
        )
        assertTrue(
            "and a failed import is named rather than left as a spinner",
            transfer.contains("failed(deviceId, SetupPairingRules.Failure.UNREADABLE)")
        )
    }

    // ── the link and the sheet ─────────────────────────────────────────────

    @Test
    fun `a scanned link reaches the approval dialog`() {
        assertTrue(
            "the camera hands `kbstream://setup?code=…&device=…` to VIEW",
            manifest.contains("android:scheme=\"kbstream\"") &&
                manifest.contains("android:host=\"setup\"") &&
                manifest.contains("android.intent.category.BROWSABLE")
        )
        assertTrue(
            "and MainActivity routes it from both doors a link can use: the warm\n" +
                "intent and the cold launch",
            2 == main.split("SetupTransfer.offerLink(").size - 1
        )
        assertTrue(
            "the approval dialog is drawn over whatever screen the link arrived on",
            main.contains("SetupApprovalDialog(") &&
                main.contains("SetupTransfer.approval.collectAsStateWithLifecycle()")
        )
    }

    @Test
    fun `the new device's sheet draws the QR, the code, and the countdown`() {
        assertTrue(
            "the QR carries the code and the device id, never a payload",
            dialog.contains(
                "url = SetupPairingRules.uriFor(current.code, current.deviceId)"
            )
        )
        assertTrue(
            "and the code is readable when a camera will not focus",
            dialog.contains("text = current.code")
        )
        assertTrue(
            "the countdown is the code's own remaining time",
            dialog.contains("SetupPairingRules.remainingMs(current.issuedAtMs, nowMs)")
        )
        assertTrue(
            "the listener stops when the sheet closes",
            dialog.contains("onDispose { SetupTransfer.end(context) }")
        )
        assertTrue(
            "and a dead code offers a fresh one, not a retry of the old",
            dialog.contains("KBButton(label = \"SHOW A NEW CODE\")") &&
                dialog.contains("KBButton(label = \"NEW CODE\")")
        )
        assertTrue(
            "both settings surfaces can be the new device",
            tvSettings.contains("Set Up From Another Device") &&
                mobileSettings.contains("Set up from another device")
        )
    }

    @Test
    fun `an off-network attempt is named, and never claims a queued transfer`() {
        assertTrue(
            "discovery that finds nothing is the named wrong-network failure",
            transfer.contains("withTimeoutOrNull(DISCOVERY_WINDOW_MS)") &&
                transfer.contains("failure = SetupPairingRules.Failure.WRONG_NETWORK")
        )
        assertTrue(
            "and the sentence tells the viewer what to do instead",
            SetupPairingRules.Failure.WRONG_NETWORK.message.contains("same Wi-Fi")
        )
        assertFalse(
            "there is no cloud relay in this build, so nothing may promise one",
            transfer.contains("SupabaseSync") || transfer.contains("supabase")
        )
    }

    // ── source access ──────────────────────────────────────────────────────

    private fun read(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val main = File(dir, "src/main/java")
            if (main.isDirectory) return main
            val underApp = File(dir, "app/src/main/java")
            if (underApp.isDirectory) return underApp
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }
}
