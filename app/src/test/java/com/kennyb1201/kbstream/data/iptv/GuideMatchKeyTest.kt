package com.kennyb1201.kbstream.data.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The durable no-match key (spec 2026-12-10, F3).
 *
 * The per-process nonce made every "no match" verdict from the previous process
 * inert, which was safe and made the expensive path routine: 525 unmatched
 * channels re-resolved on every cold start. The replacement has to answer the
 * nonce's question - "is this verdict still about these channels and this guide
 * content?" - from facts that survive a restart, and change exactly when those
 * facts change.
 */
class GuideMatchKeyTest {

    private val playlist = "https://provider.example/list.m3u"
    private val api = "https://provider.example/xmltv.php"

    private fun key(
        channelIds: List<String> = listOf("a", "b", "c"),
        guides: List<String> = listOf(api),
        stamps: Map<String, String> = mapOf(api to "1000")
    ): String = GuideMatchKey.negative(
        playlistUrl = playlist,
        playlistFingerprint = GuideMatchKey.playlistFingerprint(channelIds),
        guideUrls = guides,
        guideStamp = { url -> stamps[url] ?: "none-test" }
    )

    @Test
    fun `the same playlist and the same guide content reach the same key`() {
        assertEquals(
            "a restart must be able to trust yesterday's verdict",
            key(),
            key()
        )
    }

    @Test
    fun `a changed guide import stamp changes the key`() {
        assertNotEquals(
            "a reimport is exactly when an old no-match may be wrong",
            key(stamps = mapOf(api to "1000")),
            key(stamps = mapOf(api to "2000"))
        )
    }

    @Test
    fun `a changed playlist changes the key`() {
        val added = key(channelIds = listOf("a", "b", "c", "d"))
        val dropped = key(channelIds = listOf("a", "b"))
        val renamed = key(channelIds = listOf("a", "b", "c2"))
        assertNotEquals("a channel added", key(), added)
        assertNotEquals("a channel dropped", key(), dropped)
        assertNotEquals("a channel renamed", key(), renamed)
        assertEquals("order is identity, decided below", key(), key())
    }

    @Test
    fun `the fingerprint is over ids and their order, not just the count`() {
        assertEquals(
            "same list, same fingerprint",
            GuideMatchKey.playlistFingerprint(listOf("a", "b")),
            GuideMatchKey.playlistFingerprint(listOf("a", "b"))
        )
        assertNotEquals(
            "a swap is a different lineup",
            GuideMatchKey.playlistFingerprint(listOf("a", "b")),
            GuideMatchKey.playlistFingerprint(listOf("b", "a"))
        )
        assertNotEquals(
            "the separator keeps [ab, c] and [a, bc] apart",
            GuideMatchKey.playlistFingerprint(listOf("ab", "c")),
            GuideMatchKey.playlistFingerprint(listOf("a", "bc"))
        )
        assertTrue(
            "the count leads, so a fast reader can see the lineup's size",
            GuideMatchKey.playlistFingerprint(listOf("a", "b")).startsWith("2:")
        )
    }

    @Test
    fun `a different guide source set changes the key`() {
        assertNotEquals(
            key(guides = listOf(api)),
            key(guides = listOf(api, "https://other.example/x.xml"))
        )
        assertEquals(
            "the same sources in another order are the same guide set",
            key(guides = listOf(api, "https://other.example/x.xml")),
            key(
                guides = listOf("https://other.example/x.xml", api),
                stamps = mapOf(api to "1000", "https://other.example/x.xml" to "none-test")
            )
        )
    }

    @Test
    fun `the key is recognisable to the pruner`() {
        assertTrue(
            "the DAO drops stale negative rows with LIKE 'no-match:%'",
            key().startsWith("no-match:")
        )
        assertTrue("and the version is visible", key().startsWith(GuideMatchKey.PREFIX))
    }

    @Test
    fun `routine guide refreshes do not count as a material channel set change`() {
        val ids = (1..100).map { "ch$it" }.toSet()
        assertTrue("identical sets keep negatives", !GuideMatchRetentionRules.isMaterialChannelSetChange(ids, ids))
        val minorChurn = ids - "ch1" + "ch_new"
        assertTrue(
            "a couple of channel changes stay routine",
            !GuideMatchRetentionRules.isMaterialChannelSetChange(ids, minorChurn)
        )
    }

    @Test
    fun `a material channel set change rotates the negative key`() {
        val ids = (1..100).map { "ch$it" }.toSet()
        val vanished = ids - (1..GuideMatchRetentionRules.MATERIAL_CHANNEL_SYMMETRIC_DIFF).map { "ch$it" }.toSet()
        assertTrue(
            "a large drop is material",
            GuideMatchRetentionRules.isMaterialChannelSetChange(ids, vanished)
        )
        assertTrue(
            "a fresh guide channel set is material",
            GuideMatchRetentionRules.isMaterialChannelSetChange(emptySet(), setOf("a"))
        )
        assertTrue(
            "an empty replacement is material",
            GuideMatchRetentionRules.isMaterialChannelSetChange(setOf("a"), emptySet())
        )
        assertTrue(
            "two empty sets changed nothing",
            !GuideMatchRetentionRules.isMaterialChannelSetChange(emptySet(), emptySet())
        )
    }
}
