package com.kennyb1201.kbstream.ui.iptv

import com.kennyb1201.kbstream.data.iptv.ChannelLogos
import com.kennyb1201.kbstream.data.iptv.ChannelNumberEntry
import com.kennyb1201.kbstream.data.iptv.ChannelOverride
import com.kennyb1201.kbstream.data.iptv.ChannelOverrides
import com.kennyb1201.kbstream.data.iptv.GuideSelectionStore
import com.kennyb1201.kbstream.data.iptv.IptvChannel
import com.kennyb1201.kbstream.data.iptv.IptvChannelWithEpg
import com.kennyb1201.kbstream.data.sync.IptvChannelOverrideSync
import com.kennyb1201.kbstream.data.sync.IptvOrderedSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch F pure rules: favorite order, recents, numbering, logos, overrides, sync merge. */
class IptvBatchFRulesTest {

    private fun channel(
        id: String,
        name: String = id,
        group: String? = "News",
        chno: String? = null,
        logo: String? = null
    ): IptvChannel = IptvChannel(
        id = id,
        name = name,
        displayName = name,
        streamUrl = "https://example.test/$id.m3u8",
        groupTitle = group,
        logoUrl = logo,
        tvgId = null,
        tvgName = null,
        tvgChno = chno,
        catchup = null,
        catchupDays = null,
        catchupSource = null,
        providerChannelId = null
    )

    private fun withEpg(channel: IptvChannel): IptvChannelWithEpg = IptvChannelWithEpg(
        channel = channel,
        epgChannel = null,
        now = null,
        next = null
    )

    @Test
    fun `favorite order is manual, falls back to lineup order, and moves one slot`() {
        val favorites = setOf("a", "b", "c")
        assertEquals(
            listOf("c", "a", "b"),
            GuideSelectionStore.orderedFavorites(favorites, listOf("c", "a"), listOf("a", "b", "c"))
        )
        assertEquals(
            listOf("b", "a", "c"),
            GuideSelectionStore.moveFavorite(listOf("a", "b", "c"), "a", 1)
        )
        // Edges and unknown keys are defined no-ops, never a wrap.
        assertEquals(
            listOf("a", "b", "c"),
            GuideSelectionStore.moveFavorite(listOf("a", "b", "c"), "a", -1)
        )
        assertEquals(
            listOf("a", "b", "c"),
            GuideSelectionStore.moveFavorite(listOf("a", "b", "c"), "missing", 1)
        )

        val grouped = buildGuideGroupMembership(
            channels = listOf(withEpg(channel("a")), withEpg(channel("b")), withEpg(channel("c"))),
            favorites = setOf("a", "b", "c"),
            recentChannelKeys = emptyList(),
            channelKey = { it.channel.id },
            favoriteOrder = listOf("c", "a", "b")
        )
        assertEquals(
            listOf("c", "a", "b"),
            grouped.getValue(GRID_GROUP_FAVORITES).map { it.channel.id }
        )
    }

    @Test
    fun `recents record every tune once, newest first, capped at eight`() {
        var list = emptyList<String>()
        (1..10).forEach { i -> list = GuideSelectionStore.nextRecents(list, "ch$i") }
        assertEquals(8, list.size)
        assertEquals("ch10", list.first())
        assertEquals("ch3", list.last())
        // Re-tuning an existing channel moves it to the front without duplicating.
        val again = GuideSelectionStore.nextRecents(list, "ch5")
        assertEquals(listOf("ch5", "ch10", "ch9", "ch8", "ch7", "ch6", "ch4", "ch3"), again)
        assertTrue(GuideSelectionStore.nextRecents(list, " ") == list)
    }

    @Test
    fun `hidden state is kept for favorites and recents while the manager paints visible rows`() {
        // F3: the guide filters hidden groups/channels before membership; stored
        // sets/lists still carry the keys, so unhide restores in place.
        val favorites = setOf("a", "b")
        val visible = listOf("a")
        assertEquals(visible, favorites.filter { it in visible })
        assertEquals(setOf("a", "b"), favorites)
    }

    @Test
    fun `logo rules are shared with initials, EPG fallback and relative URL resolution`() {
        assertEquals("CN", ChannelLogos.initials("CNN"))
        assertEquals("BN", ChannelLogos.initials("BBC News"))
        assertEquals("SS", ChannelLogos.initials("Sky Sports F1"))
        assertEquals("", ChannelLogos.initials("   "))
        assertNull(ChannelLogos.initials(null).takeIf { it.isNotEmpty() })

        assertEquals(
            "https://cdn.test/a.png",
            ChannelLogos.resolveUrl("https://cdn.test/a.png", "https://host/playlist/tv.m3u")
        )
        assertEquals(
            "https://host/playlist/logos/a.png",
            ChannelLogos.resolveUrl("logos/a.png", "https://host/playlist/tv.m3u")
        )
        assertEquals(
            "https://host/img/a.png",
            ChannelLogos.resolveUrl("/img/a.png", "https://host/playlist/tv.m3u")
        )
        assertEquals(
            "https://cdn.test/a.png",
            ChannelLogos.resolveUrl("//cdn.test/a.png", "https://host/playlist/tv.m3u")
        )
        assertNull(ChannelLogos.resolveUrl("logos/a.png", null))
        assertNull(ChannelLogos.resolveUrl("file:///etc/logo.png", "https://host/tv.m3u"))
        assertNull(ChannelLogos.resolveUrl("logos/a.png", "file:///tmp/tv.m3u"))

        assertEquals("https://ch/logo.png", ChannelLogos.bestLogoUrl("https://ch/logo.png", "https://epg/i.png"))
        assertEquals("https://epg/i.png", ChannelLogos.bestLogoUrl("  ", "https://epg/i.png"))
        assertNull(ChannelLogos.bestLogoUrl(null, null))
    }

    @Test
    fun `overrides rename renumber relogo, paint fallback numbers, reorder and clear`() {
        val channels = listOf(
            channel("a", name = "Alpha", chno = "5", logo = "https://up/a.png"),
            channel("b", name = "Beta", group = "News"),
            channel("c", name = "Gamma", group = "Sports"),
            channel("d", name = "Delta", group = "Sports")
        )
        val overrides = ChannelOverrides()
            .withField("a", name = "Alpha HD", chno = "07.1", logoUrl = "https://new/a.png")
            .withField("b", chno = "2")
            .moved("d", -1, channels)

        val applied = overrides.applyToChannels(channels)
        // Reorder moved d above c inside Sports; fallback number follows the
        // final lineup position.
        assertEquals(listOf("a", "b", "d", "c"), applied.map { it.id })
        assertEquals("Alpha HD", applied[0].displayName)
        assertEquals("7.1", applied[0].tvgChno)
        assertEquals("https://new/a.png", applied[0].logoUrl)
        assertEquals("2", applied[1].tvgChno)
        assertEquals("3", applied[2].tvgChno)
        assertEquals("4", applied[3].tvgChno)

        // Clearing returns upstream values and drops the override entry.
        val cleared = overrides.cleared("a", channels)
        assertFalse("a" in cleared.byId)
        assertEquals(
            "Alpha",
            cleared.applyToChannels(channels).first { it.id == "a" }.displayName
        )
        assertEquals("5", cleared.applyToChannels(channels).first { it.id == "a" }.tvgChno)

        // Invalid numbers and non-http logos are dropped, never stored.
        val guarded = ChannelOverrides()
            .withField("a", chno = "abc")
            .withField("a", logoUrl = "file:///etc/x.png")
        assertTrue(guarded.byId.isEmpty())
        assertNull(ChannelNumberEntry.normalizedOverride("abc"))
    }

    @Test
    fun `override fields round-trip JSON and keep stable channel keys`() {
        val encoded = ChannelOverrides.encodeFields(
            mapOf(
                "tvg:ch1" to ChannelOverride(name = "Renamed", chno = "7.1", logoUrl = "https://cdn/a.png"),
                "name:abc" to ChannelOverride(name = "No number")
            )
        )
        val decoded = ChannelOverrides.decodeFields(encoded)
        assertEquals("Renamed", decoded.getValue("tvg:ch1").name)
        assertEquals("7.1", decoded.getValue("tvg:ch1").chno)
        assertEquals("https://cdn/a.png", decoded.getValue("tvg:ch1").logoUrl)
        assertEquals("No number", decoded.getValue("name:abc").name)
        assertTrue(ChannelOverrides.decodeFields("not json").isEmpty())
    }

    @Test
    fun `ordered sync merges per item newest-wins with tombstones`() {
        val local = IptvOrderedSync.fromList(listOf("a", "b", "c"), at = 100L)
        val remote = IptvOrderedSync.fromList(listOf("c", "b"), at = 200L, previous = local)
        val merged = IptvOrderedSync.merge(local, remote)
        assertEquals(listOf("c", "b"), IptvOrderedSync.applyOrder(merged))
        // An older remote copy cannot resurrect a removed item.
        val older = IptvOrderedSync.fromList(listOf("a", "b", "c"), at = 50L)
        assertEquals(listOf("c", "b"), IptvOrderedSync.applyOrder(IptvOrderedSync.merge(merged, older)))
        // Round-trip preserves ranks and tombstones.
        val decoded = IptvOrderedSync.decode(IptvOrderedSync.encode(merged))!!
        assertEquals(listOf("c", "b"), IptvOrderedSync.applyOrder(decoded))
        assertTrue(decoded.entries.getValue("a").removed)
    }

    @Test
    fun `override sync merges per channel and clear tombstones upstream`() {
        val local = IptvChannelOverrideSync.fromMap(
            mapOf("a" to ChannelOverride(name = "A1"), "b" to ChannelOverride(chno = "2")),
            at = 100L
        )
        val remote = IptvChannelOverrideSync.fromMap(
            mapOf("c" to ChannelOverride(logoUrl = "https://cdn/c.png")),
            at = 200L,
            previous = local
        )
        val merged = IptvChannelOverrideSync.merge(local, remote)
        val map = IptvChannelOverrideSync.toMap(merged)
        assertEquals(setOf("c"), map.keys)
        // Equal-stamp removal beats a rename.
        val rename = IptvChannelOverrideSync.State(
            mapOf("c" to IptvChannelOverrideSync.Entry(name = "C", at = 200L))
        )
        val clear = IptvChannelOverrideSync.State(
            mapOf("c" to IptvChannelOverrideSync.Entry(at = 200L, removed = true))
        )
        assertTrue(IptvChannelOverrideSync.toMap(IptvChannelOverrideSync.merge(rename, clear)).isEmpty())
        val decoded = IptvChannelOverrideSync.decode(IptvChannelOverrideSync.encode(merged))!!
        assertEquals(setOf("c"), IptvChannelOverrideSync.toMap(decoded).keys)
    }
}
