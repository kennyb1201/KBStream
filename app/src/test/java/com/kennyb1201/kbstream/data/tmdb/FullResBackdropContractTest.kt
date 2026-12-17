package com.kennyb1201.kbstream.data.tmdb

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Full-resolution backdrops, and where they are allowed to appear.
 *
 * A backdrop drawn across a whole 3840px panel was being pulled at w1280 - a
 * 3x upscale. The rule that fixes it is a pure function over URL shapes
 * ([TmdbRepository.fullResBackdropUrl]), so the shapes are executed here; the
 * half a unit test cannot reach is WHERE it is applied, because the fix is
 * worthless if it also drags the card surfaces up with it: those are the
 * high-count surfaces, and w1280 is already more pixels than a card shows. So
 * the second half of this file is the repo's usual source contract - the three
 * full-screen sites call the rule, and the card sites (LandscapeArt's rail
 * cards, the BYW featured strip, the hero artwork resolver that feeds both)
 * still build w1280.
 */
class FullResBackdropContractTest {

    private fun readSource(path: String): String {
        val file = File(findSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    // ── the rule ───────────────────────────────────────────────────────────

    @Test
    fun `an absent or blank url stays null`() {
        assertNull(TmdbRepository.fullResBackdropUrl(null))
        assertNull(TmdbRepository.fullResBackdropUrl(""))
        assertNull(TmdbRepository.fullResBackdropUrl("   "))
    }

    @Test
    fun `a bare tmdb path resolves against the full-size base`() {
        // Add-on metas and history rows carry these; Coil cannot load a path.
        assertEquals(
            "https://image.tmdb.org/t/p/original/abc.jpg",
            TmdbRepository.fullResBackdropUrl("/abc.jpg")
        )
        assertEquals(
            "https://image.tmdb.org/t/p/original/abc.jpg",
            TmdbRepository.fullResBackdropUrl("abc.jpg")
        )
    }

    @Test
    fun `every tmdb size becomes original, the file left alone`() {
        listOf("w1280", "w780", "w500", "w185", "original").forEach { size ->
            assertEquals(
                "the $size URL must be served at full resolution",
                "https://image.tmdb.org/t/p/original/abc.jpg",
                TmdbRepository.fullResBackdropUrl(
                    "https://image.tmdb.org/t/p/$size/abc.jpg"
                )
            )
        }
        // http, not https: TMDB's host either way, so it is still ours to size.
        assertEquals(
            "https://image.tmdb.org/t/p/original/abc.jpg",
            TmdbRepository.fullResBackdropUrl("http://image.tmdb.org/t/p/w1280/abc.jpg")
        )
    }

    @Test
    fun `art that is not tmdb's is returned untouched`() {
        // Rewriting the host of someone else's URL would turn working art into a
        // 404, so anything off TMDB's image host is left exactly as it came in.
        listOf(
            "https://assets.fanart.tv/fanart/movies/1/backdrop/abc.jpg",
            "https://cdn.example.com/art/t/p/w1280-abc.jpg",
            "http://images.example.org/backdrop.jpg"
        ).forEach { url ->
            assertEquals(url, TmdbRepository.fullResBackdropUrl(url))
        }
    }

    @Test
    fun `the default backdrop base is a second constant, not a change to the first`() {
        assertEquals("https://image.tmdb.org/t/p/w1280", TmdbRepository.BACKDROP_BASE)
        assertEquals("https://image.tmdb.org/t/p/original", TmdbRepository.BACKDROP_BASE_FULL)
        assertEquals("https://image.tmdb.org/t/p/w780", TmdbRepository.BACKDROP_BASE_CARD)
        assertEquals("https://image.tmdb.org/t/p/w500", TmdbRepository.POSTER_BASE)
        assertEquals("https://image.tmdb.org/t/p/w342", TmdbRepository.POSTER_BASE_CARD)
        assertEquals("https://image.tmdb.org/t/p/w185", TmdbRepository.PROFILE_BASE)
        assertEquals("https://image.tmdb.org/t/p/w780", TmdbRepository.LOGO_BASE)
    }

    // ── where it is used ───────────────────────────────────────────────────

    @Test
    fun `the splash is tier-capped and the detail hero uses the w1280 rung`() {
        val splash = readSource(SPLASH)
        assertTrue(
            "the player's loading splash chooses its decode box and rung from the device tier",
            splash.contains("splashBackdropSize(PlayerMemoryBudget.of(context).totalRamBytes)") &&
                splash.contains("fallbackUrl = TmdbRepository.backdropAtWidth(backdropUrl, spec.rungBase)")
        )
        assertTrue(
            "the splash request is capped, hardware-opted-in and remembered",
            splash.contains(".size(spec.width, spec.height)") &&
                splash.contains(".allowBackdropHardware(context)") &&
                splash.contains("remember(resolvedBackdrop, spec.width, spec.height)")
        )
        assertFalse(
            "the splash must not pull the original rung unconditionally",
            splash.contains("fullResBackdropUrl(backdropUrl)")
        )
        // The Detail hero decodes at 1280x720, so `/original` only downloaded
        // bytes the decode threw away (perf audit, detail #4).
        val detail = readSource(DETAIL)
        assertTrue(
            "the detail hero builds its backdrop at the size it decodes",
            detail.contains("TmdbRepository.BACKDROP_BASE + it")
        )
        assertFalse(
            "the detail hero must not ask TMDB for an original it downsamples",
            detail.contains("fullResBackdropUrl")
        )

        val home = readSource(HOME_SCREEN)
        assertTrue(
            "the home hero asks for the w1280 rung where it draws it - the rung " +
                "under the viewer's own choice, which is sized for the same " +
                "reason the hero's own art is (see ImageOverrideArt): the hero " +
                "decodes at 1280x720 either way",
            home.contains("val backdropArt = imageOverrideBackdropUrl(") &&
                home.contains("fallbackUrl = TmdbRepository.backdropAtWidth(")
        )
        assertFalse(
            "the home hero must not ask TMDB for an original it downsamples",
            home.contains("fullResBackdropUrl")
        )
        assertTrue(
            "the poster rungs stay outside the upgrade - a poster is not a backdrop",
            home.contains("val backdrop = backdropArt")
        )
    }

    @Test
    fun `the splash's clearlogo keeps its sized base`() {
        // LOGO_BASE documents why: original wordmark PNGs run to megabytes and
        // are software-decoded for the brand analysis. Only the backdrop moves.
        val splash = readSource(SPLASH)
        assertTrue(
            splash.contains("absoluteTmdbArt(clearLogoUrl, TmdbRepository.LOGO_BASE)")
        )
        assertFalse(splash.contains("fullResBackdropUrl(clearLogoUrl)"))
    }

    @Test
    fun `the card surfaces build their backdrops at the card rung`() {
        val landscape = readSource(LANDSCAPE_ART)
        assertTrue(
            "the LandscapeArt rail card must use the w780 card rung",
            landscape.contains("TmdbRepository.cardBackdropUrl(")
        )
        assertFalse(
            "the LandscapeArt rail card is not a full-screen surface",
            landscape.contains("fullResBackdropUrl")
        )
        val byw = readSource(BYW)
        assertTrue(
            "the because-you-watched featured strip keeps TMDB's w1280 card size",
            byw.contains("TmdbRepository.BACKDROP_BASE + it")
        )
        assertFalse(
            "the because-you-watched strip is not a full-screen surface",
            byw.contains("fullResBackdropUrl")
        )
    }

    @Test
    fun `the hero artwork resolver still stores w1280`() {
        // The upgrade happens at the request, not in the resolved art: this URL
        // is what the rail cards and the Coil cache are keyed on, and the
        // resolver feeds both. 0.9.394 moved the hero's warm onto the display
        // size, which is a request size - it still does not rewrite what is
        // stored.
        val src = readSource(HERO_ARTWORK_REPO)
        assertTrue(
            "the hero artwork repository must keep resolving w1280",
            src.contains("TmdbRepository.BACKDROP_BASE + it")
        )
        assertFalse(
            "the stored hero URL is what everything else is keyed on",
            src.contains("fullResBackdropUrl")
        )
    }

    @Test
    fun `the home view model warms at the size it draws and still stores w1280`() {
        val src = readSource(HOME_VIEW_MODEL)
        assertTrue(
            "the view model still resolves the hero's own art at w1280",
            src.contains("TmdbRepository.BACKDROP_BASE + it")
        )
        // The upgrade belongs at the request(s) that draw full-screen, and
        // nowhere else - a call site that escaped the display path would drag a
        // card surface up with it, which is the thing this file exists to
        // prevent. Two hero requests, since 2026-12-10: the lookahead warm and
        // the readiness decode that publishes the art (both at the hero's own
        // size and URL, and both only when the hero is the surface drawing it).
        assertEquals(
            "the w1280 request belongs at the hero's requests, and only there",
            2,
            src.windowed("TmdbRepository.backdropAtWidth(".length)
                .count { it == "TmdbRepository.backdropAtWidth(" }
        )
        assertTrue(
            "and that request is the hero warm, asking for the URL the hero " +
                "draws: warming a different rung wrote an entry no draw could " +
                "read (the 0.9.393 paste measured hits=0 of 25 draws), because " +
                "Coil keys on the URL and the size together",
            src.contains(
                "val url = TmdbRepository.backdropAtWidth(artwork?.backdropUrl) ?: return"
            )
        )
        assertFalse(
            "the upgrade is never written back into stored art - the value the " +
                "lookup copy holds has to stay the URL everything else is keyed on",
            src.contains("backdropUrl = TmdbRepository.backdropAtWidth")
        )
        assertFalse(
            "the home view model must not ask TMDB for an original it downsamples",
            src.contains("fullResBackdropUrl")
        )
    }

    private companion object {
        const val SPLASH = "com/kennyb1201/kbstream/ui/components/AutoPlayLoadSplash.kt"
        const val DETAIL = "com/kennyb1201/kbstream/ui/detail/DetailScreen.kt"
        const val HOME_SCREEN = "com/kennyb1201/kbstream/ui/home/HomeScreen.kt"
        const val LANDSCAPE_ART = "com/kennyb1201/kbstream/ui/components/LandscapeArt.kt"
        const val BYW = "com/kennyb1201/kbstream/ui/player/BecauseYouWatched.kt"
        const val HERO_ARTWORK_REPO =
            "com/kennyb1201/kbstream/data/tmdb/TmdbHeroArtworkRepository.kt"
        const val HOME_VIEW_MODEL = "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
    }
}
