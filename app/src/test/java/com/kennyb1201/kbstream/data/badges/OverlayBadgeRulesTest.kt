package com.kennyb1201.kbstream.data.badges

import com.kennyb1201.kbstream.data.debrid.TorBoxCachedBadges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The overlay catch-up's decisions (spec 2026-12-11, overlay badges, F1/F2).
 *
 * The engine's pack pass is covered by [BadgeSessionTest]; this is the half the
 * catch-up adds: when to resolve at all, how the pack result and the Cached chip
 * are put together, and whether a late result may still paint.
 */
class OverlayBadgeRulesTest {

    private val fourK = StreamBadge(name = "4K", imageURL = "https://packs/4k.png")
    private val hdr = StreamBadge(name = "HDR", imageURL = "https://packs/hdr.png")
    private val cached = StreamBadge(
        name = TorBoxCachedBadges.BADGE_NAME,
        tagStyle = "filled",
        tagColor = "#1E7F4F",
        proven = true
    )

    @Test
    fun `a cached-only row needs the catch-up`() {
        assertTrue(OverlayBadgeRules.hasPackBadges(listOf(fourK)))
        assertFalse(OverlayBadgeRules.hasPackBadges(listOf(cached)))
        assertFalse(OverlayBadgeRules.hasPackBadges(emptyList()))
        assertTrue("the chip is matched by name, whatever its case", OverlayBadgeRules.isCached(
            cached.copy(name = "cached")
        ))
    }

    @Test
    fun `pack badges come first and the incoming cached chip is kept once`() {
        val merged = OverlayBadgeRules.mergeWithCached(listOf(fourK, hdr), listOf(cached))

        assertEquals(listOf(fourK, hdr, cached), merged)
        assertEquals(1, merged.count(OverlayBadgeRules::isCached))
    }

    @Test
    fun `a pack chip named cached never mints and never suppresses the proven one`() {
        val packCached = StreamBadge(name = "cached", imageURL = "https://packs/cached.png")
        assertFalse("an unproven pack chip is not a cached claim", OverlayBadgeRules.isCached(packCached))

        val merged = OverlayBadgeRules.mergeWithCached(listOf(fourK, packCached), listOf(cached))
        assertEquals("the pack Cached chip is dropped, the proven chip kept once", listOf(fourK, cached), merged)
        assertEquals(1, merged.count(OverlayBadgeRules::isCached))

        val unproven = OverlayBadgeRules.mergeWithCached(listOf(fourK, packCached), emptyList())
        assertEquals("a pack cannot mint Cached on an unproven row", listOf(fourK), unproven)
    }

    @Test
    fun `no pack match keeps the cached chip and adds nothing`() {
        val incoming = listOf(cached)

        assertEquals(incoming, OverlayBadgeRules.mergeWithCached(emptyList(), incoming))
    }

    @Test
    fun `a row with no chips stays empty`() {
        assertEquals(emptyList<StreamBadge>(), OverlayBadgeRules.mergeWithCached(emptyList(), emptyList()))
    }

    @Test
    fun `only the same generation and the same url may paint`() {
        assertTrue(OverlayBadgeRules.stillCurrent(2, 2, "https://a", "https://a"))
        assertFalse(
            "a source switch bumps the generation",
            OverlayBadgeRules.stillCurrent(1, 2, "https://a", "https://a")
        )
        assertFalse(
            "and a stale url is stale even without a bump",
            OverlayBadgeRules.stillCurrent(2, 2, "https://a", "https://b")
        )
        assertFalse(OverlayBadgeRules.stillCurrent(0, 0, "https://a", null))
    }

    @Test
    fun `a row with no link of its own is judged by its generation alone`() {
        // Spec 2026-12-14, F2: a TorBox Instant row is a hash. It has no URL to
        // compare, and before this rule its catch-up was dropped outright, so the
        // overlay never resolved it. The generation is still the fence: leaving
        // a source bumps it, and a bumped one may not paint.
        assertTrue(OverlayBadgeRules.stillCurrent(4, 4, null, "https://a"))
        assertTrue(OverlayBadgeRules.stillCurrent(4, 4, null, null))
        assertFalse(
            "a source switch is still caught without a captured url",
            OverlayBadgeRules.stillCurrent(3, 4, null, "https://a")
        )
    }
}
