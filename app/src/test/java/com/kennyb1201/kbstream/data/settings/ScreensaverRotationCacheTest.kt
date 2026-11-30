package com.kennyb1201.kbstream.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The screensaver's two per-profile disk stores, as pure rules: the resolved
 * clean backdrops (F3) and the rotation's shown-set (F2).
 *
 * Both exist because an in-memory map resets with the process: a television that
 * had been off for weeks started every show with nothing warmed (F3) and with
 * its rotation back at the beginning (F2). Both reuse the genre cache's
 * `key<TAB>value` format, so these tests pin the shared cap shape - round trip,
 * oldest evicted at the cap, re-insert is newest - rather than a second format's
 * quirks.
 */
class ScreensaverRotationCacheTest {

    // ── F3: resolved clean backdrops ─────────────────────────────────────

    @Test
    fun `a backdrop store round-trips, in insertion order`() {
        val stored = LinkedHashMap<String, String>()
        stored["tmdb:603:movie"] = "https://img/matrix.jpg"
        stored["tmdb:1399:series"] = "https://img/got.jpg"

        val encoded = encodeScreensaverBackdrops(stored)

        assertEquals(
            "a cold start reads back exactly what was resolved",
            stored,
            decodeScreensaverBackdrops(encoded)
        )
        assertEquals(
            "and an absent store is empty, not an error",
            emptyMap<String, String>(),
            decodeScreensaverBackdrops(null)
        )
    }

    @Test
    fun `a blank backdrop is not an answer and is not stored`() {
        val stored = putScreensaverBackdrop(emptyMap(), "tmdb:1:movie", "  ")

        assertTrue(
            "a title whose artwork did not resolve must not be recorded as resolved",
            stored.isEmpty()
        )
        assertEquals(
            "and an empty store reads as no titles warm",
            0,
            decodeScreensaverBackdrops(encodeScreensaverBackdrops(stored)).size
        )
    }

    @Test
    fun `the backdrop cap evicts the oldest and re-inserting is newest`() {
        var stored: Map<String, String> = emptyMap()
        (1..3).forEach { index ->
            stored = putScreensaverBackdrop(stored, "k$index", "https://img/$index.jpg", limit = 3)
        }

        stored = putScreensaverBackdrop(stored, "k4", "https://img/4.jpg", limit = 3)

        assertEquals(
            "one out per one in, oldest first",
            listOf("k2", "k3", "k4"),
            stored.keys.toList()
        )

        stored = putScreensaverBackdrop(stored, "k2", "https://img/2b.jpg", limit = 3)
        stored = putScreensaverBackdrop(stored, "k5", "https://img/5.jpg", limit = 3)

        assertEquals(
            "the re-inserted title is newest, so k3 leaves next",
            listOf("k4", "k2", "k5"),
            stored.keys.toList()
        )
        assertEquals(
            "and the cap is the genre cache's",
            SCREENSAVER_GENRE_CACHE_LIMIT,
            SCREENSAVER_BACKDROP_CACHE_LIMIT
        )
    }

    // ── F2: the rotation's shown set ─────────────────────────────────────

    @Test
    fun `a shown set round-trips in cycle order`() {
        val shown = listOf("tmdb:603:movie", "tmdb:1399:series")

        assertEquals(
            "oldest first is what the rotation reads",
            shown,
            decodeScreensaverShown(encodeScreensaverShown(shown)).toList()
        )
        assertTrue(
            "and an absent store starts a fresh cycle",
            decodeScreensaverShown(null).isEmpty() && decodeScreensaverShown("").isEmpty()
        )
    }

    @Test
    fun `a key re-drawn after a cycle moves to the newest position`() {
        var shown = putScreensaverShown(emptyList(), "a")
        shown = putScreensaverShown(shown, "b")
        shown = putScreensaverShown(shown, "a")

        assertEquals(
            "the title drawn again is newest, so the cap keeps the right end",
            listOf("b", "a"),
            shown.toList()
        )
    }

    @Test
    fun `the shown cap evicts the oldest title, never the whole set`() {
        var shown = LinkedHashSet<String>()
        (1..3).forEach { index -> shown = putScreensaverShown(shown, "k$index", limit = 3) }

        shown = putScreensaverShown(shown, "k4", limit = 3)

        assertEquals(
            "a full shown-set drops only its oldest title - clearing it would " +
                "restart the rotation and replay the same show",
            listOf("k2", "k3", "k4"),
            shown.toList()
        )
        assertEquals(
            "and a blank key is not a title",
            listOf("k2", "k3", "k4"),
            putScreensaverShown(shown, " ", limit = 3).toList()
        )
    }
}
