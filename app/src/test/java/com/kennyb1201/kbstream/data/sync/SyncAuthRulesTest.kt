package com.kennyb1201.kbstream.data.sync

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure rules for Google / OTP / TV pairing sign-in (spec 2026-12-16). */
class SyncAuthRulesTest {

    @Test
    fun `post-auth gate picks create unlock done or keep locked`() {
        assertEquals(
            SyncAuthRules.GateDecision.PROMPT_CREATE,
            SyncAuthRules.gateDecision(hasKeyRow = false, ringUnlocked = false)
        )
        assertEquals(
            SyncAuthRules.GateDecision.PROMPT_UNLOCK,
            SyncAuthRules.gateDecision(hasKeyRow = true, ringUnlocked = false)
        )
        assertEquals(
            SyncAuthRules.GateDecision.DONE,
            SyncAuthRules.gateDecision(hasKeyRow = true, ringUnlocked = true)
        )
        assertEquals(
            SyncAuthRules.GateDecision.DONE,
            SyncAuthRules.gateDecision(hasKeyRow = null, ringUnlocked = true)
        )
        assertEquals(
            SyncAuthRules.GateDecision.KEEP_LOCKED,
            SyncAuthRules.gateDecision(hasKeyRow = null, ringUnlocked = false)
        )
    }

    @Test
    fun `nonce hashed to google and raw kept for supabase`() {
        val nonce = SyncAuthRules.newNonce(Random(7))
        assertTrue(nonce.raw.isNotBlank())
        assertEquals(64, nonce.hashedHex.length)
        assertEquals(SyncAuthRules.sha256Hex(nonce.raw), nonce.hashedHex)
        assertNotEquals(nonce.raw, nonce.hashedHex)
        assertFalse("nonce is hex, not a token-looking string", nonce.raw.contains("."))
    }

    @Test
    fun `blank google config hides every google surface`() {
        assertFalse(SyncAuthRules.googleConfigured(""))
        assertFalse(SyncAuthRules.googleConfigured("   "))
        assertFalse(SyncAuthRules.googleConfigured(null))
        assertTrue(SyncAuthRules.googleConfigured("123.apps.googleusercontent.com"))
        assertFalse(
            SyncAuthRules.tvPairingConfigured(
                webClientId = "123.apps.googleusercontent.com",
                pairingFlag = false,
                supabaseConfigured = true
            )
        )
        assertFalse(
            SyncAuthRules.tvPairingConfigured(
                webClientId = "",
                pairingFlag = true,
                supabaseConfigured = true
            )
        )
        assertTrue(
            SyncAuthRules.tvPairingConfigured(
                webClientId = "123.apps.googleusercontent.com",
                pairingFlag = true,
                supabaseConfigured = true
            )
        )
    }

    @Test
    fun `pairing code is eight unambiguous characters and normalises`() {
        repeat(20) { seed ->
            val code = SyncAuthRules.newPairingCode(Random(seed))
            assertEquals(9, code.length)
            assertEquals('-', code[4])
            val raw = code.replace("-", "")
            assertEquals(8, raw.length)
            assertTrue(raw.all { it in SyncAuthRules.PAIR_ALPHABET })
            assertFalse(raw.any { it in "01ILO" })
            assertEquals(code, SyncAuthRules.normalizePairingCode(" ${raw.lowercase()} "))
        }
        assertNull(SyncAuthRules.normalizePairingCode("0000-0000"))
        assertNull(SyncAuthRules.normalizePairingCode("ABC"))
    }

    @Test
    fun `pairing link round trips and expires at five minutes`() {
        val code = SyncAuthRules.newPairingCode(Random(3))
        val uri = SyncAuthRules.pairingUri(code)
        assertEquals("kbstream://pair?code=$code", uri)
        assertEquals(code, SyncAuthRules.parsePairingLink(uri))
        assertNull(SyncAuthRules.parsePairingLink("kbstream://setup?code=$code"))
        val start = 1_000L
        assertFalse(SyncAuthRules.pairingExpired(start, start + SyncAuthRules.PAIR_TTL_MS - 1))
        assertTrue(SyncAuthRules.pairingExpired(start, start + SyncAuthRules.PAIR_TTL_MS))
        assertEquals(0L, SyncAuthRules.pairingRemainingMs(start, start + SyncAuthRules.PAIR_TTL_MS))
    }

    @Test
    fun `pairing secret is 256 bits and hashes to sha256 hex`() {
        val secret = SyncAuthRules.newPairingSecret(Random(11))
        assertEquals(64, secret.length)
        val hash = SyncAuthRules.pairingSecretHash(secret)
        assertEquals(64, hash.length)
        assertEquals(SyncAuthRules.sha256Hex(secret), hash)
        assertNotEquals(secret, hash)
    }

    @Test
    fun `otp code must be six digits and cooldown is sixty seconds`() {
        assertEquals("123456", SyncAuthRules.normalizeOtpCode(" 123 456 "))
        assertNull(SyncAuthRules.normalizeOtpCode("12345"))
        assertNull(SyncAuthRules.normalizeOtpCode("12345a"))
        assertEquals(60_000L, SyncAuthRules.otpCooldownRemainingMs(1_000L, 1_000L))
        assertEquals(0L, SyncAuthRules.otpCooldownRemainingMs(1_000L, 61_000L))
        assertEquals(0L, SyncAuthRules.otpCooldownRemainingMs(null, 1_000L))
    }

    @Test
    fun `identity summary maps linked methods and link word`() {
        val passwordOnly = SyncAuthRules.identitySummary(listOf("email"), null)
        assertTrue(passwordOnly.hasPassword)
        assertFalse(passwordOnly.hasGoogle)
        assertEquals(
            SyncAuthRules.Link.NONE,
            SyncAuthRules.linkWord(SyncAuthRules.Method.EMAIL, passwordOnly, false)
        )
        val googleOnly = SyncAuthRules.identitySummary(listOf("google"), "me@example.com")
        assertFalse(googleOnly.hasPassword)
        assertTrue(googleOnly.hasGoogle)
        assertEquals("me@example.com", googleOnly.googleEmail)
        val both = SyncAuthRules.identitySummary(
            listOf("email", "google"),
            "me@example.com"
        )
        assertEquals(
            SyncAuthRules.Link.AUTO,
            SyncAuthRules.linkWord(SyncAuthRules.Method.GOOGLE, both, false)
        )
        assertEquals(
            SyncAuthRules.Link.MANUAL,
            SyncAuthRules.linkWord(SyncAuthRules.Method.EMAIL, both, true)
        )
    }

    @Test
    fun `fresh google account with a previous account raises the notice heuristic`() {
        val now = 1_000_000L
        assertTrue(
            SyncAuthRules.shouldNoticeEmptyAccount(
                method = SyncAuthRules.Method.GOOGLE,
                createdAtMs = now - 1_000L,
                nowMs = now,
                previousAccountId = "old",
                currentAccountId = "new",
                hasKeyRow = false
            )
        )
        assertFalse(
            "same account is not a new-account notice",
            SyncAuthRules.shouldNoticeEmptyAccount(
                SyncAuthRules.Method.GOOGLE, now - 1_000L, now, "same", "same", false
            )
        )
        assertFalse(
            "a key row means the account is not empty",
            SyncAuthRules.shouldNoticeEmptyAccount(
                SyncAuthRules.Method.GOOGLE, now - 1_000L, now, "old", "new", true
            )
        )
        assertFalse(
            "only a fresh created_at uses the created-a-new copy",
            SyncAuthRules.shouldNoticeEmptyAccount(
                SyncAuthRules.Method.GOOGLE, now - 3_600_000L, now, "old", "new", false
            )
        )
        assertFalse(
            "email sign-in never shows the Google notice",
            SyncAuthRules.shouldNoticeEmptyAccount(
                SyncAuthRules.Method.EMAIL, now - 1_000L, now, "old", "new", false
            )
        )
    }

    @Test
    fun `provider disabled maps to plain copy and diagnostics carry words only`() {
        assertEquals(
            SyncAuthRules.PROVIDER_DISABLED_COPY,
            SyncAuthRules.googleSignInErrorCopy("Provider is not enabled: validation_failed")
        )
        assertEquals(
            SyncAuthRules.GOOGLE_NO_ACCOUNT_COPY,
            SyncAuthRules.googleSignInErrorCopy("No credentials available")
        )
        assertFalse(
            SyncAuthRules.googleSignInErrorCopy("raw token eyJhbGciOi").contains("eyJhbGciOi")
        )
        assertEquals(
            "auth method=google ring=locked link=auto",
            SyncAuthRules.authLine(
                SyncAuthRules.Method.GOOGLE,
                "locked",
                SyncAuthRules.Link.AUTO
            )
        )
        assertEquals(
            "auth method=pairing ring=created link=none",
            SyncAuthRules.authLine(
                SyncAuthRules.Method.PAIRING,
                "created",
                SyncAuthRules.Link.NONE
            )
        )
    }
}
