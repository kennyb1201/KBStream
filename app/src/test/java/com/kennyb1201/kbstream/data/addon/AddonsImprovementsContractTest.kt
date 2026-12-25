package com.kennyb1201.kbstream.data.addon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Addons A–H pure-rule contracts (identity, guard, URL policy, keys). */
class AddonsImprovementsContractTest {

    @Test
    fun `manifest URL identity hashes stably and dual configs differ`() {
        val one = AddonIdentity.keyOf("https://aiostreams.example/one/manifest.json")
        val two = AddonIdentity.keyOf("https://aiostreams.example/two/manifest.json")
        assertEquals(one, AddonIdentity.keyOf(" https://aiostreams.example/one/manifest.json "))
        assertNotEquals(one, two)
        assertFalse("a hash must not expose the URL or token", one.contains("aiostreams"))
        assertTrue(AddonIdentity.isLegacyUrlKey("https://addon.example/manifest.json"))
        assertEquals(
            one,
            AddonIdentity.migrateStoredKey("https://aiostreams.example/one/manifest.json")
        )
    }

    @Test
    fun `autoplay pool migrates legacy raw URL keys and keeps them distinct`() {
        val oneUrl = "https://aiostreams.example/one/manifest.json"
        val twoUrl = "https://aiostreams.example/two/manifest.json"
        val legacy = AutoplayAddonPool.read(
            AutoplayAddonPool.MODE_CUSTOM,
            "$oneUrl\n$twoUrl"
        )
        assertEquals(2, legacy.keys.size)
        assertEquals(
            AutoplayAddonPool.encode(legacy),
            AutoplayAddonPool.encode(
                AutoplayAddonPool.read(AutoplayAddonPool.MODE_CUSTOM, legacy.keys)
            )
        )
        assertFalse(AutoplayAddonPool.encode(legacy).contains("https://"))
    }

    @Test
    fun `URL policy warns for cleartext private localhost but not public https`() {
        assertFalse(
            AddonUrlPolicy.requiresWarning("https://addon.example/manifest.json")
        )
        assertEquals(
            AddonUrlPolicy.Risk.CLEARTEXT,
            AddonUrlPolicy.riskOf("http://addon.example/manifest.json")
        )
        assertEquals(
            AddonUrlPolicy.Risk.PRIVATE_ADDRESS,
            AddonUrlPolicy.riskOf("https://192.168.1.20/manifest.json")
        )
        assertEquals(
            AddonUrlPolicy.Risk.LOCALHOST,
            AddonUrlPolicy.riskOf("https://localhost:8080/manifest.json")
        )
        assertTrue(AddonUrlPolicy.isOpenableExternal("https://example.com"))
        assertFalse(AddonUrlPolicy.isOpenableExternal("javascript:alert(1)"))
    }

    @Test
    fun `downgrade redirect is flagged only for https to http`() {
        assertTrue(
            AddonUrlPolicy.isDowngrade(
                "https://addon.example/manifest.json",
                "http://addon.example/manifest.json"
            )
        )
        assertFalse(
            AddonUrlPolicy.isDowngrade(
                "https://addon.example/manifest.json",
                "https://cdn.example/manifest.json"
            )
        )
    }

    @Test
    fun `stream declaration filters by id prefix and media type`() {
        val addon = InstalledAddon(
            manifestUrl = "https://addon.example/manifest.json",
            id = "example",
            name = "Example",
            resources = listOf("stream"),
            catalogs = emptyList(),
            types = listOf("movie"),
            idPrefixes = listOf("tt")
        )
        assertTrue(AddonStreamDeclaration.shouldQuery(addon, "movie", "tt1234567"))
        assertTrue(AddonStreamDeclaration.shouldQuery(addon, "movie", "TT1234567"))
        assertFalse(AddonStreamDeclaration.shouldQuery(addon, "series", "tt1234567"))
        assertFalse(AddonStreamDeclaration.shouldQuery(addon, "movie", "tvdb:123"))
        val legacy = addon.copy(types = emptyList(), idPrefixes = null)
        assertTrue(AddonStreamDeclaration.shouldQuery(legacy, "series", "tvdb:123"))
        val perResource = addon.copy(
            types = listOf("movie"),
            idPrefixes = listOf("tt"),
            resourceDeclarations = listOf(
                ManifestResource(
                    name = "stream",
                    types = listOf("series"),
                    idPrefixes = listOf("tvdb")
                )
            )
        )
        assertTrue(AddonStreamDeclaration.shouldQuery(perResource, "series", "tvdb:123"))
        assertFalse(AddonStreamDeclaration.shouldQuery(perResource, "movie", "tt123"))
    }

    @Test
    fun `manifest catalog tracks declared search extras`() {
        val plain = ManifestCatalog(type = "movie", id = "top", name = "Top")
        val searchable = plain.copy(
            extra = listOf(ManifestCatalogExtra(name = "search", isRequired = false))
        )
        assertFalse(plain.hasSearchExtra)
        assertTrue(searchable.hasSearchExtra)
        assertTrue(
            "required search extra still counts",
            plain.copy(
                extra = listOf(ManifestCatalogExtra(name = "search", isRequired = true))
            ).hasSearchExtra
        )
    }
}
