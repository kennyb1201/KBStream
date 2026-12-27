package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Cached Instant wins ties (spec F5).
 *
 * The ranker can see what an add-on claims and what every other add-on serves; it
 * cannot see the viewer's OWN account. Given two rows of the same quality, the one
 * TorBox already holds is a link away and the other is a torrent hunt, and
 * autoplay spends a bounded number of resolves - so an uncached row a couple of
 * places early can eat the budget the cached one needed.
 *
 * Two limits are pinned here because breaking either is worse than the slowness
 * this fixes: a cached row never passes a BETTER row (a cached 720p does not
 * jump an uncached 1080p), and the picker's list is left as it is (the input is
 * not reordered in place, so what is on screen keeps its order and its focus).
 */
class CachedInstantPromotionTest {

    private val cachedHash = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
    private val otherHash = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"

    private fun row(title: String, hash: String? = null, url: String? = null) =
        Stream(title = title, name = title, url = url, infoHash = hash)

    @Test
    fun `a cached hash row starts ahead of an equal neighbour`() {
        val uncached = row("Movie 1080p WEB-DL", hash = otherHash)
        val cached = row("Movie 1080p WEB-DL", hash = cachedHash)
        val ordered = CachedInstantPromotion.promote(
            listOf(uncached, cached),
            setOf(cachedHash),
            "en"
        )
        assertSame("the same objects, reordered", cached, ordered.first())
        assertSame(uncached, ordered[1])
    }

    @Test
    fun `a cached row never passes a better quality`() {
        val better = row("Movie 2160p WEB-DL", url = "https://cdn/4k.mkv")
        val cached = row("Movie 1080p WEB-DL", hash = cachedHash)
        val ordered = CachedInstantPromotion.promote(listOf(better, cached), setOf(cachedHash), "en")
        assertSame("a cached 1080p must not jump an uncached 4K", better, ordered.first())
    }

    @Test
    fun `a cached row never passes a row that declares English`() {
        val english = row("Movie 1080p English WEB-DL", url = "https://cdn/en.mkv")
        val silent = row("Movie 1080p WEB-DL", hash = cachedHash)
        val ordered = CachedInstantPromotion.promote(listOf(english, silent), setOf(cachedHash), "en")
        assertSame(
            "a language class is not a tie, whatever the account holds",
            english,
            ordered.first()
        )
    }

    @Test
    fun `a url-bearing row is never promoted on a hash it also carries`() {
        val direct = row("Movie 1080p WEB-DL", hash = cachedHash, url = "https://cdn/f.mp4")
        val hashRow = row("Movie 1080p WEB-DL", hash = otherHash)
        val ordered = CachedInstantPromotion.promote(listOf(direct, hashRow), setOf(cachedHash), "en")
        assertSame(
            "a row with its own link has nothing to wait for; its hash is not the reason " +
                "it would have started faster",
            direct,
            ordered.first()
        )
        assertFalse(CachedInstantPromotion.isCachedHash(direct, setOf(cachedHash)))
    }

    @Test
    fun `a hash nobody answered about keeps its place`() {
        val unknown = row("Movie 1080p WEB-DL", hash = otherHash)
        val cached = row("Movie 1080p WEB-DL", hash = cachedHash)
        val input = listOf(unknown, cached)
        val ordered = CachedInstantPromotion.promote(input, emptySet(), "en")
        assertSame("no verdict, no move", unknown, ordered.first())
        assertSame("and the list it was given is the list it answered", input, ordered)
    }

    @Test
    fun `promotion is inside one tier only`() {
        // Two 1080p silent rows, then two 2160p silent rows: the cached 1080p may
        // not cross into the 4K run, and the cached 4K has to lead its own.
        val a = row("Movie 1080p WEB-DL", hash = otherHash)
        val b = row("Movie 1080p WEB-DL", hash = cachedHash)
        val c = row("Movie 2160p WEB-DL", hash = otherHash)
        val d = row("Movie 2160p WEB-DL", hash = cachedHash)
        val ordered = CachedInstantPromotion.promote(listOf(a, b, c, d), setOf(cachedHash), "en")
        assertEquals(listOf(b, a, d, c), ordered)
        assertEquals(3, StreamRanker.resolutionRank(a))
        assertEquals(5, StreamRanker.resolutionRank(c))
    }

    @Test
    fun `an already-promoted list is answered as itself`() {
        val cached = row("Movie 1080p WEB-DL", hash = cachedHash)
        val uncached = row("Movie 1080p WEB-DL", hash = otherHash)
        val same = listOf(cached, uncached)
        assertSame(
            "a list that needs no move is not copied; callers keep the object they passed",
            same,
            CachedInstantPromotion.promote(same, setOf(cachedHash), "en")
        )
    }

    @Test
    fun `the tier is resolution, language class and the known-bad verdict`() {
        val plain = row("Movie 1080p WEB-DL")
        val english = row("Movie 1080p English WEB-DL")
        val cam = row("Movie 1080p CAM")
        assertTrue(CachedInstantPromotion.tierOf(plain, "en") != CachedInstantPromotion.tierOf(english, "en"))
        assertTrue(CachedInstantPromotion.tierOf(plain, "en") != CachedInstantPromotion.tierOf(cam, "en"))
        // A row that says nothing about audio is the SILENT tier. It used to
        // share 0 with a foreign-declaring row (6918, F2).
        assertEquals(
            listOf(3, StreamRanker.LANG_SILENT, 0),
            CachedInstantPromotion.tierOf(plain, "en")
        )
    }
}
