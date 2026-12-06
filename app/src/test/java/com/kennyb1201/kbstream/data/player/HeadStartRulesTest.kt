package com.kennyb1201.kbstream.data.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the next-episode head start is allowed to read ahead (2026-12-06).
 *
 * The read itself only runs on a device; the decision of WHICH link is worth
 * reading - and which one would fill a cache key the player never asks for - is
 * this rule, so it is pinned here rather than trusted to the call site.
 */
class HeadStartRulesTest {

    @Test
    fun `a plain http file is read ahead`() {
        assertTrue(
            HeadStartRules.isDirectFile(
                "https://cdn.example.com/episode-05.mkv",
                infoHash = null
            )
        )
        assertTrue(
            HeadStartRules.isDirectFile("http://host/media.mp4", infoHash = null)
        )
    }

    @Test
    fun `a torrent entry is not, even when it carries an http url`() {
        // The playable URL for this one is produced by the debrid/torrent layer
        // at handoff time and is a different URL entirely.
        assertFalse(
            HeadStartRules.isDirectFile(
                "https://host/placeholder.mkv",
                infoHash = "A1B2C3D4E5F6"
            )
        )
    }

    @Test
    fun `an hls playlist is not - the segments are what carry the video`() {
        assertFalse(
            HeadStartRules.isDirectFile("https://host/live/index.m3u8?token=1", null)
        )
        assertFalse(
            HeadStartRules.isDirectFile("https://host/manifest.mpd", null)
        )
    }

    @Test
    fun `a signed googlevideo clip is not - the chunked source owns it`() {
        assertFalse(
            HeadStartRules.isDirectFile(
                "https://rr3---sn-abc.googlevideo.com/videoplayback?expire=1",
                infoHash = null
            )
        )
    }

    @Test
    fun `anything that is not http is not`() {
        assertFalse(HeadStartRules.isDirectFile("magnet:?xt=urn:btih:abc", null))
        assertFalse(HeadStartRules.isDirectFile("file:///sdcard/movie.mkv", null))
        assertFalse(HeadStartRules.isDirectFile(null, null))
        assertFalse(HeadStartRules.isDirectFile("  ", null))
    }
}
