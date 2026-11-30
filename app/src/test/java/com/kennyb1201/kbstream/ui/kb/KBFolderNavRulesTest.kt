package com.kennyb1201.kbstream.ui.kb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A KB-folder item's route id and watch key, resolved from every id it can offer
 * (spec 2026-11-30, audit L3).
 *
 * The bug these pin: an add-on item arrives with `tmdbId = null`, and the old
 * inline chain only read a raw id that was `tmdb:<n>` or a bare number - so a
 * `tvdb:<n>` item badged (the pass resolves it through
 * `/find external_source=tvdb_id`) and then did nothing on tap, with no feedback.
 * The pass had already computed and filed the TMDB id; nothing read it.
 *
 * The rules are pure, so the whole precedence is checked here rather than in a
 * source pin: every id the old chain handled answers what it always answered, and
 * the resolved TMDB id fills exactly the hole the `tvdb:` item fell through.
 */
class KBFolderNavRulesTest {

    private fun route(
        imdbId: String? = null,
        tmdbId: Int? = null,
        resolvedTmdbId: Int? = null,
        rawId: String = "tvdb:123"
    ) = kbFolderRouteId(
        imdbId = imdbId,
        tmdbId = tmdbId,
        resolvedTmdbId = resolvedTmdbId,
        rawId = rawId
    )

    @Test
    fun `a badged tvdb item opens under the id the badge pass resolved`() {
        assertEquals(
            "the pass filed series::tvdb:123 -> 456, so the tap lands on tmdb:456",
            "tmdb:456",
            route(resolvedTmdbId = 456)
        )
    }

    @Test
    fun `a tvdb item nothing resolved stays a no-op`() {
        assertNull(
            "fail closed: an id no pass has resolved has no route, exactly as today",
            route(resolvedTmdbId = null)
        )
    }

    @Test
    fun `every id the old chain handled answers what it always answered`() {
        assertEquals(
            "an IMDb raw id reaches the rule as the resolved IMDb candidate - the caller " +
                "reads a tt… add-on id that way, exactly as before",
            "tt123",
            route(imdbId = "tt123", rawId = "tt123")
        )
        assertEquals(
            "the item's own TMDB id wins over the pass's",
            "tmdb:10",
            route(tmdbId = 10, resolvedTmdbId = 456, rawId = "tvdb:123")
        )
        assertEquals(
            "a tmdb: raw id is a route id on its own; the pass files the same id",
            "tmdb:789",
            route(resolvedTmdbId = 789, rawId = "tmdb:789")
        )
        assertEquals(
            "and a bare number is a route id",
            "789",
            route(resolvedTmdbId = null, rawId = "789")
        )
    }

    @Test
    fun `the resolved IMDb id still comes first`() {
        assertEquals(
            "a Detail page prefers the IMDb flavor when the resolution produced one",
            "tt999",
            route(imdbId = "tt999", tmdbId = 10, resolvedTmdbId = 456)
        )
        assertEquals(
            "and a blank one falls through rather than routing to nothing",
            "tmdb:456",
            route(imdbId = "  ", resolvedTmdbId = 456)
        )
    }

    @Test
    fun `an id from no family and no resolution answers null`() {
        assertNull(
            "an unknown raw id with nothing resolved is not a route",
            route(resolvedTmdbId = null, rawId = "kitsu:9")
        )
    }

    @Test
    fun `the watch key uses the resolved TMDB id the badge reads`() {
        assertEquals(
            "the menu toggle lands under the same tmdb:<n> flavor watchedKeys reads",
            "tmdb:456",
            kbFolderWatchKeyId(imdbId = null, tmdbId = 456)
        )
        assertEquals(
            "an IMDb flavor still wins",
            "tt9",
            kbFolderWatchKeyId(imdbId = "tt9", tmdbId = 456)
        )
        assertNull(
            "and an item with neither still writes nothing, rather than a mark nothing reads",
            kbFolderWatchKeyId(imdbId = null, tmdbId = null)
        )
        assertEquals(
            "a blank IMDb id is not a key",
            "tmdb:456",
            kbFolderWatchKeyId(imdbId = "", tmdbId = 456)
        )
    }
}
