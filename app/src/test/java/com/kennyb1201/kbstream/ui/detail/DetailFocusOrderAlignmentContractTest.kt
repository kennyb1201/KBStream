package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The detail page's focus-chain order must equal the painted LazyColumn item
 * order (spec 2026-12-17, F5.3).
 *
 * This is the test whose absence let F3 ship an inverted order: the painted
 * items put the episode-order row ABOVE the season posters, while the chain
 * enum listed it below them, so TABS DOWN skipped it and season DOWN popped
 * back up to it. A placement test pinned the items and a chain test pinned the
 * wrong assumption next door; nothing compared the two.
 */
class DetailFocusOrderAlignmentContractTest {

    private val detailRaw: String by lazy { read(DETAIL_FILE) }

    private val detail: String by lazy { normalized(stripComments(detailRaw)) }

    @Test
    fun `chain enum order matches the painted LazyColumn item order`() {
        val stripped = stripComments(detailRaw)
        val itemKeys = Regex("item\\(\\s*key\\s*=\\s*(\"[^\"]*\"|[A-Za-z0-9_]+)")
            .findAll(stripped)
            .map { it.groupValues[1] }
            .toList()
        val keyToRow = mapOf(
            "OVERVIEW_ROW_KEY" to DetailRow.OVERVIEW,
            "EPISODE_ORDER_ROW_KEY" to DetailRow.EPISODE_ORDER,
            "SEASON_ROW_KEY" to DetailRow.EPISODES,
            "EPISODES_ROW_KEY" to DetailRow.EPISODE_CARDS,
            "RATINGS_GRID_ROW_KEY" to DetailRow.RATINGS_GRID,
            "PEOPLE_ROW_KEY" to DetailRow.PEOPLE,
            "\"peoplerow\"" to DetailRow.PEOPLE,
            "NETWORK_ROW_KEY" to DetailRow.NETWORK,
            "\"networkrow\"" to DetailRow.NETWORK,
            "PRODUCTION_ROW_KEY" to DetailRow.PRODUCTION,
            "\"productionrow\"" to DetailRow.PRODUCTION,
            "COLLECTION_ROW_KEY" to DetailRow.COLLECTION,
            "\"collectionrow\"" to DetailRow.COLLECTION,
            "RECS_ROW_KEY" to DetailRow.MORE_LIKE_THIS,
            "\"recsrow\"" to DetailRow.MORE_LIKE_THIS,
            "REVIEWS_ROW_KEY" to DetailRow.REVIEWS,
            "MEDIA_ROW_KEY" to DetailRow.MEDIA
        )
        val paintedRows = itemKeys.mapNotNull { keyToRow[it] }
        val expected = DetailRow.entries.filter { it in paintedRows }
        assertEquals(
            "Every chain row painted as a LazyColumn item must appear, in the " +
                "same order the chain walks. Painted=$paintedRows Expected=$expected",
            expected,
            paintedRows
        )
        assertEquals(
            "The chain and the painted items must name every list row once each",
            // HEADER, GENRE, KEYWORDS and TABS are fixed header rows.
            DetailRow.entries.size - 4,
            paintedRows.distinct().size
        )
        assertTrue(
            "The episode-order chips are painted ABOVE the season posters",
            paintedRows.indexOf(DetailRow.EPISODE_ORDER) <
                paintedRows.indexOf(DetailRow.EPISODES)
        )
        assertTrue(
            "The season posters are painted ABOVE the episode cards",
            paintedRows.indexOf(DetailRow.EPISODES) <
                paintedRows.indexOf(DetailRow.EPISODE_CARDS)
        )
        assertTrue(
            "The enum's EPISODE_ORDER entry is before EPISODES and EPISODE_CARDS",
            DetailRow.EPISODE_ORDER.ordinal < DetailRow.EPISODES.ordinal &&
                DetailRow.EPISODES.ordinal < DetailRow.EPISODE_CARDS.ordinal
        )
    }

    @Test
    fun `the order row's reveal anchor is the season row painted below it`() {
        assertTrue(
            "focusEpisodeOrderChip anchors on SEASON_ROW_KEY (the row below) and " +
                "passes the arriving chip's column",
            detail.contains(
                "revealAndFocusChipColumn(EPISODE_ORDER_ROW_KEY, SEASON_ROW_KEY, column)"
            )
        )
        val reveal = detail
            .substringAfter("private suspend fun LazyListState.revealRail(")
            .substringBefore("private class SeasonRowReveal(")
        assertTrue(
            "revealRail tries the hint first and then steps outwards in both " +
                "directions, so a disposed order row above the anchor is found at hint-1",
            reveal.contains("add(hint)") &&
                reveal.contains("if (hint - delta >= 0) add(hint - delta)") &&
                reveal.contains("add(hint + delta)")
        )
    }

    @Test
    fun `an async order-row arrival compensates scroll but never moves focus`() {
        val effect = detail
            .substringAfter("val episodeOrderRowRendered =")
            .substringBefore("val pageRowPresence = DetailRowPresence(")
        assertTrue(
            "it measures the focused episode row's offset before and after insertion",
            effect.contains("orderInsertionAnchor") &&
                effect.contains("DetailRow.EPISODES -> SEASON_ROW_KEY") &&
                effect.contains("DetailRow.EPISODE_CARDS -> EPISODES_ROW_KEY") &&
                effect.contains("firstOrNull { it.key == key }") &&
                effect.contains("firstOrNull { it.key == EPISODE_ORDER_ROW_KEY }")
        )
        assertTrue(
            "it only compensates a positive shift, capped at the inserted row height",
            effect.contains("val shift = settledAfter - beforeOffset") &&
                effect.contains("shift.coerceAtMost(insertedHeight)") &&
                effect.contains("detailListState.scrollBy(")
        )
        listOf("requestFocus", "moveFocusVertical", "lastChainLandingRow").forEach { forbidden ->
            assertFalse(
                "async insertion must never move focus or rewrite the landing row ($forbidden)",
                effect.contains(forbidden)
            )
        }
        assertTrue(
            "the order row still traces its own focus gains/losses",
            detail.contains("then(traceRowFocus(DetailRow.EPISODE_ORDER))")
        )
    }

    private fun read(fileName: String): String =
        File(
            findMainSourceRoot(),
            "com/kennyb1201/kbstream/ui/detail/$fileName"
        ).readText()

    private fun stripComments(text: String): String =
        text
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("//[^\\n]*"), "")

    private fun normalized(text: String): String = text.replace(Regex("\\s+"), " ").trim()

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
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private companion object {
        const val DETAIL_FILE = "DetailScreen.kt"
    }
}
