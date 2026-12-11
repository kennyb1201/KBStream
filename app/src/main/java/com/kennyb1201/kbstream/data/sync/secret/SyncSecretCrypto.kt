package com.kennyb1201.kbstream.data.sync.secret

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The two crypto operations F1 needs, in one place (release blocker spec
 * 2026-12-11): seal/open a SECRET pref blob under the account's data key, and
 * wrap/unwrap that data key under a password-derived key.
 *
 * Deliberately free of Android imports. Everything here is plain JDK crypto -
 * `AES/GCM/NoPadding` and `PBKDF2WithHmacSHA256` are both in the platform from
 * API 26, which is this app's floor - so the whole design is unit-tested on the
 * JVM in CI rather than argued about
 * (see SyncSecretCryptoTest).
 *
 * ## Why AES-GCM and not the Tink AEAD already in the tree
 *
 * Tink is used for the at-rest stores, where the key lives in the Android
 * KeyStore and never leaves the device. Here the key must be reproducible on a
 * SECOND device from the user's password, and the ciphertext is stored and
 * relocated by Supabase. Plain JDK AES-GCM keeps the format inspectable by
 * anyone auditing the row, and adds no keyset/Tink-types decision to a
 * payload that is read by code outside Tink's rotation model.
 *
 * ## AAD binds a ciphertext to one account and one key slot
 *
 * Without it, the operator (or a buggy sibling) could copy the `trakt_auth`
 * ciphertext into `api_keys`, or into another account's row, and the app would
 * decrypt and apply it. The AAD is `"<accountId>:<barePrefKey>"`, so a moved
 * blob fails to open instead of being adopted.
 */
internal object SyncSecretCrypto {

    const val ENVELOPE_VERSION = 1
    const val ENVELOPE_ENC = "aes-256-gcm"
    const val DEK_BYTES = 32
    const val NONCE_BYTES = 12
    const val GCM_TAG_BITS = 128
    const val SALT_BYTES = 16

    /** PBKDF2-HMAC-SHA256, 600k rounds - the F1 decision of 2026-12-11. */
    const val KDF = "pbkdf2-hmac-sha256"
    const val KDF_ITERATIONS = 600_000

    private val random = SecureRandom()

    fun newDek(): ByteArray = ByteArray(DEK_BYTES).also { random.nextBytes(it) }

    fun newSalt(): ByteArray = ByteArray(SALT_BYTES).also { random.nextBytes(it) }

    fun newNonce(): ByteArray = ByteArray(NONCE_BYTES).also { random.nextBytes(it) }

    fun newKeyId(): String =
        "k" + ByteArray(9).also { random.nextBytes(it) }.toHex()

    /**
     * `"<accountId>:<bareKey>"`, UTF-8 - the same bytes on both sides.
     *
     * [bareKey] is the pref key WITHOUT its `p:<profileId>:` scope, which the
     * caller strips with the same [com.kennyb1201.kbstream.data.sync.SyncKeys]
     * rule the pull uses. Doing it here would drag the sync package's Android
     * imports into the one module that is meant to be testable on a plain JVM.
     */
    fun keySlotAad(accountId: String, bareKey: String): ByteArray =
        "$accountId:$bareKey".toByteArray(Charsets.UTF_8)

    /**
     * True when [payload] is an envelope rather than a legacy plaintext blob.
     *
     * The marker is `enc` with our exact algorithm name plus the version: an
     * ordinary blob is a set of named fields and could only collide by
     * somebody adding a field called `enc` to it, which no builder does.
     */
    fun isEnvelope(payload: JsonObject): Boolean =
        payload["enc"]?.jsonPrimitive?.contentOrNull == ENVELOPE_ENC &&
            payload["v"]?.jsonPrimitive?.contentOrNull == ENVELOPE_VERSION.toString() &&
            payload["ct"] != null &&
            payload["nonce"] != null

    /**
     * Seals [plaintext] for [accountId] + [prefKey] under [dek].
     *
     * A fresh random nonce per write is not a nicety: GCM leaks the XOR of two
     * plaintexts under one nonce, and `sync_prefs` is rewritten on every edit
     * (a tracker's access token refreshes hourly), so reuse is the normal case
     * unless it is random per call.
     */
    fun seal(
        dek: ByteArray,
        keyId: String,
        accountId: String,
        prefKey: String,
        plaintext: JsonObject,
        nonce: ByteArray = newNonce()
    ): JsonObject {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(dek, "AES"),
            GCMParameterSpec(GCM_TAG_BITS, nonce)
        )
        cipher.updateAAD(keySlotAad(accountId, prefKey))
        val ct = cipher.doFinal(plaintext.toString().toByteArray(Charsets.UTF_8))
        return buildJsonObject {
            put("v", JsonPrimitive(ENVELOPE_VERSION))
            put("enc", JsonPrimitive(ENVELOPE_ENC))
            put("kid", JsonPrimitive(keyId))
            put("nonce", JsonPrimitive(b64(nonce)))
            put("ct", JsonPrimitive(b64(ct)))
        }
    }

    /**
     * Opens an envelope. Throws [SyncSecretOpenException] when the key is wrong,
     * the ciphertext was edited, or the AAD does not match - the caller treats
     * all three as "this row is not usable here" and never falls back to
     * treating the envelope as plaintext.
     */
    fun open(
        dek: ByteArray,
        accountId: String,
        prefKey: String,
        envelope: JsonObject
    ): JsonObject {
        return try {
            val nonce = unb64(envelope["nonce"]?.jsonPrimitive?.contentOrNull ?: "")
            val ct = unb64(envelope["ct"]?.jsonPrimitive?.contentOrNull ?: "")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(dek, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, nonce)
            )
            cipher.updateAAD(keySlotAad(accountId, prefKey))
            val plain = cipher.doFinal(ct)
            Json.parseToJsonElement(String(plain, Charsets.UTF_8)).jsonObject
        } catch (e: Exception) {
            throw SyncSecretOpenException("secret blob did not open (prefKey=$prefKey)", e)
        }
    }

    /**
     * The password -> KEK step. 600,000 iterations of PBKDF2-HMAC-SHA256 is the
     * F1 decision: Argon2id resists GPU cracking better, but no vetted Android
     * implementation is in this tree and adding a native crypto library is a
     * bigger supply-chain risk than the difference buys. The password never
     * leaves the device, so an attacker must also hold the wrapped DEK row.
     */
    fun deriveKek(
        password: String,
        salt: ByteArray,
        iterations: Int = KDF_ITERATIONS
    ): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, DEK_BYTES * 8)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec)
                .encoded
        } finally {
            // Clears the copy PBEKeySpec holds. The String above is the caller's
            // and is a String because Supabase Auth takes one; this is the copy
            // we own.
            spec.clearPassword()
        }
    }

    /**
     * The `sync_keys` row: everything a second device needs to rebuild the KEK,
     * and nothing that reveals the DEK without the password.
     */
    fun wrapDek(
        kek: ByteArray,
        accountId: String,
        keyId: String,
        dek: ByteArray,
        salt: ByteArray,
        iterations: Int = KDF_ITERATIONS,
        nonce: ByteArray = newNonce()
    ): JsonObject {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(kek, "AES"),
            GCMParameterSpec(GCM_TAG_BITS, nonce)
        )
        cipher.updateAAD(wrapAad(accountId, keyId))
        val wrapped = cipher.doFinal(dek)
        return buildJsonObject {
            put("v", JsonPrimitive(ENVELOPE_VERSION))
            put("kdf", JsonPrimitive(KDF))
            put("iter", JsonPrimitive(iterations))
            put("salt", JsonPrimitive(b64(salt)))
            put("kid", JsonPrimitive(keyId))
            put("enc", JsonPrimitive(ENVELOPE_ENC))
            put("nonce", JsonPrimitive(b64(nonce)))
            put("wdek", JsonPrimitive(b64(wrapped)))
            put("updatedAt", JsonPrimitive(System.currentTimeMillis()))
        }
    }

    /** Reverses [wrapDek]. Throws [SyncSecretOpenException] on mismatch. */
    fun unwrapDek(
        kek: ByteArray,
        accountId: String,
        row: JsonObject
    ): ByteArray {
        return try {
            val keyId = row["kid"]?.jsonPrimitive?.contentOrNull ?: ""
            val nonce = unb64(row["nonce"]?.jsonPrimitive?.contentOrNull ?: "")
            val wrapped = unb64(row["wdek"]?.jsonPrimitive?.contentOrNull ?: "")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(kek, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, nonce)
            )
            cipher.updateAAD(wrapAad(accountId, keyId))
            cipher.doFinal(wrapped)
        } catch (e: Exception) {
            throw SyncSecretOpenException("key ring did not open with this password", e)
        }
    }

    fun rowSalt(row: JsonObject): ByteArray =
        unb64(row["salt"]?.jsonPrimitive?.contentOrNull ?: "")

    fun rowIterations(row: JsonObject): Int =
        row["iter"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: KDF_ITERATIONS

    fun rowKeyId(row: JsonObject): String =
        row["kid"]?.jsonPrimitive?.contentOrNull.orEmpty()

    private fun wrapAad(accountId: String, keyId: String): ByteArray =
        "kbstream-sync-keys:$accountId:$keyId".toByteArray(Charsets.UTF_8)

    private fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun unb64(text: String): ByteArray = Base64.getDecoder().decode(text)

    private fun ByteArray.toHex(): String = joinToString("") { b -> "%02x".format(b) }
}

/** A blob that will not open: wrong key, edited ciphertext, or wrong slot. */
internal class SyncSecretOpenException(
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)
