package com.kennyb1201.kbstream.data.sync.secret

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The update-path contract for the local sync key ring (spec 2026-12-15).
 *
 * Field report: after an app update the "Restore your keys" prompt returned on
 * a device that never lost its keys. These pins hold the three pieces of the
 * fix: bounded retries before settling LOCKED, durable persist verification,
 * and diagnostics that name the restore outcome without key material.
 */
class SyncRingRestoreContractTest {

    private val keyRing = read("com/kennyb1201/kbstream/data/sync/secret/SyncKeyRing.kt")
    private val store = read("com/kennyb1201/kbstream/data/security/SecureTokenStore.kt")
    private val trace = read("com/kennyb1201/kbstream/data/sync/secret/SyncSecretTrace.kt")
    private val diagnostics = read("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")
    private val sync = read("com/kennyb1201/kbstream/data/sync/SupabaseSync.kt")

    @Test
    fun `restore retries a failed read before settling locked`() {
        val restore = keyRing
            .substringAfter("fun restore(context: Context, accountId: String): Boolean {")
            .substringBefore("private sealed class RingRead")
        assertTrue(
            "a failed read must retry within the pure bound",
            restore.contains("while (result is RingRead.ReadFailed &&") &&
                restore.contains("SyncRingRestoreRules.shouldRetry(")
        )
        assertTrue(
            "each retry reopens the store instead of trusting the cached empty read",
            restore.contains("result = readStoredKey(appContext, accountId, reopen = true)")
        )
        val loop = restore.indexOf("while (result is RingRead.ReadFailed")
        val settle = restore.indexOf("restoreSettled = true", loop)
        assertTrue(
            "restoreSettled must flip only after the retry loop",
            loop >= 0 && settle > loop
        )
        assertTrue(
            "all three outcomes are recorded",
            keyRing.contains("Outcome.UNLOCKED") &&
                keyRing.contains("Outcome.LOCKED_NO_KEY") &&
                keyRing.contains("Outcome.LOCKED_READ_FAILED")
        )
        assertTrue(
            "a blank account id must not settle a false LOCKED",
            restore.contains("if (accountId.isBlank())") &&
                restore.indexOf("return false", restore.indexOf("if (accountId.isBlank())")) in
                restore.indexOf("if (accountId.isBlank())")..loop
        )
    }

    @Test
    fun `an empty read beside a stored file is retried as a read failure`() {
        val readFn = keyRing
            .substringAfter("private fun readStoredKey(")
            .substringBefore("/** Diagnostics only: `unlocked`")
        assertTrue(
            "disk presence is checked",
            readFn.contains("SecureTokenStore.hasPersistedData(appContext, STORE)")
        )
        assertTrue(
            "empty values with a store file on disk are a failed read, not no-key",
            readFn.contains("return if (hasDisk) RingRead.ReadFailed else RingRead.NoKey")
        )
        assertTrue(
            "the retry can reopen a retained store without deleting it",
            store.contains("internal fun reopenForRetry(context: Context, name: String): SharedPreferences") &&
                store.contains("internal fun hasPersistedData(context: Context, name: String): Boolean")
        )
        val reopen = store
            .substringAfter("internal fun reopenForRetry(")
            .substringBefore("/** True when any store this process opened is not encrypted. */")
        assertFalse("reopen must not delete the stored key file", reopen.contains(".delete()"))
        assertTrue(
            "reopen resets a process-wide keyset failure for a retry",
            reopen.contains("encryptionAvailable = true") &&
                reopen.contains("keyFailure = null")
        )
    }

    @Test
    fun `a plaintext adoption read failure does not delete the old file`() {
        val recover = store
            .substringAfter("private fun recoverPlaintextStore(")
            .substringBefore("/** Remembers that a keyset was built once on this device")
        assertTrue(
            "a failed fallback read is not treated as an empty store",
            recover.contains("val read = runCatching { reader.all }") &&
                recover.contains("if (read.isFailure)")
        )
        val failureBranch = recover
            .substringAfter("if (read.isFailure)")
            .substringBefore("val entries")
        assertTrue(
            "a read failure returns before touching the plaintext file",
            failureBranch.contains("return") &&
                !failureBranch.contains("file.delete()")
        )
    }

    @Test
    fun `persist commits and verifies the key write`() {
        val install = keyRing
            .substringAfter("fun install(context: Context, accountId: String, dek: ByteArray, kid: String) {")
            .substringBefore("/**\n     * Re-reads the persisted DEK")
        assertTrue("install must commit, not fire-and-forget apply", install.contains(".commit()"))
        assertFalse("apply is no longer used for the key ring", install.contains(".apply()"))
        assertTrue(
            "install reads the values back",
            install.contains("prefs.getString(KEY_DEK, null) == encoded") &&
                install.contains("prefs.getString(KEY_ACCOUNT, null) == accountId")
        )
        assertTrue(
            "a session-only store is not durable and counts as a failed persist",
            install.contains("SecureTokenStore.StoreMode.SESSION_ONLY")
        )
        assertTrue(
            "a failed persist is kept for diagnostics",
            install.contains("persistFailure = !persisted") &&
                keyRing.contains("fun persistFailed(): Boolean = persistFailure")
        )
    }

    @Test
    fun `diagnostics name the restore outcome and persist failure`() {
        assertTrue(
            "the line carries the exact outcome words and retry count",
            trace.contains("ring restore=\$restoreOutcome retries=\$restoreRetries")
        )
        assertTrue(
            "a failed persist is named",
            trace.contains("ring persist=failed")
        )
        assertTrue(
            "the existing skipped counter wording stays intact",
            trace.contains("skipped=\$skippedLocked (this run)")
        )
        val compactDiagnostics = diagnostics.replace(Regex("\\s+"), "")
        assertTrue(
            "diagnostics pass the live ring outcome",
            compactDiagnostics.contains("SyncKeyRing.restoreOutcomeWord()") &&
                compactDiagnostics.contains("SyncKeyRing.restoreRetryCount()") &&
                compactDiagnostics.contains("SyncKeyRing.persistFailed()")
        )
    }

    @Test
    fun `the restored session still restores the ring before it reports signed in`() {
        val restoreSession = sync
            .substringAfter("private fun restoreSession(context: Context) {")
            .substringBefore("// ── Auth")
        val ringCall = restoreSession.indexOf("SyncKeyRing.restore(")
        val signedIn = restoreSession.indexOf("_authState.value = signedInState(")
        assertTrue(
            "the ring restore must finish before SignedIn can draw the prompt",
            ringCall >= 0 && signedIn > ringCall
        )
        assertTrue(
            "the account id comes from the session with a fallback lookup",
            sync.contains("client?.auth?.currentUserOrNull()?.id") &&
                sync.contains("client?.auth?.currentSessionOrNull()?.user?.id")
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
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }
}
