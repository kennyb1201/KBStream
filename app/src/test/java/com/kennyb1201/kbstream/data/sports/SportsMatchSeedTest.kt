package com.kennyb1201.kbstream.data.sports

import com.kennyb1201.kbstream.data.iptv.IptvChannel
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Batch F paint seed: ids only, bounded, identity-keyed and short-lived. */
class SportsMatchSeedTest {

    private fun channel(id: String) = IptvChannel(
        id = id,
        name = "Channel $id",
        displayName = "Channel $id",
        streamUrl = "http://playlist.test/$id",
        groupTitle = null,
        logoUrl = null,
        tvgId = null,
        tvgName = null,
        tvgChno = null,
        catchup = null,
        catchupDays = null,
        catchupSource = null,
        providerChannelId = null,
    )

    private fun key(
        matchKey: String = "cards",
        playlistUrls: List<String> = listOf("https://p.example/a.m3u"),
        orderedIds: List<String> = listOf("ch1", "ch2"),
        guideSources: List<String> = listOf("https://g.example/epg.xml"),
        stamps: Map<String, String> = mapOf("https://g.example/epg.xml" to "1"),
        profileId: String = "p1",
        kids: String = "p1|-1|false",
        visibleIds: List<String> = listOf("ch1", "ch2"),
        day: Int = 0,
    ) = SportsMatchSeed.key(
        matchKey = matchKey,
        playlistUrls = playlistUrls,
        orderedChannelIds = orderedIds,
        guideSources = guideSources,
        guideStamps = stamps,
        profileId = profileId,
        kidsIdentity = kids,
        visibleChannelIds = visibleIds,
        dayOffset = day,
    )

    @Test
    fun `encode and decode round-trip ids only`() {
        val now = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 23, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val raw = SportsMatchSeed.encode(
            key = key(),
            dayOffset = 0,
            matches = mapOf("card1" to listOf(channel("ch1"), channel("ch2"))),
            nowMs = now,
        )!!
        assertFalse(
            "no channel name or URL travels in the store",
            raw.contains("Channel ch1") || raw.contains("playlist.test"),
        )
        val store = SportsMatchSeed.decode(raw)!!
        assertEquals(key(), store.key)
        assertEquals(now, store.savedAtMs)
        assertEquals(mapOf("card1" to listOf("ch1", "ch2")), store.matches)
        val resolved = SportsMatchSeed.resolve(store, mapOf("ch2" to channel("ch2")))
        assertEquals("unknown ids are dropped from the seed", listOf("ch2"), resolved.getValue("card1").map { it.id })
    }

    @Test
    fun `per-card broadcast digests round-trip without storing broadcast names`() {
        val now = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 23, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val raw = SportsMatchSeed.encode(
            key = key(),
            dayOffset = 0,
            matches = mapOf("card1" to listOf(channel("ch1"))),
            nowMs = now,
            broadcasts = mapOf("card1" to listOf("ESPN", "ESPN2")),
        )!!
        assertFalse("broadcast names are only stored as digests", raw.contains("ESPN"))
        val store = SportsMatchSeed.decode(raw)!!
        assertEquals(
            SportsMatchSeed.broadcastDigest(listOf("ESPN", "ESPN2")),
            store.broadcasts["card1"],
        )
        assertNotEquals(
            SportsMatchSeed.broadcastDigest(listOf("ESPN")),
            store.broadcasts["card1"],
        )
        assertTrue("a legacy store without digests still decodes", store.broadcasts.isNotEmpty())
    }

    @Test
    fun `every identity term changes the key`() {
        val base = key()
        listOf(
            key(matchKey = "other cards"),
            key(playlistUrls = listOf("https://p.example/b.m3u")),
            key(orderedIds = listOf("ch2", "ch1")),
            key(guideSources = listOf("https://g.example/other.xml")),
            key(stamps = mapOf("https://g.example/epg.xml" to "2")),
            key(profileId = "p2"),
            key(kids = "p2|10|true"),
            key(visibleIds = listOf("ch1")),
            key(day = 1),
        ).forEach { changed -> assertNotEquals(base, changed) }
        assertTrue(
            "only the slate digest may differ for an incremental paint",
            SportsMatchSeed.sameIdentityExceptSlate(base, key(matchKey = "partial")),
        )
        assertFalse(SportsMatchSeed.sameIdentityExceptSlate(base, key(profileId = "p2")))
    }

    @Test
    fun `ttl and day mismatch expire the seed`() {
        val now = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 23, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val fresh = SportsMatchSeed.Store(key = key(), savedAtMs = now - 6L * 60L * 60L * 1000L, dayOffset = 0)
        assertTrue(SportsMatchSeed.isFresh(fresh, key(), 0, now))
        assertFalse(
            "more than six hours old misses",
            SportsMatchSeed.isFresh(fresh.copy(savedAtMs = fresh.savedAtMs - 1L), key(), 0, now),
        )
        assertFalse("another day misses", SportsMatchSeed.isFresh(fresh, key(), 1, now))
    }

    @Test
    fun `oversize and corrupt shapes are rejected`() {
        val tooMany = (0 until SportsMatchSeed.MAX_CARDS + 1).associate { "card$it" to listOf(channel("ch$it")) }
        assertNull(
            "an oversize slate is not stored",
            SportsMatchSeed.encode("k", 0, tooMany, 1L),
        )
        assertNull("corrupt JSON is a miss, not a crash", SportsMatchSeed.decode("{not json"))
    }
}
