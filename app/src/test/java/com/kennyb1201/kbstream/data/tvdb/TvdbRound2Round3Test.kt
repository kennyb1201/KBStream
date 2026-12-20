package com.kennyb1201.kbstream.data.tvdb

import com.kennyb1201.kbstream.data.sync.KidsMode
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Round-2 and Round-3 TVDB rules (spec 2026-12-14, F7-F21).
 *
 * Everything is gap-fill only: existing TMDB/BingeCat/Simkl values win, except
 * the kids gate where the strictest known rating wins (F7). The pure rules are
 * pinned directly; the wiring pins check the Detail, Search, artwork and list
 * paths use them and never log a credential.
 */
class TvdbRound2Round3Test {

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, relative)
                    if (file.isFile) return file.readText()
                    throw AssertionError("source missing: ${file.absolutePath}")
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private val tvdb = "com/kennyb1201/kbstream/data/tvdb/"
    private val rules by lazy { source("${tvdb}TvdbExtrasRules.kt") }
    private val models by lazy { source("${tvdb}TvdbExtrasModels.kt") }
    private val json by lazy { source("${tvdb}TvdbExtrasJson.kt") }
    private val store by lazy { source("${tvdb}TvdbExtrasStore.kt") }
    private val repo by lazy { source("${tvdb}TvdbExtrasRepository.kt") }
    private val detailFill by lazy { source("${tvdb}TvdbDetailFill.kt") }
    private val api by lazy { source("${tvdb}TvdbApiClient.kt") }
    private val artwork by lazy { source("${tvdb}TvdbArtwork.kt") }
    private val artworkRepo by lazy { source("${tvdb}TvdbArtworkRepository.kt") }
    private val idResolver by lazy { source("${tvdb}TvdbIdResolver.kt") }
    private val gapRepo by lazy { source("${tvdb}TvdbEpisodeGapRepository.kt") }
    private val detailVm by lazy { source("com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt") }
    private val detailScreen by lazy { source("com/kennyb1201/kbstream/ui/detail/DetailScreen.kt") }
    private val phoneScreen by lazy { source("com/kennyb1201/kbstream/ui/mobile/DetailScreenMobile.kt") }
    private val seasonPoster by lazy { source("com/kennyb1201/kbstream/ui/detail/SeasonPosterRow.kt") }
    private val ratingsStrip by lazy { source("com/kennyb1201/kbstream/ui/detail/DetailRatingsStrip.kt") }
    private val searchVm by lazy { source("com/kennyb1201/kbstream/ui/search/SearchViewModel.kt") }
    private val settingsScreen by lazy { source("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt") }
    private val libraryModels by lazy { source("com/kennyb1201/kbstream/data/library/LibraryModels.kt") }
    private val libraryVm by lazy { source("com/kennyb1201/kbstream/ui/library/LibraryViewModel.kt") }
    private val libraryScreen by lazy { source("com/kennyb1201/kbstream/ui/library/LibraryScreen.kt") }
    private val libraryMobile by lazy { source("com/kennyb1201/kbstream/ui/mobile/LibraryScreenMobile.kt") }
    private val mediaArt by lazy { source("com/kennyb1201/kbstream/ui/detail/DetailMediaArt.kt") }
    private val tmdbRepo by lazy { source("com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt") }

    // ── F7: content ratings for kids profiles ────────────────────────────

    @Test
    fun `F7 strictest known rating wins and TVDB never loosens a known one`() {
        val tvdbR = listOf(TvdbContentRating("usa", "R"))
        val tvdbG = listOf(TvdbContentRating("usa", "G"))
        val tvdbTvma = listOf(TvdbContentRating("gbr", "TV-MA"))

        assertEquals(
            "TVDB fills an unknown TMDB rating",
            TvdbRatingFill("R", "tvdb"),
            tvdbStrictestRating(null, tvdbR)
        )
        assertEquals(
            "a stricter TVDB rating wins over TMDB",
            TvdbRatingFill("R", "tvdb"),
            tvdbStrictestRating("PG", tvdbR)
        )
        assertEquals(
            "TVDB never loosens a stricter TMDB rating",
            TvdbRatingFill("R", "tmdb"),
            tvdbStrictestRating("R", tvdbG)
        )
        assertEquals(
            "equal ranks keep the existing source",
            TvdbRatingFill("PG", "tmdb"),
            tvdbStrictestRating("PG", listOf(TvdbContentRating("usa", "PG")))
        )
        assertNull("neither source has a rating", tvdbStrictestRating(null, emptyList()))
        assertNull(
            "a TVDB rating the gate cannot rank is ignored",
            tvdbStrictestRating(null, listOf(TvdbContentRating("usa", "UNRATED")))
        )
        assertTrue(
            "US is preferred over another country",
            pickTvdbContentRating(
                listOf(
                    TvdbContentRating("gbr", "R"),
                    TvdbContentRating("usa", "PG")
                )
            )?.rating == "PG"
        )
        assertTrue(
            "an unknown TVDB rating is skipped for a rankable one",
            pickTvdbContentRating(
                listOf(
                    TvdbContentRating("usa", "UNRATED"),
                    TvdbContentRating("gbr", "TV-MA")
                )
            )?.rating == "TV-MA"
        )
        // KidsMode's own ceiling: PG-13 admits PG but blocks R.
        assertFalse(KidsMode.allowed(KidsMode.CEIL_PG13, "R"))
        assertTrue(KidsMode.allowed(KidsMode.CEIL_PG13, "PG"))
        val line = tvdbRatingTraceLine(78874, "TV-MA", "tvdb")
        assertTrue(line.contains("source=tvdb"))
        assertFalse(line.contains("apiKey") || line.contains("pin"))
    }

    // ── F8: translations ──────────────────────────────────────────────────

    @Test
    fun `F8 TVDB translation fills only blank TMDB text and respects profile language`() {
        val translations = listOf(
            TvdbTranslation("eng", name = "Firefly", overview = "English overview"),
            TvdbTranslation("spa", name = "Serenity", overview = "Resumen")
        )
        val filled = tvdbTranslationGap(
            tmdbName = null,
            tmdbOverview = "",
            translations = translations,
            language = "spa"
        )
        assertEquals("Serenity", filled?.name)
        assertEquals("Resumen", filled?.overview)

        val kept = tvdbTranslationGap(
            tmdbName = "TMDB name",
            tmdbOverview = "TMDB overview",
            translations = translations,
            language = "spa"
        )
        assertNull("non-empty TMDB text is never overwritten", kept)

        val english = tvdbTranslationGap(
            tmdbName = "Firefly",
            tmdbOverview = "TMDB English",
            translations = translations,
            language = "eng"
        )
        assertNull("English-first profile is unchanged when TMDB English is present", english)

        val fallsBack = tvdbTranslationGap(
            tmdbName = null,
            tmdbOverview = "TMDB overview",
            translations = translations,
            language = "jpn"
        )
        assertEquals("a missing profile translation falls back to English", "Firefly", fallsBack?.name)
        assertEquals("spa", tvdbTranslationLanguage("es-ES"))
    }

    // ── F9: status, next/last aired, finale marker ───────────────────────

    @Test
    fun `F9 status and dates gap-fill and the finale marker is TVDB only where unflagged`() {
        assertEquals("Continuing", tvdbStatusFill(null, "Continuing"))
        assertNull("an existing TMDB status wins", tvdbStatusFill("Ended", "Continuing"))
        assertNull(tvdbStatusFill("Returning Series", "Continuing"))
        assertEquals("2026-12-20", tvdbAiredDateFill(null, "2026-12-20"))
        assertNull("an existing date wins", tvdbAiredDateFill("2026-12-19", "2026-12-20"))
        assertEquals("Series finale", tvdbFinaleMarker("series"))
        assertEquals("Season finale", tvdbFinaleMarker("season"))
        assertEquals("Midseason finale", tvdbFinaleMarker("midseason"))
        assertNull(tvdbFinaleMarker(null))
        assertNull("TMDB's own finale wins", tvdbFinaleFill("TMDB finale", "series"))
        assertEquals("Series finale", tvdbFinaleFill(null, "series"))
    }

    // ── F11/F19: credits and person images ───────────────────────────────

    @Test
    fun `F11 episode credits fill only thin TMDB credits, names only`() {
        val characters = listOf(
            TvdbCharacterCredit(name = "Mal", personName = "Nathan Fillion"),
            TvdbCharacterCredit(name = "Zoe", personName = "Gina Torres"),
            TvdbCharacterCredit(name = "Zoe again", personName = "Gina Torres")
        )
        val thin = tvdbEpisodeCreditsFill(
            tmdbCastNames = listOf("Nathan Fillion"),
            tmdbDirectors = emptyList(),
            characters = characters,
            crewNames = listOf("Joss Whedon")
        )
        assertEquals(listOf("Nathan Fillion", "Gina Torres"), thin?.guestStars)
        assertEquals(listOf("Joss Whedon"), thin?.directors)

        val rich = tvdbEpisodeCreditsFill(
            tmdbCastNames = listOf("A", "B", "C"),
            tmdbDirectors = listOf("Director"),
            characters = characters,
            crewNames = listOf("Other")
        )
        assertNull("well-populated TMDB credits are untouched", rich)

        val imgs = listOf(
            TvdbCharacterCredit(name = "Mal", personName = "Nathan Fillion", image = "https://tvdb/person.jpg")
        )
        assertEquals(
            "F19 TVDB image fills a missing TMDB actor image",
            "https://tvdb/person.jpg",
            tvdbPersonImageFill(null, "https://tvdb/person.jpg")
        )
        assertNull("a present TMDB actor image is never replaced", tvdbPersonImageFill("/tmdb.jpg", "https://tvdb/person.jpg"))
        assertEquals(
            "F19 finds the person image from TVDB character credits",
            "https://tvdb/person.jpg",
            tvdbPersonImageFor("Nathan Fillion", imgs)
        )
        assertNull(tvdbPersonImageFor("Someone Else", imgs))
        assertEquals("Nathan Fillion", imgs.first().personName)

        assertEquals(
            "F11 episode credits line lists guests and directors, names only",
            "Guest: Nathan Fillion, Gina Torres · Director: Joss Whedon",
            tvdbEpisodeCreditLine(
                listOf("Nathan Fillion", "Gina Torres"),
                listOf("Joss Whedon")
            )
        )
        assertEquals(
            "F11 caps long lists with a count",
            "Guest: A, B, C +2",
            tvdbEpisodeCreditLine(listOf("A", "B", "C", "D", "E"), emptyList())
        )
        assertNull(tvdbEpisodeCreditLine(emptyList(), listOf(" ")))
    }

    // ── F12: alternate-title search matching ─────────────────────────────

    @Test
    fun `F12 aliases match renamed titles and keep the canonical title`() {
        val aliases = listOf(TvdbAlias("Serenity"), TvdbAlias("Firefly Class 03"))
        assertTrue(tvdbAliasMatches("serenity", "Firefly", aliases))
        assertTrue(tvdbAliasMatches("firefly", "Firefly", aliases))
        assertFalse(tvdbAliasMatches("stargate", "Firefly", aliases))
        assertEquals("Serenity", tvdbMatchedAlias("serenity", "Firefly", aliases))
        assertNull(tvdbMatchedAlias("firefly", "Firefly", aliases))
        assertTrue(
            "SearchViewModel merges local alias hits without reordering TMDB hits",
            searchVm.contains("mergeTvdbAliasHits(") &&
                searchVm.contains("TvdbExtrasRepository.aliasHits(app, normalized)") &&
                searchVm.contains("name = hit.canonicalName")
        )
        assertTrue(
            "the alias index records only already-fetched series",
            repo.contains("indexAliases(context, it, tmdbId)") &&
                repo.contains("private fun indexAliases(") &&
                repo.contains("aliases = extras.aliases")
        )
    }

    // ── F13/F14/F21: chips, score, facts ─────────────────────────────────

    @Test
    fun `F13 F14 F21 gap-fill uses TVDB only where TMDB is empty`() {
        val tvdbGenres = listOf("Sci-Fi", "Drama", "Sci-Fi")
        assertEquals(listOf("Sci-Fi", "Drama"), tvdbGapList(emptyList(), tvdbGenres))
        assertEquals(
            "non-empty TMDB genres win",
            listOf("Action"),
            tvdbGapList(listOf("Action"), tvdbGenres)
        )
        assertEquals(listOf("Sci-Fi", "Drama"), tvdbChipNames(tvdbGenres))

        assertEquals(8.2, tvdbScoreValue(8.2))
        assertNull("a missing or invalid TVDB score is never shown", tvdbScoreValue(0.0))
        assertNull(tvdbScoreValue(11.0))

        val extras = TvdbSeriesExtras(
            tvdbId = 78874,
            mediaType = "series",
            originalCountry = "usa",
            originalLanguage = "eng",
            firstAired = "2002-09-20",
            networks = listOf("FOX")
        )
        val fill = tvdbFactsGap(
            tmdbCountry = null,
            tmdbLanguage = "en",
            tmdbFirstAired = null,
            tmdbNetwork = "FOX",
            extras = extras
        )
        assertEquals("usa", fill?.country)
        assertNull("existing language wins", fill?.language)
        assertEquals("2002-09-20", fill?.firstAired)
        assertNull("existing network wins", fill?.network)
    }

    // ── F15: trailer fallback ────────────────────────────────────────────

    @Test
    fun `F15 TVDB trailer picks language then English and extracts YouTube keys`() {
        val trailers = listOf(
            TvdbTrailerLink("German", "https://www.youtube.com/watch?v=de12345", "ger"),
            TvdbTrailerLink("Main", "https://www.youtube.com/watch?v=abcDEF12345", "eng")
        )
        assertEquals("Main", pickTvdbTrailer(trailers, "eng")?.name)
        assertEquals("German", pickTvdbTrailer(trailers, "ger")?.name)
        assertEquals("Main", pickTvdbTrailer(trailers, "jpn")?.name)
        assertEquals("abcDEF12345", tvdbTrailerYoutubeKey("https://www.youtube.com/watch?v=abcDEF12345"))
        assertEquals("xyz987654", tvdbTrailerYoutubeKey("https://youtu.be/xyz987654?t=1"))
        assertNull(tvdbTrailerYoutubeKey("https://example.com/video.mp4"))
        assertTrue(
            "DetailFill adds a TVDB trailer only when TMDB has no YouTube trailer",
            detailFill.contains("val hasYoutubeTrailer = tmdbVideos.any {") &&
                detailFill.contains("if (hasYoutubeTrailer) return tmdbVideos") &&
                detailFill.contains("name = picked.name") &&
                detailFill.contains("videos = updatedVideos")
        )
    }

    // ── F16/F17: clearlogo/banner/movie art ──────────────────────────────

    @Test
    fun `F16 F17 artwork picks clearlogo and movie types and stays last rung`() {
        val rows = listOf(
            TvdbArtwork(image = "https://tvdb/logo.png", type = TVDB_ART_CLEAR_LOGO, language = "eng"),
            TvdbArtwork(image = "https://tvdb/logo-ger.png", type = TVDB_ART_CLEAR_LOGO, language = "ger"),
            TvdbArtwork(image = "https://tvdb/clearart.png", type = TVDB_ART_CLEAR_ART, language = "eng"),
            TvdbArtwork(image = "https://tvdb/mlogo.png", type = TVDB_ART_MOVIE_CLEAR_LOGO, language = "eng"),
            TvdbArtwork(image = "https://tvdb/mback.png", type = TVDB_ART_MOVIE_BACKGROUND, language = "eng")
        )
        val art = pickTvdbArt(rows, preferred = "eng")
        assertEquals("https://tvdb/logo.png", art.clearLogo)
        assertEquals("https://tvdb/clearart.png", art.clearArt)
        assertFalse(art.isEmpty)
        val movie = pickTvdbArt(rows, preferred = "eng", movie = true)
        assertEquals("https://tvdb/mlogo.png", movie.clearLogo)
        assertEquals("https://tvdb/mback.png", movie.background)
        assertEquals(
            "existing TMDB/Fanart art wins over TVDB",
            "https://tmdb/logo.png",
            tvdbClearLogoFallback("https://fanart/logo.png", "https://tmdb/logo.png", "https://tvdb/logo.png")
        )
        assertEquals(
            "TVDB fills only when both existing sources missed",
            "https://tvdb/logo.png",
            tvdbClearLogoFallback(null, null, "https://tvdb/logo.png")
        )
        assertTrue(
            "kids profile drops foreign-language TVDB art",
            tvdbArtworkAllowed(
                TvdbArtwork("https://tvdb/x.png", language = "ger"),
                preferred = "eng",
                kidsProfile = true
            ).not()
        )
        assertTrue(
            "the artwork repository picks clearlogo through the shared profile picker",
            artworkRepo.contains("internal fun pickForProfile(") &&
                artworkRepo.contains("pickTvdbArt(") &&
                detailVm.contains("TvdbArtworkRepository.pickForProfile(")
        )
    }

    // ── F18: TVDB lists as rails ─────────────────────────────────────────

    @Test
    fun `F18 TVDB lists resolve rows, keep order and degrade unresolvable rows`() {
        assertTrue(
            "the client reads a list and its parser is tolerant",
            api.contains("/lists/\$id/extended") &&
                json.contains("internal fun parseTvdbList(") &&
                json.contains("optJSONArray(\"entities\")") &&
                json.contains("seriesId to \"series\"")
        )
        assertTrue(
            "rows resolve through the existing TVDB-id bridge and unresolvable rows drop",
            repo.contains("suspend fun listRows(") &&
                repo.contains("TvdbIdResolver.resolveTvdbIdToTmdb(") &&
                repo.contains(".getOrNull() ?: return@forEach") &&
                models.contains("val addonKey: String get() = \"tvdb:\$tvdbId\"")
        )
        assertTrue(
            "the id resolver now supports movies through remote ids (F17)",
            idResolver.contains("if (normalizedType != \"series\" && normalizedType != \"movie\") return null") &&
                idResolver.contains("TvdbApiClient.movieExtrasRaw(") &&
                idResolver.contains("TmdbRepository.getInstance(context).resolveTmdbId(imdbId, normalizedType)")
        )
    }

    // ── F20: binge math ──────────────────────────────────────────────────

    @Test
    fun `F20 binge estimate sums runtimes and labels an estimate`() {
        assertEquals(42, tvdbRuntimeFill(42, 50))
        assertEquals(50, tvdbRuntimeFill(null, 50))
        assertEquals(50, tvdbRuntimeFill(0, 50))
        assertNull(tvdbRuntimeFill(null, null))
        val estimate = tvdbBingeEstimate(
            listOf(
                TvdbBingeEpisode(45, watched = true),
                TvdbBingeEpisode(45, watched = true),
                TvdbBingeEpisode(50, watched = false),
                TvdbBingeEpisode(null, watched = false)
            )
        )
        assertEquals(140, estimate?.totalMinutes)
        assertEquals(50, estimate?.unwatchedMinutes)
        assertEquals(3, estimate?.episodeCount)
        assertEquals(1, estimate?.unwatchedCount)
        val label = tvdbBingeEstimateLabel(estimate)
        assertTrue(label!!.startsWith("Est. 2h 20m total"))
        assertTrue(label.contains("50m left"))
        assertNull(tvdbBingeEstimateLabel(tvdbBingeEstimate(emptyList())))
    }

    // ── Wiring and invariants ────────────────────────────────────────────

    @Test
    fun `F7-F21 wiring is lazy, cached, profile-safe, and never logs a credential`() {
        assertTrue(
            "the client endpoints carry the extended, movie, episode and list reads",
            api.contains("seriesExtrasRaw(") &&
                api.contains("movieExtrasRaw(") &&
                !api.contains("movieArtworks(") &&
                api.contains("episodeExtrasRaw(") &&
                api.contains("listRaw(") &&
                api.contains("/movies/\$id/extended?meta=translations")
        )
        assertTrue(
            "the extras cache is profile-scoped with the order TTLs",
            store.contains("ProfileStorage.prefsName(") &&
                store.contains("TvdbOrderStore.MEMORY_TTL_MS") &&
                store.contains("TvdbOrderStore.DISK_TTL_MS")
        )
        assertTrue(
            "Detail loads extras lazily for series and movies and gap-fills the detail copy",
            detailVm.contains("loadTvdbExtras(detail, normalizedType)") &&
                detailVm.contains("TvdbExtrasRepository.extrasForDetail(") &&
                detailVm.contains("applyTvdbExtrasToDetail(") &&
                detailVm.contains("TvdbExtrasRepository.kidsRating(") &&
                detailFill.contains("if (extras == null) return detail")
        )
        assertTrue(
            "season posters and the TVDB score reach both Detail screens",
            seasonPoster.contains("tvdbFallback: String? = null") &&
                detailScreen.contains("tvdbFallback = tvdbSeasonPosters[season]") &&
                phoneScreen.contains("tvdbFallback = tvdbSeasonPosters[seasonNumber]") &&
                ratingsStrip.contains("internal fun TvdbScoreChip(") &&
                detailScreen.contains("tvdbScore = tvdbScore") &&
                phoneScreen.contains("tvdbScore = tvdbScore") &&
                    phoneScreen.contains("MdbListRatingChips(")
        )
        assertTrue(
            "the finale marker is shown on both episode cards",
            gapRepo.contains("finaleMarker = tvdbFinaleMarker(record.finaleType)") &&
                gapRepo.contains("finaleMarker = tvdbFinaleFill(") &&
                detailScreen.contains("ep.finaleMarker") &&
                phoneScreen.contains("episode.finaleMarker")
        )
        assertTrue(
            "F8-F11 episode credits and translations fill bounded in the background",
            gapRepo.contains("suspend fun fillSeasonExtras(") &&
                gapRepo.contains("MAX_EPISODE_EXTRA_FETCHES = 12") &&
                gapRepo.contains("episodeIdsForSeason(") &&
                gapRepo.contains("TvdbExtrasRepository.episodeExtras(context, episodeId, background = background)") &&
                gapRepo.contains("tvdbTranslationGap(") &&
                gapRepo.contains("tmdbCastNames = episode.guestStars") &&
                gapRepo.contains("tmdbDirectors = episode.directors") &&
                gapRepo.contains("credits?.guestStars?.takeIf { it.isNotEmpty() }") &&
                gapRepo.contains("credits?.directors?.takeIf { it.isNotEmpty() }") &&
                detailVm.contains("TvdbEpisodeGapRepository.fillSeasonExtras(") &&
                json.contains("job.contains(\"director\", ignoreCase = true)") &&
                detailScreen.contains("tvdbEpisodeCreditLine(ep.guestStars, ep.directors)") &&
                phoneScreen.contains("tvdbEpisodeCreditLine(episode.guestStars, episode.directors)")
        )
        assertTrue(
            "F19 cast photos fill only where TMDB is blank and reach both cast rails",
            detailFill.contains("tvdbPersonImageFor(member.name, extras.characters)") &&
                detailFill.contains("member.copy(tvdbImageUrl = tvdbImage)") &&
                detailScreen.contains("member.tvdbImageUrl") &&
                phoneScreen.contains("member.tvdbImageUrl")
        )
        assertTrue(
            "F16 clearlogo joins Detail as the last rung only",
            detailScreen.contains("tmdbLogoUrl ?: fanartLogoUrl ?: tvdbArt?.clearLogo") &&
                phoneScreen.contains("tmdbLogoUrl ?: fanartLogoUrl ?: tvdbArt?.clearLogo")
        )
        assertTrue(
            "F16 banner joins the backdrop fallback last on both screens and the Media row",
            detailScreen.contains("tvdbArt?.banner") &&
                phoneScreen.contains("tvdbArt?.banner") &&
                mediaArt.contains("tvdb?.banner")
        )
        assertTrue(
            "F18 TVDB lists import as local snapshot lists and are pinnable",
            libraryModels.contains("fun importList(") &&
                libraryModels.contains("storedItems.isEmpty()") &&
                libraryVm.contains("fun importTvdbList(") &&
                libraryVm.contains("TvdbExtrasRepository.listRows(") &&
                (libraryScreen.contains("IMPORT TVDB LIST") ||
                    libraryScreen.contains("R.string.library_import_tvdb_list")) &&
                libraryScreen.contains("onImportTvdbList") &&
                (libraryMobile.contains("IMPORT TVDB LIST") ||
                    libraryMobile.contains("R.string.library_import_tvdb_list")) &&
                libraryMobile.contains("importTvdbList")
        )
        assertTrue(
            "F20 binge estimate is published for the loaded season and shown on both screens",
            detailVm.contains("tvdbBingeLabelFor(rows)") &&
                detailVm.contains("updateBingeEstimate()") &&
                detailScreen.contains("tvdbBingeLabel") &&
                phoneScreen.contains("tvdbBingeLabel")
        )
        assertTrue(
            "the TVDB episode record keeps its id and finale flag across the cache",
            tvdbEpisodeRecordJsonHasFinale() &&
                source("${tvdb}TvdbModels.kt").contains("val finaleType: String? = null")
        )
        listOf(repo, store, json, detailFill, rules).forEach { src ->
            assertFalse("no Log of a credential: apiKey", src.contains("Log.") && src.contains("apiKey"))
            assertFalse("no Log of a PIN: .pin", src.contains("Log.") && src.contains(".pin"))
        }
        assertFalse("SettingsScreen stays Log-free", settingsScreen.contains("Log."))
        assertTrue(
            "the TmdbRepository model stays the single gap-filled shape",
            tmdbRepo.contains("data class ResolvedEpisode(")
        )
    }

    private fun tvdbEpisodeRecordJsonHasFinale(): Boolean {
        val artworkJson = source("${tvdb}TvdbArtworkJson.kt")
        return artworkJson.contains("put(record.id ?: 0)") &&
            artworkJson.contains("put(record.finaleType ?: \"\")") &&
            artworkJson.contains("row.optString(8).takeIf { it.isNotBlank() }")
    }
}
