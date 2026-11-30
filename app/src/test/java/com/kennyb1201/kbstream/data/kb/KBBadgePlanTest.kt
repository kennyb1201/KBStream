package com.kennyb1201.kbstream.data.kb

import com.kennyb1201.kbstream.data.watched.WatchedStatusKeys
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The addon half of a KB folder's badge pass (spec 2026-11-30, F1), as behaviour.
 *
 * An addon catalog item reached the folder screen with `tmdbId = null` and an id
 * the two badge branches could not read, so a purely addon-sourced folder drew
 * no markers at all while the same films badged on a TMDB folder. These are the
 * ids an addon catalog actually hands out, and what each one has to become.
 */
class KBBadgePlanTest {

    private fun candidate(rawId: String, mediaType: String = "movie") =
        KBBadgeCandidate(rawId = rawId, mediaType = mediaType)

    // ── the three id forms ────────────────────────────────────────────────

    @Test
    fun `a tmdb-flavoured id names its TMDB id with no network`() {
        val plan = planKbBadgePass(listOf(candidate("tmdb:862"), candidate("TMDB:863", "series")))

        assertEquals(
            "both ids parse directly - this is the hole the loader's own comment " +
                "promised ('keyed by its own tmdb: id') and the badge path could not use",
            listOf(862, 863),
            plan.targets.mapNotNull { it.tmdbId }
        )
        assertTrue(
            "and neither needs an external lookup",
            plan.targets.all { it.externalId == null && it.externalSource == null }
        )
        assertTrue("no imdb key to warm for these", plan.imdbKeys.isEmpty())
    }

    @Test
    fun `a bare numeric id is a TMDB id`() {
        val target = planKbBadgePass(listOf(candidate("550"))).targets.single()
        assertEquals(550, target.tmdbId)
        assertNull(target.externalId)
    }

    @Test
    fun `an imdb id is warmed as it is AND resolved through find`() {
        val plan = planKbBadgePass(listOf(candidate("tt0114709", "series")))

        assertEquals(
            "the cheap half: a well-formed tt id IS a watched key, so the folder " +
                "cache can hold it before any network happens",
            listOf("tt0114709" to "series"),
            plan.imdbKeys
        )
        val target = plan.targets.single()
        assertEquals("tt0114709", target.externalId)
        assertEquals("imdb_id", target.externalSource)
        assertNull("the TMDB id is what /find answers", target.tmdbId)
    }

    @Test
    fun `a tvdb id is resolved through the tvdb source`() {
        val target = planKbBadgePass(listOf(candidate("tvdb:81189", "series"))).targets.single()
        assertEquals("81189", target.externalId)
        assertEquals(
            "the numeric id, not the prefixed spelling - /find takes the id",
            "tvdb_id",
            target.externalSource
        )
        assertNull(target.tmdbId)
    }

    @Test
    fun `an id that names nothing is left alone, fail-closed`() {
        val plan = planKbBadgePass(
            listOf(candidate("kitsu:42"), candidate("abc"), candidate("tt"), candidate(""), candidate("tvdb:abc"))
        )
        assertTrue("no target means no request and no badge", plan.targets.isEmpty())
        assertTrue(plan.imdbKeys.isEmpty())
    }

    // ── the item key and the plan's bookkeeping ───────────────────────────

    @Test
    fun `the item key is the type and the raw id, deduped`() {
        val plan = planKbBadgePass(
            listOf(
                candidate("tmdb:1", "movie"),
                candidate("tmdb:1", "movie"),
                candidate("tmdb:1", "series")
            )
        )
        assertEquals("movie::tmdb:1", kbBadgeItemKey("tmdb:1", "movie"))
        assertEquals(2, plan.targets.size)
        assertEquals(
            "the same id under two types is two badges, not one",
            listOf("movie::tmdb:1", "series::tmdb:1"),
            plan.targets.map { it.itemKey }
        )
    }

    @Test
    fun `the target cap matches the tmdb batch and the warm keys are not capped`() {
        val ids = (1..305).map { index -> candidate("tt" + index.toString().padStart(7, '0')) }
        val plan = planKbBadgePass(ids)

        assertEquals(KB_BADGE_TARGET_LIMIT, plan.targets.size)
        assertEquals(
            "a tt preload is a local cache write - the cap exists for the /find it " +
                "would otherwise cost, so warming is not what gets cut",
            ids.size,
            plan.imdbKeys.size
        )
    }

    @Test
    fun `the limit is per pass, so a later pass picks up the next page`() {
        val ids = (1..5).map { index -> candidate("tt" + index.toString().padStart(7, '0')) }
        assertEquals(2, planKbBadgePass(ids, limit = 2).targets.size)
    }

    // ── what the resolved id becomes on screen ────────────────────────────

    @Test
    fun `a resolved addon item badges through the shared watched rule`() = runBlocking {
        val target = planKbBadgePass(listOf(candidate("tmdb:862"))).targets.single()

        val keys = WatchedStatusKeys.watchedKeysOf(
            tmdbId = target.tmdbId!!,
            mediaType = target.mediaType,
            resolvedImdbId = null,
            matches = { _, _ -> true }
        )

        assertEquals(
            "the folder used to have no key at all for this item; it now emits " +
                "exactly the key a TMDB-sourced folder emits",
            listOf("movie::tmdb:862"),
            keys
        )
    }

    @Test
    fun `the resolved imdb twin joins the tmdb key, as on a TMDB folder`() = runBlocking {
        val keys = WatchedStatusKeys.watchedKeysOf(
            tmdbId = 862,
            mediaType = "movie",
            resolvedImdbId = "tt0114709",
            matches = { _, _ -> true }
        )

        assertEquals(listOf("movie::tt0114709", "movie::tmdb:862"), keys)
        assertFalse(
            "the vocabulary is unchanged: no tvdb flavor is invented in the rule",
            keys.any { it.contains("tvdb") }
        )
    }
}
