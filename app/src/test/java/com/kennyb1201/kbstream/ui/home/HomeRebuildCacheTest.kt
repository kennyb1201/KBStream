package com.kennyb1201.kbstream.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Performance round 4 (spec 2026-12-08): the caches that stop a Home rebuild
 * paying again for an answer it already has, and the rail identity rule that
 * stops an unchanged row recomposing.
 *
 * Each of these exists because of a measured number: CW publishing the same 135
 * cards six times in a build, the next-up walk re-reading 2,652 rows for the
 * same answer, the Upcoming repair re-dating a show it had dated, and a
 * reconcile of 31 rails re-deriving rows that had not changed. They are pinned
 * here because the failure mode of a cache is silence: a key that never matches
 * costs the performance and shows nothing, and a key that matches too easily
 * keeps a stale card on screen.
 */
class HomeRebuildCacheTest {

    private fun card(
        id: String,
        title: String = "Show $id",
        recency: Long = 1_000L,
        progress: Float? = 0.5f,
        season: Int? = 1,
        episode: Int? = 2,
        watched: Int? = 2,
        parentId: String? = "tmdb:$id",
        poster: String? = "https://img/$id.jpg",
        airLabel: String? = null,
        airKind: AirDateLabelKind? = airLabel?.let { label ->
            when (label) {
                "Today" -> AirDateLabelKind.TODAY
                "Tomorrow" -> AirDateLabelKind.TOMORROW
                else -> AirDateLabelKind.IN_DAYS
            }
        },
        airIso: String? = airLabel?.let { label -> "2026-12-25-$label" }
    ) = UpNextItem(
        id = id,
        title = title,
        poster = poster,
        badge = UpNextBadge.CONTINUE_WATCHING,
        progressPercent = progress,
        season = season,
        episode = episode,
        episodesWatched = watched,
        parentId = parentId,
        parentType = "series",
        recencyTimestamp = recency,
        airDateLabel = airLabel,
        airDateKind = airKind,
        airDateIso = airIso
    )

    // ── F2: the identical publish ──────────────────────────────────────────

    @Test
    fun `a rebuild that only re-stamps the clock is the same publish`() {
        val previous = listOf(card("a", recency = 10L), card("b", recency = 20L))
        val next = listOf(card("a", recency = 99L), card("b", recency = 100L))
        assertTrue(
            "the ordering clock is not drawn, so this is not a change to publish",
            CwCardFingerprint.same(previous, next)
        )
        assertFalse(
            "a different order is a different rail",
            CwCardFingerprint.same(previous, next.reversed())
        )
    }

    @Test
    fun `anything the card draws is still a change`() {
        val previous = listOf(card("a"))
        listOf(
            "art" to listOf(card("a", poster = "https://img/a-2.jpg")),
            "progress" to listOf(card("a", progress = 0.9f)),
            "position" to listOf(card("a", episode = 3)),
            "title" to listOf(card("a", title = "Renamed"))
        ).forEach { (what, next) ->
            assertFalse(
                "$what is drawn, so the publish must happen",
                CwCardFingerprint.same(previous, next)
            )
        }
    }

    @Test
    fun `a publish says what it changed`() {
        val previous = listOf(card("a"), card("b"), card("c"))
        assertEquals(
            "one arrived, one left, one moved on: +1 -1 ~1",
            "+1 -1 ~1",
            CwCardFingerprint.change(previous, listOf(card("a"), card("c", episode = 4), card("d")))
        )
        assertEquals(
            "same cards, new order: the line must not claim nothing changed",
            "+0 -0 ~0 reordered",
            CwCardFingerprint.change(previous, previous.reversed())
        )
    }

    // ── F2: the walk cache key ─────────────────────────────────────────────

    @Test
    fun `the same watched set is the same walk`() {
        val items = listOf(card("a"), card("b"))
        assertEquals(
            "nothing about the answer can move while these inputs stay",
            LocalNextUpWalkKey.of(items, setOf("show-1", "show-2")),
            LocalNextUpWalkKey.of(items, setOf("show-2", "show-1"))
        )
        assertTrue(
            "a new position is a new walk",
            LocalNextUpWalkKey.of(items, emptySet()) !=
                LocalNextUpWalkKey.of(listOf(card("a", episode = 9), card("b")), emptySet())
        )
        assertTrue(
            "and so is a show leaving the caught-up set",
            LocalNextUpWalkKey.of(items, setOf("show-1")) !=
                LocalNextUpWalkKey.of(items, emptySet())
        )
    }

    // ── F6: the repair cache key ───────────────────────────────────────────

    @Test
    fun `a repaired rail is not repaired again until its cards move`() {
        val items = listOf(card("a", airLabel = "Today"), card("b", airLabel = "In 5 days"))
        assertEquals(
            UpcomingRepairKey.of(items),
            UpcomingRepairKey.of(items.map { it.copy(recencyTimestamp = 5L) })
        )
        assertTrue(
            "a different air-date label is a different answer",
            UpcomingRepairKey.of(items) !=
                UpcomingRepairKey.of(listOf(card("a", airLabel = "Tomorrow"), items[1]))
        )
        assertTrue(
            "and so is a different target episode",
            UpcomingRepairKey.of(items) !=
                UpcomingRepairKey.of(listOf(card("a", airLabel = "Today", episode = 7), items[1]))
        )
    }

    // ── F4: an unchanged rail keeps its instance ───────────────────────────

    @Test
    fun `an unchanged rail keeps the instance on screen`() {
        fun rail(key: String, title: String = "Show") = Rail(
            addonName = "addon",
            catalogName = title,
            type = "movie",
            items = emptyList(),
            catalogId = key
        )
        val current = listOf(rail("a"), rail("b"))
        val merged = PinnedRailMerge.merge(
            current = current,
            pinned = listOf(rail("a"), rail("b", title = "Changed")),
            keyOf = { rail -> rail.catalogId.orEmpty() }
        )
        assertSame(
            "the same cards must not hand the row a new object to recompose for",
            current[0],
            merged[0]
        )
        assertFalse(
            "a rail whose content moved is a new instance",
            merged[1] === current[1]
        )
        assertEquals("and the order is the pipeline's", listOf("a", "b"), merged.map { it.catalogId })
    }
}
