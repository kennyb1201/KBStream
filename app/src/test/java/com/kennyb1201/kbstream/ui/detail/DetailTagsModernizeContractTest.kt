package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch C (spec 2026-12-18, Detail tags restore + modernize): the TV header tag
 * cluster paints on the Details tab only, above the strip (spec 2026-12-20), so
 * the chain follows the painted order HEADER -> GENRE -> KEYWORDS -> TABS on
 * Details and HEADER -> TABS -> that tab's rows everywhere else, while both TV
 * and phone chips carry the modern filled/outline tokens and stay clickable.
 */
class DetailTagsModernizeContractTest {

    private fun source(relative: String): String {
        val roots = listOf(
            "src/main/java/com/kennyb1201/kbstream/$relative",
            "app/src/main/java/com/kennyb1201/kbstream/$relative"
        )
        val file = roots.map { File(it) }.firstOrNull { it.isFile }
            ?: error("source missing: $relative")
        return file.readText()
    }

    private val tv by lazy { source("ui/detail/DetailScreen.kt") }
    private val tvNormalized by lazy { tv.replace(Regex("\\s+"), " ") }
    private val touch by lazy { source("ui/components/touch/TouchChips.kt") }
    private val phone by lazy { source("ui/mobile/DetailScreenMobile.kt") }

    private fun presence(
        genre: Boolean = false,
        keywords: Boolean = false,
        episodes: Boolean = false
    ) = DetailRowPresence(
        hasGenreRow = genre,
        hasOverviewRow = false,
        hasKeywordsRow = keywords,
        hasEpisodesRow = episodes,
        hasEpisodeOrderRow = false,
        hasEpisodeCardsRow = false,
        hasPeopleRow = false,
        hasNetworkRow = false,
        hasProductionRow = false,
        hasReviewsRow = false,
        hasCollectionRow = false,
        hasMoreLikeThisRow = false,
        hasMediaRow = false
    )

    @Test
    fun `chain order is header genre keywords then strip`() {
        assertEquals(
            listOf(
                DetailRow.HEADER,
                DetailRow.GENRE,
                DetailRow.KEYWORDS,
                DetailRow.TABS
            ),
            DetailRow.entries.take(4)
        )
    }

    @Test
    fun `genre and keyword rows live on Details only`() {
        val page = presence(genre = true, keywords = true, episodes = true)
        val details = DetailTabChain.rowPresence(DetailTab.DETAILS, page)
        assertTrue("Details keeps GENRE", DetailFocusChain.exists(DetailRow.GENRE, details))
        assertTrue("Details keeps KEYWORDS", DetailFocusChain.exists(DetailRow.KEYWORDS, details))
        assertEquals(
            DetailRow.GENRE,
            DetailFocusChain.nextRow(DetailRow.HEADER, DetailFocusDirection.DOWN, details)
        )
        DetailTab.entries.filter { it != DetailTab.DETAILS }.forEach { tab ->
            val rows = DetailTabChain.rowPresence(tab, page)
            assertFalse("$tab hides GENRE", DetailFocusChain.exists(DetailRow.GENRE, rows))
            assertFalse("$tab hides KEYWORDS", DetailFocusChain.exists(DetailRow.KEYWORDS, rows))
            assertEquals(
                "$tab HEADER DOWN lands on the strip",
                DetailRow.TABS,
                DetailFocusChain.nextRow(DetailRow.HEADER, DetailFocusDirection.DOWN, rows)
            )
        }
        val ratings = DetailTabChain.rowPresence(DetailTab.RATINGS, page)
        assertEquals(
            DetailRow.TABS,
            DetailFocusChain.nextRow(DetailRow.HEADER, DetailFocusDirection.DOWN, ratings)
        )
    }

    @Test
    fun `firstRow down from the strip never returns a header row`() {
        val page = presence(genre = true, keywords = true, episodes = true)
        DetailTab.entries.forEach { tab ->
            val first = DetailTabChain.firstRow(tab, page)
            assertFalse(
                "$tab firstRow must not enter the header cluster: $first",
                first == DetailRow.GENRE || first == DetailRow.KEYWORDS || first == DetailRow.HEADER
            )
        }
        assertNull(
            "only header tags leaves Details with no chain content row",
            DetailTabChain.firstRow(DetailTab.DETAILS, presence(genre = true, keywords = true))
        )
        assertEquals(
            DetailRow.EPISODES,
            DetailTabChain.firstRow(DetailTab.EPISODES, page)
        )
    }

    @Test
    fun `page edge up is derived from nextRow`() {
        assertTrue(
            DetailFocusChain.isPageEdge(
                DetailRow.HEADER,
                DetailFocusDirection.UP,
                presence(genre = true, keywords = true)
            )
        )
        assertFalse(
            DetailFocusChain.isPageEdge(
                DetailRow.GENRE,
                DetailFocusDirection.UP,
                presence(genre = true, keywords = true)
            )
        )
        assertFalse(
            "the keyword rail is below the genre rail or the header, never an edge",
            DetailFocusChain.isPageEdge(
                DetailRow.KEYWORDS,
                DetailFocusDirection.UP,
                presence(keywords = true)
            )
        )
        val chain = source("ui/detail/DetailFocusChain.kt").replace(Regex("\\s+"), " ")
        assertTrue(
            chain.contains(
                "DetailFocusDirection.UP -> nextRow(row, DetailFocusDirection.UP, presence) == null"
            )
        )
    }

    @Test
    fun `TV paints the header tag rails on Details only`() {
        val genreGate = tvNormalized.indexOf(
            "if (activeTab == DetailTab.DETAILS && genreChips.isNotEmpty()) {"
        )
        val keywordGate = tvNormalized.indexOf(
            "if (activeTab == DetailTab.DETAILS && keywords.isNotEmpty()) {"
        )
        val strip = tvNormalized.indexOf("DetailTabStrip( tabs = availableTabs,")
        val meta = tvNormalized.indexOf("if (metaLine.isNotBlank()) {")
        assertTrue("genre rail exists in header with its Details gate", genreGate >= 0)
        assertTrue("keyword rail exists in header with its Details gate", keywordGate > genreGate)
        assertTrue("keyword rail paints above the tab strip", keywordGate < strip)
        assertTrue(
            "the meta line stays above the pill gates (it paints on every tab)",
            meta >= 0 && meta < genreGate
        )
        assertTrue(
            "the DETAILS-tab keyword item was deleted (one home)",
            !tv.contains("item(key = KEYWORDS_ROW_KEY")
        )
        assertEquals(
            "one keyword chip call site", 1,
            Regex("KeywordChip\\( name = kw\\.name").findAll(tvNormalized).count()
        )
        val headerBlock = tvNormalized.substring(keywordGate, strip)
        assertTrue(headerBlock.contains("state = keywordsRowState"))
        assertTrue(headerBlock.contains("rememberDetailRailGlide("))
        assertTrue(headerBlock.contains("rememberReturnTarget( KEYWORDS_ROW_KEY, chipKey, keywordIndex )"))
        assertTrue(headerBlock.contains("registerChipColumn( KEYWORDS_ROW_KEY, keywordIndex, chipFocusRequester )"))
        assertTrue(headerBlock.contains("detailRowVerticalFocus( DetailRow.KEYWORDS, keywordIndex, detailRowPresence )"))
        assertTrue(
            "the strip is keyed so late keyword arrival cannot rebuild it",
            tvNormalized.contains("key(\"detail-tab-strip\") { DetailTabStrip(")
        )
        assertFalse(
            "late keyword arrival must not request focus",
            headerBlock.contains("requestFocus")
        )
        assertFalse(tvNormalized.contains("LaunchedEffect( keywords"))
    }

    @Test
    fun `modern chips use shared tokens and settled glow`() {
        val genre = tv.substring(
            tv.indexOf("private fun GenreChip("),
            tv.indexOf("private fun GenreChipUnresolved(")
        )
        val keyword = tv.substring(
            tv.indexOf("private fun KeywordChip("),
            tv.indexOf("private fun EpisodesStatusMessage(")
        )

        assertTrue(genre.contains("KBPillSurface"))
        assertTrue(genre.contains("KBHairline"))
        assertTrue(genre.contains("KBTextHi"))
        assertTrue(genre.contains("rememberSettledGlow("))
        assertTrue(genre.contains("KBFocusBorder"))
        assertTrue(genre.contains("KBFocusChip"))
        assertTrue(genre.contains("KBFocusPressed"))
        assertTrue(genre.contains("KBAccent"))
        assertTrue(genre.contains("R.string.detail_browse_genre_1_value"))
        assertFalse("no raw Glow reintroduced", genre.contains("= Glow("))
        assertFalse("no selected state", genre.contains("KBSelectedFill"))

        assertFalse("keyword no longer sits on a transparent plate", keyword.contains("Color.Transparent"))
        assertTrue(keyword.contains("KBPillSurface"))
        assertTrue(keyword.contains("KBHairline"))
        assertTrue(keyword.contains("KBTextHi"))
        assertTrue(keyword.contains("FontWeight.Medium"))
        assertTrue(keyword.contains("rememberSettledGlow("))
        assertTrue(keyword.contains("KBFocusBorder"))
        assertTrue(keyword.contains("KBFocusChip"))
        assertTrue(keyword.contains("KBFocusPressed"))
        assertTrue(keyword.contains("KBAccent"))
        assertTrue(keyword.contains("R.string.detail_browse_keyword_1_value"))
        assertFalse("no raw Glow reintroduced", keyword.contains("= Glow("))
        assertFalse("no selected state", keyword.contains("KBSelectedFill"))
    }

    @Test
    fun `phone chips adopt the same tokens, touch height and button semantics`() {
        assertTrue(touch.contains("KBPillSurface"))
        assertTrue(touch.contains("KBHairline"))
        assertTrue(touch.contains("heightIn(min = 44.dp)"))
        assertTrue(touch.contains("role = Role.Button"))
        assertTrue(touch.contains("KBTextHi"))
        assertTrue(phone.contains("semanticsLabel = \"Browse keyword \${keyword.name}\""))
        assertTrue(phone.contains("\"Browse genre \${genre.name}\""))
    }

    @Test
    fun `kids keywords stay hidden while genres stay clickable`() {
        assertTrue(tv.contains("if (kidsCeiling != null) {"))
        assertTrue(phone.contains("if (kidsCeiling != null) emptyList() else tmdbDetail?.keywords?.list().orEmpty()"))
    }
}
