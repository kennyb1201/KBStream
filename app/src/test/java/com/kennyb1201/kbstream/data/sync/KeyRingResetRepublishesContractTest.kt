package com.kennyb1201.kbstream.data.sync

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A fresh key ring must not leave the account's other devices sealing under a
 * dead key (field 2026-12-13).
 *
 * The Fire Stick is the device that ran the fresh key ring, and it is the one
 * that shows no OMDb, TorBox, OpenSubtitles or Fanart keys while every other
 * device has them. A fresh ring installs a NEW data key, so every row sealed
 * with the old one stops opening. Two things kept the other devices from
 * repairing it:
 *
 *  - a device that already held a key returned early from
 *    [SupabaseSync.unlockSecretKeyRing] without looking at the cloud row, so it
 *    never noticed the account's key had changed and kept sealing under the old
 *    one;
 *  - the credential blob's publish gate compares this device's own edit stamp
 *    with the stamp it ADOPTED, and an adoption from before the reset is
 *    always newer than the local edits - so a device that holds the keys and
 *    never edited one stayed quiet forever.
 *
 * Both are pinned here, from the source, because the failure is invisible: a
 * quiet gate and a device with nothing to say read the same on screen.
 */
class KeyRingResetRepublishesContractTest {

    private val sync = source("com/kennyb1201/kbstream/data/sync/SupabaseSync.kt")
    private val payload = source("com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt")
    private val prefs = source("com/kennyb1201/kbstream/data/settings/AppPreferences.kt")

    @Test
    fun `an unlocked ring re-reads the account's key id before trusting itself`() {
        val unlock = sync.slice(
            "private suspend fun unlockSecretKeyRing(",
            "suspend fun unlockRingWithPassword("
        )
        assertTrue(
            "the cloud row is read before the in-memory key is accepted",
            unlock.indexOf("pullRows(TABLE_KEYS, \"pref_key\")") <
                unlock.indexOf("ring.isUnlockedFor(account) &&")
        )
        assertTrue(
            "and a different id means this device must unwrap again",
            unlock.contains("ring.keyId() == cloudKeyId")
        )
        assertTrue(
            "an unreadable id is not treated as a change",
            unlock.contains(".takeIf { !it.isNullOrBlank() }")
        )
    }

    @Test
    fun `the adopted credential stamp stops counting when the ring changes`() {
        val gate = sync.slice(
            "if (key == PrefsPayloadBuilder.KEY_API_KEYS &&",
            "// The home order is a full-replace blob too"
        )
        assertTrue(
            "the gate compares the adopted key id with the ring's current one",
            gate.contains("apiKeysAdoptedKeyId(context)") &&
                gate.contains("secret.SyncKeyRing.keyId()")
        )
        assertTrue(
            "and a mismatch drops the adopted stamp to zero, not the local one",
            gate.contains("} else {\n                        0L\n                    }")
        )
    }

    @Test
    fun `an adoption records the key id it was sealed with`() {
        assertTrue(
            "the applier passes the ring's id with the stamp it marks",
            payload.contains("markApiKeysAdopted(") &&
                payload.contains("secret.SyncKeyRing.keyId()")
        )
        assertTrue(
            "and the stamp and the id are written together",
            prefs.contains("putLong(KEY_API_KEYS_SYNCED_AT, at)") &&
                prefs.contains("putString(KEY_API_KEYS_SYNCED_KID, keyId)")
        )
        assertTrue(
            "an absent id reads as empty, never as a match",
            prefs.contains("getString(KEY_API_KEYS_SYNCED_KID, \"\")")
        )
        assertFalse(
            "a device with no credentials of its own cannot open the gate this way",
            prefs.contains("putLong(KEY_API_KEYS_SYNCED_AT, at)\n            .putString(KEY_API_KEYS_SYNCED_KID, \"\")")
        )
    }

    private fun String.slice(startMarker: String, endMarker: String): String {
        val start = indexOf(startMarker)
        assertTrue("$startMarker is missing", start >= 0)
        val end = indexOf(endMarker, start)
        assertTrue("$endMarker must follow $startMarker", end > start)
        return substring(start, end)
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
        throw AssertionError("could not find src/main/java")
    }
}
