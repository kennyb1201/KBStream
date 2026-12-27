package com.kennyb1201.kbstream.data.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch C pure rules: draft composition, validation, cap, enable/reorder. */
class IptvSetupRulesTest {

    private fun fields(
        playlistUrl: String = "https://example.com/a.m3u",
        playlistName: String = "",
        epgUrl: String = "",
        extraPlaylistUrls: String = "",
        extraEpgUrls: String = ""
    ) = IptvSetupRules.Fields(
        playlistUrl = playlistUrl,
        playlistName = playlistName,
        epgUrl = epgUrl,
        extraPlaylistUrls = extraPlaylistUrls,
        extraEpgUrls = extraEpgUrls
    )

    @Test
    fun `valid draft applies cleanly and http-private warns`() {
        assertTrue(IptvSetupRules.validate(fields()).ok)
        val http = IptvSetupRules.validate(fields(playlistUrl = "http://example.com/a.m3u"))
        assertTrue(http.ok)
        assertTrue(http.insecure)
        val lan = IptvSetupRules.validate(fields(playlistUrl = "https://192.168.1.9/a.m3u"))
        assertTrue(lan.ok)
        assertTrue(lan.insecure)
        val localhost = IptvSetupRules.validate(fields(epgUrl = "https://localhost/g.xml"))
        assertTrue(localhost.ok)
        assertTrue(localhost.insecure)
    }

    @Test
    fun `each invalid draft names its reason`() {
        assertEquals(
            IptvSetupRules.Error.MISSING_SOURCE,
            IptvSetupRules.validate(fields(playlistUrl = "", extraPlaylistUrls = "")).error
        )
        assertEquals(
            IptvSetupRules.Error.MALFORMED_URL,
            IptvSetupRules.validate(fields(playlistUrl = "not a url")).error
        )
        assertEquals(
            IptvSetupRules.Error.MALFORMED_URL,
            IptvSetupRules.validate(fields(extraPlaylistUrls = "ftp://example.com/a.m3u")).error
        )
        assertEquals(
            IptvSetupRules.Error.DUPLICATE_SOURCE,
            IptvSetupRules.validate(
                fields(extraPlaylistUrls = "https://example.com/a.m3u|Other")
            ).error
        )
        assertEquals(
            IptvSetupRules.Error.DUPLICATE_SOURCE,
            IptvSetupRules.validate(
                fields(extraPlaylistUrls = "https://one.example/a\nhttps://one.example/a")
            ).error
        )
    }

    @Test
    fun `source cap is enforced at the named limit`() {
        assertEquals(32, IptvSetupRules.MAX_SOURCES)
        val atCap = (1..31).joinToString("\n") { "https://s$it.example/a.m3u" }
        assertTrue(IptvSetupRules.validate(fields(extraPlaylistUrls = atCap)).ok)
        val overCap = (1..32).joinToString("\n") { "https://s$it.example/a.m3u" }
        assertEquals(
            IptvSetupRules.Error.TOO_MANY_SOURCES,
            IptvSetupRules.validate(fields(extraPlaylistUrls = overCap)).error
        )
    }

    @Test
    fun `pipe-name syntax parses the same on both forms`() {
        val draft = fields(
            extraPlaylistUrls = "https://one.example/a.m3u|One\nhttps://two.example/b.m3u|Two; https://three.example/c.m3u|Three"
        )
        assertTrue(IptvSetupRules.validate(draft).ok)
        val entries = IptvSetupRules.splitEntries(draft.extraPlaylistUrls)
        assertEquals(listOf("One", "Two", "Three"), entries.map(IptvSetupRules::nameOf))
        assertEquals(
            listOf("https://one.example/a.m3u", "https://two.example/b.m3u", "https://three.example/c.m3u"),
            entries.map(IptvSetupRules::urlOf)
        )
    }

    @Test
    fun `managed Free lines stay hidden in the draft and survive composition`() {
        val applied = fields(
            extraPlaylistUrls = "https://manual.example/a.m3u|Mine\n${FreeLineup.ENTRY}",
            extraEpgUrls = "https://manual.example/g.xml|Mine\n${FreeLineup.EPG_URL}\n${FreeLineup.PLUTO_EPG_URL}"
        )
        val shown = IptvSetupRules.displayed(applied)
        assertEquals("https://manual.example/a.m3u|Mine", shown.extraPlaylistUrls)
        assertEquals("https://manual.example/g.xml|Mine", shown.extraEpgUrls)
        val edited = shown.copy(extraPlaylistUrls = shown.extraPlaylistUrls + "\nhttps://second.example/b.m3u|Second")
        val composed = IptvSetupRules.composed(applied, edited)
        assertTrue(composed.extraPlaylistUrls.contains(FreeLineup.ENTRY))
        assertTrue(composed.extraPlaylistUrls.contains("https://second.example/b.m3u|Second"))
        assertTrue(composed.extraEpgUrls.contains(FreeLineup.EPG_URL))
        assertTrue(composed.extraEpgUrls.contains(FreeLineup.PLUTO_EPG_URL))
    }

    @Test
    fun `disable removes from work but keeps configured, order applies`() {
        val raw = listOf(
            "https://one.example/a.m3u|One",
            "https://two.example/b.m3u|Two",
            "https://three.example/c.m3u|Three"
        ).joinToString("\n")
        val effective = IptvSetupRules.effectiveExtraEntries(
            raw = raw,
            disabledUrls = setOf("https://two.example/b.m3u"),
            sourceOrder = listOf("https://three.example/c.m3u", "https://one.example/a.m3u")
        )
        assertEquals(
            listOf("https://three.example/c.m3u", "https://one.example/a.m3u"),
            effective.map { it.first }
        )
        // The configured line is untouched by disabling.
        assertTrue(IptvSetupRules.splitEntries(raw).any { it.startsWith("https://two.example/b.m3u") })
        assertEquals(
            listOf("https://two.example/b.m3u", "https://one.example/a.m3u", "https://three.example/c.m3u"),
            IptvSetupRules.moveSource(
                listOf("https://one.example/a.m3u", "https://two.example/b.m3u", "https://three.example/c.m3u"),
                "https://two.example/b.m3u",
                -1
            )
        )
    }

    @Test
    fun `source rows expose enabled state and order`() {
        val rows = PlaylistSources.rows(
            playlistUrl = "https://main.example/a.m3u",
            playlistName = "Main",
            extraPlaylistUrls = "https://one.example/a.m3u|One\nhttps://two.example/b.m3u|Two",
            disabledUrls = setOf("https://one.example/a.m3u"),
            sourceOrder = listOf("https://two.example/b.m3u", "https://one.example/a.m3u")
        )
        assertEquals(listOf("Main", "Two", "One"), rows.map { it.label })
        assertTrue(rows.first { it.label == "Main" }.enabled)
        assertFalse(rows.first { it.label == "One" }.enabled)
        assertTrue(rows.first { it.label == "Two" }.enabled)
    }

    @Test
    fun `draft dirty compares manual fields only`() {
        val applied = fields(extraPlaylistUrls = "https://manual.example/a.m3u\n${FreeLineup.ENTRY}")
        val shown = IptvSetupRules.displayed(applied)
        assertFalse(IptvSetupRules.isDirty(shown, shown))
        assertTrue(IptvSetupRules.isDirty(shown, shown.copy(playlistUrl = "https://other.example/a.m3u")))
    }

    @Test
    fun `URL validation and private detection cover common shapes`() {
        assertTrue(IptvSetupRules.isValidHttpUrl("https://host.example/a.m3u"))
        assertTrue(IptvSetupRules.isValidHttpUrl("http://host/a.m3u|Name"))
        assertFalse(IptvSetupRules.isValidHttpUrl("file:///tmp/a.m3u"))
        assertTrue(IptvSetupRules.isHttpOrPrivate("http://example.com/a"))
        assertTrue(IptvSetupRules.isHttpOrPrivate("https://10.0.0.2/x"))
        assertTrue(IptvSetupRules.isHttpOrPrivate("https://172.16.0.1/x"))
        assertTrue(IptvSetupRules.isHttpOrPrivate("https://127.0.0.1/x"))
        assertTrue(IptvSetupRules.isHttpOrPrivate("https://box.local/x"))
        assertFalse(IptvSetupRules.isHttpOrPrivate("https://example.com/x"))
        assertNotNull(IptvSetupRules.validate(fields()).error ?: "ok")
        assertNull(IptvSetupRules.validate(fields()).error)
    }
}
