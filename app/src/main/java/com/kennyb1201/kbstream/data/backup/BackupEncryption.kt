package com.kennyb1201.kbstream.data.backup

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * The passphrase-sealed backup file (release blocker spec 2026-12-11, F4).
 *
 * A plaintext backup is a password file: add-on manifest URLs embed config
 * passwords (AIOStreams-style URLs carry them in the path), and the file also
 * holds the viewer's whole history. Export is therefore encrypted by default:
 * AES-256-GCM under PBKDF2-HMAC-SHA256 with 600k rounds and a 16-byte random
 * salt. The file is three lines -
 *
 * ```
 * KBSTREAM-BACKUP 2
 * <Base64 header: kdf, iterations, salt, iv>
 * <Base64 ciphertext>
 * ```
 *
 * - and the first two lines are the GCM AAD, so an edited header (a weakened
 * KDF, a swapped salt or IV) fails to open instead of decrypting something
 * else.
 *
 * Plaintext import stays supported: an older `.json` backup starts with `{`
 * and is handed straight to [BackupDocument]. Plaintext EXPORT now needs an
 * explicit choice, and that choice is made in the UI, not here.
 */
internal object BackupEncryption {

    const val MAGIC = "KBSTREAM-BACKUP"
    const val VERSION = 2
    const val KDF = "PBKDF2WithHmacSHA256"
    const val ITERATIONS = 600_000

    /**
     * A crafted header must not be able to make restore spin for minutes.
     * Restore accepts the legacy 600k and the older 100k envelope, and refuses
     * anything above this ceiling before running the KDF.
     */
    const val MAX_ITERATIONS = 1_000_000

    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128

    /** The passphrase this importer was given did not open the file. */
    class WrongPassphrase :
        Exception("That passphrase did not open this backup. Nothing was changed.")

    /** The envelope is not a backup this build can read. */
    class Malformed(message: String) : Exception(message)

    /** Whether [text] is an encrypted backup (rather than a legacy JSON one). */
    fun isEncrypted(text: String): Boolean =
        text.trimStart().startsWith(MAGIC)

    /** Seals [plaintext] into the three-line file under [passphrase]. */
    fun encrypt(plaintext: String, passphrase: String): String {
        if (passphrase.isBlank()) throw IllegalArgumentException("A passphrase is required")
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        val header = org.json.JSONObject().apply {
            put("kdf", KDF)
            put("iterations", ITERATIONS)
            put("salt", Base64.getEncoder().encodeToString(salt))
            put("iv", Base64.getEncoder().encodeToString(iv))
        }.toString()
        val headerLine = Base64.getEncoder().encodeToString(header.toByteArray(Charsets.UTF_8))
        val magic = "$MAGIC $VERSION"
        val aad = "$magic\n$headerLine".toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            key(passphrase, salt),
            GCMParameterSpec(TAG_BITS, iv)
        )
        cipher.updateAAD(aad)
        val body = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return "$magic\n$headerLine\n${Base64.getEncoder().encodeToString(body)}\n"
    }

    /**
     * Opens an encrypted backup, or names why not.
     *
     * A wrong passphrase and an edited file both fail the GCM tag; the caller
     * treats both as "nothing changed" and lets the viewer retry.
     */
    fun decrypt(text: String, passphrase: String): String {
        val lines = text.trim().lines()
        if (lines.size < 3 || !lines[0].trim().startsWith(MAGIC)) {
            throw Malformed("This is not a KBStream backup file")
        }
        val magic = lines[0].trim()
        val headerLine = lines[1].trim()
        val bodyLine = lines.drop(2).joinToString("").trim()
        val header = runCatching {
            org.json.JSONObject(String(Base64.getDecoder().decode(headerLine), Charsets.UTF_8))
        }.getOrElse { throw Malformed("This backup's header is unreadable") }
        val salt = runCatching { Base64.getDecoder().decode(header.optString("salt")) }
            .getOrElse { throw Malformed("This backup's header is unreadable") }
        val iv = runCatching { Base64.getDecoder().decode(header.optString("iv")) }
            .getOrElse { throw Malformed("This backup's header is unreadable") }
        if (salt.size != SALT_BYTES || iv.size != IV_BYTES) {
            throw Malformed("This backup's header is unreadable")
        }
        if (!header.has("iterations")) {
            throw Malformed("This backup's header is unreadable")
        }
        val iterations = header.optInt("iterations", -1)
        if (iterations < 100_000 || iterations > MAX_ITERATIONS) {
            throw Malformed("This backup's header is unreadable")
        }
        val body = runCatching { Base64.getDecoder().decode(bodyLine) }
            .getOrElse { throw Malformed("This backup's body is unreadable") }
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                key(passphrase, salt, iterations),
                GCMParameterSpec(TAG_BITS, iv)
            )
            cipher.updateAAD("$magic\n$headerLine".toByteArray(Charsets.UTF_8))
            String(cipher.doFinal(body), Charsets.UTF_8)
        } catch (_: Exception) {
            throw WrongPassphrase()
        }
    }

    private fun key(
        passphrase: String,
        salt: ByteArray,
        iterations: Int = ITERATIONS
    ): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_BITS)
        val bytes = SecretKeyFactory.getInstance(KDF).generateSecret(spec).encoded
        return SecretKeySpec(bytes, "AES")
    }
}
