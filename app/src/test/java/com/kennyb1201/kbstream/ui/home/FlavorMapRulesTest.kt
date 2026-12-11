package com.kennyb1201.kbstream.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The persisted flavor map's rules (2026-12-11, F3 of the 6880 report).
 *
 * `flavors=114 flavorMs=8143` was paid on every launch for a mapping that had
 * not changed. The store is only worth having if a corrupt, stale or foreign
 * blob can never answer with the wrong show, so the format's own rules are
 * pinned here: one version, one age window, resolved ids only, and a cap that
 * keeps the newest.
 */
class FlavorMapRulesTest {

    private val nowMs = 1_800_000_000_000L

    @Test
    fun `a written map reads back unchanged`() {
        val map = linkedMapOf("tt0903747" to 1396, "tmdb:1399" to 1399)
        val blob = FlavorMapRules.encode(map, nowMs)
        assertEquals(map, FlavorMapRules.decode(blob, nowMs))
    }

    @Test
    fun `an empty map is written as nothing at all`() {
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
    fun `another version, or a broken row, is never half-read`() {
        assertEquals(
            "a v2 blob is not this build's shape",
            emptyMap<String, Int>(),
            FlavorMapRules.decode("v2|$nowMs\n\ntt1=1", nowMs)
        )
        assertEquals(
            "a header without a stamp is damage",
            emptyMap<String, Int>(),
            FlavorMapRules.decode("v1|nope\ntt1=1", nowMs)
        )
        val mixed = "v1|$nowMs\n\ntt1=1\nbroken\ntt2=zero\ntt3=0\n=42\n\n  \ntt4=4"
        assertEquals(
            "the good rows survive, nothing is invented",
            linkedMapOf("tt1" to 1, "tt4" to 4),
            FlavorMapRules.decode(mixed, nowMs)
        )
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
