package com.kennyb1201.kbstream.ui.components

import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbImageAsset
import com.kennyb1201.kbstream.data.tmdb.TmdbImagesResponse
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.bestLogoPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The three answers every landscape card depends on, and the one thing they
 * cannot fail loudly at: the string the artwork is filed under.
 *
 * The writer and the reader live in different files - the rail builders inside
 * `HomeViewModel`, the card in `HomeScreen`, the folder screens in `ui/kb` - and
 * are never compiled against each other, so a drifted format produces no error
 * at all: cards quietly fall back to their add-on backdrop, and every rebuild
 * re-resolves artwork the app had already resolved. These pin the shape rather
 * than the mechanism; if it ever has to change, the failure is the point.
 *
 * The rank a pinned "Top ... Today" row shows is pinned the same way, for the
 * same reason: the card that draws the number and the rail that declares itself
 * a ranking are in different files, and a number on a row that is not a standing
 * is a lie about the row.
 */
class LandscapeArtTest {

    private val blank = null to null

    private fun request(
        id: String = "tt1",
        type: String = "movie",
        addonBackdrop: String? = null,
        tmdbOnly: Boolean = false
    ) = LandscapeArtRequest(
        id = id,
        type = type,
        addonBackdrop = addonBackdrop,
        tmdbOnly = tmdbOnly
    )

    // ---- the key ---------------------------------------------------------

    @Test
    fun `the key is the media type and the id joined by a colon`() {
        assertEquals("movie:tmdb:603", landscapeArtKey("movie", "tmdb:603"))
        assertEquals("series:tt0944947", landscapeArtKey("series", "tt0944947"))
    }

    @Test
    fun `the type is part of the identity, not decoration`() {
        // A TMDB id and an add-on's id for a show can be the same string; the
        // type is what keeps a film's backdrop off a show's card.
        assertNotEquals(
            landscapeArtKey("movie", "603"),
            landscapeArtKey("series", "603")
        )
    }

    @Test
    fun `an id that carries its own separator is not split again`() {
        // Add-on rails namespace their ids ("tmdb:603"), so a real key holds
        // more than one colon. The key is opaque: built and compared, never
        // taken apart - a caller that split on ':' would read the namespace as
        // the type and never match a filed entry.
        assertEquals("movie:tmdb:603", landscapeArtKey("movie", "tmdb:603"))
        assertNotEquals(
            landscapeArtKey("movie", "tmdb:603"),
            landscapeArtKey("movie", "tmdb")
        )
    }

    @Test
    fun `every spelling of a medium files under one key`() {
        // The type in the key is the type the artwork was looked up BY, so a
        // show typed "tv" by one add-on and "series" by another shares a single
        // entry instead of paying a second lookup for the second spelling.
        listOf("movie", "anime.movie").forEach { type ->
            assertEquals("movie:603", landscapeArtKey(type, "603"))
        }
        listOf("series", "show", "tv", "anime", "anime.series").forEach { type ->
            assertEquals("series:603", landscapeArtKey(type, "603"))
        }
        // Case and padding are the same type, not a new entry.
        assertEquals("movie:603", landscapeArtKey("  MOVIE ", "603"))
    }

    @Test
    fun `a type TMDB cannot name still gets a key`() {
        // The key has to be derivable whatever the type is, or an entry filed
        // as "no artwork" would be invisible to the reader and the item would
        // be re-attempted on every build.
        assertEquals("channel:7", landscapeArtKey("channel", "7"))
        assertEquals("channel:7", landscapeArtKey("CHANNEL", "7"))
    }

    @Test
    fun `a request keys itself the same way the card reads it`() {
        assertEquals("movie:tt1", request(id = "tt1", type = "movie").key)

        val meta = MetaPreview(id = "tmdb:603", type = "movie", name = "A Film")
        assertEquals(landscapeArtKey(meta.type, meta.id), meta.landscapeArtKey())
    }

    // ---- what TMDB offers ------------------------------------------------

    @Test
    fun `a detail with no images offers nothing`() {
        assertEquals(blank, (null as TmdbDetail?).landscapeArtUrls())
        assertEquals(blank, TmdbDetail(id = 1).landscapeArtUrls())
    }

    @Test
    fun `the backdrop offered is the alternate, not the hero's primary`() {
        val detail = TmdbDetail(
            id = 603,
            backdropPath = "/primary.jpg",
            images = TmdbImagesResponse(
                backdrops = listOf(
                    TmdbImageAsset(filePath = "/primary.jpg"),
                    TmdbImageAsset(filePath = "/alt.jpg")
                )
            )
        )

        assertEquals(
            TmdbRepository.BACKDROP_BASE_CARD + "/alt.jpg",
            detail.landscapeArtUrls().first
        )
    }

    @Test
    fun `the logo offered is TMDB's English wordmark`() {
        val detail = TmdbDetail(
            id = 603,
            images = TmdbImagesResponse(
                logos = listOf(TmdbImageAsset(filePath = "/logo.png", iso6391 = "en"))
            )
        )

        assertEquals(
            TmdbRepository.LOGO_CARD_BASE + "/logo.png",
            detail.landscapeArtUrls().second
        )
    }

    @Test
    fun `an untagged logo is offered as neutral but a foreign logo is never offered`() {
        // Batch B1: English first, then TMDB's `null` (language not set) as a
        // neutral fallback; foreign-tagged art is still dropped.
        val untaggedOnly = TmdbDetail(
            id = 603,
            images = TmdbImagesResponse(
                logos = listOf(TmdbImageAsset(filePath = "/native.png", iso6391 = null))
            )
        )
        assertEquals("/native.png", untaggedOnly.bestLogoPath())
        assertEquals(
            TmdbRepository.LOGO_CARD_BASE + "/native.png",
            untaggedOnly.landscapeArtUrls().second
        )

        val foreignOnly = TmdbDetail(
            id = 603,
            images = TmdbImagesResponse(
                logos = listOf(TmdbImageAsset(filePath = "/ja.png", iso6391 = "ja"))
            )
        )
        assertNull(foreignOnly.bestLogoPath())
        assertNull(foreignOnly.landscapeArtUrls().second)
    }

    @Test
    fun `an English logo wins even when an untagged one is better voted`() {
        val detail = TmdbDetail(
            id = 603,
            images = TmdbImagesResponse(
                logos = listOf(
                    TmdbImageAsset(filePath = "/native.png", iso6391 = null, voteAverage = 9.9),
                    TmdbImageAsset(filePath = "/en.png", iso6391 = "en", voteAverage = 1.0)
                )
            )
        )
        assertEquals("/en.png", detail.bestLogoPath())
    }

    @Test
    fun `a neutral logo source is carried into the verdict`() {
        val detail = TmdbDetail(
            id = 603,
            images = TmdbImagesResponse(
                logos = listOf(TmdbImageAsset(filePath = "/native.png", iso6391 = null))
            )
        )
        val sources = detail.landscapeArtSources()
        assertEquals(LandscapeLogoSource.NEUTRAL, sources.tmdbLogoSource)
        val art = decideLandscapeArt(sources, request())
        assertEquals(LandscapeLogoSource.NEUTRAL, art.logoSource)
    }

    @Test
    fun `diagnostics count verdicts, suppression causes and logo sources`() {
        LandscapeArtTelemetry.resetForTest()
        try {
            decideLandscapeArt(
                LandscapeArtSources(tmdbClean = "clean", tmdbLogo = "en"),
                request()
            )
            decideLandscapeArt(LandscapeArtSources(tmdbClean = "clean"), request())
            decideLandscapeArt(
                LandscapeArtSources(
                    tmdbFallback = "en",
                    tmdbLogo = "neutral",
                    tmdbLogoSource = LandscapeLogoSource.NEUTRAL
                ),
                request()
            )
            decideLandscapeArt(
                LandscapeArtSources(fanartThumb = "thumb", fanartLogo = "fanart-logo"),
                request()
            )
            decideLandscapeArt(
                LandscapeArtSources(),
                request(addonBackdrop = "addon")
            )
            decideLandscapeArt(LandscapeArtSources(), request())
            val line = LandscapeArtTelemetry.line()
            assertTrue(
                line,
                line.contains(
                    "clean+logo=1 clean+title=1 en-rescue=0 baked-known=2 " +
                        "baked-no-logo=1 unresolved=1"
                )
            )
            assertTrue(line, line.contains("thumb=1"))
            assertTrue(line, line.contains("logo-src[en=1 neutral=1 fanart=1]"))
        } finally {
            LandscapeArtTelemetry.resetForTest()
        }
    }

    // ---- the merge -------------------------------------------------------

    @Test
    fun `TMDB's backdrop and TMDB's logo are the card's art`() {
        // The two halves are both TMDB's now: the add-on's background is usually
        // the same primary image the hero is showing, so TMDB's alternate wins,
        // and TMDB's English wordmark is the card's logo.
        assertEquals(
            "tmdb-backdrop" to "tmdb-logo",
            landscapeArtEntry(
                tmdbArt = "tmdb-backdrop" to "tmdb-logo",
                request = request(addonBackdrop = "addon-backdrop")
            )
        )
    }

    @Test
    fun `the add-on's clearlogo is never the card's logo`() {
        // The request no longer carries a logo at all, so this pins the type as
        // much as the rule: a catalog's `logo` is a bare URL with no language on
        // it, and a localized catalog ships its own locale's wordmark - which is
        // how a foreign clearlogo reached the cards even after the TMDB pick was
        // made English-only. There is nothing to test the language against, so
        // the untestable source is not drawn.
        assertNull(
            "a logo with no clean art fallback is never paired with baked art",
            landscapeArtEntry(
                tmdbArt = null to "tmdb-logo",
                request = request()
            ).second
        )
        // No English TMDB mark means NO mark, not the add-on's of unknown
        // language - and a fallback never pairs a logo over its own art.
        assertNull(
            landscapeArtEntry(
                tmdbArt = blank,
                request = request(addonBackdrop = "addon-backdrop")
            ).second
        )
        assertNull(
            landscapeArtEntry(
                tmdbArt = null to "tmdb-logo",
                request = request()
            ).second
        )
    }

    @Test
    fun `the add-on's backdrop is a baked fallback with no corner pair`() {
        val art = decideLandscapeArt(
            LandscapeArtSources(),
            request(addonBackdrop = "addon-backdrop")
        )
        assertEquals("addon-backdrop", art.backdropUrl)
        assertNull(art.logoUrl)
        assertEquals(true, art.baked)
        assertEquals(
            "addon-backdrop" to null,
            landscapeArtEntry(
                tmdbArt = blank,
                request = request(addonBackdrop = "addon-backdrop")
            )
        )
    }

    @Test
    fun `clean art with corner logo is the house style and an en fallback rescues a known logo`() {
        val clean = decideLandscapeArt(
            LandscapeArtSources(tmdbClean = "clean", tmdbLogo = "logo", tmdbFallback = "en"),
            request()
        )
        assertEquals("clean" to "logo", clean.toPair())
        assertEquals(false, clean.baked)

        val rescued = decideLandscapeArt(
            LandscapeArtSources(tmdbFallback = "en", tmdbLogo = "logo"),
            request()
        )
        assertEquals("en" to "logo", rescued.toPair())
        assertEquals(false, rescued.baked)
        assertEquals(LandscapeArtSource.TMDB_EN_RESCUE, rescued.source)

        val noKnownLogo = decideLandscapeArt(
            LandscapeArtSources(tmdbFallback = "en"),
            request()
        )
        assertEquals("en" to null, noKnownLogo.toPair())
        assertEquals(true, noKnownLogo.baked)
        assertEquals(LandscapeArtSource.TMDB_BAKED, noKnownLogo.source)
    }

    @Test
    fun `foreign fanart is dropped and clean backgrounds rank before baked art`() {
        val foreign = com.kennyb1201.kbstream.data.fanart.FanartImage(
            "https://x/fr.jpg",
            lang = "fr",
            likes = 99
        )
        val textless = com.kennyb1201.kbstream.data.fanart.FanartImage(
            "https://x/clean.jpg",
            lang = null,
            likes = 1
        )
        assertEquals(
            textless,
            com.kennyb1201.kbstream.data.fanart.pickFanartLandscapeImage(
                listOf(foreign, textless),
                com.kennyb1201.kbstream.data.fanart.FanartLandscapeSlot.Background
            )
        )
        assertNull(
            com.kennyb1201.kbstream.data.fanart.pickFanartLandscapeImage(
                listOf(foreign),
                com.kennyb1201.kbstream.data.fanart.FanartLandscapeSlot.Logo
            )
        )
    }

    @Test
    fun `a blank add-on field is a missing one`() {
        assertEquals(
            blank,
            landscapeArtEntry(
                tmdbArt = blank,
                request = request(addonBackdrop = "   ")
            )
        )
    }

    @Test
    fun `a pinned rail never falls back to the add-on's art`() {
        // The add-on's backgrounds on those rails carry burned-in promo text.
        // The entry is still written - with BLANK markers, because "no entry"
        // is how a rail says "resolve me again" - and LandscapeCard treats
        // blank exactly like missing.
        val pinned = request(
            addonBackdrop = "promo-backdrop",
            tmdbOnly = true
        )

        assertEquals("" to "", landscapeArtEntry(tmdbArt = blank, request = pinned))
        assertEquals(
            "tmdb-backdrop" to "",
            landscapeArtEntry(tmdbArt = "tmdb-backdrop" to null, request = pinned)
        )
    }

    @Test
    fun `an entry is written for every request, empty answer included`() {
        // The map entry's PRESENCE is what stops a rebuild resolving the same
        // title again, so an item TMDB has nothing for has to be filed too.
        val entry = landscapeArtEntry(tmdbArt = blank, request = request())
        assertNull(entry.first)
        assertNull(entry.second)
    }

    // ── the number a ranked row shows ───────────────────────────────────────

    @Test
    fun `a ranked rail numbers its cards from one`() {
        assertEquals(1, landscapeRank(ranked = true, index = 0))
        assertEquals(2, landscapeRank(ranked = true, index = 1))
        assertEquals((1..10).toList(), (0 until 10).map { landscapeRank(true, it) })
    }

    @Test
    fun `an unranked rail numbers nothing`() {
        // Every row that is not a standing - a genre row, a discovery row, an
        // add-on's own catalog - keeps its artwork clean. A "3" on one of them
        // would be a claim the row never made.
        assertNull(landscapeRank(ranked = false, index = 0))
        assertNull(landscapeRank(ranked = false, index = 9))
    }

    @Test
    fun `the number is the card's place on screen, so nothing is skipped`() {
        // The rank is read off the items the viewport is showing, not off what
        // the add-on sent: a title the digital-release filter or the kids
        // ceiling dropped leaves no gap, and 1..N keeps matching the row.
        val survivors = listOf("kept-a", "kept-b", "kept-c", "kept-d")
        assertEquals(
            listOf(1, 2, 3, 4),
            survivors.mapIndexed { index, _ -> landscapeRank(ranked = true, index = index) }
        )
    }
}
