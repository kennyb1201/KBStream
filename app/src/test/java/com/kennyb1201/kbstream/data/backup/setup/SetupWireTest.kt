package com.kennyb1201.kbstream.data.backup.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The v2 handshake's rules (release blocker spec 2026-12-11, F1).
 *
 * These are the properties a field test can only see the end of: the code never
 * appears on the wire, both ends prove knowledge of it, the payload key comes
 * from the ephemeral ECDH secret, and a changed nonce or public key changes the
 * fingerprint.
 */
class SetupWireTest {

    private val code = "K7QM-3XPD"
    private val device = "kb-4f19c2"

    private data class Handshake(
        val transcript: ByteArray,
        val codeKey: ByteArray,
        val receiverKey: java.security.KeyPair,
        val senderKey: java.security.KeyPair
    )

    private fun handshake(): Handshake {
        val receiverKey = SetupWire.newKeyPair()
        val senderKey = SetupWire.newKeyPair()
        val transcript = SetupWire.transcript(
            deviceId = device,
            nonceReceiver = SetupWire.newNonce(),
            nonceSender = SetupWire.newNonce(),
            publicReceiver = SetupWire.publicKeyText(receiverKey.public),
            publicSender = SetupWire.publicKeyText(senderKey.public)
        )
        return Handshake(
            transcript = transcript,
            codeKey = SetupWire.codeKey(code, device),
            receiverKey = receiverKey,
            senderKey = senderKey
        )
    }

    @Test
    fun `a captured handshake contains no code`() {
        val hs = handshake()
        val hello = SetupWire.receiverHello(
            device,
            "nonce-r",
            SetupWire.publicKeyText(hs.receiverKey.public),
            "TCL TV"
        )
        val reply = SetupWire.senderHello(
            "nonce-s",
            SetupWire.publicKeyText(hs.senderKey.public),
            "Pixel",
            SetupWire.proof(hs.codeKey, hs.transcript)
        )
        val captured = hello + "\n" + reply + "\n" +
            SetupWire.receiverProof(SetupWire.proof(hs.codeKey, hs.transcript))

        assertFalse("no K7QM, in any casing", captured.uppercase().contains("K7QM"))
        assertFalse("no dashed code either", captured.contains("3XPD"))
    }

    @Test
    fun `both ends prove the code, and a wrong code proves nothing`() {
        val hs = handshake()
        val correct = SetupWire.proof(hs.codeKey, hs.transcript)
        assertTrue(SetupWire.matches(correct, correct))

        val wrongKey = SetupWire.codeKey("AAAA-AAAA", device)
        assertFalse(
            "a guessed code cannot produce the sender's proof",
            SetupWire.matches(correct, SetupWire.proof(wrongKey, hs.transcript))
        )
        assertFalse(
            "and a proof with a trailing edit is not the proof",
            SetupWire.matches(correct, correct.dropLast(1) + "A")
        )
        assertFalse(
            "an absent proof never matches",
            SetupWire.matches(correct, null)
        )
    }

    @Test
    fun `a changed nonce or public key changes the transcript and the fingerprint`() {
        val hs = handshake()
        val fingerprint = SetupWire.fingerprint(hs.transcript)
        assertEquals("six characters on both screens", 6, fingerprint.length)
        assertTrue("all digits, so it is read aloud unambiguously", fingerprint.all { it.isDigit() })

        val other = SetupWire.transcript(
            deviceId = device,
            nonceReceiver = "different",
            nonceSender = "different",
            publicReceiver = SetupWire.publicKeyText(hs.receiverKey.public),
            publicSender = SetupWire.publicKeyText(hs.senderKey.public)
        )
        assertNotEquals(
            "a swapped key or nonce must not show the same fingerprint",
            fingerprint,
            SetupWire.fingerprint(other)
        )
        assertNotEquals(
            "and neither proof matches the edited transcript",
            SetupWire.proof(hs.codeKey, hs.transcript),
            SetupWire.proof(hs.codeKey, other)
        )
    }

    @Test
    fun `the ECDH secret agrees, and the payload key is not the code key`() {
        val hs = handshake()
        val secretReceiver = SetupWire.sharedSecret(hs.receiverKey.private, hs.senderKey.public)
        val secretSender = SetupWire.sharedSecret(hs.senderKey.private, hs.receiverKey.public)
        assertNotNull(secretReceiver)
        assertNotNull(secretSender)
        assertEquals(secretReceiver!!.toList(), secretSender!!.toList())

        val key = SetupWire.sessionKey(secretReceiver, hs.transcript)
        val payload = """{"app":"kbstream","version":2,"watchHistory":[]}"""
        val sealed = SetupWire.seal(payload, key)
        assertFalse("the sealed bytes are not the payload", sealed.contains("kbstream"))
        assertEquals(payload, SetupWire.open(sealed, key))
        assertNull(
            "a captured body does not open under the code's own key",
            SetupWire.open(
                sealed,
                javax.crypto.spec.SecretKeySpec(hs.codeKey, "AES")
            )
        )

        val tampered = sealed.dropLast(1) + if (sealed.last() == 'A') "B" else "A"
        assertNull("GCM detects the edit", SetupWire.open(tampered, key))
        assertNull("garbage is not an envelope", SetupWire.open("not base64 !!", key))
    }

    @Test
    fun `the line parsers accept this version and name the others`() {
        val receiverHello = SetupWire.receiverHello(device, "n1", "pk1", "TCL_TV")
        val parsed = SetupWire.parse(receiverHello, expectReceiverHello = true)
        assertTrue(parsed is SetupWire.Line.ReceiverHello)
        parsed as SetupWire.Line.ReceiverHello
        assertEquals(device, parsed.deviceId)
        assertEquals("TCL_TV", parsed.name)

        assertTrue(
            "a v1 header is identified as the wrong version, not as garbage",
            SetupWire.parse("KBSTREAM-SETUP 1 K7QM-3XPD kb-4f19c2 120", false)
                is SetupWire.Line.WrongVersion
        )
        assertTrue(
            "and a foreign line is invalid",
            SetupWire.parse("GET / HTTP/1.1", false) is SetupWire.Line.Invalid
        )
        assertTrue(
            "an over-long name cannot smuggle a second line",
            SetupWire.parse("KBSTREAM-SETUP 2 a b c d e", true) is SetupWire.Line.Invalid
        )
    }

    @Test
    fun `an ephemeral key pair round-trips through wire text`() {
        val pair = SetupWire.newKeyPair()
        val text = SetupWire.publicKeyText(pair.public)
        assertNotNull(SetupWire.parsePublicKey(text))
        assertNull("garbage is not a key", SetupWire.parsePublicKey("not a key"))
    }
}
