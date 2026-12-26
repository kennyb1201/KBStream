package com.kennyb1201.kbstream.ui.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules behind Search's "Pick something" (spec 2026-12-08, picker).
 *
 * The screen is three chips and a grid, so everything a viewer can observe
 * about it - what a mood means, what a runtime cap excludes, which source a
 * title came from, what the empty state says, which title a Respin lands on -
 * is a decision in here. A plain JVM test pins them, which is the point of the
 * rules being a file of their own.
 */
class PickerRulesTest {

    private fun candidate(
        key: String,
        name: String = key,
        type: String = "movie",
        runtime: Int? = null,
        genres: Set<String> = emptySet(),
        keywords: Set<String> = emptySet(),
        rating: Double? = null,
        watch: PickerWatch = PickerWatch.NONE,
        inLibrary: Boolean = false,
        inWatchlist: Boolean = false,
        inContinue: Boolean = false,
        inCatalog: Boolean = false
    ) = PickerCandidate(
        key = key,
        id = key,
        name = name,
        type = type,
        runtimeMinutes = runtime,
        genres = genres,
        keywords = keywords,
        rating = rating,
        watch = watch,
        inLibrary = inLibrary,
        inWatchlist = inWatchlist,
        inContinue = inContinue,
        inCatalog = inCatalog
    )

    // ── 1. the mapping table, and the runtime cap ──────────────────────────

    @Test
    fun `every mood matches its own table, by genre or by keyword`() {
        assertTrue(moodMatches(PickerMood.LIGHT, listOf("Comedy"), emptyList()))
        assertTrue(moodMatches(PickerMood.LIGHT, listOf("Romance"), emptyList()))
        assertTrue(moodMatches(PickerMood.TENSE, listOf("Thriller"), emptyList()))
        assertTrue(moodMatches(PickerMood.TENSE, listOf("Crime"), emptyList()))
        assertTrue(moodMatches(PickerMood.FUNNY, listOf("Comedy"), emptyList()))
        assertTrue(moodMatches(PickerMood.FAMILY, listOf("Animation"), emptyList()))
        assertTrue(moodMatches(PickerMood.MIND_BENDING, listOf("Science Fiction"), emptyList()))
        assertTrue(moodMatches(PickerMood.MIND_BENDING, listOf("Mystery"), emptyList()))
        assertTrue(
            "the two moods no genre alone describes must reach their keywords",
            moodMatches(PickerMood.MIND_BENDING, emptyList(), listOf("Time Loop"))
        )
        assertTrue(moodMatches(PickerMood.BACKGROUND, listOf("Documentary"), emptyList()))
    }

    @Test
    fun `a mood never matches what it has no evidence for`() {
        assertFalse(moodMatches(PickerMood.TENSE, listOf("Comedy"), emptyList()))
        assertFalse(
            "an unknown title is not every mood at once",
            moodMatches(PickerMood.FAMILY, emptyList(), emptyList())
        )
        assertTrue(
            "and Any is the absence of a mood, not a filter",
            PickerMood.ANY.genres.isEmpty() &&
                PickerMood.ANY.keywords.isEmpty() &&
                PickerMood.ANY.prefersStarted.not()
        )
    }

    @Test
    fun `the genre ids Everywhere asks for follow the same table`() {
        assertEquals("35|10751|10749", moodGenreIds(PickerMood.LIGHT, isTv = false))
        assertEquals(
            "Romance has no TV genre, so the TV mood drops it honestly instead of " +
                "sending the movie id into emptiness",
            "35|10751",
            moodGenreIds(PickerMood.LIGHT, isTv = true)
        )
        assertEquals(
            "a TV action genre is its own id, not the movie one",
            "10759",
            genreIdsOf(setOf("action"), isTv = true)
        )
        assertEquals("28", genreIdsOf(setOf("action"), isTv = false))
        assertEquals(
            "the shared table maps every divergent spelling to its per-media id",
            "10765",
            genreIdsOf(setOf("science fiction"), isTv = true)
        )
        assertEquals("878", genreIdsOf(setOf("science fiction"), isTv = false))
        assertEquals("10765", genreIdsOf(setOf("fantasy"), isTv = true))
        assertEquals("14", genreIdsOf(setOf("fantasy"), isTv = false))
        assertEquals("10768", genreIdsOf(setOf("war"), isTv = true))
        assertEquals("10752", genreIdsOf(setOf("war"), isTv = false))
        assertEquals(
            "movie-only genres drop for TV and TV-only genres drop for movies",
            null,
            genreIdsOf(setOf("horror"), isTv = true)
        )
        assertEquals(null, genreIdsOf(setOf("kids"), isTv = false))
        assertEquals("10762", genreIdsOf(setOf("kids"), isTv = true))
        assertEquals(
            "a mood that constrains nothing asks for nothing",
            null,
            moodGenreIds(PickerMood.ANY, false)
        )
    }

    @Test
    fun `a runtime cap excludes an unknown runtime and Any keeps it`() {
        assertTrue(runtimeAllows(PickerRuntime.ANY, null))
        assertTrue(runtimeAllows(PickerRuntime.UNDER_60, 58))
        assertFalse(runtimeAllows(PickerRuntime.UNDER_60, 61))
        assertFalse(runtimeAllows(PickerRuntime.UNDER_2H, 121))
        assertFalse(
            "a cap is a promise about a number nobody has, so unknown cannot keep it",
            runtimeAllows(PickerRuntime.UNDER_90, null)
        )
        assertTrue(
            "the catalog's own query carried the cap, so its rows are already answers",
            runtimeAllows(PickerRuntime.UNDER_90, null, verified = true)
        )
    }

    @Test
    fun `the looser chip is always the next wider one`() {
        assertEquals(PickerRuntime.UNDER_90, PickerRuntime.UNDER_60.looser)
        assertEquals(PickerRuntime.UNDER_2H, PickerRuntime.UNDER_90.looser)
        assertEquals(PickerRuntime.ANY, PickerRuntime.UNDER_2H.looser)
    }

    // ── 2. sources, and the watched exclusion ──────────────────────────────

    @Test
    fun `the default source is Everywhere, and the local ones are a press away`() {
        // Spec 2026-12-08: "yes everywhere auto on" - the first open answers
        // with a deep grid instead of an empty or near-empty one.
        assertEquals(setOf(PickerSource.EVERYWHERE), PickerSource.defaults)
        assertEquals(PickerSource.defaults, PickerFilters().sources)
        listOf(PickerSource.LIBRARY, PickerSource.WATCHLIST, PickerSource.CONTINUE)
            .forEach { source ->
                assertFalse(
                    "$source is not auto-on: Library, Watchlist and Continue Watching " +
                        "are asked for",
                    source.defaultOn
                )
            }
    }

    @Test
    fun `a source chip only offers its own rows`() {
        val library = candidate("lib", inLibrary = true)
        val watchlist = candidate("watch", inWatchlist = true)
        val continueWatching =
            candidate("cw", inContinue = true, watch = PickerWatch.PARTIAL)
        val catalog = candidate("cat", inCatalog = true)

        assertTrue(sourcesAllow(library, setOf(PickerSource.LIBRARY)))
        assertFalse(sourcesAllow(watchlist, setOf(PickerSource.LIBRARY)))
        assertTrue(sourcesAllow(watchlist, setOf(PickerSource.WATCHLIST)))
        assertFalse(
            "a local chip does not offer a catalog row just because the grid has one",
            sourcesAllow(catalog, setOf(PickerSource.LIBRARY))
        )
        assertTrue(
            "and Everywhere is the default source, so a fresh picker offers it",
            sourcesAllow(catalog, PickerSource.defaults)
        )
        assertTrue(sourcesAllow(catalog, setOf(PickerSource.EVERYWHERE)))
        assertTrue(sourcesAllow(continueWatching, setOf(PickerSource.CONTINUE)))
        assertFalse(
            "no chip is no grid, not everything",
            sourcesAllow(library, emptySet())
        )
    }

    @Test
    fun `the card's checkmark asks for complete, not started`() {
        // Spec 2026-12-13, F4: the shuffle pick of a half-watched show drew a
        // checkmark. `watched` is the SOURCE rule's word for started, and
        // PosterCard draws the checkmark before it ever considers the eye.
        val partial = candidate("lew", watch = PickerWatch.PARTIAL)
        val complete = candidate("done", watch = PickerWatch.COMPLETE)
        val none = candidate("new")

        assertTrue("the eye's inputs, and no checkmark", partial.partiallyWatched)
        assertFalse(partial.completeWatched)
        assertTrue(
            "a started title is still 'watched' to the source rule - unchanged",
            partial.watched
        )

        assertTrue("the checkmark's inputs, and no eye", complete.completeWatched)
        assertFalse(complete.partiallyWatched)
        assertTrue(complete.watched)

        assertFalse("nothing watched draws neither", none.watched)
        assertFalse(none.completeWatched)
        assertFalse(none.partiallyWatched)

        assertFalse(
            "and the source rule keeps its own meaning of watched",
            sourcesAllow(partial, PickerSource.defaults)
        )
    }

    @Test
    fun `a watched title is only offered under Continue Watching`() {
        val watched =
            candidate("seen", inLibrary = true, inWatchlist = true, watch = PickerWatch.COMPLETE)

        assertFalse(
            "the picker decides what to start; it does not re-decide what is finished",
            sourcesAllow(watched, PickerSource.defaults)
        )
        assertTrue(
            "Continue Watching is the source whose rows ARE the started ones",
            sourcesAllow(watched, PickerSource.defaults + PickerSource.CONTINUE)
        )
    }

    // ── 2b. the watched markers (spec 2026-12-09) ─────────────────────────

    @Test
    fun `the badge answer becomes the app's marker, checkmark over eye`() {
        assertEquals(
            "a watched title takes the checkmark",
            PickerWatch.COMPLETE,
            watchOf(watched = true, partially = false)
        )
        assertEquals(
            "a show resolved as both keeps the checkmark - the corner has one slot",
            PickerWatch.COMPLETE,
            watchOf(watched = true, partially = true)
        )
        assertEquals(
            "started and unfinished is the eye",
            PickerWatch.PARTIAL,
            watchOf(watched = false, partially = true)
        )
        assertEquals(
            "and an unmarked title draws nothing",
            PickerWatch.NONE,
            watchOf(watched = false, partially = false)
        )
    }

    @Test
    fun `a candidate's verdict comes from the key the badge cache uses`() {
        val key = watchedMarkerKey("tmdb:603", "series")
        assertEquals(
            "the cache keys type::id, with the type normalized to movie or series",
            "series::tmdb:603",
            key
        )
        assertEquals(
            "tv and show are the same namespace, as they are everywhere else",
            watchedMarkerKey("tt0944947", "tv"),
            watchedMarkerKey("tt0944947", "show")
        )
        assertEquals(
            "and an IMDb id is not rewritten: the cache resolves both forms",
            "movie::tt0133093",
            watchedMarkerKey("tt0133093", "movie")
        )
        assertNull(
            "a row with no id form the caches know cannot wear a marker",
            watchedMarkerKey("the wire", "series")
        )
    }

    @Test
    fun `the pass may upgrade a Continue Watching eye but never take it away`() {
        val eye = PickerWatch.PARTIAL
        assertEquals(
            "a finished show trades the eye for the checkmark",
            PickerWatch.COMPLETE,
            resolveWatch(eye, complete = setOf("series::tmdb:1"), partial = emptySet(),
                key = "series::tmdb:1")
        )
        assertEquals(
            "a tracker that answers nothing leaves the history's eye alone",
            eye,
            resolveWatch(eye, complete = emptySet(), partial = emptySet(), key = "series::tmdb:1")
        )
        assertEquals(
            "an unmarked candidate becomes the eye when the pass says started",
            PickerWatch.PARTIAL,
            resolveWatch(
                PickerWatch.NONE,
                complete = emptySet(),
                partial = setOf("series::tmdb:1"),
                key = "series::tmdb:1"
            )
        )
        assertNull(
            "and an id with no cache key is simply not asked about",
            watchedMarkerKey("", "movie")
        )
    }

    @Test
    fun `a half-watched show counts as watched for the source rule`() {
        val eye = candidate("half", type = "series", inLibrary = true, watch = PickerWatch.PARTIAL)

        assertTrue("the eye is a marker, so it is a verdict", eye.watched)
        assertTrue("and it is the eye, not the checkmark", eye.partiallyWatched)
        assertFalse(
            "so a Library row that is started-but-unfinished waits for Continue Watching",
            sourcesAllow(eye, PickerSource.defaults)
        )
        val finished =
            candidate("done", type = "series", inLibrary = true, watch = PickerWatch.COMPLETE)
        assertTrue(finished.watched)
        assertFalse("a finished show wears no eye", finished.partiallyWatched)
        val fresh = candidate("fresh", inLibrary = true)
        assertFalse("and an unmarked row wears neither", fresh.watched)
    }

    // ── 3. the gates the picker must not bypass ────────────────────────────

    @Test
    fun `the offer orders by rating and never hides a match`() {
        val weak = candidate("weak", name = "A", rating = 6.0, inLibrary = true)
        val strong = candidate("strong", name = "Z", rating = 8.4, inLibrary = true)
        val unknown = candidate("unknown", name = "M", inLibrary = true)
        val offered = pickerOffer(
            listOf(weak, strong, unknown),
            PickerFilters(),
            hiddenUntil = emptyMap(),
            nowMs = 1_000L
        )

        assertEquals(listOf("strong", "weak", "unknown"), offered.map { it.key })
    }

    @Test
    fun `Background sorts what is already started first`() {
        val fresh = candidate("fresh", name = "A", rating = 9.0, genres = setOf("Comedy"), inLibrary = true)
        val started = candidate(
            "started",
            name = "B",
            rating = 6.0,
            genres = setOf("Comedy"),
            watch = PickerWatch.PARTIAL,
            inContinue = true
        )
        val filters = PickerFilters(
            mood = PickerMood.BACKGROUND,
            sources = PickerSource.defaults + PickerSource.CONTINUE
        )
        val offered = pickerOffer(listOf(fresh, started), filters, emptyMap(), 1_000L)

        assertEquals(listOf("started", "fresh"), offered.map { it.key })
    }

    // ── 4. not tonight ──────────────────────────────────────────────────────

    @Test
    fun `a dismissal hides its title for seven days and then not at all`() {
        assertEquals(7L * 24L * 60L * 60L * 1000L, NOT_TONIGHT_MS)
        val now = 1_000_000L
        assertTrue(stillHidden(now + NOT_TONIGHT_MS, now))
        assertFalse("an hour before the week is up it lapses", stillHidden(now - 1L, now))
        assertFalse("never dismissed is not hidden", stillHidden(null, now))

        val title = candidate("x", inLibrary = true)
        val hidden = mapOf("x" to now + NOT_TONIGHT_MS)
        assertEquals(
            "a hidden title is gone from the offer, not from the library",
            emptyList<PickerCandidate>(),
            pickerOffer(listOf(title), PickerFilters(), hidden, now)
        )
        assertEquals(
            1,
            pickerOffer(listOf(title), PickerFilters(), hidden, now + NOT_TONIGHT_MS).size
        )
    }

    // ── 5. shuffle ──────────────────────────────────────────────────────────

    @Test
    fun `a respin never lands on the title just rejected`() {
        // Every draw says "first choice"; only the exclusion changes the answer.
        var next = { _: Int -> 0 }
        assertEquals(0, shuffleIndex(size = 3, exclude = -1, draw = next))
        assertEquals(
            "the rejected title is skipped, not re-drawn",
            1,
            shuffleIndex(size = 3, exclude = 0, draw = next)
        )
        assertEquals(
            "the same draw, a different rejection",
            0,
            shuffleIndex(size = 3, exclude = 1, draw = next).also {
                assertTrue("and it is still not the rejected index", it != 1)
            }
        )
        assertEquals(
            "one match has nowhere else to go, which the dialogue reads as no alternative",
            -1,
            shuffleIndex(size = 1, exclude = 0, draw = next)
        )
        assertEquals(-1, shuffleIndex(size = 0, exclude = -1, draw = next))
    }

    // ── 6. the empty state ─────────────────────────────────────────────────

    @Test
    fun `the empty state names the filter to loosen`() {
        assertEquals(
            "Nothing under 60 in Tense — try Under 90",
            pickerEmptyHint(
                PickerFilters(runtime = PickerRuntime.UNDER_60, mood = PickerMood.TENSE)
            )
        )
        assertEquals(
            "Nothing under 2h — try Any",
            pickerEmptyHint(PickerFilters(runtime = PickerRuntime.UNDER_2H))
        )
        assertEquals(
            "Nothing in Funny — try Any mood",
            pickerEmptyHint(PickerFilters(mood = PickerMood.FUNNY))
        )
        assertTrue(
            "an untouched picker says what to do, not which chip to loosen",
            pickerEmptyHint(PickerFilters()).startsWith("Nothing to pick from yet")
        )
    }

    @Test
    fun `a dismissal key is the title, not the spelling it arrived under`() {
        assertEquals("movie:tmdb:603", pickerKey("movie", imdbId = "tt0133093", tmdbId = 603))
        assertEquals("series:tmdb:1399", pickerKey("series", imdbId = "tt0944947", tmdbId = 1399))
        assertEquals("movie:tt0133093", pickerKey("movie", imdbId = "tt0133093"))
        assertEquals("series:the wire", pickerKey("series", name = "The Wire"))
        assertEquals(
            "tv is the same namespace as series",
            pickerKey("tv", tmdbId = 1399),
            pickerKey("series", tmdbId = 1399)
        )
    }
}
