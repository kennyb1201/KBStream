package com.kennyb1201.kbstream.ui.streams

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.badges.StreamBadge
import com.kennyb1201.kbstream.data.debrid.TorBoxCachedBadges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** SourcePicker Batch F pure list algebra: filters, cap counts, derived chips and marks. */
class SourcePickerBatchFTest {

    private val uhd = Stream(
        name = "Movie.2160p.WEB-DL",
        title = "4K HDR 12.5 GB",
        url = "https://one.example/uhd",
        addonName = "AIOStreams",
        addonNames = listOf("AIOStreams", "Comet"),
        sourceKey = "aio|hash|0|url|#0",
        badges = listOf(StreamBadge(TorBoxCachedBadges.BADGE_NAME, proven = true))
    )
    private val hd = Stream(
        name = "Movie.720p.WEB-DL",
        title = "HD 500 MB",
        url = "https://two.example/hd",
        addonName = "Comet",
        sourceKey = "comet|hash|1|url|#0"
    )
    private val sd = Stream(
        name = "Movie.480p.WEB-DL",
        title = "SD 250 MB",
        url = "https://three.example/sd",
        addonName = "Torrentio",
        sourceKey = "torrentio|hash|2|url|#0"
    )
    private val streams = listOf(uhd, hd, sd)

    @Test
    fun `filters narrow to named subsets and clearing restores ranked order`() {
        val preferred = "en"
        assertEquals(listOf(uhd), SourcePickerFilters.apply(
            streams, SourcePickerFilterState(quality = PickerQualityFilter.UHD), preferred
        ))
        assertEquals(listOf(uhd), SourcePickerFilters.apply(
            streams, SourcePickerFilterState(cachedOnly = true), preferred
        ))
        assertEquals(listOf(uhd), SourcePickerFilters.apply(
            streams, SourcePickerFilterState(size = PickerSizeFilter.LARGE), preferred
        ))
        assertEquals(listOf(hd, sd), SourcePickerFilters.apply(
            streams, SourcePickerFilterState(size = PickerSizeFilter.SMALL), preferred
        ))
        assertEquals(listOf(hd), SourcePickerFilters.apply(
            streams, SourcePickerFilterState(query = "720p"), preferred
        ))
        assertEquals(streams, SourcePickerFilters.apply(
            streams, SourcePickerFilterState(), preferred
        ))
    }

    @Test
    fun `sort and reverse reorder without losing identity and clear restores`() {
        val preferred = "en"
        val bySize = SourcePickerFilters.apply(
            streams, SourcePickerFilterState(sort = PickerSortFilter.SIZE), preferred
        )
        assertEquals(uhd, bySize.first())
        val reversed = SourcePickerFilters.apply(
            streams,
            SourcePickerFilterState(sort = PickerSortFilter.SIZE, reverse = true),
            preferred
        )
        assertEquals(bySize.reversed(), reversed)
        assertEquals(streams, SourcePickerFilters.apply(
            streams, SourcePickerFilterState(), preferred
        ))
    }

    @Test
    fun `cap is publish-side and the hidden count is named`() {
        val many = (0 until 250).map { index ->
            Stream(name = "row$index", url = "https://e/$index", sourceKey = "key$index")
        }
        assertEquals(200, SourcePickerFilters.takeCapped(many).size)
        assertEquals("200 of 230 shown \u00b7 30 hidden", SourcePickerDerived.countDetail(200, 30))
    }

    @Test
    fun `derived chips and marks paint from the row itself`() {
        val badges = SourcePickerDerived.badgesFor(uhd, emptyList(), autoplayPick = true, lastPicked = true)
        val names = badges.map { it.name }
        assertTrue(names.any { it.contains("2160", ignoreCase = true) || it.contains("4K", ignoreCase = true) })
        assertTrue(names.contains(SourcePickerDerived.AUTOPLAY_MARK_LABEL))
        assertTrue(names.contains(SourcePickerDerived.LAST_PICKED_MARK_LABEL))
        val plain = SourcePickerDerived.badgesFor(hd, listOf(StreamBadge("1080p")), false, false)
        assertFalse(plain.any { it.name == SourcePickerDerived.AUTOPLAY_MARK_LABEL })
        assertFalse(plain.any { it.name == SourcePickerDerived.LAST_PICKED_MARK_LABEL })
    }

    @Test
    fun `custom pack badges replace defaults but a cached-only row falls back`() {
        val custom = SourcePickerDerived.badgesFor(
            uhd,
            listOf(StreamBadge("Custom HDR")),
            autoplayPick = false,
            lastPicked = false
        )
        assertEquals(listOf("Custom HDR"), custom.map { it.name })

        val cached = StreamBadge(TorBoxCachedBadges.BADGE_NAME, proven = true)
        val fallback = SourcePickerDerived.badgesFor(uhd, listOf(cached), false, false)
            .map { it.name }
        assertTrue(fallback.contains(TorBoxCachedBadges.BADGE_NAME))
        assertTrue(fallback.any { it.contains("2160", ignoreCase = true) })
    }

    @Test
    fun `multi-attribution row carries both addon labels and same row matches by key`() {
        assertNotNull(SourcePickerDerived.addonLabel(uhd))
        assertEquals("AIOStreams", SourcePickerDerived.addonLabel(uhd))
        assertTrue(SourcePickerDerived.sameRow(uhd, uhd.copy()))
        assertFalse(SourcePickerDerived.sameRow(uhd, hd))
    }
}
