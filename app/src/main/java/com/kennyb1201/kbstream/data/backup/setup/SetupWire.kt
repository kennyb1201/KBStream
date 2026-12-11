package com.kennyb1201.kbstream.data.backup.setup

import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * The setup transfer's wire, version 2 (spec 2026-12-11, F1).
 *
 * Version 1 put the one-time code in the header of every connection:
 * `KBSTREAM-SETUP 1 <code> <device> <bytes>`. A passive sniffer on the
 * household Wi-Fi read the code straight off the wire and could then derive
 * the payload key offline - the PBKDF2 rounds are no defence when the code is
 * the plaintext. This version never sends the code. It proves knowledge of it
 * instead, and it seals the payload under a key that the code never touches:
 *
 *  1. the new device (the host) sends a hello with a fresh nonce and an
 *     ephemeral P-256 public key;
 *  2. the set-up device answers with its own nonce and key, plus
 *     `HMAC-SHA256(K_code, transcript)` - K_code is the same PBKDF2 derivation
 *     the old format used, and the transcript binds the version, the device
 *     id and all four values;
 *  3. the host verifies that proof, then proves itself the same way, and only
 *     after the sender has verified THAT proof does the payload travel;
 *  4. the payload is sealed AES-256-GCM under
 *     `HKDF-SHA256(ECDH(ephemeral keys), transcript)`. The ECDH secret is
 *     ephemeral, so a captured transfer stays unreadable even if the code is
 *     later guessed.
 *
 * What a sniffer gets is two public keys, two nonces and two proofs. Each
 * offline guess at the code costs a full PBKDF2 run, which the failed-proof
 * counter and the five-minute expiry bound.
 *
 * All of it is plain JVM: `KeyPairGenerator`, `KeyAgreement` and `Mac` are in
 * the Android platform, so this adds no dependency and no hand-written curve
 * arithmetic. Kept out of the socket so a JVM test can pin the bytes.
 */
internal object SetupWire {

    /** The version this build speaks. A v1 hello is refused, never downgraded. */
    const val VERSION = 2

    /** The first token of every line, the same word the file always used. */
    const val HELLO = "KBSTREAM-SETUP"

    /** No line in this protocol is longer than this; longer is a refusal. */
    const val MAX_LINE = 4 * 1024

    /** How many failed proofs a session tolerates before the code is burned. */
    const val MAX_PROOF_FAILURES = 5

    private const val CURVE = "secp256r1"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val KEY_BITS = 256

    /** PBKDF2 rounds for K_code - unchanged from v1, so a code costs the same to guess. */
    private const val CODE_ITERATIONS = 60_000

    /** A fresh nonce: 16 random bytes, so two handshakes never share one. */
    fun newNonce(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return Base64.getEncoder().encodeToString(bytes)
    }

    /** A fresh ephemeral key pair on P-256. */
    fun newKeyPair(): KeyPair {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(java.security.spec.ECGenParameterSpec(CURVE))
        return generator.generateKeyPair()
    }

    /** The public key as wire text (X.509, Base64). */
    fun publicKeyText(key: java.security.PublicKey): String =
        Base64.getEncoder().encodeToString(key.encoded)

    /** A peer's public key, or null when the text is not a P-256 key. */
    fun parsePublicKey(text: String): java.security.PublicKey? = runCatching {
        KeyFactory.getInstance("EC")
            .generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(text.trim())))
    }.getOrNull()

    /** The ECDH shared secret, exactly as the two ephemeral keys agree on it. */
    fun sharedSecret(privateKey: java.security.PrivateKey, peer: java.security.PublicKey): ByteArray? =
        runCatching {
            val agreement = KeyAgreement.getInstance("ECDH")
            agreement.init(privateKey)
            agreement.doPhase(peer, true)
            agreement.generateSecret()
        }.getOrNull()

    /**
     * The bytes both ends bind their proofs to.
     *
     * Every field a peer could vary is in here - the version, which device is
     * being set up, both nonces and both public keys - so a replayed hello, a
     * swapped key or a confused session changes the transcript and both proofs
     * stop matching.
     */
    fun transcript(
        deviceId: String,
        nonceReceiver: String,
        nonceSender: String,
        publicReceiver: String,
        publicSender: String
    ): ByteArray = buildString {
        append(HELLO).append('\n')
        append(VERSION).append('\n')
        append(deviceId.trim()).append('\n')
        append(nonceReceiver.trim()).append('\n')
        append(nonceSender.trim()).append('\n')
        append(publicReceiver.trim()).append('\n')
        append(publicSender.trim()).append('\n')
    }.toByteArray(Charsets.UTF_8)

    /** K_code: the code's own key, used only to prove knowledge of the code. */
    fun codeKey(code: String, deviceId: String): ByteArray {
        val normalised = SetupPairingRules.normaliseCode(code) ?: code.trim().uppercase()
        val salt = MessageDigest.getInstance("SHA-256").digest(
            "kbstream-setup:$normalised:${deviceId.trim()}".toByteArray(Charsets.UTF_8)
        )
        val spec = PBEKeySpec(normalised.toCharArray(), salt, CODE_ITERATIONS, KEY_BITS)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec)
            .encoded
    }

    /** `HMAC-SHA256(key, transcript)`, Base64, so one line carries it. */
    fun proof(key: ByteArray, transcript: ByteArray): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return Base64.getEncoder().encodeToString(mac.doFinal(transcript))
    }

    /** Length-independent compare, so a peer cannot learn a proof byte by byte. */
    fun matches(expected: String, given: String?): Boolean {
        val a = expected.trim().toByteArray(Charsets.UTF_8)
        val b = given?.trim()?.toByteArray(Charsets.UTF_8) ?: return false
        if (a.size != b.size) return false
        var diff = 0
        a.indices.forEach { index -> diff = diff or (a[index].toInt() xor b[index].toInt()) }
        return diff == 0
    }

    /**
     * The six characters both screens show.
     *
     * The first six both-sides digits of `SHA-256(transcript)`, so the two
     * people comparing screens are comparing the same ephemeral keys and
     * nonces - which is what makes the approval meaningful: a spoofed
     * advertiser cannot produce the real TV's fingerprint.
     */
    fun fingerprint(transcript: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(transcript)
        val value = ((digest[0].toInt() and 0xff) shl 24) or
            ((digest[1].toInt() and 0xff) shl 16) or
            ((digest[2].toInt() and 0xff) shl 8) or
            (digest[3].toInt() and 0xff)
        return "%06d".format((value.toLong() and 0x7fffffffL) % 1_000_000L)
    }

    /**
     * HKDF-SHA256(secret, transcript) -> AES-256 key.
     *
     * A plain extract-then-expand: the ECDH secret is the input key material,
     * the transcript is the info string, and 32 bytes come out. No dependency,
     * and the payload key never depends on the code.
     */
    fun sessionKey(secret: ByteArray, transcript: ByteArray): SecretKeySpec {
        val extract = Mac.getInstance("HmacSHA256").apply {
            init(SecretKeySpec(ByteArray(32), "HmacSHA256"))
        }
        val prk = extract.doFinal(secret)
        val expand = Mac.getInstance("HmacSHA256").apply {
            init(SecretKeySpec(prk, "HmacSHA256"))
        }
        expand.update(transcript)
        expand.update(1.toByte())
        return SecretKeySpec(expand.doFinal(), "AES")
    }

    /** Seals [payload] under [key]; the random IV rides in front of the ciphertext. */
    fun seal(payload: String, key: SecretKeySpec): String {
        val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        val body = cipher.doFinal(payload.toByteArray(Charsets.UTF_8))
        val envelope = ByteArray(iv.size + body.size)
        iv.copyInto(envelope, 0)
        body.copyInto(envelope, iv.size)
        return Base64.getEncoder().encodeToString(envelope)
    }

    /** The payload [sealed], or null when the key is wrong or the envelope was edited. */
    fun open(sealed: String, key: SecretKeySpec): String? = runCatching {
        val envelope = Base64.getDecoder().decode(sealed.trim())
        if (envelope.size <= IV_BYTES) return null
        val iv = envelope.copyOfRange(0, IV_BYTES)
        val body = envelope.copyOfRange(IV_BYTES, envelope.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        String(cipher.doFinal(body), Charsets.UTF_8)
    }.getOrNull()

    // ── the lines ──────────────────────────────────────────────────────────

    /** The line the new device speaks first: its id, nonce, key and label. */
    fun receiverHello(deviceId: String, nonce: String, publicKey: String, name: String): String =
        "$HELLO $VERSION ${line(deviceId)} ${line(nonce)} ${line(publicKey)} ${line(name)}"

    /** The set-up device's answer: its nonce, key, label and proof of the code. */
    fun senderHello(nonce: String, publicKey: String, name: String, proof: String): String =
        "$HELLO $VERSION ${line(nonce)} ${line(publicKey)} ${line(name)} ${line(proof)}"

    /** The host's proof back, after it has verified the sender's. */
    fun receiverProof(proof: String): String = "$HELLO $VERSION PROOF ${line(proof)}"

    /** The frame that starts a sealed payload. */
    fun payloadHeader(bytes: Int): String = "$HELLO $VERSION PAYLOAD $bytes"

    /** The copy for a v1 peer: it must update, and nothing moved. */
    fun versionRefusal(peerVersion: Int?): String =
        "The other device speaks setup version ${peerVersion ?: "1"} and this build " +
            "needs version $VERSION. Update KBStream on both devices, then show a " +
            "fresh code - nothing was sent."

    /** What a parsed line is. */
    sealed class Line {
        /** The new device's hello, as the sender reads it. */
        data class ReceiverHello(
            val deviceId: String,
            val nonce: String,
            val publicKey: String,
            val name: String
        ) : Line()

        /** The set-up device's answer, as the host reads it. */
        data class SenderHello(
            val nonce: String,
            val publicKey: String,
            val name: String,
            val proof: String
        ) : Line()

        data class Proof(val proof: String) : Line()
        data class Payload(val bytes: Int) : Line()

        /** Not this protocol, or a shape this version does not use. */
        data object Invalid : Line()

        /** A hello of another version; the caller refuses with [versionRefusal]. */
        data class WrongVersion(val version: Int) : Line()
    }

    /**
     * Reads the first line of a connection.
     *
     * @param expectReceiverHello true on the sender (it reads the host's first
     *   line), false on the host (it wrote that line and reads the answer).
     */
    fun parse(line: String?, expectReceiverHello: Boolean): Line {
        val text = line?.trim().orEmpty()
        if (text.isEmpty() || text.length > MAX_LINE) return Line.Invalid
        val parts = text.split(' ')
        if (parts.size < 2 || parts[0] != HELLO) return Line.Invalid
        val version = parts[1].toIntOrNull() ?: return Line.Invalid
        if (version != VERSION) return Line.WrongVersion(version)
        if (expectReceiverHello) {
            if (parts.size != 6) return Line.Invalid
            return Line.ReceiverHello(
                deviceId = parts[2],
                nonce = parts[3],
                publicKey = parts[4],
                name = parts[5]
            )
        }
        return when (parts.getOrNull(2)) {
            "PROOF" -> {
                if (parts.size != 4) Line.Invalid else Line.Proof(parts[3])
            }
            "PAYLOAD" -> {
                val bytes = parts.getOrNull(3)?.toIntOrNull() ?: return Line.Invalid
                if (parts.size != 4 || bytes <= 0) Line.Invalid else Line.Payload(bytes)
            }
            else -> {
                if (parts.size != 6) return Line.Invalid
                Line.SenderHello(
                    nonce = parts[2],
                    publicKey = parts[3],
                    name = parts[4],
                    proof = parts[5]
                )
            }
        }
    }

    /** No field of a line may contain a space or a newline; encode the odd ones. */
    private fun line(value: String): String =
        value.trim().replace(' ', '_').replace('\n', '_').replace('\r', '_')
}
