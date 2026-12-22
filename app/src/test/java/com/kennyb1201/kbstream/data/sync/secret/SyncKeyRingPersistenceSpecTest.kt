package com.kennyb1201.kbstream.data.sync.secret

import com.kennyb1201.kbstream.ui.sync.SyncRingDialogRules
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Spec 2026-12-21: sync ring persistence, prompt reliability and manual unlock. */
class SyncKeyRingPersistenceSpecTest {

    private val prefs = read("com/kennyb1201/kbstream/data/settings/prefs/DataStorePrefs.kt")
    private val store = read("com/kennyb1201/kbstream/data/security/SecureTokenStore.kt")
    private val keyRing = read("com/kennyb1201/kbstream/data/sync/secret/SyncKeyRing.kt")
    private val trace = read("com/kennyb1201/kbstream/data/sync/secret/SyncSecretTrace.kt")
    private val prompt = read("com/kennyb1201/kbstream/ui/sync/SyncRingUnlockPrompt.kt")
    private val row = read("com/kennyb1201/kbstream/ui/sync/SyncKeyRingSettingsRow.kt")
    private val tvSync = read("com/kennyb1201/kbstream/ui/settings/SyncSection.kt")
    private val phoneSync = read("com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt")
    private val search = read("com/kennyb1201/kbstream/ui/settings/SettingsSearch.kt")

    @Test
    fun `failed reads stay unloaded and never overwrite the file`() {
        assertTrue(prefs.contains("internal fun lastLoadFailed(): Boolean = loadFailed"))
        assertTrue(prefs.contains("if (!ensureLoaded()) {"))
        assertTrue(prefs.contains("Never rewrite an unreadable file from an empty snapshot"))
        assertTrue(prefs.contains("read-failure-empty store=\$name"))
    }

    @Test
    fun `markers never authorise deleting unexamined key files`() {
        assertTrue(store.contains("plain-recovery-delete store=\$name"))
        assertTrue(store.contains("adoption-delete store=\$name"))
        assertTrue(store.contains("val targetHasTriple = triple.any"))
        assertTrue(store.contains("val targetHasFullTriple = triple.all"))
        assertTrue(store.contains("sourcePartialTriple"))
        assertTrue(store.contains("isKeyRingStore(name)"))
        assertTrue(store.contains("val readFailed = reader.lastLoadFailed()"))
        assertTrue(store.contains("plain-recovery-keep store=\$name reason=decode-failed"))
        assertFalse(store.contains("// Already drained in an earlier run; the file is dead weight."))
    }

    @Test
    fun `install verifies disk on both copies and restores from the survivor`() {
        assertTrue(keyRing.contains("BACKUP_STORE = \"sync_keyring_backup\""))
        assertTrue(keyRing.contains("reopenForRetry(appContext, STORE)"))
        assertTrue(keyRing.contains("reopenForRetry(appContext, BACKUP_STORE)"))
        assertTrue(keyRing.contains("fun retryPersist(context: Context): Boolean"))
        assertTrue(keyRing.contains("SecureTokenStore.discard(appContext, STORE)"))
        assertTrue(keyRing.contains("SecureTokenStore.discard(appContext, BACKUP_STORE)"))
        assertTrue(keyRing.contains("fun persistWord(): String"))
        assertTrue(keyRing.contains("fun storePresenceWord(context: Context): String"))
        assertTrue(keyRing.contains("clearHeldKey()"))
        assertTrue(keyRing.contains("var backupRetries = 0"))
    }

    @Test
    fun `wrong manual password stays locked while auth-verified unwrap reaches reconnect`() {
        val sync = read("com/kennyb1201/kbstream/data/sync/SupabaseSync.kt")
        assertTrue(sync.contains("unlockSecretKeyRingChecked(context, password, authAccepted = false)"))
        assertTrue(sync.contains("unlockSecretKeyRingChecked(context, password, authAccepted = true)"))
        assertTrue(sync.contains("if (authAccepted || heldKey) ring.markNeedsReconnect()"))
        val signIn = sync.substringAfter("fun signIn(context: Context, email: String, password: String)")
            .substringBefore("fun signUp(")
        assertTrue(signIn.contains("unlockSecretKeyRing(context, password)"))
        val manualUnlock = sync
            .substringAfter("suspend fun unlockRingWithPassword(context: Context, password: String): Boolean {")
            .substringBefore("Writes the `sync_keys` row")
        assertTrue(manualUnlock.contains("unlockSecretKeyRingManual(context, password)"))
        assertFalse(manualUnlock.contains("unlockSecretKeyRing(context, password)"))
    }

    @Test
    fun `no update or migration path clears the key ring stores`() {
        val updater = read("com/kennyb1201/kbstream/data/update/AppUpdater.kt")
        val app = read("com/kennyb1201/kbstream/MainApplication.kt")
        assertFalse(updater.contains("sync_keyring"))
        assertFalse(app.contains("sync_keyring"))
        assertFalse(updater.contains("SecureTokenStore.discard"))
        assertFalse(app.contains("SecureTokenStore.discard"))
        val wipe = keyRing.substringAfter("fun wipe(context: Context) {")
            .substringBefore("/** Diagnostics only: `unlocked`")
        assertTrue(wipe.contains("SecureTokenStore.discard(appContext, STORE)"))
        assertTrue(wipe.contains("SecureTokenStore.discard(appContext, BACKUP_STORE)"))
    }

    @Test
    fun `ring row strings exist in every locale`() {
        listOf("values", "values-es", "values-de", "values-ja").forEach { dir ->
            val strings = read("../res/$dir/strings.xml")
            listOf(
                "sync_keys_unlocked_status",
                "sync_keys_locked_status",
                "sync_keys_reconnect_status"
            ).forEach { key ->
                assertTrue("$dir missing $key", strings.contains("name=\"$key\""))
            }
        }
    }

    @Test
    fun `diagnostics name store, prompt inputs and holder`() {
        val line = syncSecretsLine(
            counts = SyncSecretTrace.Counts(0, 0, 0, 0),
            ringState = "locked",
            skippedLocked = 59,
            restoreOutcome = "locked-no-key",
            restoreRetries = 0,
            persistFailed = false,
            ringStore = "present-empty",
            ringStoreMode = "encrypted",
            ringPersist = "never",
            promptSignedIn = true,
            promptSettled = true,
            promptProfiles = 4,
            promptSkipped = 59,
            promptDismissed = false,
            promptHeld = false,
            promptPostAuth = false,
            promptSkippedPostAuth = false,
            launchHolder = "none"
        )
        assertTrue(line.contains("ringStore=present-empty"))
        assertTrue(line.contains("ringStoreMode=encrypted"))
        assertTrue(line.contains("ringPersist=never"))
        assertTrue(
            line.contains(
                "ringPrompt=signedIn=1,settled=1,profiles=4,skipped=59," +
                    "dismissed=0,held=0,postAuth=0,skippedPostAuth=0"
            )
        )
        assertTrue(line.contains("launchHolder=none"))
        assertTrue(trace.contains("ringStore=\$ringStore ringStoreMode=\$ringStoreMode"))
    }

    @Test
    fun `prompt dismissal is per launch and post-auth skip cannot silence it`() {
        assertFalse(prompt.contains("rememberSaveable"))
        assertFalse(prompt.contains("!postAuthSkipped &&"))
        assertTrue(
            SyncRingDialogRules.shouldPromptUnlock(
                signedIn = true,
                restoreSettled = true,
                ringState = SyncKeyRing.State.LOCKED,
                profileCount = 4,
                skippedLocked = 59,
                dismissed = false,
                launchDialogHeld = false,
                postAuthGateActive = false,
                postAuthSkipped = true
            )
        )
        assertFalse(
            SyncRingDialogRules.shouldPromptUnlock(
                signedIn = true,
                restoreSettled = true,
                ringState = SyncKeyRing.State.LOCKED,
                profileCount = 4,
                skippedLocked = 59,
                dismissed = false,
                launchDialogHeld = false,
                postAuthGateActive = true,
                postAuthSkipped = true
            )
        )
    }

    @Test
    fun `manual unlock row is wired on TV and phone and indexed by search`() {
        assertTrue(tvSync.contains("SyncKeyRingSettingsRow("))
        assertTrue(phoneSync.contains("SyncKeyRingSettingsRow("))
        assertTrue(row.contains("SupabaseSync.unlockRingWithPassword(context, password)"))
        assertTrue(row.contains("SyncKeyRing.stateFlow.collectAsStateWithLifecycle()"))
        assertTrue(row.contains("R.string.sync_keys_unlocked_status"))
        assertTrue(row.contains("R.string.sync_keys_locked_status"))
        assertTrue(row.contains("R.string.sync_keys_reconnect_status"))
        assertTrue(row.contains("SyncRingReconnectDialog("))
        assertTrue(search.contains("\"sync.keys-ring\""))
        // The TV index contract requires every non-section label to be drawn in SettingsScreen.kt.
        assertTrue(
            read("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
                .contains("\"Sync keys\"")
        )
    }

    private fun read(path: String): String {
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
        throw AssertionError("main source root not found")
    }
}
