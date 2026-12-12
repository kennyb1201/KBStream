package com.kennyb1201.kbstream.domain.streamengine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The addon half of the debrid tier.
 *
 * The set is the whole signal: an entry in it promotes an addon's links on the
 * claim that a debrid service will serve them, and the ranker cannot check that
 * claim itself. So the two things worth pinning are that the keys are spelled
 * the way the ranker compares them, and that the list stays small enough to
 * verify - every entry is a promise about an addon's links.
 */
class DebridAddonsTest {

    @Test
    fun `the set the ranker is handed is already normalized`() {
        assertEquals(
            "a raw id in the set would never match the normalized addon name the" +
                " resolve path carries",
            DebridAddons.KNOWN_DEBRID_ADDON_IDS
                .mapTo(mutableSetOf()) { SourceAddonPreference.normalize(it) },
            DebridAddons.normalizedIds()
        )
        assertTrue("aiostreams", "aiostreams" in DebridAddons.normalizedIds())
        assertTrue(
            "an empty key is never in the set: that is the ranker's \"no addon" +
                " known\" spelling, and it would match every entry with no addon",
            "" !in DebridAddons.normalizedIds()
        )
    }

    @Test
    fun `every spelling of a known addon reaches the same key`() {
        for (spelling in listOf("AIOStreams", "aiostreams", "AIO-Streams", "aiostreams ")) {
            assertTrue(
                "\"$spelling\" must key to the known addon",
                SourceAddonPreference.normalize(spelling) in DebridAddons.normalizedIds()
            )
        }
        // The debrid-first searchers beside AIOStreams, under the manifest
        // spelling and a punctuated one the normalizer has to absorb.
        for (spelling in listOf("Comet", "comet", "MediaFusion", "media-fusion", "PeerFlix", "Jackettio")) {
            assertTrue(
                "\"$spelling\" must key to a known debrid addon",
                SourceAddonPreference.normalize(spelling) in DebridAddons.normalizedIds()
            )
        }
    }

    @Test
    fun `an addon that hands back resolved links is not listed`() {
        // Torrentio-style addons name the service in the URL they return, so the
        // host rule already covers them. Listing them would add a second, weaker
        // answer to a question the link settles on its own.
        assertTrue("torrentio" !in DebridAddons.normalizedIds())
        assertTrue(
            "a decorated display name does not match, which falls back to" +
                " today's behaviour rather than promoting unverifiable links",
            SourceAddonPreference.normalize("AIOStreams | ElfHosted") !in
                DebridAddons.normalizedIds()
        )
    }

    // ── the outstanding-wait question (spec F2, 2026-12-10) ────────────────

    @Test
    fun `a decorated or renamed debrid add-on is still debrid-capable`() {
        // The exact-name rule stays for the ranker; this broader one only decides
        // whether a press keeps listening, so the cost of a false positive is a
        // longer wait, never a wrong pick.
        for (identity in listOf(
            "AIOStreams",
            "AIOStreams | ElfHosted",
            "aiostreams-elfhosted",
            "AIOStreams v2",
            "Comet | Self-hosted",
            "media-fusion",
            "PeerFlix"
        )) {
            assertTrue(
                "\"$identity\" must keep the press listening for the debrid row",
                DebridAddons.isDebridCapable(identity)
            )
        }
    }

    @Test
    fun `a rename does not lose the family the manifest still declares`() {
        assertTrue(
            "the custom name is decoration; the manifest name is the evidence",
            DebridAddons.isDebridCapable("aiostreams", "AIOStreams", "My Streams")
        )
        assertTrue(
            "and a renamed-only install is still debrid-capable",
            DebridAddons.isDebridCapable(null, null, "AIOStreams | ElfHosted")
        )
    }

    @Test
    fun `the AIOSInstant feeder beside AIOStreams is named, not invisible`() {
        // The reported install runs AIOSInstant next to AIOStreams. It matched
        // no family word, so its rows read as plain HTTP even when the hash was
        // proven cached, and the wait never counted it (6918, R2/R6).
        assertTrue(DebridAddons.isDebridCapable("AIOSInstant"))
        assertTrue(DebridAddons.isDebridCapable("AIOS Instant"))
        assertTrue(DebridAddons.isDebridCapable("aios-instant"))
        assertTrue(
            "and the AIOStreams family still matches on its own spelling",
            DebridAddons.isDebridCapable("aiostreams")
        )
    }

    @Test
    fun `a non-debrid stream add-on does not keep the press listening`() {
        for (identity in listOf("HDHub", "Penguplay", "FlixStreams", "Torrentio", "", "   ")) {
            assertTrue(
                "\"$identity\" is not debrid-capable: it would hold the HTTP fast start " +
                    "for a row it can never serve",
                !DebridAddons.isDebridCapable(identity)
            )
        }
        assertTrue("no name at all settles nothing", !DebridAddons.isDebridCapable(null, null, null))
    }

    @Test
    fun `the list is deliberate`() {
        // An addon goes in only when it is VERIFIED debrid-first: a wrong entry
        // promotes links that may not resolve at all, which is worse than the
        // mis-ordering it was meant to fix.
        assertEquals(
            setOf("aiostreams", "comet", "mediafusion", "peerflix", "jackettio"),
            DebridAddons.KNOWN_DEBRID_ADDON_IDS
        )
    }

    @Test
    fun `the report word names the family, never a plain http for a hash row`() {
        // 6918 F5/R6: a hash row only plays through the viewer's TorBox, so
        // calling its add-on `http` described a helper the row never uses.
        assertEquals("aiostreams", DebridAddons.familyWord("AIOStreams | ElfHosted"))
        assertEquals("aios-instant", DebridAddons.familyWord("AIOSInstant"))
        assertEquals("comet", DebridAddons.familyWord("Comet"))
        assertEquals("debrid-family", DebridAddons.familyWord("MediaFusion"))
        assertEquals("http", DebridAddons.familyWord("HDHub"))
        assertEquals("unknown", DebridAddons.familyWord(null))
        assertEquals("unknown", DebridAddons.familyWord("  "))
    }
}
