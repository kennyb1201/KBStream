package com.kennyb1201.kbstream.ui.home

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Upcoming rail's second-source fan-out is bounded to the shows whose row
 * the source can still change (F4, 2026-12-03).
 *
 * Field 2026-12-03, the 16:39 paste: `upcoming build total=19084ms ...
 * build=16313ms(sourceDates=16005ms titles=308ms)` beside `tvmaze=754` calls.
 * The pass asked for every one of 373 rail items at three concurrent lookups,
 * and the source answers about twenty requests per ten seconds - so most of a
 * full pass is a 429, a failed lookup is not written to disk, and the next
 * session paid the same sixteen seconds again. Both remaining uses of the map
 * (the no-TMDB-date fallback and the wrong-future correction) are statements
 * about dates near today, which is what the window pins.
 *
 * Pins, not behaviour: the rule's inputs live in [UpNextItem] and the rail's
 * builder needs a ViewModel with five repositories, so the arithmetic is
 * checked by reading the source the app ships.
 */
class UpcomingSecondSourceScopeContractTest {

    private val viewModel by lazy { source(VIEW_MODEL) }

    /** The second-source lookup, whole, including the helper it consults. */
    private val sources by lazy {
        viewModel.slice(
            "private suspend fun loadSourceAirDates(",
            "private suspend fun publishInstantUpNextSnapshot("
        )
    }

    @Test
    fun `the pass asks only for the shows it can still change`() {
        assertTrue(
            "the guard sits inside the target loop, before the per-show fetch is " +
                "resolved",
            sources.contains("if (!sourceCanStillChange(item, today)) continue") &&
                sources.indexOf("sourceCanStillChange(item, today)") <
                sources.indexOf("airDateRepository.episodeAirDates(imdbId)")
        )
        assertTrue(
            "and `today` is read once for the whole pass, not per item",
            sources.contains("val today = LocalDate.now(ZoneId.systemDefault())") &&
                sources.count("LocalDate.now(") == 1
        )
        assertTrue(
            "the null-air items are STILL targets - the F2 rule that made the " +
                "fallback reachable is not undone by the narrowing",
            !sources.contains("if (item.nextEpisodeAir == null) continue") &&
                sources.contains("val air = item.nextEpisodeAir ?: return true")
        )
    }

    @Test
    fun `the rule is silence, staleness, or a date close enough to be wrong`() {
        // Sliced from the FILE, not from [sources]: that slice ends at the
        // marker this one needs as its own end.
        val rule = viewModel.slice(
            "private fun sourceCanStillChange(",
            "private suspend fun publishInstantUpNextSnapshot("
        )
        assertTrue(
            "no next-episode air, a missing season/episode pair, or an " +
                "unparseable date all mean the source is the only supply",
            rule.contains("val air = item.nextEpisodeAir ?: return true") &&
                rule.contains("if (air.seasonNumber == null || air.episodeNumber == null) return true") &&
                rule.contains("val date = AirDateCorrection.parse(air.airDate) ?: return true")
        )
        assertTrue(
            "everything up to the window is in scope - past (the stale-date " +
                "correction) and near-future (the wrong-future one) alike",
            rule.contains("return !date.isAfter(today.plusDays(SECOND_SOURCE_WINDOW_DAYS))")
        )
        assertTrue(
            "the window is a fortnight: the reported slip was one week, and a " +
                "rail date a month out is not a candidate for 'already aired'",
            viewModel.contains("private const val SECOND_SOURCE_WINDOW_DAYS = 14L")
        )
    }

    @Test
    fun `the cheap path leaves the rest of the pipe alone`() {
        assertTrue(
            "one fetch per show, still concurrent and still keyed by parent",
            sources.contains("async {") && sources.contains(".awaitAll()")
        )
        assertTrue(
            "still fail-open: no targets is an empty map, not a drop of the rail",
            sources.contains("if (targets.isEmpty()) return emptyMap()")
        )
        assertTrue(
            "and the narrowing records how much of the rail it skipped, so the " +
                "next paste can tell a fast pass from a small one",
            sources.contains(
                "\"source dates: \${targets.size} of \${items.size} shows need the second source\""
            )
        )
        assertTrue(
            "that line is gated and twinned like every other UPCOMING_DIAG site, so " +
                "it reaches the COPY DIAGNOSTICS paste, not just logcat",
            sources.contains("if (UPCOMING_DIAGNOSTICS) {") &&
                sources.contains("val sourceScopeLine =") &&
                sources.contains("Log.d(\"UPCOMING_DIAG\", sourceScopeLine)") &&
                sources.contains("UpcomingDiagTrace.note(sourceScopeLine)")
        )
    }

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun String.slice(startMarker: String, endMarker: String): String {
        val start = indexOf(startMarker)
        assertTrue("$startMarker is missing", start >= 0)
        val end = indexOf(endMarker, start)
        assertTrue("$endMarker is missing after $startMarker", end > start)
        return substring(start, end)
    }

    private fun String.count(needle: String): Int {
        var total = 0
        var index = indexOf(needle)
        while (index >= 0) {
            total++
            index = indexOf(needle, index + needle.length)
        }
        return total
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

    private companion object {
        const val VIEW_MODEL = "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
    }
}
