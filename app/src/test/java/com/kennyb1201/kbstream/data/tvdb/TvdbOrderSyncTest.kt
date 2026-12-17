package com.kennyb1201.kbstream.data.tvdb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F4 (spec 2026-12-16): episode-order choices sync per profile.
 *
 * These pin the pure merge rules: per-show LWW, tombstones, different-show
 * survival, deterministic equal-timestamp tiebreak, and fail-soft decoding of
 * unknown fields/keys. The store wiring and profile isolation are pinned by
 * [TvdbOrderSyncStoreTest].
 */
class TvdbOrderSyncTest {

    private fun choice(
        show: String,
        type: String?,
        at: Long,
        by: String = "device-a"
    ) = TvdbOrderChoice(show, type, at, by)

    @Test
    fun `different shows from two devices both survive`() {
        val local = mapOf("tt1" to choice("tt1", "dvd", 100L, "tv"))
        val remote = mapOf("tt2" to choice("tt2", "absolute", 200L, "phone"))

        val merged = TvdbOrderSyncRules.merge(local, remote)

        assertEquals("dvd", merged["tt1"]?.seasonType)
        assertEquals("absolute", merged["tt2"]?.seasonType)
    }

    @Test
    fun `per-show last writer wins`() {
        val local = mapOf(
            "tt1" to choice("tt1", "dvd", 100L, "tv"),
            "tt2" to choice("tt2", "absolute", 300L, "tv")
        )
        val remote = mapOf(
            "tt1" to choice("tt1", "absolute", 200L, "phone"),
            "tt2" to choice("tt2", "dvd", 250L, "phone")
        )

        val merged = TvdbOrderSyncRules.merge(local, remote)

        assertEquals("newer remote wins for tt1", "absolute", merged["tt1"]?.seasonType)
        assertEquals("newer local survives for tt2", "absolute", merged["tt2"]?.seasonType)
        assertEquals("tv", merged["tt2"]?.deviceId)
    }

    @Test
    fun `a tombstone beats an older choice and cannot be resurrected`() {
        val cleared = mapOf("tt1" to choice("tt1", null, 500L, "phone"))
        val older = mapOf("tt1" to choice("tt1", "dvd", 400L, "tv"))

        val merged = TvdbOrderSyncRules.merge(older, cleared)
        assertNull("the tombstone wins", merged["tt1"]?.seasonType)

        val stale = TvdbOrderSyncRules.merge(merged, older)
        assertNull("an older choice cannot resurrect it", stale["tt1"]?.seasonType)
        assertEquals(500L, stale["tt1"]?.updatedAtMs)
    }

    @Test
    fun `equal timestamps break deterministically by lexicographic device id`() {
        val local = mapOf("tt1" to choice("tt1", "dvd", 100L, "device-a"))
        val remote = mapOf("tt1" to choice("tt1", "absolute", 100L, "device-b"))

        val merged = TvdbOrderSyncRules.merge(local, remote)
        assertEquals("device-b wins the tie", "absolute", merged["tt1"]?.seasonType)
        assertEquals("device-b", merged["tt1"]?.deviceId)

        val reverse = TvdbOrderSyncRules.merge(remote, local)
        assertEquals("the same answer regardless of pull order", "absolute", reverse["tt1"]?.seasonType)
    }

    @Test
    fun `encode and decode round-trip choices and tombstones`() {
        val choices = mapOf(
            "tt1" to choice("tt1", "dvd", 100L, "tv"),
            "tt2" to choice("tt2", null, 200L, "phone")
        )
        val encoded = TvdbOrderSyncRules.encode(choices)
        val decoded = TvdbOrderSyncRules.decode(encoded)

        assertEquals(choices, decoded)
        assertTrue("tombstone is explicit", encoded.contains("\"type\":null"))
    }

    @Test
    fun `unknown keys and fields decode cleanly`() {
        val raw = """
            {
              "v": 1,
              "futureField": "ignored",
              "choices": {
                "tt1": {"type": "dvd", "at": 100, "by": "tv", "extra": true},
                "tt2": {"type": null, "at": 200, "by": "phone"},
                "tt3": {"type": "absolute"}
              }
            }
        """.trimIndent()

        val decoded = TvdbOrderSyncRules.decode(raw)

        assertEquals("dvd", decoded["tt1"]?.seasonType)
        assertNull("tombstone stays a tombstone", decoded["tt2"]?.seasonType)
        assertFalse("a row with no timestamp is ignored", decoded.containsKey("tt3"))
        assertEquals(emptyMap<String, TvdbOrderChoice>(), TvdbOrderSyncRules.decode("not json"))
    }

    @Test
    fun `official spellings decode as tombstones`() {
        val raw = """{"v":1,"choices":{"tt1":{"type":"official","at":100,"by":"tv"}}}"""
        val decoded = TvdbOrderSyncRules.decode(raw)
        assertNull(decoded["tt1"]?.seasonType)
        assertEquals(100L, decoded["tt1"]?.updatedAtMs)
    }
}
