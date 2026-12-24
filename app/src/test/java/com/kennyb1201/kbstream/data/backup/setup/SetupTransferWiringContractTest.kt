package com.kennyb1201.kbstream.data.backup.setup

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the QR setup transfer must be wired to (spec 2026-12-08; wire v2 and
 * receiver gate from spec 2026-12-11).
 *
 * The rules are tested directly in [SetupPairingRulesTest], [SetupWireTest],
 * [SetupSessionTest] and [BackupDocumentTest]; this file pins the joins a JVM
 * test can read but not run - which surface draws the QR, where the code is
 * spent, that the receiver confirms before an import, that the payload is the
 * same document the file path writes, and that no code ever reaches the wire.
 */
class SetupTransferWiringContractTest {

    private val packageRoot = "com/kennyb1201/kbstream"
    private val dialog by lazy { read("$packageRoot/ui/settings/SetupFromDeviceDialog.kt") }
    private val transfer by lazy { read("$packageRoot/data/backup/setup/SetupTransfer.kt") }
    private val wire by lazy { read("$packageRoot/data/backup/setup/SetupWire.kt") }
    private val session by lazy { read("$packageRoot/data/backup/setup/SetupSession.kt") }
    private val backup by lazy { read("$packageRoot/data/backup/BackupManager.kt") }
    private val main by lazy { read("$packageRoot/MainActivity.kt") }
    private val manifest by lazy { read("../AndroidManifest.xml") }
    private val tvSettings by lazy { read("$packageRoot/ui/settings/SettingsScreen.kt") }
    private val mobileSettings by lazy { read("$packageRoot/ui/mobile/SettingsScreenMobile.kt") }

    // ── the code never crosses the wire ────────────────────────────────────

    @Test
    fun `the payload is sealed under the handshake key, never under the code`() {
        assertEquals(
            "the wire is version 2: v1 put the code in the header",
            2,
            SetupWire.VERSION
        )
        assertFalse(
            "the sender's header may not carry the code",
            transfer.contains("\"\$code \$deviceId")
        )
        assertTrue(
            "both halves of the handshake are built by SetupWire",
            transfer.contains("SetupWire.receiverHello(") &&
                transfer.contains("SetupWire.senderHello(") &&
                transfer.contains("SetupWire.receiverProof(")
        )
        assertTrue(
            "the payload key comes from the ECDH secret, not the code",
            transfer.contains("SetupWire.sessionKey(") &&
                transfer.contains("SetupWire.sharedSecret(")
        )
        assertTrue(
            "v1 is refused with update copy, never downgraded",
            transfer.contains("SetupPairingRules.Failure.UPDATE_NEEDED")
        )
    }

    @Test
    fun `a captured transfer does not open with the code and device id`() {
        val payload = """{"app":"kbstream","version":2,"watchHistory":[]}"""
        val pairA = SetupWire.newKeyPair()
        val pairB = SetupWire.newKeyPair()
        val transcript = SetupWire.transcript(
            "kb-4f19c2",
            SetupWire.newNonce(),
            SetupWire.newNonce(),
            SetupWire.publicKeyText(pairA.public),
            SetupWire.publicKeyText(pairB.public)
        )
        val secretA = SetupWire.sharedSecret(pairA.private, pairB.public)
        val secretB = SetupWire.sharedSecret(pairB.private, pairA.public)
        assertNotNull(secretA)
        assertEquals("ECDH agrees on both ends", secretA!!.toList(), secretB!!.toList())
        val key = SetupWire.sessionKey(secretA, transcript)
        val sealed = SetupWire.seal(payload, key)

        assertFalse("the sealed body is not the payload", sealed.contains("kbstream"))
        assertEquals(payload, SetupWire.open(sealed, key))
    }

    // ── the transfer is the existing export and import ─────────────────────

    @Test
    fun `the transfer is the export and import the app already has`() {
        assertTrue(
            "the sender exports through BackupManager, so there is one serializer",
            transfer.contains("BackupManager.exportJson(")
        )
        assertTrue(
            "the receiver validates and applies through BackupManager's own plan/apply",
            transfer.contains("BackupManager.plan(context, payload)") &&
                transfer.contains("BackupManager.apply(context, plan)")
        )
        assertTrue(
            "which exists in BackupManager and is reached from the file paths too",
            backup.contains("suspend fun exportJson(context: Context): String") &&
                backup.contains("suspend fun plan(context: Context, text: String): Plan") &&
                backup.contains("suspend fun apply(context: Context, plan: Plan): String") &&
                backup.contains("return apply(context, plan)")
        )
        assertFalse(
            "a second backup format would make a QR restore differ from a file one",
            transfer.contains("\"version\" to") || transfer.contains("put(\"app\"")
        )
    }

    // ── nothing transfers before approval ──────────────────────────────────

    @Test
    fun `approve and deny are separate doors, and deny sends nothing`() {
        // The receiver's gate has its own DENY; the sender's is the last one.
        val denyArm = dialog.substringAfterLast("stringResource(R.string.setup_deny)")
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
            dialog.contains("SetupTransfer.approve(context)") &&
                dialog.substringAfter("stringResource(R.string.setup_approve)")
                    .contains("SetupTransfer.approve(context)")
        )
        assertTrue(
            "and approve cannot be pressed before the fingerprints are affirmed",
            dialog.contains("enabled = affirmed") &&
                dialog.contains("R.string.setup_fingerprints_match")
        )
        assertTrue(
            "the rule lives in the sender: no READY approval, no export at all",
            transfer.contains("if (current.phase != Approval.Phase.READY)")
        )
    }

    // ── one session, one generation, one import ────────────────────────────

    @Test
    fun `the code is consumed atomically, before the payload is read`() {
        val handler = transfer.substringAfter("private suspend fun handle(")
        assertTrue(
            "consume is a CAS on the session registry",
            session.contains("_session.compareAndSet(current, current.copy(phase = SetupSession.Phase.CLAIMED))")
        )
        assertTrue(
            "the host claims the code before reading a payload byte, and passes the generation",
            handler.indexOf("SetupTransfer.consume(deviceId, generation") in
                0 until handler.indexOf("readExactly(")
        )
        assertTrue(
            "a stale handler cannot land into a regenerated session",
            session.contains("current.generation != generation")
        )
        assertTrue(
            "five failed proofs burn the code",
            session.contains("count >= SetupWire.MAX_PROOF_FAILURES") &&
                session.contains("TOO_MANY_ATTEMPTS")
        )
    }

    // ── the receiver confirms before the import ────────────────────────────

    @Test
    fun `the new device confirms before anything is imported`() {
        assertTrue(
            "the receiver sheet draws the confirmation from the session",
            dialog.contains("SetupSession.Phase.CONFIRM") &&
                dialog.contains("SetupTransfer.confirmImport()") &&
                dialog.contains("SetupTransfer.denyImport()")
        )
        val pay = transfer.substringAfter("internal suspend fun pay(")
        assertTrue(
            "the gate runs after validation and before the apply",
            pay.indexOf("awaitConfirmation(") in 0 until pay.indexOf("BackupManager.apply(")
        )
        assertTrue(
            "a denial is a named failure, not a silent return",
            transfer.contains("SetupPairingRules.Failure.DENIED_BY_RECEIVER")
        )
        assertTrue(
            "sixty seconds is the wait",
            transfer.contains("CONFIRM_TIMEOUT_MS = 60_000L")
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
            "and MainActivity routes it from both doors a link can use: the warm " +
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
            dialog.contains("url = SetupPairingRules.uriFor(current.code, current.deviceId)")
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
            (dialog.contains("KBButton(label = stringResource(R.string.setup_show_new_code))") ||
                dialog.contains(
                    "label = stringResource(R.string.setup_show_new_code)"
                )) &&
                (dialog.contains("KBButton(label = stringResource(R.string.setup_new_code))") ||
                    dialog.contains("label = stringResource(R.string.setup_new_code)"))
        )
        assertTrue(
            "both settings surfaces can be the new device",
            tvSettings.contains("R.string.settings_set_up_from_another_device") &&
                mobileSettings.contains("Set up from another device") ||
                    mobileSettings.contains("R.string.settings_set_up_from_another_device_2")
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

    @Test
    fun `the wire keeps the code and the secrets out of its lines`() {
        assertTrue(
            "the hello takes a nonce and a public key, and has no code parameter",
            wire.contains(
                "fun receiverHello(deviceId: String, nonce: String, publicKey: String, name: String)"
            )
        )
        assertTrue(
            "proofs go over the transcript that binds both keys and nonces",
            wire.contains("nonceReceiver") && wire.contains("publicSender")
        )
        assertTrue(
            "the payload key is HKDF over the ECDH secret",
            wire.contains("HKDF-SHA256") && wire.contains("fun sessionKey(")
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
