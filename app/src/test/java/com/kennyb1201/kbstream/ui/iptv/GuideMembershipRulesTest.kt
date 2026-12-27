package com.kennyb1201.kbstream.ui.iptv

import com.kennyb1201.kbstream.data.iptv.EpgMatchType
import com.kennyb1201.kbstream.data.iptv.IptvChannel
import com.kennyb1201.kbstream.data.iptv.IptvChannelWithEpg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch C6: manager universe truth and membership pruning. */
class GuideMembershipRulesTest {

    private fun channel(id: String, group: String?) = IptvChannelWithEpg(
        channel = IptvChannel(
            id = id,
            name = id,
            displayName = id,
            streamUrl = "https://example.com/$id",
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
        epgMatchType = EpgMatchType.NO_MATCH,
        now = null,
        next = null,
        upcoming = emptyList()
    )

    @Test
    fun `stale favorites, hidden groups and recents prune to the playlist`() {
        assertEquals(
            setOf("a", "b"),
            GuideMembershipRules.pruneKeys(setOf("a", "b", "ghost"), setOf("a", "b", "c"))
        )
        assertEquals(
            setOf("Sports"),
            GuideMembershipRules.pruneGroupLabels(
                setOf("Sports", "Removed"),
                listOf(" News ", "Sports")
            )
        )
        assertEquals(
            listOf("b", "a"),
            GuideMembershipRules.pruneList(listOf("b", "ghost", "a", "b"), setOf("a", "b"))
        )
    }

    @Test
    fun `per-group counts only count painted channels`() {
        val counts = GuideMembershipRules.groupChannelCounts(
            listOf(
                channel("1", "Sports"),
                channel("2", "Sports"),
                channel("3", " News "),
                channel("4", null)
            )
        )
        assertEquals(2, counts["Sports"])
        assertEquals(1, counts["News"])
        assertTrue(counts["Removed"] == null)
    }

    @Test
    fun `manager rows carry counts and keep playlist encounter order`() {
        val rows = buildGroupManagerRows(
            labels = listOf("News", "Sports", "All", "News"),
            hiddenGroups = setOf("Sports"),
            savedOrder = emptyList(),
            groupCounts = mapOf("News" to 3, "Sports" to 2, "All" to 1)
        )
        assertEquals(listOf("News", "Sports", "All"), rows.map { it.label })
        assertEquals(3, rows.first { it.label == "News" }.channelCount)
        assertEquals(2, rows.first { it.label == "Sports" }.channelCount)
        assertEquals(1, rows.first { it.label == "All" }.channelCount)
        assertTrue(rows.first { it.label == "All" }.reorderable.not())
    }
}
