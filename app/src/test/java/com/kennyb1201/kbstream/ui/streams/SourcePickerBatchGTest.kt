package com.kennyb1201.kbstream.ui.streams

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.addon.StreamBehaviorHints
import com.kennyb1201.kbstream.data.badges.StreamBadge
import com.kennyb1201.kbstream.data.badges.StreamBadgeGrouping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SourcePicker Batch G pure rules: row identity extras, focus arithmetic,
 * return-place memory, badge paint order and structured binge-group keys.
 */
class SourcePickerBatchGTest {

    @Test
    fun `row keys include description audio and external link identity`() {
        val base = Stream(
            url = "https://a.example/e5.mp4",
            title = "Show S1E5",
            name = "Addon"
        )
        val described = base.copy(description = "Direct 4K")
        val audio = base.copy(audioUrl = "https://a.example/e5.es.m4a")
        val external = base.copy(externalUrl = "https://a.example/e5")
        val keys = StreamItemKeys.of(listOf(base, described, audio, external))
        assertEquals("four distinct row identities", 4, keys.toSet().size)
        assertEquals("blank extras keep the historical key", "https://a.example/e5.mp4|Show S1E5|Addon||", keys[0])
    }

    @Test
    fun `page jump clamps to the list and moves a page at a time`() {
        assertEquals(0, SourcePickerFocusRules.pageJumpTarget(0, 5, 200, forward = false) ?: -1)
        assertEquals(5, SourcePickerFocusRules.pageJumpTarget(0, 5, 200, forward = true) ?: -1)
        assertEquals(10, SourcePickerFocusRules.pageJumpTarget(5, 5, 200, forward = true) ?: -1)
        assertEquals(199, SourcePickerFocusRules.pageJumpTarget(198, 5, 200, forward = true) ?: -1)
        assertNull(SourcePickerFocusRules.pageJumpTarget(0, 5, 0, forward = true))
    }

    @Test
    fun `neighbour focus keeps the row or lands on the next surviving one`() {
        assertEquals("b", SourcePickerFocusRules.neighbourKey(listOf("a", "b", "c"), "b", listOf("a", "b", "c")))
        assertEquals("c", SourcePickerFocusRules.neighbourKey(listOf("a", "b", "c"), "b", listOf("a", "c")))
        assertEquals("a", SourcePickerFocusRules.neighbourKey(listOf("a", "b"), "b", listOf("a")))
        assertNull(SourcePickerFocusRules.neighbourKey(listOf("a"), "a", emptyList()))
    }

    @Test
    fun `return place is profile stamped, consumed once and expires`() {
        val keyA = SourcePickerReturnMemory.key("profile-a", "movie", "id-1", null, null)
        val keyB = SourcePickerReturnMemory.key("profile-b", "movie", "id-1", null, null)
        assertNotEquals(keyA, keyB)
        val state = PickerReturnState(
            selectedAddonName = "Addon",
            scrollIndex = 40,
            scrollOffset = 12,
            focusedRowKey = "row-40"
        )
        SourcePickerReturnMemory.save(keyA, state, nowMs = 1_000L)
        assertEquals(state, SourcePickerReturnMemory.consume(keyA, nowMs = 2_000L))
        assertNull("consumed once", SourcePickerReturnMemory.consume(keyA, nowMs = 2_000L))
        SourcePickerReturnMemory.save(keyB, state, nowMs = 1_000L)
        assertNull(
            "stale place is not restored",
            SourcePickerReturnMemory.consume(
                keyB,
                nowMs = 1_000L + SourcePickerReturnMemory.MAX_AGE_MS + 1
            )
        )
    }

    @Test
    fun `cached proven badge paints before the rest`() {
        val badges = listOf(
            StreamBadge(name = "4K"),
            StreamBadge(name = "Cached", proven = true),
            StreamBadge(name = "HDR")
        )
        val ordered = SourcePickerDerived.orderedForPaint(badges)
        assertEquals("Cached", ordered.first().name)
        assertEquals(listOf("Cached", "4K", "HDR"), ordered.map { it.name })
    }

    @Test
    fun `binge group badge union never crosses structured row identity`() {
        val streamA = Stream(
            name = "Addon A",
            url = "https://a.example/one.mp4",
            behaviorHints = StreamBehaviorHints(bingeGroup = "release-1")
        )
        val streamB = Stream(
            name = "Addon B",
            url = "https://b.example/one.mp4",
            behaviorHints = StreamBehaviorHints(bingeGroup = "release-1")
        )
        assertNotNull(StreamBadgeGrouping.groupKey(streamA))
        assertNotEquals(
            "badges from another add-on's file must not pool into this row",
            StreamBadgeGrouping.groupKey(streamA),
            StreamBadgeGrouping.groupKey(streamB)
        )
        val plain = Stream(
            title = "plain",
            behaviorHints = StreamBehaviorHints(bingeGroup = " Release-1 ")
        )
        assertEquals("release-1", StreamBadgeGrouping.groupKey(plain))
        assertTrue(StreamBadgeGrouping.groupKey(streamA)!!.startsWith("release-1|"))
    }
}
