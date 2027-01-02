package com.kennyb1201.kbstream.ui.player

import android.app.Application
import android.graphics.Rect
import android.os.Looper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.library.EpisodeRatingStore
import com.kennyb1201.kbstream.data.player.PlayerPanelCast
import com.kennyb1201.kbstream.data.player.PlayerPanelCrew
import com.kennyb1201.kbstream.data.player.PlayerPanelData
import com.kennyb1201.kbstream.data.player.PlayerPanelMoreFromCredit
import com.kennyb1201.kbstream.data.player.PlayerPanelPersonCard
import com.kennyb1201.kbstream.data.player.PlayerPanelRecommendation
import com.kennyb1201.kbstream.data.player.PlayerPanelVideo
import com.kennyb1201.kbstream.ui.theme.themeAccentColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The below-cast panel extension (Tier 1-3 cast/episode panel).
 *
 * Summon geometry is pinned against the existing chrome, every section paints
 * only from in-hand data, the TV chain walks interactive stops in painted order
 * (and only those), and the Up Next card carries no guest strip.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = PlayerPanelUiTest.NoopApplication::class)
class PlayerPanelUiTest {

    class NoopApplication : Application()

    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    private fun inflateChrome(): View =
        LayoutInflater.from(context).inflate(R.layout.player_chrome, null)

    private fun layoutAt(view: View, width: Int, height: Int) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, width, height)
    }

    private fun descendants(root: View): List<View> {
        val out = mutableListOf<View>()
        fun walk(v: View) {
            out += v
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
        }
        walk(root)
        return out
    }

    private fun panelContent(layer: View): LinearLayout {
        val extension = layer.findViewById<ViewGroup>(R.id.chrome_panel_extension)
        val scroller = extension.getChildAt(0) as ScrollView
        return scroller.getChildAt(0) as LinearLayout
    }

    private fun panelContextView(layer: View): TextView {
        val slot = panelContent(layer).getChildAt(0) as ViewGroup
        return slot.getChildAt(0) as TextView
    }

    private fun panelTexts(layer: View): List<String> =
        descendants(panelContent(layer)).filterIsInstance<TextView>().map { it.text.toString() }

    /** Focusable, clickable views inside the extension = the clickable stops. */
    private fun interactiveStops(layer: View): List<View> =
        descendants(layer.findViewById(R.id.chrome_panel_extension))
            .filter { it.isFocusable && it.isClickable && it !is ScrollView }

    /** Every D-pad/TalkBack focus stop inside the extension, painted order. */
    private fun panelFocusStops(layer: View): List<View> =
        descendants(panelContent(layer))
            .filter { it.isFocusable && it !is ScrollView && it !is HorizontalScrollView }

    private fun castTiles(layer: View): List<View> {
        val row = layer.findViewById<ViewGroup>(R.id.chrome_cast_row)
        return (0 until row.childCount).map { row.getChildAt(it) }
    }

    private fun richEpisodePanel() = PlayerPanelData(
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
        guests = listOf(
            com.kennyb1201.kbstream.data.player.PlayerPanelGuest(11, "Guest One", "Mystery Guest")
        ),
        guestSeasonCounts = mapOf(11 to 3),
        crew = listOf(
            PlayerPanelCrew(21, "Dir One", listOf("Director", "Writer")),
            PlayerPanelCrew(22, "Writer Two", listOf("Writer"))
        ),
        previousOverview = "Previously, the team found the first clue.",
        keywords = listOf("mystery", "season finale"),
        awards = "Won 3 awards",
        reviewAuthor = "A Critic",
        reviewContent = "A tense, well-made episode.",
        originCountries = listOf("United States"),
        networks = listOf("Network A"),
        productionCompanies = listOf("Studio A"),
        videos = listOf(
            PlayerPanelVideo("vid1", "Featurette One", "Featurette", "YouTube"),
            PlayerPanelVideo("vid2", "Trailer One", "Trailer", "YouTube")
        )
    )

    private fun baseHost(panel: PlayerPanelData, cast: List<PlayerCastMember> = listOf(
        PlayerCastMember(11, "Guest One", "Mystery Guest", null),
        PlayerCastMember(2, "Regular Two", "Regular Character", null)
    )): PanelHost = PanelHost().apply {
        info = ChromeTitleInfo(
            itemName = "Show Name",
            episodeLabel = "S02E05",
            episodeTitle = "The Long Goodbye",
            overview = "Episode overview in the top block.",
            cast = cast,
            panel = panel
        )
        durationMs = 3_600_000L
        playing = false
    }

    private fun openPanelFromFirstCast(layer: View) {
        val tile = castTiles(layer).first()
        tile.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
    }

    // ── rendering ────────────────────────────────────────────────────────

    @Test
    fun `rich panel paints below-cast sections and omits absent ones`() {
        val host = baseHost(richEpisodePanel()).apply {
            positionMs = 600_000L
            segment = PanelSegment.Credits
        }
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, host)
        chrome.setChapters(
            listOf(ChapterMark(0L, "Cold Open"), ChapterMark(1_200_000L, "Closing")),
            3_600_000L
        )
        chrome.refreshTitle()

        val extension = layer.findViewById<View>(R.id.chrome_panel_extension)
        assertEquals("extension is hidden at summon", View.GONE, extension.visibility)

        // Context line combines the current chapter and the segment.
        val context = panelContextView(layer)
        assertEquals(View.VISIBLE, context.visibility)
        assertEquals("Cold Open · Credits", context.text.toString())

        val texts = panelTexts(layer)
        val sep = context.context.getString(R.string.panel_separator)
        assertTrue(texts.contains(context.context.getString(R.string.panel_about)))
        assertTrue(texts.contains(context.context.getString(R.string.panel_crew)))
        assertTrue(texts.contains(context.context.getString(R.string.panel_keywords)))
        assertTrue(texts.contains(context.context.getString(R.string.panel_awards)))
        assertTrue(texts.contains(context.context.getString(R.string.panel_review)))
        assertTrue(texts.contains(context.context.getString(R.string.panel_origin)))
        assertTrue(texts.contains(context.context.getString(R.string.panel_production)))
        assertTrue(texts.contains(context.context.getString(R.string.panel_previously_on)))
        assertTrue(texts.contains(context.context.getString(R.string.panel_chapters)))
        assertTrue(texts.contains(context.context.getString(R.string.panel_bonus_videos)))
        assertFalse(
            "About dedupes the overlay title instead of repeating it",
            texts.any { it == "The Long Goodbye" }
        )
        assertFalse(
            "About dedupes the overlay overview instead of repeating it",
            texts.any { it.contains("A long episode overview") }
        )
        assertTrue(texts.any { it.contains(context.context.getString(R.string.panel_runtime, 47)) })
        assertTrue(texts.any { it.contains(context.context.getString(R.string.panel_rating, 8.4)) })
        assertTrue(texts.any { it.contains(context.context.getString(R.string.panel_badge_season)) })
        assertTrue(texts.any { it.contains("Also in 3 episodes this season") })
        assertTrue(texts.any { it.contains("Featurette One") })
        assertTrue(texts.any { it.contains("Trailer One") })
        assertTrue(texts.any { it.startsWith("Cold Open$sep") })
        assertTrue(texts.any { it.startsWith("Closing$sep") })
        assertFalse(
            "movie-only facts heading must not paint for an episode",
            texts.contains(context.context.getString(R.string.panel_facts))
        )
        assertFalse(
            "no placeholder text for absent fields",
            texts.any { it.contains("Filmed in", ignoreCase = true) }
        )

        // Interactive stops appear in painted order: rate door, crew tiles, chapters, videos.
        val stops = interactiveStops(layer)
        assertEquals(7, stops.size)
        assertTrue(
            "the rate door is the first stop under the top title/meta block",
            stops[0].contentDescription.toString().startsWith(context.context.getString(R.string.player_rate_episode))
        )
        assertEquals("Dir One", stops[1].findViewById<TextView>(R.id.cast_member_name).text.toString())
        assertEquals(
            "Director$sep" + "Writer",
            stops[1].findViewById<TextView>(R.id.cast_member_character).text.toString()
        )
        assertEquals("Writer Two", stops[2].findViewById<TextView>(R.id.cast_member_name).text.toString())
    }

    @Test
    fun `movie panel paints about title and movie facts, not episode sections`() {
        val panel = PlayerPanelData(
            isMovie = true,
            imdbId = "tt999",
            tmdbId = 999,
            type = "movie",
            title = "Film Name",
            overview = "Film overview.",
            airDate = "2024-05-01",
            runtimeMinutes = 102,
            voteAverage = 7.5,
            voteCount = 120,
            crew = listOf(PlayerPanelCrew(31, "Movie Direc", listOf("Director"))),
            tagline = "A tag line",
            certification = "PG-13",
            budget = 12_000_000L,
            revenue = 60_000_000L,
            collectionName = "Series A",
            originalLanguage = "en"
        )
        val host = baseHost(panel)
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, host)
        chrome.refreshTitle()

        val texts = panelTexts(layer)
        assertTrue(texts.contains(context.getString(R.string.panel_about_title)))
        assertTrue(texts.contains(context.getString(R.string.panel_facts)))
        assertTrue(texts.contains("Film Name"))
        assertTrue(texts.any { it.contains("PG-13") })
        assertTrue(texts.any { it.startsWith("Budget ") })
        assertTrue(texts.any { it.startsWith("Revenue ") })
        assertTrue(texts.any { it.contains("Series A") })
        assertTrue(texts.any { it.startsWith("Original language ") })
        assertFalse(texts.contains(context.getString(R.string.panel_about)))
        assertFalse(texts.contains(context.getString(R.string.panel_previously_on)))
        assertFalse(texts.contains(context.getString(R.string.panel_chapters)))
        assertFalse(texts.contains(context.getString(R.string.panel_bonus_videos)))
        val movieCrew = interactiveStops(layer)
            .first { it.findViewById<TextView>(R.id.cast_member_name) != null }
        assertTrue("movie crew tile is interactive", movieCrew.isClickable)
    }

    @Test
    fun `absent sections collapse the chain without a dead Down press`() {
        val panel = PlayerPanelData(
            season = 1,
            episode = 2,
            episodeName = "Only Chapters",
            episodeType = "standard"
        )
        val host = baseHost(panel)
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, host)
        chrome.setChapters(listOf(ChapterMark(0L, "Cold Open")), 1_800_000L)
        chrome.refreshTitle()
        openPanelFromFirstCast(layer)
        val extension = layer.findViewById<View>(R.id.chrome_panel_extension)
        assertEquals(View.VISIBLE, extension.visibility)
        val stops = panelFocusStops(layer)
        assertEquals("only the chapter is a focus stop", 1, stops.size)
        val chapter = stops.single()
        assertEquals("panel opens focused on the current chapter row", chapter, layer.findFocus())
        assertEquals(castTiles(layer).first().id, chapter.nextFocusUpId)
        assertEquals(R.id.chrome_seekbar, chapter.nextFocusDownId)
        // No crew, video, keyword, awards, review, origin or previously-on shell.
        val texts = panelTexts(layer)
        listOf(
            R.string.panel_crew,
            R.string.panel_bonus_videos,
            R.string.panel_previously_on
        ).forEach { res ->
            assertFalse(texts.contains(context.getString(res)))
        }
    }

    @Test
    fun `long names ellipsize inside tile and row bounds`() {
        val longName = "A Very Long Performer Name That Must Never Stretch The Overlay"
        val longCharacter = "A Very Long Character Name That Must Ellipsize In The Tile"
        val panel = richEpisodePanel().copy(
            crew = listOf(PlayerPanelCrew(21, longName, listOf("Director"))),
            guests = emptyList(),
            videos = emptyList(),
            previousOverview = "A very long previously-on text ".repeat(30)
        )
        val host = baseHost(panel, listOf(PlayerCastMember(2, longName, longCharacter, null)))
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, host)
        chrome.setChapters(listOf(ChapterMark(0L, longName.repeat(2))), 1_800_000L)
        chrome.refreshTitle()

        val cast = castTiles(layer).first()
        val castName = cast.findViewById<TextView>(R.id.cast_member_name)
        val castChar = cast.findViewById<TextView>(R.id.cast_member_character)
        assertEquals(2, castName.maxLines)
        assertEquals(android.text.TextUtils.TruncateAt.END, castName.ellipsize)
        assertEquals(1, castChar.maxLines)
        assertEquals(android.text.TextUtils.TruncateAt.END, castChar.ellipsize)
        val rateDoor = interactiveStops(layer).first() as TextView
        assertEquals("long localized rate label fits in two lines", 2, rateDoor.maxLines)
        assertEquals(android.text.TextUtils.TruncateAt.END, rateDoor.ellipsize)
        val crewName = interactiveStops(layer)
            .first { it.findViewById<TextView>(R.id.cast_member_name) != null }
            .findViewById<TextView>(R.id.cast_member_name)
        assertEquals(2, crewName.maxLines)
        assertEquals(android.text.TextUtils.TruncateAt.END, crewName.ellipsize)
        val chapter = interactiveStops(layer).last() as TextView
        assertEquals(2, chapter.maxLines)
        assertEquals(android.text.TextUtils.TruncateAt.END, chapter.ellipsize)
    }

    @Test
    fun `empty cast TV still opens the panel with D-pad Up from the seek bar`() {
        val host = baseHost(richEpisodePanel(), cast = emptyList())
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, host)
        chrome.refreshTitle()
        val extension = layer.findViewById<View>(R.id.chrome_panel_extension)
        assertEquals(View.GONE, layer.findViewById<View>(R.id.chrome_cast_section).visibility)
        assertEquals(View.GONE, extension.visibility)
        val seek = layer.findViewById<View>(R.id.chrome_seekbar)
        seek.requestFocus()

        assertTrue(
            "D-pad Up on the seek bar enters the panel when there is no cast band",
            seek.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
        )
        assertEquals(View.VISIBLE, extension.visibility)
        val scroller = (extension as ViewGroup).getChildAt(0) as ScrollView
        assertEquals("panel opens focused on the scroller on cast-empty entry", scroller, layer.findFocus())
        val first = panelFocusStops(layer).first()
        assertEquals(R.id.chrome_seekbar, first.nextFocusUpId)
        first.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        assertEquals(View.GONE, extension.visibility)
        assertEquals(seek, layer.findFocus())
    }

    @Test
    fun `absent extension data leaves the extension hidden and Down behaves as before`() {
        val host = baseHost(PlayerPanelData())
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, host)
        chrome.refreshTitle()
        val extension = layer.findViewById<View>(R.id.chrome_panel_extension)
        assertEquals(View.GONE, extension.visibility)
        openPanelFromFirstCast(layer)
        assertEquals(View.GONE, extension.visibility)
    }

    @Test
    fun `context line follows chapter and segment and hides cleanly when absent`() {
        val host = baseHost(PlayerPanelData()).apply {
            positionMs = 600_000L
            segment = null
        }
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, host)
        chrome.setChapters(
            listOf(ChapterMark(0L, "Cold Open"), ChapterMark(1_200_000L, "")),
            3_600_000L
        )
        chrome.refreshTitle()
        val context = panelContextView(layer)
        assertEquals("Cold Open", context.text.toString())
        assertEquals(View.VISIBLE, context.visibility)

        host.segment = PanelSegment.Credits
        chrome.refreshPanelContext(600_000L)
        assertEquals("Cold Open · Credits", context.text.toString())

        // Seek-while-paused across the chapter boundary to a blank-title mark:
        // the chapter now paints its numbered placeholder, no segment.
        host.segment = null
        chrome.refreshPanelContext(1_300_000L)
        assertEquals(View.VISIBLE, context.visibility)
        assertEquals("Chapter 2", context.text.toString())

        // Blank chapter title plus a segment -> numbered placeholder and segment.
        host.segment = PanelSegment.Recap
        chrome.refreshPanelContext(1_300_000L)
        assertEquals("Chapter 2 · Recap", context.text.toString())
    }

    @Test
    fun `current chapter row is marked and chapter row click seeks`() {
        val host = baseHost(richEpisodePanel()).apply { positionMs = 1_300_000L }
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, host)
        chrome.setChapters(
            listOf(ChapterMark(0L, "Cold Open"), ChapterMark(1_200_000L, "Closing")),
            3_600_000L
        )
        chrome.refreshTitle()
        val stops = interactiveStops(layer)
        // rate door is stop 0, crew tiles 1/2, chapter rows 3/4, videos 5/6
        val firstChapter = stops[3] as TextView
        val currentChapter = stops[4] as TextView
        assertEquals(host.context.getColor(R.color.kb_text_hi), firstChapter.currentTextColor)
        assertEquals(themeAccentColor(host.context), currentChapter.currentTextColor)
        currentChapter.performClick()
        assertTrue(host.calls.contains("seek:1200000"))
        assertEquals(View.GONE, layer.findViewById<View>(R.id.chrome_panel_extension).visibility)
    }

    @Test
    fun `crew and cast taps open the person page and bonus video launches`() {
        val host = baseHost(richEpisodePanel())
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, host)
        chrome.refreshTitle()

        // Guest tile is first and keeps the same click handoff.
        val guestTile = castTiles(layer).first()
        assertEquals("Guest One", guestTile.findViewById<TextView>(R.id.cast_member_name).text.toString())
        assertEquals("Mystery Guest", guestTile.findViewById<TextView>(R.id.cast_member_character).text.toString())
        assertTrue("guest tile is clickable/TalkBack-activatable", guestTile.isClickable && guestTile.hasOnClickListeners())
        guestTile.performClick()
        assertTrue(host.calls.contains("cast:11"))

        // Crew tile uses the same person handoff.
        val crewTile = interactiveStops(layer)
            .first { it.findViewById<TextView>(R.id.cast_member_name) != null }
        crewTile.performClick()
        assertTrue(host.calls.contains("cast:21"))

        // Bonus video row launches the trailer player.
        val videoRow = interactiveStops(layer).last()
        videoRow.performClick()
        assertTrue(host.calls.contains("video:vid2"))
    }

    // ── TV focus chain + overlay look ─────────────────────────────────────

    @Test
    fun `TV focus chain matches painted order and excludes headings and non-interactive sections`() {
        val host = baseHost(richEpisodePanel())
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, host)
        chrome.setChapters(
            listOf(ChapterMark(0L, "Cold Open"), ChapterMark(1_200_000L, "Closing")),
            3_600_000L
        )
        chrome.refreshTitle()

        val extension = layer.findViewById<View>(R.id.chrome_panel_extension)
        assertEquals(View.GONE, extension.visibility)
        openPanelFromFirstCast(layer)
        assertEquals(View.VISIBLE, extension.visibility)

        val tile0 = castTiles(layer).first()
        val focusStops = panelFocusStops(layer)
        assertEquals(7, focusStops.size)
        val rateDoor = focusStops[0]
        val crew0 = focusStops[1]
        val crew1 = focusStops[2]
        val chapter0 = focusStops[3]
        val chapter1 = focusStops[4]
        val video0 = focusStops[5]
        val video1 = focusStops[6]
        val aboutHeading = descendants(panelContent(layer)).filterIsInstance<TextView>()
            .first { it.text.toString() == context.getString(R.string.panel_about) }
        assertFalse("About heading must not be focusable", aboutHeading.isFocusable)

        // A rate door under About takes panel entry instead of scrolling to the chapter.
        val scroll = ((extension as ViewGroup).getChildAt(0) as ScrollView)
        assertEquals(rateDoor, layer.findFocus())
        assertTrue("panel opens at the top, not an old scroll offset", scroll.scrollY < 5_000)
        val byId = focusStops.associateBy { it.id }
        assertEquals(tile0.id, rateDoor.nextFocusUpId)
        assertEquals(rateDoor.id, crew0.nextFocusUpId)
        assertEquals(rateDoor.id, crew1.nextFocusUpId)
        // Horizontal band walks Left/Right inside the crew row.
        assertEquals(crew1.id, crew0.nextFocusRightId)
        assertEquals(crew0.id, crew1.nextFocusLeftId)
        assertEquals(View.NO_ID, crew1.nextFocusRightId)
        // Down walks the vertical stops in painted order from the first group.
        val downWalk = mutableListOf<View>()
        var cursor: View? = rateDoor
        while (cursor != null) {
            downWalk += cursor
            val nextId = cursor.nextFocusDownId
            cursor = if (nextId == R.id.chrome_seekbar) null else byId[nextId]
        }
        assertEquals(listOf(rateDoor, crew0, chapter0, chapter1, video0, video1), downWalk)
        assertEquals(crew0.id, rateDoor.nextFocusDownId)
        assertEquals(chapter0.id, crew0.nextFocusDownId)
        assertEquals(chapter0.id, crew1.nextFocusDownId)
        assertEquals(crew0.id, chapter0.nextFocusUpId)
        assertEquals(chapter1.id, chapter0.nextFocusDownId)
        assertEquals(chapter0.id, chapter1.nextFocusUpId)
        assertEquals(video0.id, chapter1.nextFocusDownId)
        assertEquals(chapter1.id, video0.nextFocusUpId)
        assertEquals(video1.id, video0.nextFocusDownId)
        assertEquals(video0.id, video1.nextFocusUpId)
        assertEquals(R.id.chrome_seekbar, video1.nextFocusDownId)

        // Non-interactive text views, headings included, stay off the chain.
        val nonInteractive = descendants(panelContent(layer))
            .filterIsInstance<TextView>()
            .filter { it !in focusStops }
        assertTrue(nonInteractive.isNotEmpty())
        assertTrue(
            "non-interactive panel copy must stay off the focus chain",
            nonInteractive.none { it.isFocusable }
        )

        // Left/Right at the band edges stay on the tile instead of leaving the panel.
        assertTrue(crew0.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
        assertTrue(crew1.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))

        // Back from the extension returns focus to the cast tile and hides it.
        crew0.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        assertEquals(View.GONE, extension.visibility)
        assertEquals(tile0, layer.findFocus())
    }

    @Test
    fun `rate door sits under title meta and keeps option focus Back and saved label`() {
        val panel = richEpisodePanel().copy(
            fullCast = listOf(
                PlayerPanelCast(11, "Guest One", "Mystery Guest", count = 2)
            ),
            moreFrom = listOf(
                PlayerPanelRecommendation(
                    id = 701,
                    title = "Other Film",
                    year = 2021,
                    credits = listOf(PlayerPanelMoreFromCredit(21, "Dir One", isDirector = true))
                )
            ),
            ratings = com.kennyb1201.kbstream.data.player.PlayerPanelRatings(
                episodeScore = 8.4,
                seriesScore = 7.5,
                imdb = "8.1"
            )
        )
        val host = baseHost(panel)
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, host)
        chrome.setChapters(
            listOf(ChapterMark(0L, "Cold Open"), ChapterMark(1_200_000L, "Closing")),
            3_600_000L
        )
        chrome.refreshTitle()
        layoutAt(layer, 1920, 1080)
        openPanelFromFirstCast(layer)
        layoutAt(layer, 1920, 1080)
        shadowOf(Looper.getMainLooper()).idle()

        val extension = layer.findViewById<ViewGroup>(R.id.chrome_panel_extension)
        val scroller = extension.getChildAt(0) as ScrollView
        val texts = panelTexts(layer)
        val rateHeading = texts.indexOf(context.getString(R.string.player_rate_section))
        assertTrue("rate heading paints", rateHeading >= 0)
        assertTrue(
            "rate section sits under About",
            texts.indexOf(context.getString(R.string.panel_about)) < rateHeading
        )
        listOf(
            R.string.panel_crew,
            R.string.panel_more_from_director,
            R.string.panel_full_cast,
            R.string.panel_ratings,
            R.string.panel_keywords
        ).forEach { heading ->
            val index = texts.indexOf(context.getString(heading))
            assertTrue("$heading paints after the rate section", index > rateHeading)
        }

        val baseStops = panelFocusStops(layer)
        val door = baseStops.first() as TextView
        assertTrue(
            "episode door label names the episode rating",
            door.contentDescription.toString().startsWith(context.getString(R.string.player_rate_episode))
        )
        assertEquals("panel entry lands on the top rate door", door, layer.findFocus())
        val doorRect = Rect()
        door.getDrawingRect(doorRect)
        scroller.offsetDescendantRectToMyCoords(door, doorRect)
        doorRect.offset(0, -scroller.scrollY)
        val margin = (14 * context.resources.displayMetrics.density).toInt() - 1
        assertTrue("rate door top is in the first screen", doorRect.top >= scroller.paddingTop - margin)
        assertTrue(
            "rate door bottom is in the first screen",
            doorRect.bottom <= scroller.height - scroller.paddingBottom + margin
        )

        door.performClick()
        layoutAt(layer, 1920, 1080)
        shadowOf(Looper.getMainLooper()).idle()
        val expanded = panelFocusStops(layer)
        assertEquals(baseStops.size + 21, expanded.size)
        val firstChip = expanded[1]
        val secondChip = expanded[2]
        val row2First = expanded[6]
        val lastRowLast = expanded[20]
        val remove = expanded[21]
        assertTrue("expanding enters the first half-star chip", firstChip.hasFocus())
        assertEquals(door.id, firstChip.nextFocusUpId)
        assertEquals(secondChip.id, firstChip.nextFocusRightId)
        assertEquals(row2First.id, firstChip.nextFocusDownId)
        assertEquals(View.NO_ID, firstChip.nextFocusLeftId)
        assertTrue(
            "Left at the grid edge stays inside options",
            firstChip.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
        )
        assertTrue(
            "Right at the grid edge stays inside options",
            expanded[5].dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        )
        assertEquals(remove.id, lastRowLast.nextFocusDownId)
        assertEquals(expanded[18].id, remove.nextFocusUpId)
        // Down on the Remove row is not trapped: the event passes through and
        // focus lands on the next panel row, not inside the option grid.
        remove.requestFocus()
        layoutAt(layer, 1920, 1080)
        assertFalse(
            "Down on Remove must not be consumed by the rate grid",
            remove.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        )
        assertEquals("Remove routes Down past the grid to the next panel stop", baseStops[1].id, remove.nextFocusDownId)
        // The standalone inflated tree has no window attachInfo, so Android's
        // focusSearch may return null; fall back to the explicit target id the
        // same view resolves in a real window.
        assertEquals(
            baseStops[1],
            remove.focusSearch(View.FOCUS_DOWN) ?: layer.findViewById(remove.nextFocusDownId)
        )

        // Choosing a value writes the saved label, closes options and returns focus.
        secondChip.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(baseStops.size, panelFocusStops(layer).size)
        assertEquals(door, layer.findFocus())
        assertEquals(context.getString(R.string.player_rate_saved, "1"), door.text.toString())

        // Back closes options first, then returns focus and hides the panel.
        door.performClick()
        layoutAt(layer, 1920, 1080)
        shadowOf(Looper.getMainLooper()).idle()
        val reopenedFirstChip = panelFocusStops(layer)[1]
        assertTrue(
            "Back on a chip closes only the options",
            reopenedFirstChip.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        )
        assertEquals(View.VISIBLE, extension.visibility)
        assertEquals(door, layer.findFocus())
        assertEquals(baseStops.size, panelFocusStops(layer).size)
        assertTrue(
            "Back on the door then hides the panel",
            door.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        )
        assertEquals(View.GONE, extension.visibility)
        assertEquals(castTiles(layer).first(), layer.findFocus())

        // Clear the local rating so other tests start from no saved score.
        EpisodeRatingStore.setRating(
            context = context,
            mediaType = "series",
            ids = listOf("tmdb:100", "tt100"),
            title = "The Long Goodbye",
            year = 2026,
            season = 2,
            episode = 5,
            rating = null
        )
    }

    @Test
    fun `rate door is inside the first screen at TV and phone panel viewports`() {
        listOf(1920 to 1080, 1280 to 720).forEach { (w, h) ->
            val host = baseHost(richEpisodePanel())
            val layer = inflateChrome()
            val chrome = PlayerChrome(layer, host)
            chrome.setChapters(listOf(ChapterMark(0L, "Cold Open")), 3_600_000L)
            chrome.refreshTitle()
            layoutAt(layer, w, h)
            openPanelFromFirstCast(layer)
            layoutAt(layer, w, h)
            shadowOf(Looper.getMainLooper()).idle()
            val extension = layer.findViewById<ViewGroup>(R.id.chrome_panel_extension)
            val scroller = extension.getChildAt(0) as ScrollView
            val door = panelFocusStops(layer).first() as TextView
            val rect = Rect()
            door.getDrawingRect(rect)
            scroller.offsetDescendantRectToMyCoords(door, rect)
            rect.offset(0, -scroller.scrollY)
            val margin = (14 * context.resources.displayMetrics.density).toInt() - 1
            assertTrue("${w}x$h rate door top in first screen", rect.top >= scroller.paddingTop - margin)
            assertTrue(
                "${w}x$h rate door bottom in first screen",
                rect.bottom <= scroller.height - scroller.paddingBottom + margin
            )
        }
    }

    @Test
    fun `stills are focusable tiles and sit in the focus chain`() {
        val panel = richEpisodePanel().copy(
            stillUrl = "https://img/hero.jpg",
            stills = listOf("https://img/one.jpg", "https://img/two.jpg")
        )
        val host = baseHost(panel)
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, host)
        chrome.refreshTitle()
        openPanelFromFirstCast(layer)
        layoutAt(layer, 1920, 1080)
        val scroller = (layer.findViewById<ViewGroup>(R.id.chrome_panel_extension).getChildAt(0) as ScrollView)
        val focus = panelFocusStops(layer)
        val hero = focus.first { it.contentDescription.toString() == "The Long Goodbye" }
        val gallery = focus.filter {
            it.contentDescription.toString().startsWith(context.getString(R.string.panel_stills) + " ")
        }
        assertEquals(2, gallery.size)
        assertTrue("episode still is focusable", hero.isFocusable)
        assertTrue("gallery stills are focusable", gallery.all { it.isFocusable })
        assertTrue("stills have a click action", hero.isClickable && gallery.all { it.isClickable })
        assertTrue(
            "Down from the top panel scroller lands on the first still",
            scroller.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        )
        assertEquals("first still receives focus", hero, layer.findFocus())

        assertTrue("clicking the still opens the fullscreen viewer", hero.performClick())
        layoutAt(layer, 1920, 1080)
        val viewer = descendants(layer).firstOrNull {
            it.tag == "kbstream.panelStillViewer"
        }
        assertTrue("the fullscreen still viewer is shown", viewer != null)
        assertTrue(
            "Back closes the fullscreen still viewer",
            viewer!!.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        )
        assertTrue(
            "the fullscreen still viewer closes",
            descendants(layer).none { it.tag == "kbstream.panelStillViewer" }
        )
        assertEquals("closing returns focus to the still", hero, layer.findFocus())
    }

    @Test
    fun `panel crew and full-cast tiles never use the overlay guest prefix`() {
        val panel = richEpisodePanel().copy(
            fullCast = listOf(
                com.kennyb1201.kbstream.data.player.PlayerPanelCast(
                    id = 11,
                    name = "Guest One",
                    character = "Mystery Guest",
                    count = 2
                )
            )
        )
        val host = baseHost(panel)
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, host)
        chrome.refreshTitle()

        val sep = context.getString(R.string.panel_separator)
        val prefix = context.getString(R.string.player_cast_guest) + sep
        val roleTexts = descendants(panelContent(layer))
            .filterIsInstance<TextView>()
            .filter { it.id == R.id.cast_member_character }
            .map { it.text.toString() }
        assertTrue("crew and full-cast role lines must be present", roleTexts.size >= 3)
        assertTrue(
            "the full-cast tile keeps its usual role text",
            roleTexts.contains("Mystery Guest$sep" + context.getString(R.string.panel_guest_also, 2))
        )
        roleTexts.forEach { role ->
            assertFalse("panel tile must not carry the overlay Guest prefix: $role", role.startsWith(prefix))
        }
    }

    @Test
    fun `overlay guest flag stays out of Detail Home Library and Up Next UI`() {
        val root = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".").absoluteFile) { it.parentFile }
            .map { java.io.File(it, "app/src/main/java") }
            .first { it.isDirectory }
        val ui = java.io.File(root, "com/kennyb1201/kbstream/ui")
        val targets = listOf(
            java.io.File(ui, "detail"),
            java.io.File(ui, "home"),
            java.io.File(ui, "library")
        ).flatMap { dir ->
            dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        } + listOf(
            java.io.File(ui, "mobile/DetailScreenMobile.kt"),
            java.io.File(ui, "mobile/HomeScreenMobile.kt"),
            java.io.File(ui, "mobile/LibraryScreenMobile.kt")
        )
        targets.forEach { file ->
            assertTrue("missing UI source: $file", file.isFile)
            assertFalse("${file.name} must not read the overlay isGuest flag", file.readText().contains("isGuest"))
        }
        assertFalse(
            "EpisodePanelUi.kt must stay deleted",
            java.io.File(ui, "player/EpisodePanelUi.kt").exists()
        )
        listOf("NativePlayerActivity.kt", "MpvPlayerActivity.kt").forEach { name ->
            val src = java.io.File(ui, "player/$name").readText()
            val nextUp = src.substringAfter("private fun showNextUpPanel(")
                .substringBefore("private fun armNextUpAutoAdvance")
            assertFalse("$name Up Next panel must not read isGuest", nextUp.contains("isGuest"))
        }
    }

    @Test
    fun `Up Next card has no guest strip in either engine`() {
        val root = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".").absoluteFile) { it.parentFile }
            .map { java.io.File(it, "app/src/main/java") }
            .first { it.isDirectory }
        listOf("NativePlayerActivity.kt", "MpvPlayerActivity.kt").forEach { name ->
            val src = java.io.File(root, "com/kennyb1201/kbstream/ui/player/$name").readText()
            val show = src.substringAfter("private fun showNextUpPanel(")
                .substringBefore("private fun armNextUpAutoAdvance")
            assertFalse("$name still binds the Up Next guest strip", show.contains("bindNextUpGuests"))
        }
        assertFalse(
            "EpisodePanelUi.kt must be deleted",
            java.io.File(root, "com/kennyb1201/kbstream/ui/player/EpisodePanelUi.kt").exists()
        )
        val res = generateSequence(java.io.File(root, "../res").normalize()) { it.parentFile }
            .firstOrNull { java.io.File(it, "layout/activity_player.xml").isFile }
            ?: error("res dir not found")
        listOf("layout/activity_player.xml", "layout/activity_mpv_player.xml").forEach { layout ->
            val xml = java.io.File(res, layout).readText()
            val id = if (layout.contains("mpv")) "mpv_next_up_guests" else "next_up_guests"
            assertFalse("$layout still has $id", xml.contains("@+id/$id"))
        }
    }

    @Test
    fun `more from band paints after crew before full cast with credit lines and click handoff`() {
        val sep = context.getString(R.string.panel_separator)
        val credit = "Director$sep" + "Dir One$sep" + "Writer$sep" + "Writer Two"
        val panel = richEpisodePanel().copy(
            fullCast = listOf(PlayerPanelCast(11, "Guest One", "Mystery Guest", count = 2)),
            moreFrom = listOf(
                PlayerPanelRecommendation(
                    id = 701,
                    title = "Other Film",
                    mediaType = "series",
                    year = 2021,
                    credits = listOf(
                        PlayerPanelMoreFromCredit(21, "Dir One", isDirector = true),
                        PlayerPanelMoreFromCredit(22, "Writer Two", isWriter = true)
                    )
                ),
                PlayerPanelRecommendation(
                    id = 702,
                    title = "Second Film",
                    mediaType = "movie",
                    year = 2019,
                    credits = listOf(PlayerPanelMoreFromCredit(21, "Dir One", isDirector = true))
                )
            )
        )
        val host = baseHost(panel)
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, host)
        chrome.refreshTitle()
        openPanelFromFirstCast(layer)

        val texts = panelTexts(layer)
        val heading = context.getString(R.string.panel_more_from_director_writer)
        assertTrue(texts.contains(heading))
        val crewIndex = texts.indexOf(context.getString(R.string.panel_crew))
        val moreIndex = texts.indexOf(heading)
        val castIndex = texts.indexOf(context.getString(R.string.panel_full_cast))
        assertTrue("crew heading comes before more-from", crewIndex >= 0 && crewIndex < moreIndex)
        assertTrue("more-from heading comes before full cast", moreIndex < castIndex)
        assertTrue(texts.contains(credit))

        val focus = panelFocusStops(layer)
        val more0 = focus.first { it.contentDescription.toString() == "Other Film$sep" + "2021$sep" + credit }
        val more1 = focus.first { it.contentDescription.toString() == "Second Film$sep" + "2019$sep" + "Director$sep" + "Dir One" }
        val crew0 = focus.first { it.contentDescription.toString().startsWith("Dir One$sep") }
        val cast0 = focus.first { it.contentDescription.toString().startsWith("Guest One$sep") }

        assertEquals(more0.id, crew0.nextFocusDownId)
        assertEquals(more1.id, more0.nextFocusRightId)
        assertEquals(more0.id, more1.nextFocusLeftId)
        assertEquals(View.NO_ID, more1.nextFocusRightId)
        assertEquals(crew0.id, more0.nextFocusUpId)
        assertEquals(cast0.id, more0.nextFocusDownId)
        assertEquals(more0.id, cast0.nextFocusUpId)
        assertTrue(more0.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
        assertTrue(more1.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))

        more0.performClick()
        assertTrue(host.calls.contains("rec:701"))
        assertEquals(View.GONE, layer.findViewById<View>(R.id.chrome_panel_extension).visibility)
    }

    @Test
    fun `more from heading follows contributing roles and empty paints nothing`() {
        fun panelWith(credits: List<PlayerPanelMoreFromCredit>) = richEpisodePanel().copy(
            moreFrom = listOf(
                PlayerPanelRecommendation(id = 801, title = "Work", credits = credits)
            )
        )
        fun textsFor(panel: PlayerPanelData): List<String> {
            val host = baseHost(panel)
            val layer = inflateChrome()
            val chrome = PlayerChrome(layer, host)
            chrome.refreshTitle()
            return panelTexts(layer)
        }

        val directorOnly = textsFor(
            panelWith(listOf(PlayerPanelMoreFromCredit(21, "Dir One", isDirector = true)))
        )
        assertTrue(directorOnly.contains(context.getString(R.string.panel_more_from_director)))
        assertFalse(directorOnly.contains(context.getString(R.string.panel_more_from_writer)))
        assertFalse(directorOnly.contains(context.getString(R.string.panel_more_from_director_writer)))

        val writerOnly = textsFor(
            panelWith(listOf(PlayerPanelMoreFromCredit(22, "Writer Two", isWriter = true)))
        )
        assertTrue(writerOnly.contains(context.getString(R.string.panel_more_from_writer)))
        assertFalse(writerOnly.contains(context.getString(R.string.panel_more_from_director)))
        assertFalse(writerOnly.contains(context.getString(R.string.panel_more_from_director_writer)))

        val empty = textsFor(richEpisodePanel())
        assertFalse(empty.contains(context.getString(R.string.panel_more_from_director)))
        assertFalse(empty.contains(context.getString(R.string.panel_more_from_writer)))
        assertFalse(empty.contains(context.getString(R.string.panel_more_from_director_writer)))
    }

    @Test
    @Config(application = NoopApplication::class, qualifiers = "w960dp-h540dp-xhdpi")
    fun `focused last more-from tile including credit line fits 540dp viewport`() {
        val panel = richEpisodePanel().copy(
            fullCast = listOf(PlayerPanelCast(11, "Guest One", "Mystery Guest", count = 2)),
            moreFrom = listOf(
                PlayerPanelRecommendation(
                    id = 701,
                    title = "A Very Long More From Title That Ellipsizes",
                    year = 2021,
                    credits = listOf(
                        PlayerPanelMoreFromCredit(21, "A Very Long Director Name That Ellipsizes", isDirector = true)
                    )
                ),
                PlayerPanelRecommendation(
                    id = 702,
                    title = "Another Long More From Title",
                    year = 2019,
                    credits = listOf(
                        PlayerPanelMoreFromCredit(
                            22,
                            "Another Very Long Writer Name That Ellipsizes",
                            isWriter = true
                        )
                    )
                )
            )
        )
        val host = baseHost(panel)
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, host)
        chrome.refreshTitle()
        val width = context.resources.displayMetrics.widthPixels
        val height = context.resources.displayMetrics.heightPixels
        layoutAt(layer, width, height)
        openPanelFromFirstCast(layer)
        layoutAt(layer, width, height)
        shadowOf(Looper.getMainLooper()).idle()

        val scroller = (layer.findViewById<ViewGroup>(R.id.chrome_panel_extension).getChildAt(0) as ScrollView)
        val tile = panelFocusStops(layer).first {
            it.contentDescription.toString().startsWith("Another Long More From Title")
        }
        tile.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(tile.hasFocus())
        assertTrue("poster, title and credit line are inside the tile", (tile as ViewGroup).childCount >= 3)
        val rect = Rect()
        tile.getDrawingRect(rect)
        scroller.offsetDescendantRectToMyCoords(tile, rect)
        rect.offset(0, -scroller.scrollY)
        val margin = (14 * context.resources.displayMetrics.density).toInt() - 1
        assertTrue("tile top ${rect.top} inside panel", rect.top >= scroller.paddingTop - margin)
        assertTrue("tile bottom ${rect.bottom} inside panel", rect.bottom <= scroller.height - scroller.paddingBottom + margin)
    }

    @Test
    @Config(application = NoopApplication::class, qualifiers = "w960dp-h540dp-xhdpi")
    fun `TV 540dp summon paint keeps every existing chrome bound when extension opens`() {
        assertOverlayBoundsUnchanged()
    }

    @Test
    @Config(application = NoopApplication::class, qualifiers = "w800dp-h360dp-land-xhdpi")
    fun `phone landscape summon paint keeps existing chrome bounds when extension opens`() {
        assertOverlayBoundsUnchanged()
    }

    private fun assertOverlayBoundsUnchanged() {
        val host = baseHost(richEpisodePanel())
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, host)
        chrome.setChapters(
            listOf(ChapterMark(0L, "Cold Open"), ChapterMark(1_200_000L, "Closing")),
            3_600_000L
        )
        chrome.refreshTitle()
        chrome.show()
        val width = context.resources.displayMetrics.widthPixels
        val height = context.resources.displayMetrics.heightPixels
        layoutAt(layer, width, height)

        val ids = listOf(
            R.id.chrome_clock_row,
            R.id.chrome_info,
            R.id.chrome_clear_logo,
            R.id.chrome_cast_section,
            R.id.chrome_badge_row,
            R.id.chrome_bottom_cluster,
            R.id.chrome_seekbar_row,
            R.id.chrome_seekbar,
            R.id.chrome_btn_play_pause
        )
        fun bounds(): List<List<Int>> = ids.map { id ->
            val v = layer.findViewById<View>(id)
            listOf(v.left, v.top, v.right, v.bottom, v.width, v.height)
        }
        val before = bounds()
        val extension = layer.findViewById<View>(R.id.chrome_panel_extension)
        assertEquals(View.GONE, extension.visibility)

        openPanelFromFirstCast(layer)
        assertEquals(View.VISIBLE, extension.visibility)
        layoutAt(layer, width, height)
        assertEquals(
            "opening the below-cast extension must not move, shrink or re-cap existing chrome",
            before,
            bounds()
        )

        interactiveStops(layer).first()
            .dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        assertEquals(View.GONE, extension.visibility)
        layoutAt(layer, width, height)
        assertEquals("existing rows return exactly after focus leaves", before, bounds())
    }

    // ── host ──────────────────────────────────────────────────────────────

    private class PanelHost : PlayerChromeHost {
        var info: ChromeTitleInfo = ChromeTitleInfo()
        var playing = false
        var positionMs = 0L
        var durationMs = 0L
        var segment: PanelSegment? = null
        val calls = mutableListOf<String>()

        val context: android.content.Context
            get() = ApplicationProvider.getApplicationContext<Application>()

        override fun chromeIsPlaying() = playing
        override fun chromePositionMs() = positionMs
        override fun chromeDurationMs() = durationMs
        override fun onChromePlayPause() { calls += "playPause" }
        override fun onChromeSeekTo(positionMs: Long) { calls += "seek:$positionMs" }
        override fun onChromeNext() { calls += "next" }
        override fun onChromeOpenSourcePicker() { calls += "source" }
        override fun onChromeOpenAudioPicker() { calls += "audio" }
        override fun onChromeOpenSubtitlePicker() { calls += "subtitle" }
        override fun onChromeOpenSpeedPicker() { calls += "speed" }
        override fun onChromeOpenAspectPicker() { calls += "aspect" }
        override fun onChromeOpenSettings() { calls += "settings" }
        override fun onChromeOpenInfo() { calls += "info" }
        override fun onChromeSwitchPlayer() { calls += "switch" }
        override fun onChromeOpenExternal() { calls += "external" }
        override fun onChromeSkipIntro() { calls += "skipIntro" }
        override fun chromeTitleInfo() = info
        override fun chromeSegment(positionMs: Long) = segment
        override fun onChromeBonusVideoPressed(video: PlayerPanelVideo) {
            calls += "video:${video.key}"
        }
        override fun onChromeCastPressed(member: PlayerCastMember) {
            calls += "cast:${member.id}"
        }
        override fun onChromePanelPersonRequested(
            personId: Int,
            onResult: (PlayerPanelPersonCard?) -> Unit
        ) {
            calls += "person:$personId"
            onResult(null)
        }
        override fun onChromePanelRecommendationPressed(rec: PlayerPanelRecommendation) {
            calls += "rec:${rec.id}"
        }
    }
}
