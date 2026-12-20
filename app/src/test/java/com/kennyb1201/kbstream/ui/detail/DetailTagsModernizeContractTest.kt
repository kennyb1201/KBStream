package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch C (spec 2026-12-18, Detail tags restore + modernize): the header tag
 * cluster paints on every tab above the strip EXCEPT the TV Ratings tab,
 * which hides both pill rows (spec 2026-12-19, Batch A), the chain follows the
 * painted order HEADER -> GENRE -> KEYWORDS -> TABS (HEADER -> TABS ->
 * RATINGS_GRID on Ratings), and both TV and phone chips carry the modern
 * filled/outline tokens while staying clickable.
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
    fun `genre and keyword rows survive every tab except Ratings`() {
        val page = presence(genre = true, keywords = true, episodes = true)
        DetailTab.entries.filter { it != DetailTab.RATINGS }.forEach { tab ->
            val rows = DetailTabChain.rowPresence(tab, page)
            assertTrue("$tab keeps GENRE", DetailFocusChain.exists(DetailRow.GENRE, rows))
            assertTrue("$tab keeps KEYWORDS", DetailFocusChain.exists(DetailRow.KEYWORDS, rows))
        }
        val ratings = DetailTabChain.rowPresence(DetailTab.RATINGS, page)
        assertFalse("Ratings excludes GENRE", DetailFocusChain.exists(DetailRow.GENRE, ratings))
        assertFalse(
            "Ratings excludes KEYWORDS",
            DetailFocusChain.exists(DetailRow.KEYWORDS, ratings)
        )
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
    fun `TV paints one keyword rail in the header above the strip on every tab except Ratings`() {
        val gate = tvNormalized.indexOf("if (activeTab != DetailTab.RATINGS) {")
        val genre = tvNormalized.indexOf("if (genreChips.isNotEmpty()) {")
        val keywords = tvNormalized.indexOf("if (keywords.isNotEmpty()) {")
        val strip = tvNormalized.indexOf("DetailTabStrip( tabs = availableTabs,")
        val meta = tvNormalized.indexOf("if (metaLine.isNotBlank()) {")
        assertTrue("genre rail exists in header", genre >= 0)
        assertTrue("keyword rail exists in header", keywords > genre)
        assertTrue("keyword rail paints above the tab strip", keywords < strip)
        assertTrue("Ratings render gate exists in the header", gate >= 0)
        assertTrue("the gate wraps the genre rail", gate < genre)
        assertTrue("the gate wraps the keyword rail", gate < keywords)
        assertTrue(
            "the meta line stays outside the Ratings gate (it paints on every tab)",
            meta >= 0 && meta < gate
        )
        assertTrue(
            "the DETAILS-tab keyword item was deleted (one home)",
            !tv.contains("item(key = KEYWORDS_ROW_KEY") &&
                !tv.contains("if (activeTab == DetailTab.DETAILS && keywords.isNotEmpty())")
        )
        assertEquals(
            "one keyword chip call site", 1,
            Regex("KeywordChip\\( name = kw\\.name").findAll(tvNormalized).count()
        )
        val headerBlock = tvNormalized.substring(keywords, strip)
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
        assertTrue(genre.contains("Browse genre"))
        assertFalse("no raw Glow reintroduced", genre.contains("= Glow("))
        assertFalse("no selected state", genre.contains("KBSelectedFill"))

        assertTrue(keyword.contains("Color.Transparent"))
        assertTrue(keyword.contains("KBHairline"))
        assertTrue(keyword.contains("KBTextLo"))
        assertTrue(keyword.contains("rememberSettledGlow("))
        assertTrue(keyword.contains("KBFocusBorder"))
        assertTrue(keyword.contains("KBFocusChip"))
        assertTrue(keyword.contains("KBFocusPressed"))
        assertTrue(keyword.contains("KBAccent"))
        assertTrue(keyword.contains("Browse keyword"))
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
        assertTrue(touch.contains("KBTextLo"))
        assertTrue(phone.contains("semanticsLabel = \"Browse keyword \${keyword.name}\""))
        assertTrue(phone.contains("\"Browse genre \${genre.name}\""))
    }

    @Test
    fun `kids keywords stay hidden while genres stay clickable`() {
        assertTrue(tv.contains("if (kidsCeiling != null) {"))
        assertTrue(phone.contains("if (kidsCeiling != null) emptyList() else tmdbDetail?.keywords?.list().orEmpty()"))
    }
}
