package com.kennyb1201.kbstream.data.sync.secret

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * F1's crypto, on the JVM (release blocker spec 2026-12-11).
 *
 * Every assertion here is one the spec names: round-trip, AAD mismatch, a
 * tampered ciphertext, nonce uniqueness across writes, and a wrapped key that
 * only opens under the password that wrapped it. None of it needs a device,
 * which is why the crypto module has no Android imports.
 */
class SyncSecretCryptoTest {

    private val account = "9f1c-account"

    private fun payload(vararg pairs: Pair<String, String>): JsonObject = buildJsonObject {
        pairs.forEach { (k, v) -> put(k, v) }
    }

    private val trakt = payload(
        "access_token" to "tok-live-123",
        "refresh_token" to "ref-live-456",
        "updatedAt" to "1700000000000"
    )

    @Test
    fun `a sealed blob opens back to the same payload`() {
        val dek = SyncSecretCrypto.newDek()
        val sealed = SyncSecretCrypto.seal(dek, "k1", account, "trakt_auth", trakt)

        assertTrue(SyncSecretCrypto.isEnvelope(sealed))
        assertFalse(sealed.toString().contains("tok-live-123"))

        val opened = SyncSecretCrypto.open(dek, account, "trakt_auth", sealed)
        assertEquals(trakt, opened)
    }

    @Test
    fun `the same blob sealed twice carries a different nonce and ciphertext`() {
        val dek = SyncSecretCrypto.newDek()
        val a = SyncSecretCrypto.seal(dek, "k1", account, "trakt_auth", trakt)
        val b = SyncSecretCrypto.seal(dek, "k1", account, "trakt_auth", trakt)

        // GCM under one nonce leaks the XOR of two plaintexts, and this table is
        // rewritten on every token refresh - so this is the invariant, not a
        // detail.
        assertNotEquals(a["nonce"], b["nonce"])
        assertNotEquals(a["ct"], b["ct"])
    }

    @Test
    fun `a blob moved to another key slot does not open`() {
        val dek = SyncSecretCrypto.newDek()
        val sealed = SyncSecretCrypto.seal(dek, "k1", account, "trakt_auth", trakt)

        // AAD binds the account and the pref_key: the operator (or a bug) cannot
        // replay a tracker session into api_keys and have it adopted.
        assertOpenFails { SyncSecretCrypto.open(dek, account, "api_keys", sealed) }
    }

    @Test
    fun `a blob moved to another account does not open`() {
        val dek = SyncSecretCrypto.newDek()
        val sealed = SyncSecretCrypto.seal(dek, "k1", account, "trakt_auth", trakt)

        assertOpenFails { SyncSecretCrypto.open(dek, "other-account", "trakt_auth", sealed) }
    }

    @Test
    fun `an edited ciphertext fails instead of returning partial data`() {
        val dek = SyncSecretCrypto.newDek()
        val sealed = SyncSecretCrypto.seal(dek, "k1", account, "trakt_auth", trakt)
        val tampered = JsonObject(
            sealed.toMutableMap().apply {
                val ct = (sealed["ct"] as JsonPrimitive).content
                put("ct", JsonPrimitive(ct + "AA"))
            }
        )

        assertOpenFails { SyncSecretCrypto.open(dek, account, "trakt_auth", tampered) }
    }

    @Test
    fun `the wrapped data key only opens under the password that wrapped it`() {
        val dek = SyncSecretCrypto.newDek()
        val salt = SyncSecretCrypto.newSalt()
        val kek = SyncSecretCrypto.deriveKek("correct horse", salt)
        val row = SyncSecretCrypto.wrapDek(kek, account, "k1", dek, salt)

        assertEquals("k1", SyncSecretCrypto.rowKeyId(row))
        assertEquals(SyncSecretCrypto.KDF_ITERATIONS, SyncSecretCrypto.rowIterations(row))
        assertTrue(
            SyncSecretCrypto.unwrapDek(kek, account, row).contentEquals(dek)
        )

        // A wrong password derives a different KEK; the GCM tag refuses it.
        val wrong = SyncSecretCrypto.deriveKek("wrong horse", SyncSecretCrypto.rowSalt(row))
        assertOpenFails { SyncSecretCrypto.unwrapDek(wrong, account, row) }
    }

    @Test
    fun `a wrapped key moved to another account does not open`() {
        val salt = SyncSecretCrypto.newSalt()
        val kek = SyncSecretCrypto.deriveKek("correct horse", salt)
        val row = SyncSecretCrypto.wrapDek(kek, account, "k1", SyncSecretCrypto.newDek(), salt)

        assertOpenFails { SyncSecretCrypto.unwrapDek(kek, "other-account", row) }
    }

    @Test
    fun `key ids and salts are not constant across accounts`() {
        val a = SyncSecretCrypto.newKeyId()
        val b = SyncSecretCrypto.newKeyId()
        assertNotEquals(a, b)
        assertNotEquals(
            SyncSecretCrypto.newSalt().toList(),
            SyncSecretCrypto.newSalt().toList()
        )
    }

    @Test
    fun `a plain blob is not mistaken for an envelope`() {
        assertFalse(SyncSecretCrypto.isEnvelope(trakt))
        assertFalse(
            SyncSecretCrypto.isEnvelope(payload("enc" to "aes-256-gcm", "ct" to "x"))
        )
    }

    private fun assertOpenFails(block: () -> Unit) {
        try {
            block()
            fail("expected the blob to refuse to open")
        } catch (e: SyncSecretOpenException) {
            // The expected shape: a named failure, never partial data.
        }
    }
}
