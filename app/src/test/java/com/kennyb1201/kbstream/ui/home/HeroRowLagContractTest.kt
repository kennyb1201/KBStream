package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.addon.Meta
import com.kennyb1201.kbstream.data.reporting.HeroSwitchTrace
import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hero row-lag fix Batches A, B and C. */
class HeroRowLagContractTest {

    private fun read(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                val candidate = File(dir, "${prefix}src/main/java/$path")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $path")
    }

    private fun between(source: String, start: String, end: String): String {
        val from = source.indexOf(start)
        assertTrue("missing anchor: $start", from >= 0)
        val to = source.indexOf(end, from)
        assertTrue("missing end: $end", to > from)
        return source.substring(from, to)
    }

    private val screen by lazy { read("com/kennyb1201/kbstream/ui/home/HomeScreen.kt") }
    private val viewModel by lazy { read("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt") }
    private val repository by lazy { read("com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt") }

    // Batch B: screen guard

    @Test
    fun `mismatch paints the preview title and suppresses resolved meta logo and trailer`() {
        val meta = Meta(id = "tmdb:1", type = "series", name = "Old Show", background = "/old.jpg")
        val paint = heroPaintForPreview(
            matched = false,
            previewName = "New Show",
            previewBackground = "/new.jpg",
            resolvedMeta = meta,
            resolvedDetail = TmdbDetail(id = 1, name = "Old Show"),
            resolvedBackdropUrl = "/held.jpg",
            resolvedLogoUrl = "/old-logo.png",
            resolvedTrailerKey = "old-trailer"
        )
        assertFalse(paint.matched)
        assertEquals("New Show", paint.title)
        assertNull(paint.meta)
        assertNull(paint.tmdbDetail)
        assertNull(paint.logoUrl)
        assertNull(paint.trailerKey)
        assertEquals("held backdrop", "/held.jpg", paint.backdropUrl)
    }

    @Test
    fun `matched publishes the resolved title meta logo trailer and backdrop`() {
        val meta = Meta(id = "tmdb:1", type = "series", name = "Old Show", background = "/old.jpg")
        val detail = TmdbDetail(id = 1, name = "Old Show")
        val paint = heroPaintForPreview(
            matched = true,
            previewName = "Preview Name",
            previewBackground = "/new.jpg",
            resolvedMeta = meta,
            resolvedDetail = detail,
            resolvedBackdropUrl = "/held.jpg",
            resolvedLogoUrl = "/logo.png",
            resolvedTrailerKey = "trailer"
        )
        assertTrue(paint.matched)
        assertEquals("Old Show", paint.title)
        assertEquals(meta, paint.meta)
        assertEquals(detail, paint.tmdbDetail)
        assertEquals("/logo.png", paint.logoUrl)
        assertEquals("trailer", paint.trailerKey)
        assertEquals("/held.jpg", paint.backdropUrl)
    }

    @Test
    fun `the screen paints only through the guard and active values`() {
        assertTrue(screen.contains("heroPaintForPreview("))
        assertTrue(screen.contains("matched = copySettled,"))
        assertTrue(screen.contains("val title = paint.title"))
        assertTrue(screen.contains("val activeMeta = paint.meta"))
        assertTrue(screen.contains("val activeTmdbDetail = paint.tmdbDetail"))
        assertTrue(screen.contains("val activeTrailerKey = paint.trailerKey"))
        assertTrue(screen.contains("!activeTrailerKey.isNullOrBlank() && autoPlayTrailer"))
        assertTrue(viewModel.contains("heroResolvedForFocus"))
        assertTrue(viewModel.contains("activeHeroTrailerKey"))
        assertFalse(screen.contains("val title = meta?.name ?: preview.name"))
    }

    // Batch C: generation guard and diagnostics

    @Test
    fun `a superseded publish is dropped and counted`() {
        HeroSwitchTrace.reset()
        val guard = HeroRequestGuard()
        val first = guard.begin("a:movie")
        var painted = 0
        assertTrue(guard.publish(first, "a:movie") { painted++ })

        val second = guard.begin("b:movie")
        assertFalse(guard.publish(first, "a:movie") { painted++ })
        assertTrue(guard.publish(second, "b:movie") { painted++ })
        assertEquals(2, painted)

        HeroSwitchTrace.settled("b:movie", 1_000_000L)
        HeroSwitchTrace.source("b:movie", "full")
        HeroSwitchTrace.keyVerdict("b:movie", "b:movie")
        HeroSwitchTrace.drawn("b:movie", memoryCached = true, nowNs = 1_100_000L)
        val line = HeroSwitchTrace.lines().single()
        assertTrue(line, line.contains("src=full"))
        assertTrue(line, line.contains("keyMatch=true"))
        assertTrue(line, line.contains("staleSuppressed=1"))
        HeroSwitchTrace.reset()
    }

    @Test
    fun `every hero publish stage checks the generation`() {
        val resolve = between(
            viewModel,
            "fun resolveHeroMeta(",
            "private fun buildHeroMeta("
        )
        val guardCount = Regex("heroRequestGuard\\.publish\\(").findAll(resolve).count()
        assertTrue("all publish stages guarded, found $guardCount", guardCount >= 5)
        assertTrue(resolve.contains("heroRequestGuard.begin(switchKey)"))
        assertTrue(resolve.contains("heroRequestGuard.clear()"))
        assertTrue(resolve.contains("heroRequestGuard.isCurrent(request, switchKey)"))
        assertTrue(resolve.contains("HeroSwitchTrace.source(switchKey, layer)"))
    }

    @Test
    fun `profile switch clears every hero resolved field and the request guard`() {
        val handler = between(
            viewModel,
            "private fun observeProfileSwitches()",
            "private fun observeAddonChanges()"
        )
        listOf(
            "_heroMeta.value = null",
            "_heroTmdbDetail.value = null",
            "_heroBackdropUrl.value = null",
            "_heroBackdropPicture.value = null",
            "_heroLogoUrl.value = null",
            "_heroTrailerKey.value = null",
            "_heroSettledKey.value = null",
            "heroRequestGuard.clear()"
        ).forEach { clear ->
            assertTrue("profile switch must clear $clear", handler.contains(clear))
        }
    }

    // Batch A: source-scan pin

    @Test
    fun `hero projection entry point has no raw network call and uses the read gate`() {
        val body = between(
            repository,
            "suspend fun getHeroProjectionByTmdbId(",
            "private suspend fun fetchHeroProjectionNetwork("
        )
        assertTrue(body.contains("resolveHeroProjection("))
        assertTrue(body.contains("tmdbReadParked(now)"))
        assertTrue(body.contains("network = {"))
        assertTrue(body.contains("fetchHeroProjectionNetwork("))
        assertTrue(body.contains("heroProjectionCache[key] ="))
        assertTrue(body.contains("heroProjectionDiskKey(key)"))
        assertFalse("no raw API call in the entry point", body.contains("api.getTv("))
        assertFalse("no raw API call in the entry point", body.contains("api.getMovie("))
        assertFalse("never writes the full detail cache", body.contains("detailCache[key] ="))

        val network = between(
            repository,
            "private suspend fun fetchHeroProjectionNetwork(",
            "\n    /**"
        )
        val parkAt = network.indexOf("tmdbReadParked()")
        val tvAt = network.indexOf("api.getTv(")
        val movieAt = network.indexOf("api.getMovie(")
        assertTrue("network helper checks the park first", parkAt in 0 until tvAt)
        assertTrue("network helper checks the park first", parkAt in 0 until movieAt)
    }
}
