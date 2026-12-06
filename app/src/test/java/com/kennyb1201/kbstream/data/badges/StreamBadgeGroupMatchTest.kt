package com.kennyb1201.kbstream.data.badges

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.addon.StreamBehaviorHints
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Badges agree inside a `behaviorHints.bingeGroup` (2026-12-06).
 *
 * Nuvio shipped the same rule in 1.2.0-beta.5. A bingeGroup names one release
 * across addons, but addons describe that release differently - one states the
 * quality in its title line, another only the host - so resolving each row on
 * its own text gave the same file two different badge sets, or a bare row. The
 * group's union is the release's badges; a row without a group keeps its own.
 */
class StreamBadgeGroupMatchTest {

    private val fourK = StreamBadge(name = "4K", imageURL = "https://packs/4k.png")
    private val hdr = StreamBadge(name = "HDR", imageURL = "https://packs/hdr.png")
    private val cached = StreamBadge(name = "CACHED")

    private fun stream(
        title: String,
        group: String? = null
    ): Stream = Stream(
        title = title,
        behaviorHints = group?.let { StreamBehaviorHints(bingeGroup = it) }
    )

    private fun resolve(stream: Stream): List<StreamBadge> = when (stream.title) {
        "a 4K line" -> listOf(fourK)
        "an HDR line" -> listOf(hdr)
        else -> emptyList()
    }

    @Test
    fun `one member's badge reaches the member whose own line said nothing`() {
        val streams = listOf(
            stream("a 4K line", group = "release-1"),
            stream("a plain line", group = "release-1")
        )
        val byGroup = StreamBadgeGrouping.badgesByBingeGroup(streams, ::resolve)
        assertEquals(listOf(fourK), byGroup["release-1"])
    }

    @Test
    fun `a group's badges are the union, in pack order, without duplicates`() {
        val streams = listOf(
            stream("a 4K line", group = "release-1"),
            stream("an HDR line", group = "release-1"),
            stream("a 4K line", group = "release-1")
        )
        val byGroup = StreamBadgeGrouping.badgesByBingeGroup(streams, ::resolve)
        assertEquals(listOf(fourK, hdr), byGroup["release-1"])
    }

    @Test
    fun `different groups do not pool badges`() {
        val streams = listOf(
            stream("a 4K line", group = "release-1"),
            stream("an HDR line", group = "release-2")
        )
        val byGroup = StreamBadgeGrouping.badgesByBingeGroup(streams, ::resolve)
        assertEquals(listOf(fourK), byGroup["release-1"])
        assertEquals(listOf(hdr), byGroup["release-2"])
    }

    @Test
    fun `a blank or missing group is not a group`() {
        // Addons that all omit the hint are unrelated sources; pooling their
        // badges would label every ungrouped row with every badge on the list.
        val streams = listOf(
            stream("a 4K line"),
            stream("an HDR line"),
            stream("a 4K line", group = "   ")
        )
        val byGroup = StreamBadgeGrouping.badgesByBingeGroup(streams, ::resolve)
        assertEquals(emptyMap<String, List<StreamBadge>>(), byGroup)
    }

    @Test
    fun `the group key is trimmed and case-folded`() {
        assertEquals(
            "same group",
            StreamBadgeGrouping.groupKey(stream("x", group = " Release-1 ")),
            StreamBadgeGrouping.groupKey(stream("x", group = "release-1"))
        )
    }

    @Test
    fun `a badge's identity is its art when it has any, its name otherwise`() {
        assertEquals("https://packs/hdr.png", StreamBadgeGrouping.badgeKey(hdr))
        assertEquals("cached", StreamBadgeGrouping.badgeKey(cached))
    }
}
