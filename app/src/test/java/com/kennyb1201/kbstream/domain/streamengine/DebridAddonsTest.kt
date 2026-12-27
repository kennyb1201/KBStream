package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.AddonIdentity
import com.kennyb1201.kbstream.data.addon.InstalledAddon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SourcePicker Batch D4: debrid capability is URL identity plus an explicit
 * declaration, never a display-name prefix.
 */
class DebridAddonsTest {

    private val aioManifest = "https://aiostreams.elfhosted.com/manifest.json"
    private val aioKey = AddonIdentity.keyOf(aioManifest)

    private fun installed(
        manifestUrl: String,
        name: String,
        capabilities: List<String> = emptyList()
    ) = InstalledAddon(
        manifestUrl = manifestUrl,
        id = "test",
        name = name,
        resources = emptyList(),
        catalogs = emptyList(),
        capabilities = capabilities
    )

    @Test
    fun `the legacy report list stays deliberate`() {
        assertEquals(
            setOf("aiostreams", "comet", "mediafusion", "peerflix", "jackettio"),
            DebridAddons.KNOWN_DEBRID_ADDON_IDS
        )
    }

    @Test
    fun `verified hosted URLs are exact, not name prefixes`() {
        assertTrue(DebridAddons.isVerifiedDebridUrl(aioManifest))
        assertTrue(DebridAddons.isVerifiedDebridUrl("https://comet.elfhosted.com/manifest.json"))
        assertTrue(DebridAddons.isVerifiedDebridUrl("https://aiostreams.viren070.me/manifest.json"))
        assertFalse(DebridAddons.isVerifiedDebridUrl("https://aiostreams.example/manifest.json"))
        assertFalse(DebridAddons.isVerifiedDebridUrl("https://faketorbox.example/manifest.json"))
        assertFalse(DebridAddons.isVerifiedDebridUrl("AIOStreams | ElfHosted"))
        assertFalse(DebridAddons.isVerifiedDebridUrl(null))
    }

    @Test
    fun `a display name never makes an add-on debrid capable`() {
        for (spoof in listOf(
            "AIOStreams",
            "aiostreams",
            "AIO-Streams",
            "Comet",
            "AIOStreamsInstant",
            "AIOSInstant",
            "MediaFusion",
            "PeerFlix"
        )) {
            assertFalse(
                "\"$spoof\" is only a display name and cannot buy the debrid tier",
                DebridAddons.isDebridCapable(spoof)
            )
        }
        assertFalse(DebridAddons.isDebridCapable(null, null, null))
    }

    @Test
    fun `a manifest URL or capability declaration is proof`() {
        assertTrue(DebridAddons.isDebridCapable(aioManifest))
        assertTrue(DebridAddons.declaresDebrid(listOf("debrid")))
        assertTrue(DebridAddons.isDebridCapable("debrid"))
        assertNotNull(DebridAddons.identityOf(aioManifest))
        assertEquals(aioKey, DebridAddons.identityOf(aioManifest))
    }

    @Test
    fun `an installed addon is keyed by URL identity plus declaration`() {
        val verified = installed(aioManifest, "My Streams")
        assertTrue(DebridAddons.isDebridAddon(verified))
        assertEquals(aioKey, DebridAddons.identityOf(verified))

        val declared = installed(
            manifestUrl = "https://selfhosted.example/manifest.json",
            name = "Self Hosted",
            capabilities = listOf(DebridAddons.CAPABILITY_DEBRID)
        )
        assertTrue(DebridAddons.isDebridAddon(declared))
        assertEquals(
            AddonIdentity.keyOf("https://selfhosted.example/manifest.json"),
            DebridAddons.identityOf(declared)
        )

        val spoof = installed(
            manifestUrl = "https://aiostreams.example/manifest.json",
            name = "AIOStreams | ElfHosted"
        )
        assertFalse(DebridAddons.isDebridAddon(spoof))
        assertNull(DebridAddons.identityOf(spoof))
    }

    @Test
    fun `declaredKeys collects only verified installs`() {
        val verified = installed(aioManifest, "AIOStreams")
        val declared = installed(
            "https://selfhosted.example/manifest.json",
            "Self",
            listOf(DebridAddons.CAPABILITY_DEBRID)
        )
        val spoof = installed("https://aiostreams.example/manifest.json", "AIOStreams Spoof")

        assertEquals(
            setOf(aioKey, AddonIdentity.keyOf("https://selfhosted.example/manifest.json")),
            DebridAddons.declaredKeys(listOf(verified, declared, spoof))
        )
    }

    @Test
    fun `normalizedIds carries URL identities, not names`() {
        assertTrue(aioKey in DebridAddons.normalizedIds())
        assertFalse("aiostreams" in DebridAddons.normalizedIds())
        assertFalse("" in DebridAddons.normalizedIds())
        assertEquals(aioKey, DebridAddons.servedIds(true).firstOrNull { it == aioKey })
        assertTrue(DebridAddons.servedIds(false).isEmpty())
    }

    @Test
    fun `the report word is vocabulary only and never a tier`() {
        assertEquals("aiostreams", DebridAddons.familyWord(aioManifest))
        assertEquals("comet", DebridAddons.familyWord("https://comet.elfhosted.com/manifest.json"))
        assertEquals("http", DebridAddons.familyWord("AIOStreams | ElfHosted"))
        assertEquals("http", DebridAddons.familyWord("HDHub"))
        assertEquals("unknown", DebridAddons.familyWord(null))
        assertEquals("unknown", DebridAddons.familyWord("  "))
    }
}
