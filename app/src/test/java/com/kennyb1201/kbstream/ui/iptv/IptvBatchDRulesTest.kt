package com.kennyb1201.kbstream.ui.iptv

import com.kennyb1201.kbstream.data.iptv.IptvChannel
import com.kennyb1201.kbstream.data.iptv.IptvChannelWithEpg
import com.kennyb1201.kbstream.data.iptv.IptvGroupIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch D3/D4 pure rules: manager filters, group identity and Ungrouped. */
class IptvBatchDRulesTest {

    private fun channel(id: String, group: String?): IptvChannelWithEpg = IptvChannelWithEpg(
        channel = IptvChannel(
            id = id,
            name = id,
            displayName = id,
            streamUrl = "https://example.test/$id",
            groupTitle = group,
            logoUrl = null,
            tvgId = null,
            tvgName = null,
            tvgChno = null,
            catchup = null,
            catchupDays = null,
            catchupSource = null,
            providerChannelId = null
        ),
        epgChannel = null,
        now = null,
        next = null
    )

    @Test
    fun `Sports and SPORTS are one chip and hiding it hides both`() {
        val channels = listOf(
            channel("1", "Sports"),
            channel("2", "SPORTS"),
            channel("3", "  Sports  "),
            channel("4", "News"),
            channel("5", ""),
            channel("6", null)
        )
        val grouped = buildGuideGroupMembership(
            channels = channels,
            favorites = emptySet(),
            recentChannelKeys = emptyList(),
            channelKey = { it.channel.id }
        )
        assertEquals(
            listOf(GRID_GROUP_ALL, GRID_GROUP_FAVORITES, GRID_GROUP_RECENT, "Sports", "News", GRID_GROUP_UNGROUPED),
            grouped.keys.toList()
        )
        assertEquals(listOf("1", "2", "3"), grouped.getValue("Sports").map { it.channel.id })
        assertEquals(listOf("5", "6"), grouped.getValue(GRID_GROUP_UNGROUPED).map { it.channel.id })

        val hidden = IptvGroupIdentity.canonicalSet(listOf("sports"))
        assertTrue(
            channels.filter { IptvGroupIdentity.identity(it.channel.groupTitle) !in hidden }
                .map { it.channel.id } == listOf("4", "5", "6")
        )
        assertEquals(
            listOf("Sports", "Ungrouped"),
            playlistGroupLabelsWithUngrouped(listOf("Sports", "SPORTS", "  sports ", "", null))
        )
    }

    @Test
    fun `Ungrouped hides and reorders like any playlist group`() {
        val labels = listOf("Sports", "News", "Ungrouped")
        val rows = buildGroupManagerRows(
            labels = labels,
            hiddenGroups = IptvGroupIdentity.canonicalSet(listOf("Ungrouped")),
            savedOrder = listOf("Ungrouped", "News", "Sports"),
            groupCounts = mapOf("Ungrouped" to 2, "sports" to 3)
        )
        assertEquals(listOf("Ungrouped", "News", "Sports"), rows.map { it.label })
        assertTrue(rows.all { it.reorderable })
        assertEquals(2, rows.first { it.label == "Ungrouped" }.channelCount)
        assertEquals(3, rows.first { it.label == "Sports" }.channelCount)
        assertTrue(isHideableGroupLabel("Ungrouped", labels))
        assertEquals(
            listOf("News", "Ungrouped", "Sports"),
            applyGroupOrder(labels, listOf("News", "Ungrouped", "Sports"))
        )
        assertEquals(
            listOf("Ungrouped", "Sports"),
            pruneGroupOrder(listOf("Ungrouped", "Gone", "Sports"), labels)
        )
        assertEquals(
            "Channels",
            guideGroupDisplayLabel(" UNGROUPED ", "All", "Recent", "Favorites", "Channels")
        )
    }

    @Test
    fun `manager search narrows rows and keeps painted order`() {
        val rows = buildGroupManagerRows(
            labels = listOf("Sports HD", "News", "Sports SD", "Docs"),
            hiddenGroups = emptySet(),
            savedOrder = listOf("Sports SD", "News", "Sports HD", "Docs")
        )
        assertEquals(
            listOf("Sports SD", "Sports HD"),
            filterGroupManagerRows(rows, " sports ").map { it.label }
        )
        assertEquals(
            listOf("Docs"),
            filterGroupManagerRows(rows, "localised") {
                if (it == "Docs") "Localised Docs" else it
            }.map { it.label }
        )
        assertEquals(rows, filterGroupManagerRows(rows, "   "))

        val channels = listOf(
            channel("1", "Sports"),
            channel("2", "News").copy(channel = channel("2", "News").channel.copy(tvgChno = "7.1")),
            channel("3", "Movies")
        )
        assertEquals(
            listOf("2"),
            filterManagerItems(
                channels,
                "7.1",
                { it.channel.displayName },
                { it.channel.groupTitle },
                { it.channel.tvgChno }
            ).map { it.channel.id }
        )
        assertEquals(
            listOf("1"),
            filterManagerItems(channels, "sports", { it.channel.groupTitle })
                .map { it.channel.id }
        )
        assertEquals(
            listOf("2"),
            filterManagerItems(channels, "news", { it.channel.displayName })
                .map { it.channel.id }
        )
    }
}
