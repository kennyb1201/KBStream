package com.kennyb1201.kbstream.data.addon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Which page an installed add-on is configured on.
 *
 * Kenny, 2026-12-10: OPEN URL opened the manifest, and a manifest is JSON.
 * This rule is what a CONFIGURE button hangs on, so it has to be right about
 * the shapes an add-on address actually takes — the token in the path above
 * all, because a rewritten prefix opens someone else's settings page.
 */
class AddonConfigureUrlTest {

    @Test
    fun `a plain manifest yields its configure page`() {
        assertEquals(
            "https://aiostreams.example.com/configure",
            AddonConfigureUrl.forManifest("https://aiostreams.example.com/manifest.json")
        )
    }

    @Test
    fun `a token in the path is carried over untouched`() {
        // Torrentio, Comet and AIOStreams all install under a path token. Drop
        // or rewrite it and the page opens with no account behind it.
        assertEquals(
            "https://torrentio.strem.fun/abc123def/configure",
            AddonConfigureUrl.forManifest("https://torrentio.strem.fun/abc123def/manifest.json")
        )
    }

    @Test
    fun `a port survives`() {
        assertEquals(
            "http://132.226.4.9:3000/configure",
            AddonConfigureUrl.forManifest("http://132.226.4.9:3000/manifest.json")
        )
    }

    @Test
    fun `a query string is kept and a fragment is not`() {
        assertEquals(
            "https://addon.example.com/configure?token=abc",
            AddonConfigureUrl.forManifest("https://addon.example.com/manifest.json?token=abc")
        )
        assertEquals(
            "https://addon.example.com/configure",
            AddonConfigureUrl.forManifest("https://addon.example.com/manifest.json#top")
        )
    }

    @Test
    fun `a manifest without the json suffix is understood`() {
        assertEquals(
            "https://addon.example.com/configure",
            AddonConfigureUrl.forManifest("https://addon.example.com/manifest")
        )
    }

    @Test
    fun `an upper-case path is normalized`() {
        assertEquals(
            "https://addon.example.com/configure",
            AddonConfigureUrl.forManifest("https://addon.example.com/MANIFEST.JSON")
        )
    }

    @Test
    fun `an address with no manifest file has no page`() {
        // A guessed `/configure` answers 404, and a button that opens a 404 is
        // worse than no button: the viewer cannot tell whose fault it is.
        assertNull(AddonConfigureUrl.forManifest("https://addon.example.com/stream/movie/tt1.json"))
        assertNull(AddonConfigureUrl.forManifest("https://addon.example.com/"))
        assertNull(AddonConfigureUrl.forManifest("stremio://addon.example.com/manifest.json"))
        assertNull(AddonConfigureUrl.forManifest(""))
        assertNull(AddonConfigureUrl.forManifest(null))
    }

    @Test
    fun `surrounding space is ignored`() {
        assertEquals(
            "https://addon.example.com/configure",
            AddonConfigureUrl.forManifest("  https://addon.example.com/manifest.json ")
        )
    }
}
