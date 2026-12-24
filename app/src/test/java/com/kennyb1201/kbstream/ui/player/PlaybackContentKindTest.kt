package com.kennyb1201.kbstream.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch B1: one classification table for live, catch-up and VOD. */
class PlaybackContentKindTest {

    @Test
    fun `live channel is live only when it is not catch-up`() {
        assertEquals(PlayerContentKind.LIVE, PlaybackContentKind.classify("channel", catchUp = false))
        assertTrue(PlaybackContentKind.isLive("channel", catchUp = false))
        assertFalse(PlaybackContentKind.isVod("channel", catchUp = false))
    }

    @Test
    fun `catch-up recording carries a VOD identity distinct from live`() {
        assertEquals(PlayerContentKind.CATCH_UP, PlaybackContentKind.classify("channel", catchUp = true))
        assertFalse(PlaybackContentKind.isLive("channel", catchUp = true))
        assertTrue(PlaybackContentKind.isVod("channel", catchUp = true))
    }

    @Test
    fun `movies and series stay VOD`() {
        listOf("movie", "series", "SERIES", "", null).forEach { type ->
            assertEquals(PlayerContentKind.VOD, PlaybackContentKind.classify(type, catchUp = false))
            assertTrue(PlaybackContentKind.isVod(type, catchUp = false))
        }
    }

    @Test
    fun `live comparison is case insensitive`() {
        assertTrue(PlaybackContentKind.isLive("Channel"))
        assertTrue(PlaybackContentKind.isLive("CHANNEL"))
    }
}
