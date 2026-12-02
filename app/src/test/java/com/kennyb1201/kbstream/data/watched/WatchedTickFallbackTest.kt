package com.kennyb1201.kbstream.data.watched

import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The per-title tick fallback (2026-12-02).
 *
 * The field report: cards bare on the TV while the phone ticked the same show,
 * because BingeCat's leg - the one carrying that viewer's own marks - answered
 * `no-answer` (a 429 park with nothing cached for the active profile) and a
 * cold page had nothing else to draw the set from. These pin the store's
 * promises: a title's last good set survives the leg going quiet, it belongs to
 * the profile that read it, it expires, and nothing in it can grow without
 * bound or be mistaken for another title's rows.
 */
class WatchedTickFallbackTest {

    private val dir = File(System.getProperty("java.io.tmpdir"), "tick-fallback-" + System.nanoTime())

    @After
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun `a title's last good set is served after the leg goes quiet`() {
        val store = WatchedTickFallback(dir, "profile-1")
        store.save("tt7678620", setOf(3 to 13, 3 to 14), nowMs = 1_000L)

        assertEquals(
            "the answered read must be the next load's answer",
            setOf(3 to 13, 3 to 14),
            WatchedTickFallback(dir, "profile-1").load("tt7678620", nowMs = 2_000L)
        )
    }

    @Test
    fun `a title never read has no fallback at all`() {
        val store = WatchedTickFallback(dir, "profile-1")
        store.save("tt7678620", setOf(3 to 13), nowMs = 1_000L)

        assertNull(
            "null, not an empty set: 'never read' and 'nothing watched' are " +
                "different answers and the leg's marker depends on the difference",
            store.load("tt0412142", nowMs = 2_000L)
        )
    }

    @Test
    fun `an answered empty set is remembered as empty, not as missing`() {
        val store = WatchedTickFallback(dir, "profile-1")
        store.save("tt0412142", emptySet(), nowMs = 1_000L)

        assertEquals(
            "a title read and found unwatched must answer empty, so the leg " +
                "counts as answered and the page is not held incomplete",
            emptySet<Pair<Int, Int>>(),
            store.load("tt0412142", nowMs = 2_000L)
        )
    }

    @Test
    fun `another profile's file is never read`() {
        WatchedTickFallback(dir, "profile-1").save("tt7678620", setOf(1 to 1), nowMs = 1_000L)

        assertNull(
            "the store is profile-scoped, so one profile's last good read can " +
                "never draw another profile's ticks",
            WatchedTickFallback(dir, "profile-2").load("tt7678620", nowMs = 2_000L)
        )
    }

    @Test
    fun `an expired entry is no answer`() {
        val store = WatchedTickFallback(dir, "profile-1")
        store.save("tt7678620", setOf(1 to 1), nowMs = 1_000L)

        assertNull(
            "past the TTL the set could disagree with a history changed elsewhere",
            store.load(
                "tt7678620",
                nowMs = 1_000L + WatchedTickFallbackRules.TTL_MS + 1L
            )
        )
    }

    @Test
    fun `a corrupt or half-written file reads as nothing, never as a wrong set`() {
        dir.mkdirs()
        File(dir, "bingecat_ticks_profile-1.txt")
            .writeText("tt7678620\tnot-a-time\t3:13\ntt1\ttruncated")

        assertNull(
            "a damaged cache must not invent ticks",
            WatchedTickFallback(dir, "profile-1").load("tt7678620", nowMs = 2_000L)
        )
    }

    @Test
    fun `the encoded set round-trips and is ordered`() {
        val entries = mapOf(
            "tt1" to WatchedTickFallbackRules.Entry(2_000L, setOf(2 to 5, 1 to 1, 1 to 2)),
            "tt2" to WatchedTickFallbackRules.Entry(1_000L, emptySet())
        )

        val text = WatchedTickFallbackRules.encode(entries)

        assertEquals(
            "newest first, keys sorted, so the file is diffable and the prune " +
                "order is the file order",
            "tt1\t2000\t1:1,1:2,2:5\ntt2\t1000\t",
            text
        )
        assertEquals(entries, WatchedTickFallbackRules.decode(text))
    }

    @Test
    fun `the file is bounded by the cap and by the ttl`() {
        val now = 10_000_000L
        val entries = buildMap {
            repeat(WatchedTickFallbackRules.MAX_TITLES + 25) { index ->
                put("tt$index", WatchedTickFallbackRules.Entry(now - index, setOf(1 to 1)))
            }
            put(
                "stale",
                WatchedTickFallbackRules.Entry(
                    now - WatchedTickFallbackRules.TTL_MS - 1L,
                    setOf(1 to 1)
                )
            )
        }

        val kept = WatchedTickFallbackRules.prune(entries, now)

        assertTrue(
            "a device that watches everything cannot grow this file forever",
            kept.size == WatchedTickFallbackRules.MAX_TITLES
        )
        assertTrue("the newest entries are the ones kept", kept.containsKey("tt0"))
        assertTrue("and the expired one is gone", !kept.containsKey("stale"))
    }
}
