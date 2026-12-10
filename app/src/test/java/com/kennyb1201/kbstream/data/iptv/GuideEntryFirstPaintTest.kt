package com.kennyb1201.kbstream.data.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The guide entry's first-paint split (spec 2026-12-09, F1).
 *
 * The entry used to read every channel it was asked for and publish only when
 * the last one answered, so the first rows waited on the slowest channel. The
 * head/tail split is the fix's arithmetic, and it is pure so the cases that
 * matter can be pinned without a guide, a database or a television:
 *
 *  - the halves are the input, in order, with nothing dropped or duplicated;
 *  - a request that is already short enough is ONE chunk (the tail is empty),
 *    which is what keeps an ordinary row-by-row request byte-for-byte the read
 *    it was;
 *  - a nonsense head size still reads something, because a head that publishes
 *    nothing leaves the entry waiting on the tail exactly as before.
 */
class GuideEntryFirstPaintTest {

    @Test
    fun `a long request is cut at the head and keeps its order`() {
        val channels = (1..20).map { "ch$it" }
        val (head, rest) = GuideEntryFirstPaint.split(channels)

        assertEquals(GuideEntryFirstPaint.HEAD_CHANNELS, head.size)
        assertEquals(channels.take(GuideEntryFirstPaint.HEAD_CHANNELS), head)
        assertEquals(channels.drop(GuideEntryFirstPaint.HEAD_CHANNELS), rest)
        assertEquals("nothing dropped or duplicated", channels, head + rest)
        assertEquals("the first row is in the head", "ch1", head.first())
    }

    @Test
    fun `a request no bigger than the head is one chunk`() {
        val channels = (1..5).map { "ch$it" }
        val (head, rest) = GuideEntryFirstPaint.split(channels)

        assertEquals(channels, head)
        assertTrue("no tail to read behind the paint", rest.isEmpty())
    }

    @Test
    fun `an empty request is empty on both sides`() {
        val (head, rest) = GuideEntryFirstPaint.split(emptyList())
        assertTrue(head.isEmpty())
        assertTrue(rest.isEmpty())
    }

    @Test
    fun `a head of zero still reads one channel`() {
        val channels = listOf("a", "b", "c")
        val (head, rest) = GuideEntryFirstPaint.split(channels, head = 0)

        assertEquals("a head that publishes nothing would not paint", listOf("a"), head)
        assertEquals(listOf("b", "c"), rest)
    }

    @Test
    fun `a head bigger than the request is the whole request`() {
        val channels = listOf("a", "b")
        val (head, rest) = GuideEntryFirstPaint.split(channels, head = 99)

        assertEquals(channels, head)
        assertTrue(rest.isEmpty())
    }
}
