package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * That the detail page actually decides its vertical presses through the one
 * chain.
 *
 * [DetailFocusChainTest] pins the rule; this pins that the rule is what the
 * rails ask on UP and DOWN, that every rail asks it the same way (no row left
 * carrying its own logic - that is the bug the chain exists to end), that a
 * rail the scroll disposed is still revealed rather than skipped, and that the
 * row order lives in exactly one place.
 *
 * Read from the source: these are key handlers and Compose modifiers, which
 * need a device and a remote to press.
 */
class DetailFocusChainWiringContractTest {

    /** The detail screen, comments removed, then whitespace collapsed. */
    private val detail: String by lazy { normalized(stripComments(read(DETAIL_FILE))) }

    /** The chain itself, comments removed, then whitespace collapsed. */
    private val chain: String by lazy { normalized(stripComments(read(CHAIN_FILE))) }

    @Test
    fun `every rail answers its vertical presses through the one handler`() {
        assertEquals(
            "eleven rails carry a vertical handler directly on themselves - the " +
                "genre chips, the tag rail, the episode-order chips (spec 2026-12-16, " +
                "F3), the episode cards (DOWN only), the people cards, the network " +
                "chips, the production chips, the review cards, the reviews' " +
                "composer tile (the rail's last item, which was added with the " +
                "write-a-review entry and must move like the cards beside it), the " +
                "collection posters and the More Like This posters - and all eleven " +
                "go through the same one, " +
                "so no row can disagree with another about what is above or below " +
                "it. The Media row's cards compose that same handler inside a " +
                "wrapper of their own (mediaCardFocus, which answers UP itself " +
                "because UP there means the row's tab strip); the wrapper is " +
                "pinned by DetailMediaRowWiringContractTest.",
            11,
            Regex("onPreviewKeyEvent\\( detailRowVerticalFocus\\(").findAll(detail).count()
        )
    }

    @Test
    fun `each rail names itself and keeps its column`() {
        assertTrue(
            "the tag rail hands over the COLUMN of the chip that was pressed. It " +
                "passed a literal 0 from the row, so UP out of the fifth tag landed " +
                "on the first genre and DOWN came back to the first tag - and a rail " +
                "left scrolled to the fifth chip then had its first chip disposed, " +
                "which is the field report of DOWN skipping the row for the " +
                "episode card",
            detail.contains(
                "detailRowVerticalFocus( DetailRow.KEYWORDS, keywordIndex, " +
                    "detailRowPresence )"
            )
        )
        assertFalse(
            "and no tag press still names a hardcoded first column",
            detail.contains("DetailRow.KEYWORDS, 0,")
        )
        assertTrue(
            "the genre chips keep their column, which is what a press out of the " +
                "tag rail below them is aimed by",
            detail.contains(
                "detailRowVerticalFocus( DetailRow.GENRE, genreIndex, detailRowPresence )"
            )
        )
        assertTrue(
            "the people card hands over its COLUMN, which is what the chips " +
                "below are aimed by",
            detail.contains(
                "detailRowVerticalFocus( DetailRow.PEOPLE, column ?: 0, detailRowPresence )"
            )
        )
        assertTrue(
            detail.contains(
                "detailRowVerticalFocus( DetailRow.NETWORK, networkIndex, detailRowPresence )"
            )
        )
        assertTrue(
            detail.contains(
                "detailRowVerticalFocus( DetailRow.PRODUCTION, companyIndex, detailRowPresence )"
            )
        )
        assertTrue(
            "the episode cards' UP belongs to the card handler, which owns the " +
                "season chip and the order row, so the cards row answers DOWN only",
            detail.contains(
                "detailRowVerticalFocus( DetailRow.EPISODE_CARDS, 0, detailRowPresence, " +
                    "setOf(DetailFocusDirection.DOWN) )"
            )
        )
        assertTrue(
            "the collection posters keep their column too, which is what a " +
                "press out of the rows above and below is aimed by",
            detail.contains(
                "detailRowVerticalFocus( DetailRow.COLLECTION, partIndex, detailRowPresence )"
            )
        )
        assertTrue(
            detail.contains(
                "detailRowVerticalFocus( DetailRow.MORE_LIKE_THIS, recIndex, " +
                    "detailRowPresence )"
            )
        )
        assertTrue(
            "the review cards keep their column too, so the rail is reachable " +
                "from More Like This above and the Media row below",
            detail.contains(
                "detailRowVerticalFocus( DetailRow.REVIEWS, reviewIndex, " +
                    "detailRowPresence )"
            )
        )
    }

    @Test
    fun `no rail carries its own vertical branch any more`() {
        assertEquals(
            "a press becomes a chain direction in ONE place - the handler every " +
                "row shares - and UP is read there and nowhere else",
            1,
            Regex("-> DetailFocusDirection\\.UP").findAll(detail).count()
        )
        assertEquals(
            1,
            Regex("-> DetailFocusDirection\\.DOWN").findAll(detail).count()
        )
        assertFalse(
            "the network rail's own UP arms are what the chain replaced",
            detail.contains("focusChipColumn( PEOPLE_ROW_KEY, networkIndex )")
        )
        assertFalse(
            detail.contains("focusChipColumn( PRODUCTION_ROW_KEY, networkIndex )")
        )
        assertFalse(
            detail.contains("focusChipColumn( NETWORK_ROW_KEY, companyIndex )")
        )
        assertFalse(
            detail.contains("focusChipColumn( PEOPLE_ROW_KEY, companyIndex )")
        )
    }

    @Test
    fun `the shared handler consumes a press the chain can act on and delegates it`() {
        assertTrue(
            "the decision and the move both read the chain",
            detail.contains("DetailFocusChain.nextRow(row, direction, presence) == null") &&
                // The press's own direction is handed to the move now, so a
                // repeat can coalesce instead of cancelling (spec 2026-11-15).
                detail.contains(
                    "startFocusMove(row, direction, presence) { " +
                        "moveFocusVertical(row, direction, column, presence) } true"
                )
        )
        assertTrue(
            "and the move is started as the page's ONE in-flight move: an " +
                "OPPOSITE press cancels it (so a DOWN still retrying never lands " +
                "after an UP), while a press in the SAME direction coalesces into " +
                "it - cancelling a repeat is what killed the keywords -> episodes " +
                "move five times in one paste (spec 2026-11-15, third round)",
            detail.contains("fun startFocusMove(") &&
                detail.contains("DetailFocusMoveRules.decide(") &&
                detail.contains("inFlight?.cancel()")
        )
        assertTrue(
            "a press this row's own set does not cover is not consumed: the " +
                "episode row's UP is the case",
            detail.contains("direction !in directions")
        )
        assertTrue(
            "and the bottom of the page is consumed too - the Media row is the " +
                "last row painted, so a DOWN off it stays where the viewer is " +
                "rather than teleporting to the header PLAY - but only on a page " +
                "whose rows have all arrived: while one is still landing, absence " +
                "that way is not the edge (see awaitRowsThenMove)",
            detail.contains(
                "DetailFocusChain.nextRow(row, direction, presence) == null) {"
            ) && detail.contains("if (rowsStillArriving()) {") &&
                detail.contains(
                    "startFocusMove(row, direction, presence) { " +
                        "awaitRowsThenMove(row, direction, column, presence) }"
                )
        )
        assertFalse(
            "the teleport is what that arm used to do with the press",
            detail.contains("scope.launch { focusTopOfPage() } true")
        )
    }

    @Test
    fun `the move reads the chain and lands through focusRow`() {
        assertTrue(
            detail.contains(
                "val target = DetailFocusChain.nextRow(from, direction, settledRows) ?: return false"
            )
        )
        assertTrue(
            "and its answer is kept rather than returned blind: a move that " +
                "landed nowhere is what the page has to notice (see the fall-through " +
                "to the default search below)",
            detail.contains("val landing = if (target == DetailRow.MEDIA") &&
                detail.contains("askRow(target, fromColumn, from, direction, settledRows)") &&
                detail.contains(
                    "askRow(target, fromColumn, from, direction, presence)"
                )
        )
        assertTrue(
            "and the one row the move does NOT land through focusRow is the " +
                "Media row on the way DOWN: that press means the row's TAB " +
                "STRIP, so it is given to the strip directly instead of to a " +
                "card - landing on a card strands the tab-switcher behind an UP " +
                "the viewer has no reason to expect",
            detail.contains(
                "if (target == DetailRow.MEDIA && direction == DetailFocusDirection.DOWN) { " +
                    "lastMediaCardColumn = fromColumn askMediaStrip(from) }"
            )
        )
    }

    @Test
    fun `a rail the scroll disposed is revealed, then the next row gets the press`() {
        val columnArm = detail.indexOf("focusChipColumn(targetKey, targetColumn)")
        val revealArm = detail.indexOf(
            "revealAndFocusChipColumn(targetKey, anchorKey, targetColumn)"
        )
        val nextRow = detail.indexOf(
            "val nextTarget = DetailFocusChain.nextRow(target, direction, presence)"
        )
        assertTrue("the direct ask comes first", columnArm >= 0)
        assertTrue("a rail that exists but is disposed is put back", revealArm >= 0)
        assertTrue(
            "and the reveal is not gated on knowing the pressed row's own rail: " +
                "the episode section and the header are not single list items and " +
                "have no key to give (see detailRowKey), so the gate made DOWN off " +
                "an episode card skip the people rail below it whenever that rail " +
                "was still under the fold - the one case the reveal exists for",
            !detail.contains("anchorKey != null && revealAndFocusChipColumn(")
        )
        assertTrue(
            "and a rail that cannot answer at all walks ON rather than giving " +
                "up: the next row that way gets the press, so a rail that is " +
                "there and will not take the focus can never teleport the " +
                "viewer back to the top of the page",
            revealArm >= 0 && nextRow > revealArm
        )
        assertTrue(
            "the walk's own end is still logged, so an exhaustion is visible in " +
                "a capture rather than silent",
            detail.contains(
                "Log.w(TAG, \"focusRow: could not focus \$target or any row beyond it\")"
            ) &&
                detail.contains(
                    "focusRow(nextTarget, fromColumn, target, direction, presence, path)"
                )
        )
        assertTrue(
            "but the walk's end is NOT a consumed press any more: the row the " +
                "press started from decides whether it was a real edge of the " +
                "page, and the handler answers false otherwise",
            detail.contains("focusRow: could not focus \$target or any row beyond it\")") &&
                detail.contains("DetailFocusChain.isPageEdge(from, direction, presence)")
        )
        assertFalse(
            "the walk steps strictly the way the press was going, which is what " +
                "bounds it - asking for the very same row again is not a move",
            detail.contains("focusRow(target, fromColumn, target")
        )
        assertTrue(columnArm < revealArm)
    }

    @Test
    fun `the reveal waits for the rail to be composed before it asks for the focus`() {
        val reveal = detail
            .substringAfter("suspend fun revealAndFocusChipColumn(")
            .substringBefore("var returnTarget by remember")
        val scroll = reveal.indexOf("detailListState.revealRail(rowKey, hint)")
        val composed = reveal.indexOf("visibleItemsInfo.any { it.key == rowKey }")
        val ask = reveal.indexOf("focusChipColumn(rowKey, fromColumn)")
        assertTrue(
            "the rail is scrolled back in first, anchored on the row the press " +
                "came from",
            scroll >= 0
        )
        assertTrue(
            "then the row has to be back among the COMPOSED items before the " +
                "focus is asked for: a request against a card that is not composed " +
                "fails silently, and that silent failure is the stranding",
            composed in (scroll + 1) until ask
        )
        assertTrue(
            "and the ask is retried for a bounded number of frames rather than " +
                "made once, because the list composes the row a frame or more " +
                "after the scroll",
            reveal.contains("while (attempts < RETURN_FOCUS_STEPS)") &&
                reveal.contains("delay(RETURN_FOCUS_DELAY_MS)")
        )
        assertTrue(
            "the outcome is reported, which is what lets the caller fall back to " +
                "the header rather than leaving the press unlanded",
            reveal.contains("return true") && reveal.contains("return false")
        )
    }

    @Test
    fun `a landing is read from the request's own answer, not from whether the call threw`() {
        // Checked against the Compose this project builds on (ui 1.12.1): an
        // unattached requester prints the focus warning and RETURNS false - it
        // does not throw - so `runCatching { ... }.isSuccess` is true for every
        // call ever made, including one against a rail the scroll disposed,
        // whose filed requesters are all unattached. focusChipColumn therefore
        // answered true for a rail that was not on screen at all: the press was
        // consumed with the focus still on the row it came from, and the reveal
        // arm above - the one that puts the rail back - could never run.
        assertTrue(
            detail.contains(
                "val landed = runCatching { requester.requestFocus() }.getOrDefault(false)"
            ) && detail.contains("return landed")
        )
        assertTrue(
            detail.contains(
                "runCatching { movieDetailsFocusRequester.requestFocus() }" +
                    ".getOrDefault(false)"
            )
        )
        assertTrue(
            detail.contains(
                "runCatching { playButtonFocusRequester.requestFocus() }" +
                    ".getOrDefault(false)"
            )
        )
        assertFalse(
            "the swallowed-call spelling is what made the answer meaningless",
            detail.contains("return runCatching { requester.requestFocus() }.isSuccess") ||
                detail.contains(
                    "runCatching { movieDetailsFocusRequester.requestFocus() }.isSuccess"
                ) ||
                detail.contains(
                    "runCatching { playButtonFocusRequester.requestFocus() }.isSuccess"
                )
        )
        assertTrue(
            "and the retry and the reveal both hang off that answer, so an " +
                "always-true focusChipColumn is exactly what leaves them unreachable",
            detail.contains(
                "focusChipColumn(targetKey, targetColumn) -> true present && " +
                    "retryChipColumn(targetKey, targetColumn) -> true " +
                    "revealAndFocusChipColumn(targetKey, anchorKey, targetColumn) -> true"
            )
        )
    }

    @Test
    fun `the presence the chain reads is the same expression that renders each row`() {
        assertTrue(
            "the tag rail exists exactly when it renders",
            detail.contains("hasKeywordsRow = keywords.isNotEmpty()")
        )
        assertTrue(
            "the episode section exists exactly when it renders",
            detail.contains("hasEpisodesRow = normalizedType == \"series\" && seasons.isNotEmpty()")
        )
        assertTrue(detail.contains("hasPeopleRow = hasPeopleRow"))
        assertTrue(
            "a series' network rail - the condition that renders it",
            detail.contains(
                "hasNetworkRow = normalizedType == \"series\" && networks.isNotEmpty()"
            )
        )
        assertTrue(
            "the production rail, by the same expression the row renders on",
                            detail.contains("hasProductionRow = companies.isNotEmpty()") &&
                detail.contains("if (activeTab == DetailTab.DETAILS && hasProductionRow) {")
        )
        assertTrue(
            "and the people and network render guards read the same names",
            detail.contains("if (activeTab == DetailTab.CAST && hasPeopleRow) {") &&
                detail.contains("if (activeTab == DetailTab.DETAILS && hasNetworkRow) {")
        )
        assertTrue(
            "the collection rail exists exactly when it renders",
                            detail.contains("hasCollectionRow = collectionParts.isNotEmpty()") &&
                detail.contains("if (activeTab == DetailTab.MORE_LIKE_THIS && hasCollectionRow) {")
        )
        assertTrue(
            "the Media row is on the page exactly when its strip has a page to " +
                "offer, which is the same expression that renders it",
            detail.contains("hasMediaRow = mediaTabs.isNotEmpty()") &&
                detail.contains("if (activeTab == DetailTab.MEDIA && hasMediaRow) {")
        )
        assertTrue(
            "and More Like This by the expression that renders it",
            detail.contains("hasMoreLikeThisRow = recommendations.isNotEmpty()") &&
                detail.contains("if (activeTab == DetailTab.MORE_LIKE_THIS && hasMoreLikeThisRow) {")
        )
        assertTrue(
            "the genre rail exists exactly when it renders - it is the header's " +
                "own chips, and the chain must not name it on a title with none",
            detail.contains("hasGenreRow = genreChips.any { it.navigable }") &&
                detail.contains("if (activeTab == DetailTab.DETAILS && genreChips.isNotEmpty()) {")
        )
        // The reviews section is the one row whose presence is no longer a
        // count: the "Write a review" tile lives in it (spec 2026-11-29, E2/F5),
        // so it is on every title's page, and the chain names it accordingly.
        // The rail inside is still painted by `reviews.isEmpty()`, so a title
        // with none shows the empty state and the tile, not an empty row.
        assertTrue(
            "the reviews row is on every page, by the expression that renders it",
            detail.contains("hasReviewsRow = true") &&
                detail.contains("if (activeTab == DetailTab.REVIEWS) {") &&
                detail.contains("if (reviews.isEmpty()) {")
        )
    }

    @Test
    fun `the row order lives in exactly one place and mirrors the screen`() {
        val body = chain
            .substringAfter("enum class DetailRow {")
            .substringBefore("}")
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), " ")
        var lastIndex = -1
        listOf(
            "HEADER",
            "GENRE",
            "KEYWORDS",
            "TABS",
            "OVERVIEW",
            "EPISODES",
            "PEOPLE",
            "NETWORK",
            "PRODUCTION",
            "COLLECTION",
            "MORE_LIKE_THIS",
            "REVIEWS",
            "MEDIA"
        ).forEach { row ->
            val at = body.indexOf(row)
            assertTrue(
                "the chain must declare $row, in the order it is painted - " +
                    "people above networks above production companies, and the " +
                    "collection rail above More Like This above the review rail " +
                    "above the Media row, which is painted last of all",
                at > lastIndex
            )
            lastIndex = at
        }
        assertTrue(
            "and the walk is over that one list",
            chain.contains("val rows = DetailRow.entries") &&
                chain.contains("while (index in rows.indices)")
        )
    }

    @Test
    fun `the episode-or-season landing is verified, never assumed`() {
        val fn = detail
            .substringAfter("suspend fun focusSeasonOrEpisode(): Boolean {")
            .substringBefore("LaunchedEffect( effectiveSeason, episodesLoading")
        assertTrue(
            "the move is asynchronous - it scrolls a lazy rail into view first - " +
                "so it is a suspend function its caller awaits",
            detail.contains("suspend fun focusSeasonOrEpisode(): Boolean")
        )
        assertTrue(
            "the episode branch retries the focus while the rail composes and " +
                "reads the request's OWN answer",
            fn.contains("while (attempts < RETURN_FOCUS_STEPS)") &&
                fn.contains("}.getOrDefault(false)")
        )
        assertTrue(
            "the season branch does the same rather than returning true whatever " +
                "happened, and the function can answer false at all",
            fn.contains("seasonRequester") &&
                fn.contains("return true") &&
                fn.contains("return false")
        )
        assertTrue(
            "which is what lets the caller's fallback actually run: with an " +
                "always-true left side it never did. EPISODES uses the same section " +
                "landing for DOWN, the on-screen season poster for UP (from the " +
                "episode cards), and directional geometry only as the last resort",
            detail.contains("DetailRow.EPISODES -> { val moved = if (direction == DetailFocusDirection.UP)") &&
                detail.contains("revealAndFocusEpisodes(from)") &&
                detail.contains("focusByGeometry(DetailFocusDirection.DOWN)") &&
                detail.contains("focusByGeometry(DetailFocusDirection.UP)")
        )
    }

    @Test
    fun `a row this page has is retried while its chips register, not once`() {
        // The 2026-10-14 field race: the keywords rail was present and on
        // screen, but its chips had not finished registering, so the first ask
        // failed and the press skipped a row that was there. A row the page HAS
        // now gets one more ask a frame later, gated on presence so a row that
        // is genuinely not there is still stepped over with no wait.
        val start = detail.indexOf("val targetKey = detailRowKey(target)")
        val end = detail.indexOf("suspend fun focusMediaStrip")
        assertTrue("the chip-row arm not found", start >= 0 && end > start)
        val arm = detail.substring(start, end)
        val direct = arm.indexOf("focusChipColumn(targetKey, targetColumn)")
        val retry = arm.indexOf("present && retryChipColumn(targetKey, targetColumn)")
        val reveal = arm.indexOf("revealAndFocusChipColumn(targetKey, anchorKey, targetColumn)")
        val next = arm.indexOf(
            "val nextTarget = DetailFocusChain.nextRow(target, direction, presence)"
        )
        assertTrue("the direct ask comes first", direct >= 0)
        assertTrue(
            "a present-but-unready row is asked again before the walk moves on",
            retry > direct
        )
        assertTrue(
            "the retry is gated on the row's own presence, which is what tells a " +
                "row that is there from one that is not",
            detail.contains("val present = DetailFocusChain.exists(target, presence)")
        )
        assertTrue("the disposed-rail reveal is still there", reveal > retry)
        assertTrue(
            "and only after the retry and the reveal does the press walk on",
            next > reveal
        )
        assertTrue(
            "the retry is a bounded loop of asks rather than a single one: a " +
                "rail still registering its chips answers nothing for several " +
                "frames, and one failed frame is not the row's verdict",
            detail.contains(
                "suspend fun retryChipColumn(rowKey: String, fromColumn: Int): Boolean"
            ) &&
                detail.contains("while (attempts < RETRY_CHIP_STEPS)") &&
                detail.contains("delay(RETRY_CHIP_DELAY_MS)") &&
                detail.contains("private const val RETRY_CHIP_DELAY_MS = 50L") &&
                detail.contains("private const val RETRY_CHIP_STEPS = 4")
        )
        assertTrue(
            "a failed ask on a row that was there is logged as a retry, so the " +
                "field log says which cause it was",
            detail.contains("focusRow(KEYWORDS) failed") && detail.contains("on retry")
        )
    }

    @Test
    fun `a chip rail is scrolled to the pressed column before the focus is asked`() {
        // The rail is lazy twice. Revealing the ROW against the vertical list
        // does not compose a chip the rail itself has scrolled past, and a
        // disposed chip's requester answers false forever - so the ask failed
        // every frame and the chain walked on to the next row. The rail is
        // scrolled to the press's column (clamped by its own item count) first.
        val reveal = detail.substringAfter("suspend fun revealAndFocusChipColumn(")
            .substringBefore("// The card a drill-down off this page was opened from")
        assertTrue(
            "the rail's own scroll state is what gets moved",
            reveal.contains("val rail = railStateFor(rowKey)")
        )
        assertTrue(
            "to the column the press arrived with, clamped to the chips the rail " +
                "actually has",
            reveal.contains("DetailChipColumns.columnFor(fromColumn, columns)")
        )
        val scroll = reveal.indexOf("rail.scrollToItem(column)")
        val ask = reveal.indexOf("if (chipColumnReady(rowKey) && focusChipColumn(rowKey, fromColumn))")
        assertTrue("the rail must actually be scrolled", scroll >= 0)
        assertTrue("and only then asked for the focus", ask > scroll)
        assertTrue(
            "and only once the rail has chips to give: a slot that is still " +
                "null is a question not yet answerable, and reading it as \"this " +
                "row will not take the focus\" is what walked the press past a " +
                "row that was on screen",
            detail.contains("fun chipColumnReady(rowKey: String): Boolean") &&
                detail.contains("chipColumnRequesters[rowKey]?.any { it != null } == true")
        )

        assertTrue(
            "every chip rail the chain can move into has a state to scroll",
            detail.contains("fun railStateFor(rowKey: String): LazyListState? = when (rowKey)") &&
                detail.contains("KEYWORDS_ROW_KEY -> keywordsRowState") &&
                detail.contains("MEDIA_ROW_KEY -> mediaRowState")
        )
    }

    @Test
    fun `a press the walk cannot land is never swallowed mid-page`() {
        // The 2026-11 field report: on some titles a DOWN off a genre chip, a
        // season chip or an episode chip did nothing at all. The walk asked the
        // rows below, every one of them was still composing, the walk ran out
        // - and the old arm answered `true`, so the key was consumed with the
        // focus unmoved. Mid-page that press is handed to the platform's
        // default search instead; only a real edge of the page may stay put.
        val move = detail
            .substringAfter("suspend fun moveFocusVertical(")
            .substringBefore("fun detailRowVerticalFocus(")
        assertTrue(
            "the unlanded move hands the press to the page's one fall-through " +
                "rather than consuming it",
            move.contains("val fellThrough = fallThroughIfMidPage(from, direction, settledRows)") &&
                move.contains("if (fellThrough) return true")
        )
        assertTrue(
            "the edge is decided from the row the press STARTED on, against the " +
                "loaded rows - not from where the walk stopped, which can be the " +
                "bottom row of a page the press was in the middle of",
            detail.contains(
                "if (DetailFocusChain.isPageEdge(from, direction, presence)) return false"
            )
        )
        assertTrue(
            "and a press that is not at an edge runs Compose's own geometric " +
                "search, which is the move a surface with no chain entry gets",
            detail.contains("return focusByGeometry(direction)")
        )
        assertTrue(
            "the season chips' DOWN goes through the same chain move funnel " +
                "(spec 2026-12-17, F1.3): EPISODES DOWN lands on EPISODE_CARDS, " +
                "whose landing is card-only (focusEpisodeCard), never the season " +
                "poster the press came from",
            detail.contains(
                "moveFocusVertical( DetailRow.EPISODES, DetailFocusDirection.DOWN, " +
                    "0, presence )"
            ) && detail.contains("DetailRow.EPISODE_CARDS -> { if (focusEpisodeCard())")
        )
        assertTrue(
            "run from this page's focus manager, so it moves from where the " +
                "viewer actually is rather than from a remembered chip",
            detail.contains("val focusManager = LocalFocusManager.current") &&
                detail.contains("focusManager.moveFocus(")
        )
        assertTrue(
            "the search reports whether it moved anything, so a press with " +
                "nothing in that direction anywhere is still a press that went " +
                "nowhere rather than a success",
            detail.substringAfter("fun focusByGeometry(").contains(".getOrDefault(false)")
        )
        assertFalse(
            "and the exhausted walk no longer answers a consumed press",
            detail.contains(
                "could not focus \$target or any row beyond it\") true"
            )
        )
    }

    private fun read(fileName: String): String =
        File(
            findMainSourceRoot(),
            "com/kennyb1201/kbstream/ui/detail/$fileName"
        ).readText()

    private fun stripComments(text: String): String =
        text.lineSequence()
            .joinToString("\n") { line ->
                val marker = line.indexOf("//")
                if (marker < 0) line else line.substring(0, marker)
            }

    private fun normalized(text: String): String =
        text.replace(Regex("\\s+"), " ").trim()

    private fun findMainSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    return candidate
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private companion object {
        const val DETAIL_FILE = "DetailScreen.kt"
        const val CHAIN_FILE = "DetailFocusChain.kt"
    }
}
