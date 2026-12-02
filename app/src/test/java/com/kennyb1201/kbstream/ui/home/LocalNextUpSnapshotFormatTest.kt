package com.kennyb1201.kbstream.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The local next-up snapshot's on-disk shape (spec 2026-12-02).
 *
 * What is pinned is everything that can silently rot: a card's text has to
 * survive the tab-separated format (episode titles carry newlines and
 * apostrophes), a stale or future-dated blob must not paint, the set is bounded,
 * and a row written by an older build - fewer columns - still decodes instead of
 * taking the whole launch's seed with it.
 */
class LocalNextUpSnapshotFormatTest {

    private fun row(id: String): List<String> =
        List(LocalNextUpSnapshotFormat.COLUMNS) { index -> if (index == 0) id else "v$index" }

    @Test
    fun `a written set round-trips`() {
        val rows = listOf(row("nextup:tt1"), row("nextup:tt2"))
        val blob = LocalNextUpSnapshotFormat.encode(rows, savedAtMs = 1_000L)

        assertEquals(rows, LocalNextUpSnapshotFormat.decode(blob, nowMs = 2_000L))
    }

    @Test
    fun `card text with separators survives`() {
        val tricky = "Line one\nLine two\ttabbed \\ backslash"
        val rows = listOf(
            row("nextup:tt1").toMutableList().also { it[1] = tricky }
        )
        val blob = LocalNextUpSnapshotFormat.encode(rows, savedAtMs = 1_000L)

        // One line per card even when a title carries a newline, or the next
        // launch's decode would read the tail of a title as a damaged row.
        assertEquals(1, blob.trim().lines().size - 1)
        assertEquals(tricky, LocalNextUpSnapshotFormat.decode(blob, 2_000L)[0][1])
    }

    @Test
    fun `a blank column is not an empty string with meaning`() {
        assertEquals("~", LocalNextUpSnapshotFormat.escape(null))
        assertEquals("~", LocalNextUpSnapshotFormat.escape("   "))
        assertEquals("", LocalNextUpSnapshotFormat.unescape("~"))
        // A literal tilde is data, and must not be read as "no value".
        assertEquals("~", LocalNextUpSnapshotFormat.unescape(LocalNextUpSnapshotFormat.escape("~")))
    }

    @Test
    fun `an old set does not paint`() {
        val blob = LocalNextUpSnapshotFormat.encode(listOf(row("nextup:tt1")), savedAtMs = 1_000L)

        assertTrue(
            "older than the week the format allows",
            LocalNextUpSnapshotFormat.decode(
                blob,
                nowMs = 1_000L + LocalNextUpSnapshotFormat.MAX_AGE_MS + 1L
            ).isEmpty()
        )
        assertTrue(
            "a stamp from the future is a clock the set cannot be trusted against",
            LocalNextUpSnapshotFormat.decode(blob, nowMs = 999L).isEmpty()
        )
        assertEquals(
            "and the edge of the window still paints",
            1,
            LocalNextUpSnapshotFormat.decode(
                blob,
                nowMs = 1_000L + LocalNextUpSnapshotFormat.MAX_AGE_MS
            ).size
        )
    }

    @Test
    fun `the set is bounded`() {
        val rows = (1..(LocalNextUpSnapshotFormat.MAX_CARDS + 5)).map { row("nextup:$it") }
        val blob = LocalNextUpSnapshotFormat.encode(rows, savedAtMs = 1_000L)

        val decoded = LocalNextUpSnapshotFormat.decode(blob, nowMs = 2_000L)
        assertEquals(LocalNextUpSnapshotFormat.MAX_CARDS, decoded.size)
        assertEquals("nextup:1", decoded.first()[0])
        assertEquals(
            "the cap keeps the newest, in the order the walk produced",
            "nextup:${LocalNextUpSnapshotFormat.MAX_CARDS}",
            decoded.last()[0]
        )
    }

    @Test
    fun `damaged and older blobs never take the seed down with them`() {
        assertTrue(LocalNextUpSnapshotFormat.decode(null, 2_000L).isEmpty())
        assertTrue(LocalNextUpSnapshotFormat.decode("", 2_000L).isEmpty())
        assertTrue(
            "no header",
            LocalNextUpSnapshotFormat.decode("C\tsomething", 2_000L).isEmpty()
        )
        assertTrue(
            "a header without a stamp",
            LocalNextUpSnapshotFormat.decode("N", 2_000L).isEmpty()
        )

        val older = "N\t1000\nC\tonly-one-column\nC\t" + listOf("nextup:tt9", "Title").joinToString("\t")
        val decoded = LocalNextUpSnapshotFormat.decode(older, nowMs = 2_000L)

        assertEquals(
            "the one-column line is damage; the short one is an older shape and pads",
            1,
            decoded.size
        )
        assertEquals("nextup:tt9", decoded[0][0])
        assertEquals("Title", decoded[0][1])
        assertEquals(LocalNextUpSnapshotFormat.COLUMNS, decoded[0].size)
        assertEquals("", decoded[0][LocalNextUpSnapshotFormat.COLUMNS - 1])
    }

    @Test
    fun `nothing to write is not an empty blob`() {
        assertEquals("", LocalNextUpSnapshotFormat.encode(emptyList(), savedAtMs = 1_000L))
    }
}
