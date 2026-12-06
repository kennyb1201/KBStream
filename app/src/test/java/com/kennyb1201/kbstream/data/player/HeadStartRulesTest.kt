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
    fun `a torrent row is a candidate for the debrid half`() {
        // No URL of its own and a hash to resolve: the resolver can mint the
        // link, cached-only. That is the row the head start prepares for a
        // debrid library, and it is not a direct file by definition.
        assertTrue(HeadStartRules.isTorrentRow(null, "a1b2c3d4e5f6"))
        assertTrue(HeadStartRules.isTorrentRow("  ", "a1b2c3d4e5f6"))
        assertTrue(HeadStartRules.isCandidate(null, "a1b2c3d4e5f6"))
        assertFalse(HeadStartRules.isDirectFile(null, "a1b2c3d4e5f6"))
    }

    @Test
    fun `a row with neither a url nor a hash is not a candidate`() {
        // An embed, or a row whose add-on gave the player nothing: there is
        // nothing to read and nothing to resolve.
        assertFalse(HeadStartRules.isTorrentRow(null, null))
        assertFalse(HeadStartRules.isTorrentRow("https://host/x.mkv", null))
        assertFalse(HeadStartRules.isCandidate(null, null))
        assertFalse(HeadStartRules.isCandidate("", ""))
    }

    @Test
    fun `a direct file stays a candidate and a torrent stays out of the read`() {
        assertTrue(
            HeadStartRules.isCandidate("https://cdn.example.com/ep-05.mkv", null)
        )
        // A hash row that also carries a URL is not read: the URL is not what
        // plays (see isDirectFile), and it is not a plain torrent row either.
        assertFalse(
            HeadStartRules.isCandidate("https://host/placeholder.mkv", "A1B2")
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
