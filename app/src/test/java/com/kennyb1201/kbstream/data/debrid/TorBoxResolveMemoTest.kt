package com.kennyb1201.kbstream.data.debrid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The memo a resolve leaves on disk (spec F1).
 *
 * The resolve used to remember a hash's torrent id in memory only, so every
 * cold start downloaded the whole account to find one hash and then asked for
 * the file list again. What makes that safe to keep on disk is not the write, it
 * is the rules around it: an entry is worth something for exactly the same hour
 * the in-memory memo trusted it, an entry with no files may name a torrent but
 * may not answer a play, an entry the viewer's account no longer serves is
 * dropped, and one account's ids can never be read as another's.
 *
 * The codec is pinned too, because a file name is arbitrary text: it may carry
 * any of the separators this format uses, and a name that breaks the line would
 * take the whole memo with it.
 */
class TorBoxResolveMemoTest {

    private val key = "0123456789abcdef0123456789abcdef"
    private val hash = "a1b2c3d4e5f60718293a4b4c6d7e8f9012345678"

    private fun entry(
        torrentId: Long = 42,
        atMs: Long = 1_000L,
        files: List<TorBoxResolveMemo.File> = listOf(
            TorBoxResolveMemo.File(7, "Show.S01E01.1080p.mkv", 1_500_000_000L)
        )
    ) = TorBoxResolveMemo.Entry(torrentId = torrentId, atMs = atMs, files = files)

    // ── trust window ─────────────────────────────────────────────────────────

    @Test
    fun `an entry is trusted for exactly the hour the in-memory memo used`() {
        assertEquals(60 * 60_000L, TorBoxResolveMemo.TTL_MS)
        val fresh = entry(atMs = 10_000L)
        assertTrue(TorBoxResolveMemo.fresh(fresh, 10_000L))
        assertTrue(TorBoxResolveMemo.fresh(fresh, 10_000L + TorBoxResolveMemo.TTL_MS - 1))
        assertFalse(
            "past the hour an id may name a torrent the viewer deleted; the live",
            TorBoxResolveMemo.fresh(fresh, 10_000L + TorBoxResolveMemo.TTL_MS)
        )
    }

    @Test
    fun `a future timestamp is not fresh`() {
        // A clock that moved backwards must not make an entry eternal.
        assertFalse(TorBoxResolveMemo.fresh(entry(atMs = 20_000L), 10_000L))
    }

    @Test
    fun `an entry with no files names a torrent but cannot answer a play`() {
        val empty = entry(files = emptyList())
        assertTrue("still fresh, so it may save the account download", TorBoxResolveMemo.fresh(empty, 1_000L))
        assertFalse(
            "but a play needs a file to pick, so this is not a memo hit",
            TorBoxResolveMemo.usable(empty, 1_000L)
        )
        assertTrue(TorBoxResolveMemo.usable(entry(), 1_000L))
    }

    // ── scope ────────────────────────────────────────────────────────────────

    @Test
    fun `entries are keyed by key fingerprint and profile, never by the key`() {
        val one = TorBoxResolveMemo.entryKey(key, "p1", hash)
        val otherProfile = TorBoxResolveMemo.entryKey(key, "p2", hash)
        val otherKey = TorBoxResolveMemo.entryKey("fedcba9876543210fedcba9876543210", "p1", hash)
        assertTrue(one != otherProfile && one != otherKey)
        assertFalse(
            "the key itself must never appear in the file name or the entry key",
            one.contains(key)
        )
        assertTrue(
            "the hash is normalized into the key",
            TorBoxResolveMemo.entryKey(key, "p1", hash.uppercase()).endsWith(hash)
        )
        assertTrue(
            "a profile-less device still has a stable scope",
            TorBoxResolveMemo.entryKey(key, null, hash).contains("|-|")
        )
    }

    // ── growth ───────────────────────────────────────────────────────────────

    @Test
    fun `upsert drops expired entries and keeps the file bounded`() {
        val now = 5_000_000L
        val stale = entry(atMs = 0L)
        val fresh = entry(atMs = now - 1_000L)
        val next = TorBoxResolveMemo.upsert(mapOf("stale" to stale), "fresh", fresh, now)
        assertEquals(setOf("fresh"), next.keys)

        var entries = emptyMap<String, TorBoxResolveMemo.Entry>()
        repeat(TorBoxResolveMemo.MAX_ENTRIES + 10) { index ->
            entries = TorBoxResolveMemo.upsert(
                entries,
                "key$index",
                entry(torrentId = index.toLong(), atMs = now + index),
                now + index
            )
        }
        assertEquals(TorBoxResolveMemo.MAX_ENTRIES, entries.size)
        assertFalse("the oldest went first", entries.containsKey("key0"))
        assertTrue("the newest stayed", entries.containsKey("key${TorBoxResolveMemo.MAX_ENTRIES + 9}"))
    }

    @Test
    fun `forget removes one entry and leaves the rest`() {
        val a = entry(torrentId = 1)
        val entries = mapOf("a" to a, "b" to entry(torrentId = 2))
        assertEquals(setOf("b"), TorBoxResolveMemo.forget(entries, "a").keys)
        assertEquals("a missing key is not an error", entries, TorBoxResolveMemo.forget(entries, "zz"))
    }

    // ── codec ────────────────────────────────────────────────────────────────

    @Test
    fun `the round trip keeps ids, sizes and awkward names`() {
        val names = listOf(
            "Show.S01E01.mkv",
            "with a \\ backslash.mkv",
            "a\u001Ffield\u001Dfile\u001Cpart\nand a newline.mkv",
            "Ångström 日本語.mp4"
        )
        val original = mapOf(
            TorBoxResolveMemo.entryKey(key, "p1", hash) to
                entry(files = names.mapIndexed { index, name ->
                    TorBoxResolveMemo.File(index, name, index.toLong() * 10)
                })
        )
        val decoded = TorBoxResolveMemo.decode(TorBoxResolveMemo.encode(original))
        assertEquals(original, decoded)
    }

    @Test
    fun `a malformed line is skipped, never fatal`() {
        val good = TorBoxResolveMemo.encode(
            mapOf("k" to entry())
        )
        val decoded = TorBoxResolveMemo.decode(
            good + "\n\nnot-a-line\n" + "broken\u001Fline"
        )
        assertEquals(1, decoded.size)
        assertEquals(42L, decoded["k"]?.torrentId)
    }

    @Test
    fun `an empty memo decodes to nothing`() {
        assertTrue(TorBoxResolveMemo.decode("").isEmpty())
        assertTrue(TorBoxResolveMemo.decode("   ").isEmpty())
    }
}
