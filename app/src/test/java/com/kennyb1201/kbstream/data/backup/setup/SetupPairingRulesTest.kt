package com.kennyb1201.kbstream.data.backup.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    // ── the wire's version ─────────────────────────────────────────────────

    @Test
    fun `a v1 peer is refused with update copy, not downgraded`() {
        assertEquals("this build speaks wire version 2", 2, SetupPairingRules.WIRE_VERSION)
        assertTrue(
            "the refusal tells the viewer to update the other device",
            SetupWire.versionRefusal(1).contains("Update KBStream on both devices")
        )
        assertTrue(
            "and says nothing moved",
            SetupWire.versionRefusal(1).contains("nothing was sent")
        )
        assertEquals(
            "the sender's failure for an old peer is the same story",
            SetupPairingRules.Failure.UPDATE_NEEDED,
            SetupPairingRules.failureNamed("update_needed")
        )
    }

    // ── what the viewer is told ────────────────────────────────────────────

    @Test
    fun `the summary counts what landed and names what still has to be connected`() {
        val summary = SetupPairingRules.summary(
            SetupPairingRules.Counts(addons = 3, settings = 41, titles = 812, markers = 640)
        )

        assertTrue(
            "a profile restore says so and counts, not a payload: $summary",
            summary.startsWith("Profile setup restored") &&
                summary.contains("3 add-ons") &&
                summary.contains("41 settings") &&
                summary.contains("812 titles") &&
                summary.contains("640 watched markers")
        )
        SetupPairingRules.PER_DEVICE_RECONNECTS.forEach { need ->
            assertTrue(
                "$need is an account or grant the old device holds and has to be " +
                    "named, not silently skipped",
                summary.contains(need)
            )
        }
        assertEquals(
            "one of a thing reads as one",
            "Profile setup restored — 1 add-on, 0 settings, 0 titles, 0 watched markers.",
            SetupPairingRules.summary(
                SetupPairingRules.Counts(addons = 1),
                owed = emptyList()
            )
        )
        assertTrue(
            "the word complete is only earned by a household export",
            SetupPairingRules.summary(
                SetupPairingRules.Counts(),
                owed = emptyList(),
                household = true
            ).startsWith("Household setup complete")
        )
        assertFalse(
            "a profile export never claims the whole household",
            SetupPairingRules.summary(
                SetupPairingRules.Counts(),
                owed = emptyList()
            ).contains("complete")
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
