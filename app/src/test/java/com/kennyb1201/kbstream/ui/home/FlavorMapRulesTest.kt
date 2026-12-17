package com.kennyb1201.kbstream.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlavorMapRulesTest {

    private val nowMs = 1_700_000_000_000L

    @Test
    fun `a mapping round-trips through the stored blob`() {
        val map = linkedMapOf("tt1" to 1, "tt2" to 2)
        val blob = FlavorMapRules.encode(map, nowMs)
        assertTrue(blob.startsWith("v2|$nowMs|"))
        assertEquals(map, FlavorMapRules.decode(blob, nowMs))
    }

    @Test
    fun `an empty mapping is no blob at all`() {
        assertEquals("", FlavorMapRules.encode(emptyMap(), nowMs))
        assertEquals(emptyMap<String, Int>(), FlavorMapRules.decode("", nowMs))
        assertEquals(emptyMap<String, Int>(), FlavorMapRules.decode(null, nowMs))
    }

    @Test
    fun `a blob older than the window is ignored whole`() {
        val blob = FlavorMapRules.encode(mapOf("tt1" to 1), nowMs)
        assertTrue(
            "inside the window it answers",
            FlavorMapRules.decode(blob, nowMs + FlavorMapRules.TTL_MS - 1).isNotEmpty()
        )
        assertEquals(
            "and past it every id is asked again: an id resolved months ago can " +
                "name a different show",
            emptyMap<String, Int>(),
            FlavorMapRules.decode(blob, nowMs + FlavorMapRules.TTL_MS + 1)
        )
    }

    @Test
    fun `a clock that moved backwards is not fresh evidence`() {
        val blob = FlavorMapRules.encode(mapOf("tt1" to 1), nowMs)
        assertEquals(
            emptyMap<String, Int>(),
            FlavorMapRules.decode(blob, nowMs - 60_000L)
        )
    }

    @Test
    fun `negative verdicts use the v2 rows and expire on their own shorter clock`() {
        val cache = FlavorMapRules.FlavorCache(
            tmdbIds = linkedMapOf("tt1" to 1),
            unresolvedIds = linkedSetOf("bad1", "bad2"),
            savedAtMs = nowMs,
            negativesSavedAtMs = nowMs
        )
        val blob = FlavorMapRules.encode(cache)
        assertTrue(blob.startsWith("v2|$nowMs|$nowMs\n"))
        assertTrue(blob.contains("bad1=!"))
        val fresh = FlavorMapRules.decodeCache(blob, nowMs)
        assertEquals(cache.tmdbIds, fresh.tmdbIds)
        assertEquals(cache.unresolvedIds, fresh.unresolvedIds)

        val afterNegativeTtl =
            FlavorMapRules.decodeCache(blob, nowMs + FlavorMapRules.NEGATIVE_TTL_MS + 1)
        assertEquals(
            "positives are still fresh inside their 14-day window",
            cache.tmdbIds,
            afterNegativeTtl.tmdbIds
        )
        assertEquals(
            "definitive negatives are re-asked after a week",
            emptySet<String>(),
            afterNegativeTtl.unresolvedIds
        )
        val afterPositiveTtl =
            FlavorMapRules.decodeCache(blob, nowMs + FlavorMapRules.TTL_MS + 1)
        assertTrue(afterPositiveTtl.tmdbIds.isEmpty())
        assertTrue(afterPositiveTtl.unresolvedIds.isEmpty())
    }

    @Test
    fun `another version, or a broken row, is never half-read`() {
        assertEquals(
            "a v1 blob is not this build's shape",
            emptyMap<String, Int>(),
            FlavorMapRules.decode("v1|$nowMs\n\ntt1=1", nowMs)
        )
        assertEquals(
            "a header without the negative stamp is damage",
            emptyMap<String, Int>(),
            FlavorMapRules.decode("v2|$nowMs\n\ntt1=1", nowMs)
        )
        assertEquals(
            "a header without a stamp is damage",
            emptyMap<String, Int>(),
            FlavorMapRules.decode("v2|nope|$nowMs\ntt1=1", nowMs)
        )
        val mixed = "v2|$nowMs|$nowMs\n" +
            "tt1=1\nbroken\ntt2=zero\ntt3=0\n=42\nbad=!\n\n  \ntt4=4"
        val decoded = FlavorMapRules.decodeCache(mixed, nowMs)
        assertEquals(
            "the good positive rows survive, nothing is invented",
            linkedMapOf("tt1" to 1, "tt4" to 4),
            decoded.tmdbIds
        )
        assertEquals(setOf("bad"), decoded.unresolvedIds)
    }

    @Test
    fun `a fresh resolve wins over the stored one`() {
        val merged = FlavorMapRules.merge(
            known = linkedMapOf("tt1" to 1, "tt2" to 2),
            fresh = mapOf("tt2" to 20, "tt3" to 3)
        )
        assertEquals(3, merged.size)
        assertEquals("fresh evidence is newer than the row", 20, merged["tt2"])
        assertEquals(listOf("tt1", "tt2", "tt3"), merged.keys.toList())
    }

    @Test
    fun `a repeated negative moves to the newest end and stays deduplicated`() {
        val merged = FlavorMapRules.mergeUnresolved(
            known = linkedSetOf("bad1", "bad2"),
            fresh = setOf("bad1", "bad3")
        )
        assertEquals(listOf("bad2", "bad1", "bad3"), merged.toList())
    }

    @Test
    fun `the cap keeps the ids this device resolved most recently`() {
        val map = LinkedHashMap<String, Int>()
        repeat(FlavorMapRules.MAX_ENTRIES + 5) { index -> map["tt$index"] = index + 1 }
        val decoded = FlavorMapRules.decode(FlavorMapRules.encode(map, nowMs), nowMs)
        assertEquals(FlavorMapRules.MAX_ENTRIES, decoded.size)
        assertEquals(
            "the oldest ids are the ones dropped",
            "tt5",
            decoded.keys.first()
        )
        assertEquals("tt${FlavorMapRules.MAX_ENTRIES + 4}", decoded.keys.last())
    }

    @Test
    fun `positives and negatives share one 2000 entry cap`() {
        val positives = LinkedHashMap<String, Int>()
        repeat(FlavorMapRules.MAX_ENTRIES) { index -> positives["tt$index"] = index + 1 }
        val negatives = linkedSetOf("bad1", "bad2", "bad3", "bad4", "bad5")
        val blob = FlavorMapRules.encode(
            FlavorMapRules.FlavorCache(
                tmdbIds = positives,
                unresolvedIds = negatives,
                savedAtMs = nowMs,
                negativesSavedAtMs = nowMs
            )
        )
        val decoded = FlavorMapRules.decodeCache(blob, nowMs)
        assertEquals(FlavorMapRules.MAX_ENTRIES, decoded.tmdbIds.size + decoded.unresolvedIds.size)
        assertEquals(negatives, decoded.unresolvedIds)
        assertFalse("the oldest positives were dropped", decoded.tmdbIds.containsKey("tt0"))
    }

    @Test
    fun `skip-equal saves refresh a stamp once it is past half its lifetime`() {
        assertFalse(
            FlavorMapRules.needsRefresh(
                nowMs,
                nowMs + FlavorMapRules.TTL_MS / 2 - 1,
                FlavorMapRules.TTL_MS
            )
        )
        assertTrue(
            FlavorMapRules.needsRefresh(
                nowMs,
                nowMs + FlavorMapRules.TTL_MS / 2,
                FlavorMapRules.TTL_MS
            )
        )
        assertTrue(
            "a clock that moved backwards is refreshed too",
            FlavorMapRules.needsRefresh(nowMs, nowMs - 60_000L, FlavorMapRules.TTL_MS)
        )
    }

    @Test
    fun `the two rails' snapshots are two keys`() {
        assertEquals(
            "the original key is unchanged, so a 0.9.777 snapshot still answers",
            "profile:p1",
            SnapshotScope.keyOf("p1", SnapshotScope.NEXT_UP)
        )
        assertEquals(
            "and the Upcoming rail's set is namespaced instead of overwriting it",
            "upcoming:profile:p1",
            SnapshotScope.keyOf("p1", SnapshotScope.UPCOMING)
        )
    }
}
