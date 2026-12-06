package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Episode scores where TMDB has none (2026-12-06).
 *
 * Nuvio's 1.2.0-beta.5 fixed the same hole from SeriesGraph ("Load episode
 * ratings straight from SeriesGraph"); this app now does both - SeriesGraph
 * first, since it needs no key and answers the whole show at once, with the
 * viewer's own OMDb key as the second leg for what SeriesGraph omits.
 *
 * The contract has five parts, and every one of them is a place the wiring can
 * silently fall back to "no score":
 *
 *  - SeriesGraph's show endpoint is called by TMDB id and cached as one show;
 *  - OMDb's season endpoint is modelled by the two fields read, and keyed by id
 *    + season;
 *  - the repository caches it under its own `omdb:season:` namespace, with the
 *    same TTL/backoff/last-known rules as awards;
 *  - the ViewModel publishes it per season, only for the title that asked, and
 *    only after the season listing is on screen;
 *  - the card uses it ONLY when TMDB had no score, and its plate says IMDB in
 *    IMDb's colour exactly then (the 2026-11-18 H1 rule: a TMDB number must
 *    never wear IMDb's yellow).
 */
class EpisodeRatingFallbackContractTest {

    private val main by lazy { findMainSourceRoot() }

    private val seriesGraphApi by lazy {
        File(main, "com/kennyb1201/kbstream/data/seriesgraph/SeriesGraphApi.kt").readText()
    }
    private val seriesGraphRepository by lazy {
        File(main, "com/kennyb1201/kbstream/data/seriesgraph/SeriesGraphRepository.kt").readText()
    }
    private val service by lazy {
        File(main, "com/kennyb1201/kbstream/data/omdb/OmdbApiService.kt").readText()
    }
    private val repository by lazy {
        File(main, "com/kennyb1201/kbstream/data/omdb/OmdbRepository.kt").readText()
    }
    private val viewModel by lazy {
        File(main, "com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt").readText()
    }
    private val screen by lazy {
        File(main, "com/kennyb1201/kbstream/ui/detail/DetailScreen.kt").readText()
    }
    private val phone by lazy {
        File(main, "com/kennyb1201/kbstream/ui/mobile/DetailScreenMobile.kt").readText()
    }
    private val phoneCards by lazy {
        File(main, "com/kennyb1201/kbstream/ui/components/touch/KBEpisodeTouch.kt").readText()
    }
    private val phoneRule by lazy {
        File(main, "com/kennyb1201/kbstream/ui/components/touch/EpisodeScoreChoice.kt").readText()
    }

    @Test
    fun `series graph is asked first, by tmdb id, for the whole show`() {
        assertTrue(
            seriesGraphApi.contains("@GET(\"api/shows/{tmdbId}/season-ratings\")") &&
                seriesGraphApi.contains("https://seriesgraph.com/")
        )
        assertTrue(
            "one request covers every season of the show, cached under its own namespace",
            seriesGraphRepository.contains("suspend fun scoresForShow(tmdbId: Int)") &&
                seriesGraphRepository.contains("DISK_KEY_PREFIX = \"seriesgraph:show:\"")
        )
        val viewModelText = viewModel
        assertTrue(
            "the series-graph leg runs before the omdb leg",
            viewModelText.indexOf("seriesGraphRepository.scoresForShow(tmdbId)") in 1 until
                viewModelText.indexOf("omdbRepository.episodeRatingsFor(imdb, season)")
        )
        assertTrue(
            "omdb answers only the episodes series-graph left blank, and never overwrites it",
            viewModelText.contains("it.episodeNumber !in seriesGraphSeason") &&
                viewModelText.contains("(season to (seriesGraphSeason + ratings))")
        )
    }

    @Test
    fun `anime episodes get their mal score as a second plate`() {
        assertTrue(
            "its own flow, so it never stands in for the score above it",
            viewModel.contains("private val _episodeMalRatings =") &&
                viewModel.contains("_episodeMalRatings.value = _episodeMalRatings.value + scores.mal")
        )
        assertTrue(
            "and it is cleared with the title's other scores",
            viewModel.contains("_episodeMalRatings.value = emptyMap()")
        )
        assertTrue(
            "the card reads it for its own season and episode",
            screen.contains("val episodeMalRatings by viewModel.episodeMalRatings.collectAsStateWithLifecycle()") &&
                screen.contains("malRating =")
        )
        assertTrue(
            "drawn as MAL in MyAnimeList's own colour, where MAL has a score",
            screen.contains("text = \"MAL\"") && screen.contains("MyAnimeListTint")
        )
    }

    @Test
    fun `the phone draws the same three plates from the same rule`() {
        assertTrue(
            "the phone collects both flows",
            phone.contains("val episodeRatings by viewModel.episodeRatings.collectAsStateWithLifecycle()") &&
                phone.contains(
                    "val episodeMalRatings by viewModel.episodeMalRatings.collectAsStateWithLifecycle()"
                )
        )
        assertTrue(
            "and hands both of its episode surfaces their own season's scores",
            phone.split("imdbRating = episodeRatings[currentSeason]").size - 1 == 2 &&
                phone.split("malRating = episodeMalRatings[currentSeason]").size - 1 == 2
        )
        assertTrue(
            "one composable paints them, so the row and the rail cannot disagree",
            phoneCards.contains("fun EpisodeScoreChips(") &&
                phoneCards.contains("label = if (score.fromImdb) \"IMDB\" else \"TMDB\"") &&
                phoneCards.contains("label = \"MAL\"")
        )
        assertTrue(
            "the choice itself is the pure rule the TV card follows",
            phoneRule.contains("tmdbVote?.takeIf { it > 0.0 }") &&
                phoneRule.contains("TouchEpisodeScore(value = score, fromImdb = true)")
        )
        assertTrue(
            "and a phone rail card reads it through that composable",
            phoneCards.contains("imdbRating: Double? = null") &&
                phoneCards.contains("malRating: Double? = null") &&
                phoneCards.contains("episode.voteAverage")
        )
    }

    @Test
    fun `the season endpoint is keyed by imdb id and season`() {
        assertTrue(
            service.contains("suspend fun getSeasonByImdbId(") &&
                service.contains("@Query(\"Season\") season: Int") &&
                service.contains("@Query(\"i\") imdbId: String")
        )
        assertTrue(
            "only the episode number and its score are modelled",
            service.contains("@Json(name = \"Episode\") val episode: String? = null") &&
                service.contains("@Json(name = \"imdbRating\") val imdbRating: String? = null")
        )
    }

    @Test
    fun `the repository caches a season under its own namespace`() {
        assertTrue(repository.contains("suspend fun episodeRatingsFor(imdbId: String, season: Int)"))
        assertTrue(
            "a season answer is not an awards answer",
            repository.contains("SEASON_DISK_KEY_PREFIX = \"omdb:season:\"")
        )
        assertTrue(
            "a failed refresh serves the last known scores",
            repository.contains("var lastKnown: Map<Int, Double> = emptyMap()") &&
                repository.contains("if (lastFailureAtMs > 0L && now - lastFailureAtMs < FAILURE_BACKOFF_MS)")
        )
        assertTrue(
            "and the parse stays in one pure place",
            repository.contains("seasonResponseAdapter.fromJson(row.json)") &&
                repository.contains("omdbEpisodeRatingsOrEmpty(response)")
        )
    }

    @Test
    fun `scores are published per season, for the title that asked`() {
        assertTrue(
            viewModel.contains("val episodeRatings: StateFlow<Map<Int, Map<Int, Double>>>")
        )
        assertTrue(
            "both episode branches file the season's scores",
            viewModel.split("loadEpisodeRatings(").size - 1 == 3
        )
        assertTrue(
            "a slow answer for the title being left is dropped",
            viewModel.contains("val requestedFor = imdbId") &&
                viewModel.contains("if (ratings.isEmpty() || imdbId != requestedFor) return@launch")
        )
        assertTrue(
            "and the scores of the title being left are cleared with its episodes",
            viewModel.contains("_episodeRatings.value = emptyMap()")
        )
    }

    @Test
    fun `the card only falls back where tmdb has no score`() {
        assertTrue(
            "the screen collects the map and hands the card its own season's score",
            screen.contains("val episodeRatings by viewModel.episodeRatings.collectAsStateWithLifecycle()") &&
                screen.contains("episodeRatings[season]")
        )
        assertTrue(
            "TMDB's score wins; OMDb's is the fallback",
            screen.contains("val tmdbScore =") &&
                screen.contains("?: imdbRating") &&
                screen.contains("val fromImdb =") &&
                screen.contains("tmdbScore == null && rating != null")
        )
        assertTrue(
            "the plate names the source the number came from",
            screen.contains("if (fromImdb) {\n                                                KBImdbTint") &&
                screen.contains("if (fromImdb) {\n                                                \"IMDB\"")
        )
    }

    private fun findMainSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }
}
