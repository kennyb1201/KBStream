package com.kennyb1201.kbstream.data.tmdb

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hide Unreleased Titles, for series, pinned where the tree cannot run it
 * (spec 2026-12-07, F2-F7).
 *
 * Kenny's field report: the billboard was dealing the Harry Potter series onto
 * the hero set weeks before its premiere, with the switch on. The billboard was
 * already filtering - the hole was inside the two shared implementations, which
 * returned every non-movie before any lookup with the comment "series always
 * pass". That exemption was written in the 2026-11-17 spec for RETURNING shows
 * and could not tell one from a show that has never aired.
 *
 * The verdict itself is pure and is tested for real in [SeriesReleaseVerdictTest];
 * what is pinned here is that every surface actually asks it, that the movie rule
 * is untouched beside it, and that the supporting machinery (the type-scoped
 * verdict key space, the credit trim, the counters, the Settings copy) moved with
 * it - each of which is invisible from a test that only reads the verdict.
 */
class SeriesAvailabilityWiringContractTest {

    // ── F2: both shared filters ask about a series ────────────────────────

    @Test
    fun `both shared filters check a series instead of returning it`() {
        val repo = source(TMDB)

        val byId = repo.substringAfter("suspend fun <T> filterByHomeAvailabilityById(")
            .substringBefore("private suspend fun knownHomeAvailabilityVerdict(")
        val byTmdbId = repo.substringAfter("suspend fun <T> filterByHomeAvailability(")
            .substringBefore("private fun availabilityType(")

        listOf("raw id" to byId, "tmdb id" to byTmdbId).forEach { (which, body) ->
            assertTrue(
                "the $which filter normalizes the item's type instead of testing it " +
                    "against \"movie\" and returning",
                body.contains("availabilityType(") &&
                    !body.contains("if (!type(item).equals(\"movie\", ignoreCase = true)) {")
            )
            assertTrue(
                "the $which filter asks the series question",
                body.contains("isSeriesReleased(today)")
            )
            assertTrue(
                "and files its answer in the type-scoped key space",
                body.contains("rememberHomeAvailabilityVerdict(normalized,")
            )
        }
    }

    @Test
    fun `the movie verdict is still the movie verdict`() {
        val repo = source(TMDB)
        val byId = repo.substringAfter("suspend fun <T> filterByHomeAvailabilityById(")
            .substringBefore("private suspend fun knownHomeAvailabilityVerdict(")

        assertTrue(
            "movies keep the home-release rule exactly, gated on their own type",
            byId.contains("isMovie -> detail.isAvailableAtHome(today)")
        )
        assertFalse(
            "the series question must never be folded INTO the movie verdict: a home " +
                "release does not exist for a show, and the movie's US-first " +
                "digital/physical semantics are a separate contract",
            modelsSource().substringAfter("fun TmdbDetail.isAvailableAtHome(")
                .substringBefore("/**\n * Tri-state \"has this series started airing yet?\"")
                .contains("firstAirDate")
        )
    }

    @Test
    fun `the fetch asks for the item's own type`() {
        val repo = source(TMDB)
        val byId = repo.substringAfter("suspend fun <T> filterByHomeAvailabilityById(")
            .substringBefore("private suspend fun knownHomeAvailabilityVerdict(")
        val byTmdbId = repo.substringAfter("suspend fun <T> filterByHomeAvailability(")
            .substringBefore("private fun availabilityType(")

        assertTrue(
            "the raw-id pass must not ask TMDB for a movie when the item is a series " +
                "(it hard-coded type = \"movie\" while series returned above it)",
            byId.contains("type = normalized") && !byId.contains("type = \"movie\"")
        )
        assertTrue(
            "and the tmdb-id pass has to fetch with the real type too",
            byTmdbId.contains("type = normalized")
        )
    }

    @Test
    fun `the series year gate drops only a future year and never replaces a verdict`() {
        val repo = source(TMDB)
        val byId = repo.substringAfter("suspend fun <T> filterByHomeAvailabilityById(")
            .substringBefore("private suspend fun knownHomeAvailabilityVerdict(")

        assertTrue(
            "a show dated LATER than this year has not started: the one cheap answer " +
                "a year can give, and it is series-only",
            byId.contains("if (!isMovie && year != null && year > today.year) {") &&
                byId.contains("return@async null")
        )
        assertTrue(
            "the existing past-year keep stays for movies AND series",
            byId.contains("ReleaseAgeGate.isDefinitelyReleased(year, today.year)")
        )
        assertFalse(
            "a current-year show must still reach the verdict: Harry Potter's Dec 25 " +
                "premiere is exactly the current-year case, so a year gate alone " +
                "would keep it",
            byId.contains("year >= today.year")
        )
    }

    @Test
    fun `every series spelling the app emits is normalized, and nothing else is`() {
        val repo = source(TMDB)
        val normalizer = repo.substringAfter("internal fun normalizeMediaType(type: String): String {")
            .substringBefore("@Volatile")

        assertTrue(
            "catalogs, TMDB and the app's own rows spell a series three ways; all " +
                "three must reach the series verdict",
            normalizer.contains("\"series\", \"show\", \"tv\", \"anime\", \"anime.series\" -> \"series\"")
        )

        val availability = repo.substringAfter("private fun availabilityType(")
            .substringBefore("private val homeAvailabilityVerdicts")
        assertTrue(
            "and the filter keeps only the two types it has a question for: an " +
                "add-on-only type is kept without a lookup, never guessed at",
            availability.contains("\"movie\", \"series\" -> normalized") &&
                availability.contains("else -> null")
        )
    }

    // ── F3: the verdict key space is type-scoped ──────────────────────────

    @Test
    fun `a verdict is keyed by media type as well as id`() {
        val repo = source(TMDB)

        assertTrue(
            "TMDB's movie and TV ids are separate namespaces that collide " +
                "numerically: the memo must be keyed by type too",
            repo.contains("val memoKey = \"\$type:\$key\"") &&
                repo.contains("homeAvailabilityVerdicts[memoKey]?.let { return it }")
        )
        assertTrue(
            "and so must the persisted row",
            repo.contains("getByKey(HomeAvailabilityVerdict.key(type, key))") &&
                repo.contains("key = HomeAvailabilityVerdict.key(type, key)")
        )
        assertTrue(
            "the namespace is bumped so movie-only rows are never read again",
            HomeAvailabilityVerdict.KEY_PREFIX == "homeavail3:"
        )
        assertTrue(
            "and the pinned-prefix list follows it, or the trim eats the answers",
            com.kennyb1201.kbstream.data.cache.PINNED_JSON_CACHE_PREFIXES
                .contains(HomeAvailabilityVerdict.KEY_PREFIX)
        )
    }

    // ── F4: TV search has parity ──────────────────────────────────────────

    @Test
    fun `TMDB TV search is filtered too`() {
        val repo = source(TMDB)
        val tvPage = repo.substringAfter("suspend fun searchTvPage(")
            .substringBefore("A movie search that keeps FAILURE distinct")

        assertTrue(
            "the one title-search path that used to bypass the filter entirely",
            tvPage.contains("filterByHomeAvailability(") &&
                tvPage.contains("it.id to \"series\"") &&
                tvPage.contains("permits = searchAvailabilitySemaphore")
        )
        assertTrue(
            "toggle off returns the raw page",
            tvPage.contains("if (!isDigitalFilterEnabled())")
        )
    }

    // ── F5: actor filmography ─────────────────────────────────────────────

    @Test
    fun `person credits drop a positively future title, as a filtered copy`() {
        val repo = source(TMDB)
        val person = repo.substringAfter("suspend fun getPerson(personId: Int)")
            .substringBefore("Person search, or null when the request could not be made")

        assertTrue(
            "cast AND crew are trimmed at the choke point, or a hidden future credit " +
                "still becomes the actor page's top work and hero backdrop",
            person.contains("afterCeiling.cast.filterNot { it.isUnairedCredit(today) }") &&
                person.contains("afterCeiling.crew.filterNot { it.isUnairedCredit(today) }")
        )
        assertTrue(
            "gated on the Settings switch, so off reveals the credits again",
            person.contains("isDigitalFilterEnabled()")
        )
        assertTrue(
            "the RAW payload is never mutated: it is what the person cache holds, and " +
                "the kids ceiling already returns a copy for the same reason",
            person.contains("loaded.copy(combinedCredits =") &&
                !person.contains("loaded.combinedCredits =")
        )
        assertFalse(
            "no per-credit detail fetch: a credit carries the date the test needs",
            person.contains("fetchEnrichedMetaCached(")
        )
        assertTrue(
            "and the kids ceiling still runs, on the same payload",
            person.contains("kidsFilterPersonCredits(")
        )
    }

    // ── F6: the switch says what it does ──────────────────────────────────

    @Test
    fun `both settings descriptions cover series`() {
        listOf(
            "com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt",
            "com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt"
        ).forEach { path ->
            val text = source(path)
            assertTrue(
                "$path must promise what the filter now does",
                text.contains("and series that have not started airing, across all screens.") ||
                    text.contains("R.string.settings_hides_movies_still_in_theaters_or_not")
            )
            assertTrue(
                "the label and the pref are unchanged - no migration, no second switch",
                (text.contains("label = \"Hide Unreleased Titles\"") ||
                    text.contains("R.string.settings_hide_unreleased_titles")) &&
                    text.contains("AppPreferences.setHomeRailHideUpcoming(context, it)")
            )
        }
    }

    // ── F7: the counters do not lie ───────────────────────────────────────

    @Test
    fun `a pass counts movies and series separately`() {
        val repo = source(TMDB)
        val byId = repo.substringAfter("suspend fun <T> filterByHomeAvailabilityById(")
            .substringBefore("private suspend fun knownHomeAvailabilityVerdict(")

        assertTrue(
            "series are examined by the pass now, so `movies` alone would be false",
            byId.contains("if (isMovie) movies.incrementAndGet() else series.incrementAndGet()") &&
                byId.contains("series = series.get()")
        )

        val stats = AvailabilityPassStats(movies = 3, series = 2)
        assertTrue(
            "and the counter is real, not a label: it sums and it is reported",
            (stats + stats).series == 4
        )

        val home = source(HOME_VM)
        assertTrue(
            "Home records the series share of every leg, alongside the movies",
            home.contains("PerfTrace.recordCount(\"\$prefix.series\", legs.series.toLong())")
        )
    }

    // ── helpers ───────────────────────────────────────────────────────────

    private fun modelsSource(): String = source(TMDB_MODELS)

    private fun source(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, relative)
                    assertTrue("source missing: $file", file.isFile)
                    return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private companion object {
        const val TMDB = "com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt"
        const val TMDB_MODELS = "com/kennyb1201/kbstream/data/tmdb/TmdbModels.kt"
        const val HOME_VM = "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
    }
}
