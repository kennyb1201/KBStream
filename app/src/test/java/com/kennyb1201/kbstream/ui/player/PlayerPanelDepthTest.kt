package com.kennyb1201.kbstream.ui.player

import android.app.Application
import android.graphics.Rect
import android.os.Looper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.mdblist.MdbListRatings
import com.kennyb1201.kbstream.data.player.PlayerPanelCrew
import com.kennyb1201.kbstream.data.player.PlayerPanelData
import com.kennyb1201.kbstream.data.player.PlayerPanelGuest
import com.kennyb1201.kbstream.data.player.PlayerPanelMoreFromCredit
import com.kennyb1201.kbstream.data.player.PlayerPanelRecommendation
import com.kennyb1201.kbstream.data.player.PlayerPanelVideo
import com.kennyb1201.kbstream.data.player.buildPlayerPanel
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.tmdb.EpisodeCrewCredit
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import com.kennyb1201.kbstream.data.tmdb.TmdbCastMember
import com.kennyb1201.kbstream.data.tmdb.TmdbCollectionDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbCollectionPart
import com.kennyb1201.kbstream.data.tmdb.TmdbCollectionRef
import com.kennyb1201.kbstream.data.tmdb.TmdbCredits
import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbEpisodeAirInfo
import com.kennyb1201.kbstream.data.tmdb.TmdbGenre
import com.kennyb1201.kbstream.data.tmdb.TmdbImageAsset
import com.kennyb1201.kbstream.data.tmdb.TmdbImagesResponse
import com.kennyb1201.kbstream.data.tmdb.TmdbRecommendationItem
import com.kennyb1201.kbstream.data.tmdb.TmdbRecommendations
import com.kennyb1201.kbstream.data.tmdb.TmdbReview
import com.kennyb1201.kbstream.data.tmdb.TmdbReviews
import com.kennyb1201.kbstream.data.tmdb.TmdbSpokenLanguage
import com.kennyb1201.kbstream.data.tmdb.TmdbTvContentRating
import com.kennyb1201.kbstream.data.tmdb.TmdbTvContentRatings
import com.kennyb1201.kbstream.ui.theme.themeAccentColor
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Batches A-D/F/G/H: entry, visibility, theme, depth, chain and rendering fixtures. */
@RunWith(AndroidJUnit4::class)
@Config(application = PlayerPanelDepthTest.NoopApplication::class)
class PlayerPanelDepthTest {

    class NoopApplication : Application()

    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    @After
    fun resetTheme() {
        AppPreferences.setAccentIndex(context, 0)
        AppPreferences.setAmoledBlack(context, false)
        AppPreferences.setPureBlackSurface(context, false)
    }

    private fun episode(
        number: Int,
        name: String? = "Episode $number",
        overview: String? = "Overview $number",
        airDate: String? = "2025-01-0$number",
        guests: List<TmdbCastMember> = emptyList(),
        crew: List<EpisodeCrewCredit> = emptyList(),
        type: String? = null
    ) = ResolvedEpisode(
        streamId = "tt1:$number",
        episodeNumber = number,
        name = name,
        overview = overview,
        thumbnail = "https://img/$number.jpg",
        runtimeMinutes = 45,
        airDate = airDate,
        voteAverage = 8.2,
        voteCount = 12,
        episodeType = type,
        guestCast = guests,
        episodeCrew = crew,
        panelCrew = crew
    )

    private fun detail() = TmdbDetail(
        id = 77,
        name = "Show",
        overview = "Title overview",
        voteAverage = 7.5,
        voteCount = 120,
        originalLanguage = "en",
        firstAirDate = "2020-01-01",
        status = "Returning Series",
        numberOfSeasons = 3,
        numberOfEpisodes = 24,
        genres = listOf(TmdbGenre(18, "Drama"), TmdbGenre(80, "Crime")),
        spokenLanguages = listOf(TmdbSpokenLanguage("en", "English", "English")),
        contentRatings = TmdbTvContentRatings(listOf(TmdbTvContentRating("US", "TV-14"))),
        credits = TmdbCredits(
            cast = listOf(
                TmdbCastMember(500, "Regular One", "Lead", "/r1.jpg"),
                TmdbCastMember(501, "Regular Two", "Support", null)
            )
        ),
        reviews = TmdbReviews(
            results = listOf(
                TmdbReview("r1", "Spoiler", content = "Secret", spoiler = true),
                TmdbReview("r2", "Critic A", content = "Great one.", authorDetails = com.kennyb1201.kbstream.data.tmdb.TmdbAuthorDetails(8.0)),
                TmdbReview("r3", "Critic B", content = "Good two."),
                TmdbReview("r4", "Critic C", content = "Fine three."),
                TmdbReview("r5", "Critic D", content = "Fourth omitted.")
            )
        ),
        recommendations = TmdbRecommendations(
            results = listOf(
                TmdbRecommendationItem(801, title = "Movie Rec", posterPath = "/p1.jpg", releaseDate = "2021-05-01", voteAverage = 7.0),
                TmdbRecommendationItem(802, name = "Show Rec", posterPath = "/p2.jpg", firstAirDate = "2022-02-02", voteAverage = 8.0),
                TmdbRecommendationItem(803, title = "Future Rec", releaseDate = "2099-01-01")
            )
        ),
        images = TmdbImagesResponse(
            backdrops = listOf(
                TmdbImageAsset("/en.jpg", iso6391 = "en"),
                TmdbImageAsset("/fr.jpg", iso6391 = "fr"),
                TmdbImageAsset("/none.jpg", iso6391 = null)
            )
        ),
        belongsToCollection = TmdbCollectionRef(id = 9, name = "Series A"),
        nextEpisodeToAir = TmdbEpisodeAirInfo(seasonNumber = 2, episodeNumber = 1, airDate = "2099-01-01", name = "Future")
    )

    private fun richPanel() = PlayerPanelData(
        isMovie = false,
        imdbId = "tt100",
        tmdbId = 100,
        type = "series",
        title = "The Long Goodbye",
        overview = "A long episode overview that explains the episode without spoiling the next one.",
        season = 2,
        episode = 5,
        episodeName = "The Long Goodbye",
        airDate = "2026-12-20",
        runtimeMinutes = 47,
        voteAverage = 8.4,
        voteCount = 25,
        episodeType = "season_finale",
        guests = listOf(PlayerPanelGuest(11, "Guest One", "Mystery Guest")),
        guestSeasonCounts = mapOf(11 to 3),
        crew = listOf(
            PlayerPanelCrew(21, "Dir One", listOf("Director", "Writer")),
            PlayerPanelCrew(22, "Writer Two", listOf("Writer"))
        ),
        previousOverview = "Previously, the team found the first clue.",
        keywords = listOf("mystery"),
        awards = "Won 3 awards",
        reviews = listOf(com.kennyb1201.kbstream.data.player.PlayerPanelReview("A Critic", "A tense, well-made episode.", 8.0)),
        originCountries = listOf("United States"),
        networks = listOf("Network A"),
        productionCompanies = listOf("Studio A"),
        videos = listOf(
            PlayerPanelVideo("vid1", "Featurette One", "Featurette", "YouTube"),
            PlayerPanelVideo("vid2", "Trailer One", "Trailer", "YouTube")
        )
    )

    // ── Batch E/F/G builder ─────────────────────────────────────────────────

    @Test
    fun `depth builder fills widened crew, cast counts, next episode, ratings, facts, reviews, recs, stills`() {
        val guest = TmdbCastMember(10, "Guest One", "Host", "/g1.jpg")
        val episodes = listOf(
            episode(1, guests = listOf(guest)),
            episode(
                2,
                guests = listOf(TmdbCastMember(10, "Guest One", "Host", "/g1.jpg")),
                crew = listOf(EpisodeCrewCredit(20, "Multi Person", listOf("Composer", "Director", "Executive Producer")))
            ),
            episode(3, airDate = "2099-01-01", overview = "Future overview", guests = listOf(TmdbCastMember(30, "Future Guest", "X")), type = "season_finale")
        )
        val panel = buildPlayerPanel(
            routeId = "tt123",
            season = 1,
            episode = 2,
            isMovie = false,
            episodes = episodes,
            detail = detail(),
            kids = false,
            ratings = MdbListRatings(imdb = "8.1", rottenTomatoes = "91%", metacritic = "77", trakt = "8.3"),
            collection = TmdbCollectionDetail(9, "Series A", parts = listOf(TmdbCollectionPart(900, title = "Part One", releaseDate = "2020-01-01"))),
            profileLanguage = "en",
            hideUnreleased = true,
            today = LocalDate.of(2026, 12, 22)
        )
        assertEquals(listOf("Multi Person"), panel.crew.map { it.name })
        assertEquals(listOf("Director", "Executive Producer", "Composer"), panel.crew.first().jobs)
        assertEquals(listOf(10, 500, 501), panel.fullCast.map { it.id })
        assertEquals(2, panel.fullCast.first().count)
        assertNull(panel.fullCast[1].count)
        assertNotNull(panel.nextEpisode)
        assertEquals(3, panel.nextEpisode!!.episode)
        assertTrue(panel.nextEpisode!!.unaired)
        assertNull("unaired next overview hidden", panel.nextEpisode!!.overview)
        assertTrue("unaired next guests hidden", panel.nextEpisode!!.guests.isEmpty())
        assertEquals("season_finale", panel.nextEpisode!!.episodeType)
        assertEquals(8.2, panel.ratings!!.episodeScore!!, 0.001)
        assertEquals(7.5, panel.ratings!!.seriesScore!!, 0.001)
        assertEquals("8.1", panel.ratings!!.imdb)
        assertEquals(listOf("Drama", "Crime"), panel.facts!!.genres)
        assertEquals("Returning Series", panel.facts!!.status)
        assertEquals("2020–", panel.facts!!.years)
        assertEquals(3, panel.facts!!.seasonCount)
        assertEquals(24, panel.facts!!.episodeCount)
        assertEquals(listOf("English"), panel.facts!!.spokenLanguages)
        assertNotNull(panel.certification)
        assertEquals(listOf("Critic A", "Critic B", "Critic C"), panel.reviews.map { it.author })
        assertFalse("fourth review omitted", panel.reviews.any { it.content == "Fourth omitted." })
        assertFalse(panel.reviews.any { it.content == "Secret" })
        assertEquals(listOf("Movie Rec", "Show Rec"), panel.recommendations.map { it.title })
        assertEquals(listOf("Part One"), panel.collectionParts.map { it.title })
        assertEquals(listOf("https://image.tmdb.org/t/p/w342/en.jpg", "https://image.tmdb.org/t/p/w342/none.jpg"), panel.stills)
        val parsed = PlayerPanelData.parse(panel.toJson())!!
        assertEquals(panel, parsed)
    }

    @Test
    fun `kids omit recommendations, collection parts and stills while ceiling stays at source`() {
        val panel = buildPlayerPanel(
            routeId = "tt123",
            season = 1,
            episode = 1,
            isMovie = false,
            episodes = listOf(episode(1)),
            detail = detail(),
            kids = true,
            collection = TmdbCollectionDetail(9, "Series A", parts = listOf(TmdbCollectionPart(900, title = "Part One"))),
            today = LocalDate.of(2026, 12, 22)
        )
        assertTrue(panel.recommendations.isEmpty())
        assertTrue(panel.collectionParts.isEmpty())
        assertTrue(panel.stills.isEmpty())
        assertNotNull(panel.ratings)
        assertNull(panel.ratings!!.imdb)
        assertTrue(panel.keywords.isEmpty())
    }

    @Test
    fun `old payload decodes empty new fields and existing cache-only ratings shape stays TMDB`() {
        val old = PlayerPanelData(
            title = "Old",
            season = 1,
            episode = 1,
            overview = "Old overview",
            crew = listOf(PlayerPanelCrew(1, "Old Director", listOf("Director")))
        )
        val parsed = PlayerPanelData.parse(old.toJson())!!
        assertEquals(old, parsed)
        assertNull(parsed.nextEpisode)
        assertTrue(parsed.reviews.isEmpty())
        assertTrue(parsed.recommendations.isEmpty())
        assertTrue(parsed.fullCast.isEmpty())
        val noCache = buildPlayerPanel(
            routeId = "tt1",
            season = 1,
            episode = 1,
            isMovie = false,
            episodes = listOf(episode(1)),
            detail = detail(),
            kids = false
        )
        assertNotNull(noCache.ratings)
        assertNull(noCache.ratings!!.imdb)
        assertNotNull(noCache.ratings!!.seriesScore)
    }

    // ── Panel UI: top entry, visibility, theme, new sections ───────────────

    private fun descendants(root: View): List<View> {
        val out = mutableListOf<View>()
        fun walk(v: View) {
            out += v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out
    }

    private fun layoutAt(view: View, width: Int, height: Int) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, width, height)
    }

    private fun panelContent(layer: View): LinearLayout =
        ((layer.findViewById<ViewGroup>(R.id.chrome_panel_extension)).getChildAt(0) as ScrollView)
            .getChildAt(0) as LinearLayout

    private fun panelTexts(layer: View): List<String> =
        descendants(panelContent(layer)).filterIsInstance<TextView>().map { it.text.toString() }

    private fun focusStops(layer: View): List<View> =
        descendants(panelContent(layer)).filter {
            it.isFocusable && it !is ScrollView && it !is android.widget.HorizontalScrollView
        }

    private fun castTiles(layer: View): List<View> {
        val row = layer.findViewById<ViewGroup>(R.id.chrome_cast_row)
        return (0 until row.childCount).map { row.getChildAt(it) }
    }

    private fun host(panel: PlayerPanelData, cast: List<PlayerCastMember> = listOf(
        PlayerCastMember(11, "Guest One", "Mystery Guest", null),
        PlayerCastMember(2, "Regular Two", "Regular Character", null)
    )) = object : PlayerChromeHost {
        var info = ChromeTitleInfo(
            itemName = "Show Name",
            episodeLabel = "S02E05",
            episodeTitle = "The Long Goodbye",
            overview = "Episode overview in the top block.",
            cast = cast,
            panel = panel
        )
        override fun chromeIsPlaying() = false
        override fun chromePositionMs() = 0L
        override fun chromeDurationMs() = 3_600_000L
        override fun onChromePlayPause() {}
        override fun onChromeSeekTo(positionMs: Long) {}
        override fun onChromeNext() {}
        override fun onChromeOpenSourcePicker() {}
        override fun onChromeOpenAudioPicker() {}
        override fun onChromeOpenSubtitlePicker() {}
        override fun onChromeOpenSpeedPicker() {}
        override fun onChromeOpenAspectPicker() {}
        override fun onChromeOpenSettings() {}
        override fun onChromeOpenInfo() {}
        override fun onChromeSwitchPlayer() {}
        override fun onChromeOpenExternal() {}
        override fun onChromeSkipIntro() {}
        override fun chromeTitleInfo() = info
        override fun onChromeBonusVideoPressed(video: PlayerPanelVideo) {}
        override fun onChromeCastPressed(member: PlayerCastMember) {}
    }

    private fun openFromCast(layer: View) {
        castTiles(layer).first().dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `panel opens at top with About visible and reopens at top after scrolling to bottom`() {
        val panel = richPanel().copy(
            nextEpisode = com.kennyb1201.kbstream.data.player.PlayerPanelNextEpisode(
                season = 2,
                episode = 6,
                name = "Aftermath",
                airDate = "2026-12-27",
                overview = "Next overview.",
                guests = listOf(PlayerPanelGuest(12, "Next Guest", "Role"))
            ),
            fullCast = listOf(com.kennyb1201.kbstream.data.player.PlayerPanelCast(11, "Guest One", "Mystery Guest", count = 2)),
            facts = com.kennyb1201.kbstream.data.player.PlayerPanelFacts(genres = listOf("Drama"), status = "Returning Series", years = "2020–", seasonCount = 3, episodeCount = 24),
            ratings = com.kennyb1201.kbstream.data.player.PlayerPanelRatings(episodeScore = 8.4, seriesScore = 7.5, imdb = "8.1")
        )
        val h = host(panel)
        val layer = LayoutInflater.from(context).inflate(R.layout.player_chrome, null)
        val chrome = PlayerChrome(layer, h)
        chrome.setChapters(
            listOf(ChapterMark(0L, "Cold Open"), ChapterMark(1_200_000L, "Closing")),
            3_600_000L
        )
        chrome.refreshTitle()
        layoutAt(layer, 1920, 1080)
        openFromCast(layer)
        val extension = layer.findViewById<ViewGroup>(R.id.chrome_panel_extension)
        val scroller = extension.getChildAt(0) as ScrollView
        assertEquals(View.VISIBLE, extension.visibility)
        val currentChapter = focusStops(layer).first { stop ->
            stop is TextView && stop.text.toString().startsWith("Cold Open")
        }
        assertEquals("panel opens focused on its current chapter row", currentChapter, layer.findFocus())
        assertTrue("panel opens at the current chapter, not an old scroll offset", scroller.scrollY < 5_000)
        val texts = panelTexts(layer)
        assertTrue(texts.contains(context.getString(R.string.panel_about)))
        assertTrue(texts.contains(context.getString(R.string.panel_next_episode)))
        assertTrue(texts.contains(context.getString(R.string.panel_full_cast)))
        assertTrue(texts.contains(context.getString(R.string.panel_ratings)))
        assertTrue(texts.contains(context.getString(R.string.panel_facts)))

        // Reopen after scrolling to the bottom still starts at the top.
        scroller.scrollTo(0, 10_000)
        scroller.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        shadowOf(Looper.getMainLooper()).idle()
        openFromCast(layer)
        assertTrue("panel reopens at the current chapter, not the old bottom", scroller.scrollY < 5_000)
        assertEquals(
            "panel reopens focused on its current chapter row",
            currentChapter,
            layer.findFocus()
        )
    }

    @Test
    fun `every focused panel stop sits fully inside the viewport at TV and phone landscape`() {
        listOf(1920 to 1080, 1280 to 720).forEach { (w, h) ->
            val panel = richPanel().copy(
                videos = (1..5).map { PlayerPanelVideo("v$it", "Bonus Video Title $it That Is Long", "Featurette", "YouTube") },
                fullCast = listOf(com.kennyb1201.kbstream.data.player.PlayerPanelCast(11, "Guest One", "Mystery Guest", count = 2))
            )
            val host = host(panel)
            val layer = LayoutInflater.from(context).inflate(R.layout.player_chrome, null)
            val chrome = PlayerChrome(layer, host)
            chrome.setChapters(
                (0..4).map { ChapterMark(it * 600_000L, "Chapter $it With A Long Readable Title") },
                3_600_000L
            )
            chrome.refreshTitle()
            layoutAt(layer, w, h)
            openFromCast(layer)
            layoutAt(layer, w, h)
            shadowOf(Looper.getMainLooper()).idle()
            val extension = layer.findViewById<ViewGroup>(R.id.chrome_panel_extension)
            val scroller = extension.getChildAt(0) as ScrollView
            val stops = focusStops(layer)
            assertTrue("all stops rendered", stops.size >= 6)
            stops.forEachIndexed { index, stop ->
                stop.requestFocus()
                shadowOf(Looper.getMainLooper()).idle()
                assertTrue("stop $index focused", stop.hasFocus())
                assertFalse("default highlight disabled", stop.defaultFocusHighlightEnabled)
                val rect = Rect()
                stop.getDrawingRect(rect)
                scroller.offsetDescendantRectToMyCoords(stop, rect)
                rect.offset(0, -scroller.scrollY)
                val margin = (14 * context.resources.displayMetrics.density).toInt() - 1
                assertTrue(
                    "stop $index top ${rect.top} inside ${scroller.paddingTop}..${scroller.height}",
                    rect.top >= scroller.paddingTop - margin
                )
                assertTrue(
                    "stop $index bottom ${rect.bottom} inside viewport ${scroller.height}",
                    rect.bottom <= scroller.height - scroller.paddingBottom + margin
                )
                assertTrue(
                    "stop $index bottom margin: ${rect.bottom} <= ${scroller.height - scroller.paddingBottom - margin}",
                    index == 0 || rect.bottom <= scroller.height - scroller.paddingBottom - margin
                )
            }
            assertFalse(scroller.clipToPadding)
        }
    }

    @Test
    fun `more-from heading follows live Emerald accent and empty section paints no heading`() {
        AppPreferences.setAccentIndex(context, 17)
        val accent = themeAccentColor(context)
        val withRow = richPanel().copy(
            moreFrom = listOf(
                PlayerPanelRecommendation(
                    id = 701,
                    title = "Other Film",
                    year = 2021,
                    credits = listOf(PlayerPanelMoreFromCredit(21, "Dir One", isDirector = true))
                )
            )
        )
        val layer = LayoutInflater.from(context).inflate(R.layout.player_chrome, null)
        val chrome = PlayerChrome(layer, host(withRow))
        chrome.refreshTitle()
        layoutAt(layer, 1920, 1080)
        val heading = descendants(panelContent(layer)).filterIsInstance<TextView>()
            .first { it.text.toString() == context.getString(R.string.panel_more_from_director) }
        assertEquals(accent, heading.currentTextColor)

        val emptyLayer = LayoutInflater.from(context).inflate(R.layout.player_chrome, null)
        val emptyChrome = PlayerChrome(emptyLayer, host(richPanel()))
        emptyChrome.refreshTitle()
        val emptyTexts = descendants(panelContent(emptyLayer)).filterIsInstance<TextView>().map { it.text.toString() }
        assertFalse(emptyTexts.contains(context.getString(R.string.panel_more_from_director)))
        assertFalse(emptyTexts.contains(context.getString(R.string.panel_more_from_director_writer)))
        assertFalse(emptyTexts.contains(context.getString(R.string.panel_more_from_writer)))
    }

    @Test
    fun `panel theme paints headings, current chapter and rows from live Emerald accent under AMOLED`() {
        AppPreferences.setAccentIndex(context, 17)
        AppPreferences.setAmoledBlack(context, true)
        AppPreferences.setPureBlackSurface(context, true)
        val accent = themeAccentColor(context)
        val h = host(richPanel())
        val layer = LayoutInflater.from(context).inflate(R.layout.player_chrome, null)
        val chrome = PlayerChrome(layer, h)
        chrome.setChapters(listOf(ChapterMark(0L, "Open"), ChapterMark(1_200_000L, "Close")), 3_600_000L)
        chrome.refreshTitle()
        layoutAt(layer, 1920, 1080)
        val texts = descendants(panelContent(layer)).filterIsInstance<TextView>()
        val heading = texts.first { it.text.toString() == context.getString(R.string.panel_about) }
        assertEquals(accent, heading.currentTextColor)
        val closing = texts.first { it.text.toString().startsWith("Close") }
        chrome.refreshPanelContext(1_300_000L)
        assertEquals(accent, closing.currentTextColor)
        assertFalse(heading.defaultFocusHighlightEnabled)
        // Panel fill follows AMOLED pure black (raised = 0xFF050505).
        val scroller = layer.findViewById<ViewGroup>(R.id.chrome_panel_extension).getChildAt(0) as ScrollView
        assertFalse(scroller.clipToPadding)
        // Default palette resets to a no-op walk (brass default = 0xFFE8A33D).
        AppPreferences.setAccentIndex(context, 0)
        AppPreferences.setAmoledBlack(context, false)
        chrome.refreshPanel()
        val defaultAccent = themeAccentColor(context)
        assertEquals(0xFFE8A33D.toInt(), defaultAccent)
        val defaultHeading = descendants(panelContent(layer)).filterIsInstance<TextView>()
            .first { it.text.toString() == context.getString(R.string.panel_about) }
        assertEquals(defaultAccent, defaultHeading.currentTextColor)
    }
}
