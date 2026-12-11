package com.kennyb1201.kbstream.data.bingecat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The on-disk form of the BingeCat cache (spec 2026-11-21, rule 1).
 *
 * Three things have to hold or the cache is worse than no cache: a snapshot must
 * come back exactly as it went in (or the Library quietly loses rows on every
 * launch), a record from an older build must not be read as this build's (or a
 * field written last appears as a truncated row), and a corrupt line must cost
 * only that line.
 */
class BingeCatCacheCodecTest {

    private fun row(title: String, isMovie: Boolean = false, tmdb: Int? = 7, imdb: String? = null) =
        BingeCatRow(title = title, year = 2019, tmdbId = tmdb, imdbId = imdb, isMovie = isMovie)

    @Test
    fun `a snapshot round-trips through the codec`() {
        val snapshot = BingeCatSnapshot(
            watchlist = listOf(row("Dune", isMovie = true), row("Severance", imdb = "tt11280740")),
            saved = listOf(row("Arrival", isMovie = true, tmdb = 329865)),
            lists = listOf(
                BingeCatList(ref = "internal:12", name = "Weekend", itemCount = 4)
            ),
            watched = setOf("series::tt11280740", "movie::tt1160419"),
            refreshedAtMs = 1_700_000_000_000L,
            profileId = "profile-2",
            mappedId = 88L,
            listsComplete = false
        )

        val decoded = BingeCatCacheCodec.decodeSnapshot(
            BingeCatCacheCodec.encodeSnapshot("abc123", snapshot)
        )

        assertEquals("abc123", decoded?.tokenFingerprint)
        assertEquals(snapshot, decoded?.snapshot)
    }

    @Test
    fun `a title with a tab or a newline survives`() {
        // Escaping is not hypothetical: a title with a colon is common, and the
        // dashboard's own entries can carry anything the add-on sent.
        val tricky = row("Mission: Impossible\tPart\nOne")
        val snapshot = BingeCatSnapshot(
            watchlist = listOf(tricky),
            saved = emptyList(),
            lists = emptyList(),
            watched = emptySet(),
            refreshedAtMs = 1L,
            profileId = null,
            mappedId = 3L
        )

        val decoded = BingeCatCacheCodec.decodeSnapshot(
            BingeCatCacheCodec.encodeSnapshot("fp", snapshot)
        )

        assertEquals("Mission: Impossible\tPart\nOne", decoded?.snapshot?.watchlist?.first()?.title)
    }

    @Test
    fun `a record from another build is refused, not half-read`() {
        assertNull(
            "a header this build does not know must be discarded whole - reading it " +
                "as a snapshot would paint rows the format never promised",
            BingeCatCacheCodec.decodeSnapshot("bcs0\tabc\t1\tp\t0\t1\nW\tDune\t\t7\t\t1")
        )
        assertNull(BingeCatCacheCodec.decodeSnapshot(""))
        assertNull(BingeCatCacheCodec.decodeSnapshot("garbage"))
    }

    @Test
    fun `one corrupt row costs only that row`() {
        val record = buildString {
            append("bcs1\tfp\t5\tprofile-1\t100\t1")
            append("\nW\tGood\t2020\t11\t\t0")
            append("\nW\tNo ids at all\t2020\t\t\t0")
            append("\nX\tunknown line kind\t\t\t\t0")
            append("\nL\tinternal:1\tMine\t2")
        }

        val decoded = BingeCatCacheCodec.decodeSnapshot(record)

        assertEquals(listOf("Good"), decoded?.snapshot?.watchlist?.map { it.title })
        assertEquals(1, decoded?.snapshot?.lists?.size)
    }

    @Test
    fun `a list's rows round-trip with their stamp and ref`() {
        val rows = listOf(row("Dune", isMovie = true), row("Andor"))
        val decoded = BingeCatCacheCodec.decodeRows(
            BingeCatCacheCodec.encodeRows("fp", "internal:9", 4242L, rows)
        )

        assertEquals("fp", decoded?.tokenFingerprint)
        assertEquals("internal:9", decoded?.ref)
        assertEquals(4242L, decoded?.savedAtMs)
        assertEquals(rows, decoded?.rows)
    }

    @Test
    fun `an empty list is a stored walk, not a missing one`() {
        // A list can genuinely hold nothing. Its record still exists, with its
        // stamp, so the rail can tell "walked, and empty" from "never walked".
        val decoded = BingeCatCacheCodec.decodeRows(
            BingeCatCacheCodec.encodeRows("fp", "internal:2", 9L, emptyList())
        )

        assertTrue(decoded != null)
        assertEquals(emptyList<BingeCatRow>(), decoded?.rows)
    }

    @Test
    fun `a walked timeline round-trips with its ids, stamp and episodes`() {
        // F1 (2026-11-30): the walk that the Upcoming rail reads is the app's
        // most expensive BingeCat read, and it now survives a restart. A play
        // that came back as the wrong pair would badge - or worse, hide - the
        // wrong episode, so the exact set has to survive the round trip.
        val record = BingeCatCache.CachedWatchedHistory(
            snapshot = BingeCatWatchedSnapshot(
                shows = listOf(
                    BingeCatWatchedShow(
                        parentId = "tt11280740",
                        episodes = setOf(1 to 1, 1 to 2, 2 to 7)
                    ),
                    BingeCatWatchedShow(
                        parentId = "tmdb:95396",
                        episodes = setOf(4 to 10)
                    )
                )
            ),
            mappedId = 3957L,
            profileId = "profile-1",
            fetchedAtMs = 1_700_000_000_000L
        )

        val decoded = BingeCatCacheCodec.decodeWatchedHistory(
            BingeCatCacheCodec.encodeWatchedHistory("abc123", record)
        )

        assertEquals("abc123", decoded?.tokenFingerprint)
        assertEquals(3957L, decoded?.mappedId)
        assertEquals("profile-1", decoded?.profileId)
        assertEquals(1_700_000_000_000L, decoded?.fetchedAtMs)
        assertEquals(
            "the pairs come back exactly, and a show's episodes as a set",
            mapOf(
                "tt11280740" to setOf(1 to 1, 1 to 2, 2 to 7),
                "tmdb:95396" to setOf(4 to 10)
            ),
            decoded?.snapshot?.shows?.associate { it.parentId to it.episodes }
        )
    }

    @Test
    fun `an empty walk is a walk that found nothing, and a bad header is refused`() {
        val empty = BingeCatCache.CachedWatchedHistory(
            snapshot = BingeCatWatchedSnapshot(shows = emptyList()),
            mappedId = 3L,
            profileId = null,
            fetchedAtMs = 5L
        )
        val decoded = BingeCatCacheCodec.decodeWatchedHistory(
            BingeCatCacheCodec.encodeWatchedHistory("fp", empty)
        )

        assertTrue("the header alone is a valid, empty walk", decoded != null)
        assertEquals(emptyList<BingeCatWatchedShow>(), decoded?.snapshot?.shows)
        assertEquals(null, decoded?.profileId)

        assertNull(
            "a tag this build does not know is discarded whole - a walk without " +
                "its ids could paint another profile's cards",
            BingeCatCacheCodec.decodeWatchedHistory("bcw0\tfp\t1\tp\t0\nS\ttt1\t1:1")
        )
        assertNull(BingeCatCacheCodec.decodeWatchedHistory(""))
        assertNull(BingeCatCacheCodec.decodeWatchedHistory("garbage"))
    }

    @Test
    fun `a corrupt walk line costs only that line, and an unplaceable pair is dropped`() {
        val record = buildString {
            append("bcw1\tfp\t7\tprofile-2\t100")
            append("\nS\ttt11280740\t1:1,1:2")
            append("\nS\t\t1:3")
            append("\nS\ttt999\t0:1,1:0,bad,x:2")
            append("\nX\tunknown line kind")
        }

        val decoded = BingeCatCacheCodec.decodeWatchedHistory(record)

        assertEquals(
            "the id-less row and the row whose every pair was unplaceable are " +
                "both dropped - 'watched sometime' is not 'watched the aired run'",
            listOf("tt11280740"),
            decoded?.snapshot?.shows?.map { it.parentId }
        )
        assertEquals(setOf(1 to 1, 1 to 2), decoded?.snapshot?.shows?.first()?.episodes)
    }

    @Test
    fun `the landed prefix round-trips, and is not the timeline's record`() {
        // 2026-12-02: the pages an unfinished walk landed are written so the next
        // process can answer a Detail page without walking again. Same lines,
        // its own tag - a build must never read a prefix as the whole history.
        val prefix = BingeCatCache.CachedWatchedHistory(
            snapshot = BingeCatWatchedSnapshot(
                shows = listOf(
                    BingeCatWatchedShow(parentId = "tt11280740", episodes = setOf(1 to 1, 1 to 2)),
                    BingeCatWatchedShow(parentId = "tmdb:95396", episodes = setOf(4 to 10))
                )
            ),
            mappedId = 42L,
            profileId = "profile-1",
            fetchedAtMs = 1_700_000_123_000L
        )
        val encoded = BingeCatCacheCodec.encodeWatchedPrefix("fp", prefix)
        val decoded = BingeCatCacheCodec.decodeWatchedPrefix(encoded)

        assertEquals("fp", decoded?.tokenFingerprint)
        assertEquals(42L, decoded?.mappedId)
        assertEquals("profile-1", decoded?.profileId)
        assertEquals(
            "the stamp is the walk's first landed page, not a write clock",
            1_700_000_123_000L,
            decoded?.fetchedAtMs
        )
        assertEquals(prefix.snapshot, decoded?.snapshot)

        assertNull(
            "a prefix is never decoded as the timeline",
            BingeCatCacheCodec.decodeWatchedHistory(encoded)
        )
        assertNull(
            "and a timeline is never decoded as a prefix",
            BingeCatCacheCodec.decodeWatchedPrefix(
                BingeCatCacheCodec.encodeWatchedHistory("fp", prefix)
            )
        )
    }

    @Test
    fun `the prefix keeps the place an unfinished walk stopped at`() {
        // 2026-12-10 (F5): a restarted process resumed at page zero and bought
        // the same pages into the same 429. The cursor and the page count travel
        // with the pages the record already holds.
        val prefix = BingeCatCache.CachedWatchedHistory(
            snapshot = BingeCatWatchedSnapshot(
                shows = listOf(BingeCatWatchedShow(parentId = "tt11280740", episodes = setOf(1 to 1)))
            ),
            mappedId = 42L,
            profileId = "profile-1",
            fetchedAtMs = 1_700_000_123_000L,
            cursor = "keyset:49",
            pages = 49
        )

        val decoded = BingeCatCacheCodec.decodeWatchedPrefix(
            BingeCatCacheCodec.encodeWatchedPrefix("fp", prefix)
        )
        assertEquals("keyset:49", decoded?.cursor)
        assertEquals(49, decoded?.pages)
        assertEquals(prefix.snapshot, decoded?.snapshot)

        // A complete walk is written with no place: it covers the timeline, so
        // there is nothing left to continue.
        val timeline = BingeCatCacheCodec.decodeWatchedHistory(
            BingeCatCacheCodec.encodeWatchedHistory(
                "fp",
                BingeCatCache.CachedWatchedHistory(
                    snapshot = prefix.snapshot,
                    mappedId = 42L,
                    profileId = "profile-1",
                    fetchedAtMs = 1L
                )
            )
        )
        assertNull("a complete timeline carries no place", timeline?.cursor)
        assertEquals(0, timeline?.pages)
    }

    @Test
    fun `a record written before the place existed still decodes, without one`() {
        val old = "bcp1\tfp\t42\tprofile-1\t1700000123000\nS\ttt11280740\t1:1"

        val decoded = BingeCatCacheCodec.decodeWatchedPrefix(old)

        assertTrue("five header fields are this build's record too", decoded != null)
        assertEquals(listOf("tt11280740"), decoded?.snapshot?.shows?.map { it.parentId })
        assertNull(decoded?.cursor)
        assertEquals("and it cannot be resumed", 0, decoded?.pages)
    }
}
