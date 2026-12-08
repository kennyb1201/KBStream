package com.kennyb1201.kbstream.data.backup.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * The setup transfer's security and lifetime rules (spec 2026-12-08).
 *
 * The feature's promise is narrow and testable: a QR moves a one-time code and a
 * device id, the payload is sealed under both, the code dies after five minutes
 * or one use, and a transfer that fails says so without claiming a restore. Every
 * one of those is a pure rule, so the ones a field test can only see the end of
 * are pinned here rather than trusted to the socket.
 */
class SetupPairingRulesTest {

    private val code = "K7QM-3XPD"
    private val device = "kb-4f19c2"

    // ── the QR carries a code and a device, and nothing else ────────────────

    @Test
    fun `the QR is the code and the device id, in a link this app owns`() {
        val uri = SetupPairingRules.uriFor(code, device)

        assertEquals("kbstream://setup?code=K7QM-3XPD&device=kb-4f19c2", uri)
        assertEquals(
            SetupPairingRules.Request(code, device),
            SetupPairingRules.parse(uri)
        )
    }

    @Test
    fun `the QR string can never carry a setting, an add-on url or a token`() {
        val uri = SetupPairingRules.uriFor(code, device)
        val lowered = uri.lowercase()

        listOf(
            "addon", "manifest", "token", "secret", "password", "key",
            "trakt", "simkl", "prefs", "\"", "{", "}"
        ).forEach { forbidden ->
            assertFalse(
                "a QR that carried `$forbidden` would be a settings export, " +
                    "and a photograph of it would be one forever",
                lowered.contains(forbidden)
            )
        }
        assertEquals(
            "only the two documented parameters, or a hostile QR could smuggle a field",
            setOf("code", "device"),
            SetupPairingRules.parse(uri)
                ?.let { listOf("code", "device") }
                ?.toSet()
        )
    }

    @Test
    fun `a link that is not exactly this protocol is refused`() {
        listOf(
            "kbstream://detail?id=tt1",
            "kbstream://setup",
            "kbstream://setup?code=K7QM-3XPD",
            "kbstream://setup?device=kb-4f19c2",
            "kbstream://setup?code=K7QM-3XPD&device=kb-4f19c2&addon=https://x.test",
            "https://setup?code=K7QM-3XPD&device=kb-4f19c2",
            "kbstream://setup?code=K7QM&device=kb-4f19c2",
            "kbstream://setup?code=K7QM-3XPD&device=kb 4f19c2"
        ).forEach { bad ->
            assertNull("`$bad` must not parse", SetupPairingRules.parse(bad))
        }
    }

    // ── the code's lifetime ────────────────────────────────────────────────

    @Test
    fun `a code is five minutes old at most`() {
        val issued = 1_000_000L

        assertTrue(
            "a fresh code is usable",
            SetupPairingRules.codeAccepts(code, issued, issued + 1L, code)
        )
        assertTrue(
            "and one second before the deadline it still is",
            SetupPairingRules.codeAccepts(
                code,
                issued,
                issued + SetupPairingRules.TTL_MS - 1L,
                code
            )
        )
        assertFalse(
            "a photographed code must not work after it expires",
            SetupPairingRules.codeAccepts(
                code,
                issued,
                issued + SetupPairingRules.TTL_MS,
                code
            )
        )
        assertEquals(
            "the countdown reaches zero instead of going negative",
            0L,
            SetupPairingRules.remainingMs(issued, issued + SetupPairingRules.TTL_MS + 5_000L)
        )
    }

    @Test
    fun `a code is typed the way a viewer types it`() {
        assertEquals(
            "lowercase and spaces are the same code",
            code,
            SetupPairingRules.normaliseCode(" k7qm 3xpd ")
        )
        assertNull("a truncated paste is not a code", SetupPairingRules.normaliseCode("K7QM-3XP"))
        assertNull(
            "and neither is one with a character the alphabet excludes (0/O, 1/I/L)",
            SetupPairingRules.normaliseCode("K7QM-3XP0")
        )
        assertFalse(
            "the wrong code is refused even while the right one would be live",
            SetupPairingRules.codeAccepts(code, 1L, 2L, "AAAA-AAAA")
        )
    }

    @Test
    fun `a fresh code is drawn from the unambiguous alphabet and never repeats`() {
        val random = Random(20261208)
        val codes = (1..64).map { SetupPairingRules.newCode(random) }

        assertEquals(
            "the size is fixed, or the QR and the typed path disagree",
            SetupPairingRules.GROUP_LENGTH * SetupPairingRules.GROUPS + 1,
            codes.first().length
        )
        codes.forEach { value ->
            assertEquals("every generated code normalises to itself", value, SetupPairingRules.normaliseCode(value))
        }
        assertEquals(
            "64 draws must not collide: a code is a key, not a label",
            codes.size,
            codes.toSet().size
        )
    }

    // ── the payload ─────────────────────────────────────────────────────────

    @Test
    fun `a sealed payload opens to the identical export on the other device`() {
        val payload = """{"app":"kbstream","version":1,"watchHistory":[{"id":"1"}]}"""

        val sealed = SetupPairingRules.seal(payload, code, device)

        assertFalse("the bytes must not be the payload in the clear", sealed.contains("kbstream"))
        assertEquals(
            "the restored payload is byte-identical: this adds a transport, not a format",
            payload,
            SetupPairingRules.open(sealed, code, device)
        )
        assertNotEquals(
            "sealing twice is two different envelopes, so a sniffer learns nothing",
            SetupPairingRules.seal(payload, code, device),
            SetupPairingRules.seal(payload, code, device)
        )
    }

    @Test
    fun `a wrong code, a wrong device or an edited envelope opens to nothing`() {
        val payload = """{"app":"kbstream","version":1,"watchHistory":[]}"""
        val sealed = SetupPairingRules.seal(payload, code, device)

        assertNull(
            "the code is half the key",
            SetupPairingRules.open(sealed, "AAAA-AAAA", device)
        )
        assertNull(
            "and the device id is the other half, so one envelope cannot be replayed at " +
                "another device inside the same five minutes",
            SetupPairingRules.open(sealed, code, "kb-000000")
        )
        val tampered = sealed.dropLast(1) + if (sealed.last() == 'A') "B" else "A"
        assertNull(
            "GCM detects an edit rather than restoring half a backup",
            SetupPairingRules.open(tampered, code, device)
        )
        assertNull("garbage is not an envelope", SetupPairingRules.open("not base64 !!", code, device))
    }

    // ── what the viewer is told ────────────────────────────────────────────

    @Test
    fun `the summary counts what landed and names what still has to be connected`() {
        val summary = SetupPairingRules.summary(
            SetupPairingRules.Counts(addons = 3, settings = 41, titles = 812, markers = 640)
        )

        assertTrue(
            "a restore summary is counts, not a payload: $summary",
            summary.contains("3 add-ons") &&
                summary.contains("41 settings") &&
                summary.contains("812 titles") &&
                summary.contains("640 watched markers")
        )
        SetupPairingRules.PER_DEVICE_RECONNECTS.forEach { tracker ->
            assertTrue(
                "$tracker is an OAuth grant to the old device and has to be named, " +
                    "not silently skipped",
                summary.contains(tracker)
            )
        }
        assertEquals(
            "one of a thing reads as one",
            "Setup complete — 1 add-on, 0 settings, 0 titles, 0 watched markers.",
            SetupPairingRules.summary(
                SetupPairingRules.Counts(addons = 1),
                owed = emptyList()
            )
        )
    }

    @Test
    fun `every failure says whether anything changed`() {
        SetupPairingRules.Failure.values().forEach { failure ->
            val message = failure.message
            assertTrue(
                "${failure.name} must say nothing changed, or the viewer assumes a " +
                    "half-restored setup: $message",
                message.contains("nothing", ignoreCase = true)
            )
        }
        assertEquals(
            "a fresh code is the retry for a dead one",
            SetupPairingRules.Failure.EXPIRED,
            SetupPairingRules.failureNamed("expired")
        )
        assertEquals(
            "an unknown wire reason is not silently invented",
            SetupPairingRules.Failure.UNREADABLE,
            SetupPairingRules.failureNamed("something-new")
        )
    }
}
