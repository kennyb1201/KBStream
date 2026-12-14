package com.kennyb1201.kbstream.ui.playback

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Splash art on its own fast path (spec 2026-12-14, F1).
 *
 * The field report: a Continue Watching press for a show that aired the night
 * before painted the plain title for 82-158 s. The cover splash reads the
 * resolved-art maps, and those were filled only by DetailScreen - whose load sat
 * behind BingeCat's watched leg. F1 gives the splash its own cached read.
 *
 * The "should it ask at all" half is pure ([splashArtNeed]) and is tested by
 * behaviour below; the other half is the wiring in MainActivity, pinned at the
 * bottom of this file.
 */
class SplashArtContractTest {

    private val key = "series:tt1234567"

    // ── F1: when the splash asks for art ───────────────────────────────────

    @Test
    fun `empty maps and nothing carried asks for both halves`() {
        val need = splashArtNeed(
            key = key,
            clearLogos = emptyMap(),
            backdrops = emptyMap(),
            carriedLogo = null,
            carriedBackdrop = null
        )
        assertTrue("the field case: a CW row carries neither", need.clearLogo)
        assertTrue("both come from the one cached record", need.backdrop)
        assertTrue(need.any)
    }

    @Test
    fun `art the launch carried is never fetched again`() {
        val need = splashArtNeed(
            key = key,
            clearLogos = emptyMap(),
            backdrops = emptyMap(),
            carriedLogo = "https://image.tmdb.org/t/p/original/x.png",
            carriedBackdrop = "https://image.tmdb.org/t/p/original/y.jpg"
        )
        assertFalse("carried still wins - the map is the fallback", need.any)
    }

    @Test
    fun `a map that already answers asks for nothing`() {
        val need = splashArtNeed(
            key = key,
            clearLogos = mapOf(key to "https://image.tmdb.org/t/p/original/x.png"),
            backdrops = mapOf(key to "https://image.tmdb.org/t/p/original/y.jpg"),
            carriedLogo = null,
            carriedBackdrop = null
        )
        assertFalse("Detail landed first, or an earlier splash did", need.any)
    }

    @Test
    fun `only the missing half is asked for`() {
        val logoOnly = splashArtNeed(
            key = key,
            clearLogos = mapOf(key to "https://image.tmdb.org/t/p/original/x.png"),
            backdrops = emptyMap(),
            carriedLogo = null,
            carriedBackdrop = null
        )
        assertFalse(logoOnly.clearLogo)
        assertTrue(logoOnly.backdrop)
        assertEquals("backdrop", logoOnly.label())

        val backdropOnly = splashArtNeed(
            key = key,
            clearLogos = emptyMap(),
            backdrops = mapOf(key to "https://image.tmdb.org/t/p/original/y.jpg"),
            carriedLogo = null,
            carriedBackdrop = null
        )
        assertTrue(backdropOnly.clearLogo)
        assertFalse(backdropOnly.backdrop)
        assertEquals("logo", backdropOnly.label())
    }

    @Test
    fun `blank art is absent art`() {
        val need = splashArtNeed(
            key = key,
            clearLogos = mapOf(key to ""),
            backdrops = mapOf(key to ""),
            carriedLogo = "",
            carriedBackdrop = "   "
        )
        assertTrue("a blank URL is what the plain title came from", need.clearLogo)
        assertTrue(need.backdrop)
        assertEquals("logo+backdrop", need.label())
    }

    @Test
    fun `another title's art is not this splash's answer`() {
        val need = splashArtNeed(
            key = key,
            clearLogos = mapOf("series:tt9999999" to "https://image.tmdb.org/t/p/x.png"),
            backdrops = emptyMap(),
            carriedLogo = null,
            carriedBackdrop = null
        )
        assertTrue("maps are keyed type:id, so a neighbour cannot cover this", need.clearLogo)
    }

    // ── F1: the wiring the pins above are worth nothing without ────────────

    @Test
    fun `the splash resolves its own art, from the cached door, once`() {
        val activity = source(MAIN)
        assertTrue(
            "one fetch helper, shared with the picker route",
            activity.contains("internal suspend fun fetchSplashArt(") &&
                activity.contains(".fetchEnrichedMetaCached(")
        )
        val helper = activity
            .substringAfter("internal suspend fun fetchSplashArt(", "")
            .substringBefore("\ninternal ")
        assertTrue("the helper is not empty", helper.length > 200)
        assertFalse(
            "never the live network door: no quota burn for a loading screen",
            helper.contains("fetchEnrichedMeta(") || helper.contains(".fetchMeta(")
        )
        assertTrue(
            "the effect is keyed on the splash's own title",
            activity.contains("LaunchedEffect(splashArtTarget?.key)")
        )
        assertTrue(
            "and all three splash branches feed it, TV and phone alike",
            activity.contains("detailAutoPlay != null -> SplashArtTarget(") &&
                activity.contains("pending != null -> SplashArtTarget(") &&
                activity.contains("playerSplash != null -> SplashArtTarget(")
        )
        assertTrue(
            "a dismissal re-runs nothing and an arrival recomposes the cover",
            activity.contains("resolvedDetailClearLogos[target.key] = it") &&
                activity.contains("resolvedDetailBackdrops[target.key] = it")
        )
    }

    @Test
    fun `the paste can read what the splash art read did`() {
        val activity = source(MAIN)
        assertTrue(
            "one line, with the need, the halves found and the ms",
            activity.contains("\"splash art: key=") &&
                activity.contains("need=\${need.label()}") &&
                activity.contains("ms=\${android.os.SystemClock.elapsedRealtime() - startedAt}")
        )
        assertTrue(
            "a title with no record says so instead of failing silently",
            activity.contains("need=\${need.label()} result=none")
        )
    }

    // ── helpers ────────────────────────────────────────────────────────────

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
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

    private val sourceRoot: File by lazy { findSourceRoot() }

    private companion object {
        const val MAIN = "com/kennyb1201/kbstream/MainActivity.kt"
    }
}
