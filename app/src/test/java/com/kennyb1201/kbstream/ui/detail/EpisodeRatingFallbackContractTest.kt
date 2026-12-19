package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertFalse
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
 * The contract has six parts, and every one of them is a place the wiring can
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
 *    never wear IMDb's yellow);
 *  - and MyAnimeList's score, where the title has one, is the ONE plate an
 *    anime episode draws - it outranks TMDB, and the TMDB/fallback legs answer
 *    only when MAL has nothing (2026-12-06).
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
    private val scoreRule by lazy {
        File(main, "com/kennyb1201/kbstream/ui/components/EpisodeScoreChoice.kt").readText()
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
                viewModelText.contains("val existing = _episodeRatings.value[season].orEmpty()") &&
                viewModelText.contains("(season to (existing + ratings + seriesGraphSeason))")
        )
    }

    @Test
    fun `an anime episode's mal score is the one plate it draws`() {
        assertTrue(
            "its own flow, so a title's MAL scores never stand in for its IMDb fallback",
            viewModel.contains("private val _episodeMalRatings =") &&
                viewModel.contains("mergedMal[s] = mergedMal[s].orEmpty() + map") &&
                viewModel.contains("_episodeMalRatings.value = mergedMal")
        )
        assertTrue(
            "and it is cleared with the title's other scores",
            viewModel.contains("_episodeMalRatings.value = emptyMap()")
        )
        assertTrue(
            "both screens read it for their own season and episode",
            screen.contains("val episodeMalRatings by viewModel.episodeMalRatings.collectAsStateWithLifecycle()") &&
                screen.contains("malScore = malRating") &&
                phone.contains("malRating = episodeMalRatings[currentSeason]")
        )
        assertTrue(
            "the rule puts MAL ahead of TMDB, and only where it has a score",
            scoreRule.indexOf("source = EpisodeScoreSource.MAL") in 1 until
                scoreRule.indexOf("source = EpisodeScoreSource.TMDB")
        )
        assertTrue(
            "drawn as MAL in MyAnimeList's own colour, on both screens",
            scoreRule.contains("EpisodeScoreSource.MAL -> \"MAL\"") &&
                screen.contains("EpisodeScoreSource.MAL -> MyAnimeListTint") &&
                phoneCards.contains("EpisodeScoreSource.MAL -> MyAnimeListTint")
        )
        assertFalse(
            "and the header no longer carries a second MAL plate beside the badge - " +
                "an anime episode states one score, not two",
            screen.contains("text = \"MAL\"")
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
            "one composable paints it, so the row and the rail cannot disagree",
            phoneCards.contains("fun EpisodeScorePlate(") &&
                phoneCards.contains("label = score.label") &&
                phoneCards.contains("tint = when (score.source)")
        )
        assertTrue(
            "and one pure rule answers for both screens - MAL, then TMDB, then the fallback",
            scoreRule.contains("source = EpisodeScoreSource.TMDB") &&
                scoreRule.contains("source = EpisodeScoreSource.IMDB")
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
            "both episode branches and the Ratings tab's one-shot trigger file scores",
            viewModel.split("loadEpisodeRatings(").size - 1 == 4 &&
                viewModel.contains("fun ensureRatingsLoaded()")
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
    fun `the tv card draws its one plate from the same rule`() {
        assertTrue(
            "the screen collects the map and hands the card its own season's score",
            screen.contains("val episodeRatings by viewModel.episodeRatings.collectAsStateWithLifecycle()") &&
                screen.contains("episodeRatings[season]")
        )
        assertTrue(
            "MAL first, TMDB's score, the fallback where TMDB has none - all decided in one place",
            screen.contains("episodeScorePlate(") &&
                screen.contains("tmdbVote = ep.voteAverage") &&
                screen.contains("imdbFallback = imdbRating") &&
                screen.contains("malScore = malRating")
        )
        assertTrue(
            "the plate names the source the number came from, in that source's colour",
            screen.contains("text = score.label") &&
                screen.contains("EpisodeScoreSource.IMDB -> KBImdbTint")
        )
        assertTrue(
            "and the fallback fetch still answers only the episodes TMDB left blank",
            viewModel.contains("it.episodeNumber !in seriesGraphSeason")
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
