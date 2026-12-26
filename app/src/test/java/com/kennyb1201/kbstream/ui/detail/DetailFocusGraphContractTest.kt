package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The completion of the TV detail page's focus graph: every focusable on the
 * page answers a vertical press through one authority.
 *
 * The reports this pins were all "trapped at a different spot": a DOWN off the
 * header found nothing on a genre-less title, a season chip's UP/DOWN ran the
 * default search (and any landing on a chip re-selects its season), the
 * overview's "View more" was a dead end, stale chip-column slots outlived the
 * title they were filed from, the review rail had no scroll state to be revealed
 * into, a season reload yanked the focus back to the episode card after the
 * viewer had left it, the season-swap sink could fail to park and stay armed,
 * and a DOWN off the Media strip could not reach a row that was below the fold.
 *
 * Read from the source, like the rest of this directory's contract tests: these
 * are key handlers and Compose modifiers, which need a device and a remote.
 */
class DetailFocusGraphContractTest {

    /** The detail screen, comments removed, then whitespace collapsed. */
    private val detail: String by lazy { normalized(stripComments(read(DETAIL_FILE))) }

    /** The chain's own rules file, same treatment. */
    private val chain: String by lazy { normalized(stripComments(read(CHAIN_FILE))) }

    /** The page's hand-back driver, same treatment. */
    private val driver: String by lazy { normalized(stripComments(read(DRIVER_FILE))) }

    /** The episode-order row, same treatment. */
    private val orderSection: String by lazy {
        normalized(stripComments(read(ORDER_SECTION_FILE)))
    }

    // --- F1: the header's action buttons ---------------------------------

    /** The header buttons' handler. */
    private val headerHandler: String by lazy {
        detail.substringAfter("fun headerActionVerticalFocus(")
            .substringBefore("fun seasonChipVerticalFocus(")
    }

    @Test
    fun `every header button answers DOWN through the chain and releases UP to the shell`() {
        assertEquals(
            "the handler is BUILT in exactly one place - its own definition and the " +
                "one remembered list of the seven columns - so a button cannot carry " +
                "a lambda built for it at the call site. That is what made every " +
                "action card re-run on every page recomposition (2026-12-04: `churn " +
                "kbcard=218` over 36 frames, `uiAnimP50=12ms` with no layout behind " +
                "it); it is also the shape that compiles, since seven inline builds " +
                "pushed this method over the JVM's 64 KB limit",
            2,
            Regex("headerActionVerticalFocus\\(").findAll(detail).count()
        )
        listOf(
            "playColumn",
            "randomColumn",
            "trailerColumn",
            "libraryColumn",
            "likeColumn",
            "dislikeColumn",
            "rateColumn"
        ).forEach { column ->
            assertEquals(
                "the seven action buttons - Play, Random episode, Trailer, Library, " +
                    "the two thumbs and the rating - each take their own entry: a " +
                    "button left without one falls back to the default search, " +
                    "which is the reported dead DOWN on a title with no genre chips " +
                    "under it",
                1,
                Regex("onPreviewKeyEvent\\(headerKeys\\[$column\\]\\)").findAll(detail).count()
            )
        }
        assertTrue(
            "DOWN borrows HEADER's own chain position, so it lands on the first " +
                "row this page actually has, in this button's column",
            headerHandler.contains(
                "moveFocusVertical( DetailRow.HEADER, DetailFocusDirection.DOWN, " +
                    "column, presence )"
            )
        )
        assertTrue(
            "and UP is RELEASED, not swallowed (2026-11-21): the action row is the " +
                "top of the page, so the shell's dead-press handler is the thing " +
                "that should answer it - and it answers with the TV top bar. A " +
                "screen that keeps a dead Up is a screen the shell never gets to " +
                "answer, which is why the bar was unreachable from this page",
            headerHandler.contains("Key.DirectionUp -> {") &&
                headerHandler.contains("detail header UP -> top bar") &&
                Regex("Key.DirectionUp -> \\{[^}]*false")
                    .containsMatchIn(headerHandler) &&
                !headerHandler.contains("onUp = {},")
        )
        assertTrue(
            "the press is noted and THEN released, so the paste distinguishes " +
                "\"the shell was asked\" from \"the handler ate it\"",
            headerHandler.contains("\"detail header UP -> top bar\") false }")
        )
    }

    // --- F2: the season chips --------------------------------------------

    /** The chips' handler. */
    private val seasonHandler: String by lazy {
        detail.substringAfter("fun seasonChipVerticalFocus(")
            .substringBefore("fun overviewToggleVerticalFocus(")
    }

    @Test
    fun `a season poster leaves the section UP and goes DOWN through the chain`() {
        assertTrue(
            "every poster carries it, handed in by the page rather than decided " +
                "inside the rail",
            detail.contains(".onPreviewKeyEvent(chipVerticalFocus)") &&
                detail.contains("chipVerticalFocus = seasonChipVerticalFocus(") &&
                detail.contains("SeasonPosterRow(")
        )
        assertTrue(
            "UP is the chain's own press out of the section - EPISODE_ORDER when " +
                "present, else the row above (spec 2026-12-17, F1)",
            seasonHandler.contains(
                "moveFocusVertical( DetailRow.EPISODES, DetailFocusDirection.UP, " +
                    "0, presence )"
            )
        )
        assertTrue(
            "DOWN is the same chain funnel, whose next row below EPISODES is " +
                "EPISODE_CARDS and whose EPISODE_CARDS landing asks focusEpisodeCard " +
                "only (never the season poster the press came from)",
            seasonHandler.contains(
                "moveFocusVertical( DetailRow.EPISODES, DetailFocusDirection.DOWN, " +
                    "0, presence )"
            ) && detail.contains("if (focusEpisodeCard())")
        )
        assertFalse(
            "the old inverted season-DOWN special case is gone",
            seasonHandler.contains("if (next == DetailRow.EPISODE_ORDER)") ||
                seasonHandler.contains("focusEpisodeOrderChip()")
        )
    }

    // --- F3 (2026-12-16, corrected 2026-12-17): the episode-order row ------

    @Test
    fun `the episode-order row is a chain row above the season posters and cards`() {
        assertTrue(
            "the row exists only when the show offers more than one order",
            detail.contains("hasEpisodeOrderRow = episodeOrders.size > 1")
        )
        assertTrue(
            "the chain names the order row and maps it to its list item",
            detail.contains("DetailRow.EPISODE_ORDER -> EPISODE_ORDER_ROW_KEY")
        )
        assertTrue(
            "an explicit focusRow arm lands the order row through the chip-column " +
                "reveal anchored on the season row below it (F1.4)",
            detail.contains("DetailRow.EPISODE_ORDER -> { if (focusEpisodeOrderChip(fromColumn))") &&
                detail.contains(
                    "revealAndFocusChipColumn(EPISODE_ORDER_ROW_KEY, SEASON_ROW_KEY, column)"
                )
        )
        assertFalse(
            "the inverted season-DOWN order branch is deleted",
            detail.contains("if (next == DetailRow.EPISODE_ORDER)")
        )
        assertFalse(
            "the inverted card-UP order branch is deleted",
            detail.contains("detailRowPresence.hasEpisodeOrderRow")
        )
        assertTrue(
            "the card UP now moves through the chain to EPISODES (the season posters)",
            detail.contains(
                "startFocusMove( DetailRow.EPISODE_CARDS, DetailFocusDirection.UP, " +
                    "detailRowPresence )"
            ) && detail.contains(
                "moveFocusVertical( DetailRow.EPISODE_CARDS, DetailFocusDirection.UP, " +
                    "0, detailRowPresence )"
            )
        )
        assertTrue(
            "the order chips answer UP and DOWN through the chain",
            detail.contains(
                "detailRowVerticalFocus( DetailRow.EPISODE_ORDER, index, " +
                    "detailRowPresence )"
            )
        )
        assertTrue(
            "the order chips are real focus stops with the TV focus ring + glow " +
                "and stay focusable while busy",
            orderSection.contains("onFocusChanged { focused = it.isFocused }") &&
                orderSection.contains("showFocus = focused && focusCues") &&
                orderSection.contains("shadowElevation = if (showFocus) KBFocusGlowSmall.toPx() else 0f") &&
                orderSection.contains("border(2.dp, KBAccent, KBShapePill)") &&
                orderSection.contains("clickable(onClick = { if (enabled) onClick() })")
        )
        assertTrue(
            "the attribution line is non-focusable on TV and still tappable on phone",
            detail.contains("attributionClickable = false") &&
                detail.contains("TvdbAttributionLine( Modifier.padding(top = 10.dp), " +
                    "clickable = false )") &&
                orderSection.contains("attributionClickable: Boolean = true")
        )
    }

    // --- F3: the overview's View-more toggle ------------------------------

    /** The toggle's handler. */
    private val toggleHandler: String by lazy {
        detail.substringAfter("fun overviewToggleVerticalFocus(")
            .substringBefore("suspend fun focusFirstMediaCard(")
    }

    @Test
    fun `the View-more toggle is the first chain row inside Details`() {
        assertTrue(
            "the toggle answers both presses through the page's one chain handler",
            detail.contains("overviewToggleVerticalFocus( detailRowPresence )")
        )
        assertTrue(
            "UP is the strip above OVERVIEW, with the header landing as the " +
                "failure arm",
            toggleHandler.contains(
                "DetailFocusChain.nextRow( DetailRow.OVERVIEW, DetailFocusDirection.UP, rows )"
            ) && toggleHandler.contains("|| focusTopOfPage(\"toggle-up\")")
        )
        assertTrue(
            "DOWN is the next Details row, asked with the presence that LANDED " +
                "rather than the one this handler was composed with",
            toggleHandler.contains("val rows = latestRowPresence.value ?: presence") &&
                toggleHandler.contains("DetailFocusChain.nextRow(") &&
                toggleHandler.contains("focusByGeometry(DetailFocusDirection.DOWN)")
        )
        assertTrue(
            "and the chain names the row (2026-11-22): the overview is the first " +
                "item of Details, under the strip, with DOWN walking into the tab",
            chain.contains("OVERVIEW") &&
                chain.contains("fun toggleDownRow(presence: DetailRowPresence): DetailRow") &&
                chain.contains("nextRow(DetailRow.OVERVIEW, DetailFocusDirection.DOWN, presence)")
        )
        assertTrue(
            "and it did NOT land between PLAY and the chips: the common DOWN out of " +
                "Play must still reach the chips, not a text button",
            DetailFocusChain.nextRow(
                DetailRow.HEADER,
                DetailFocusDirection.DOWN,
                DetailRowPresence(
                    hasGenreRow = true,
                    hasOverviewRow = true,
                    hasKeywordsRow = false,
                    hasEpisodesRow = false,
                    hasPeopleRow = false,
                    hasNetworkRow = false,
                    hasProductionRow = false,
                    hasReviewsRow = false,
                    hasCollectionRow = false,
                    hasMoreLikeThisRow = false,
                    hasMediaRow = false
                )
            ) == DetailRow.GENRE
        )
    }

    // --- F4: the chip-column slot registry -------------------------------

    /** The ask-time clamp, and nothing else. */
    private val ask: String by lazy {
        detail.substringAfter("fun focusChipColumn(")
            .substringBefore("suspend fun retryChipColumn(")
    }

    /** The title-change effect that resets the page's per-title state. */
    private val titleEffect: String by lazy {
        detail.substringAfter(
            "LaunchedEffect( type, id, initialTarget?.season, initialTarget?.episode, " +
                "detailRetryTick ) {"
        ).substringBefore("viewModel.load(")
    }

    @Test
    fun `the slot registry has a lifecycle, and one clamp`() {
        assertTrue(
            "the slots are cleared where the season and episode maps are, so a " +
                "drill-down into a narrower title starts from nothing",
            titleEffect.contains("seasonFocusRequesters.clear()") &&
                titleEffect.contains("episodeFocusRequesters.clear()") &&
                titleEffect.contains("chipColumnRequesters.clear()")
        )
        assertTrue(
            "the ask is clamped by the RAIL's item count, not by the slots filed " +
                "from a title this composition no longer shows - the reveal's own " +
                "scroll already clamps that way, and two clamps that disagree is " +
                "how a press was aimed past the end of a narrower rail",
            ask.contains("val railCount = railStateFor(rowKey)?.layoutInfo?.totalItemsCount ?: 0") &&
                ask.contains("val count = if (railCount > 0) railCount else slots.size")
        )
        assertTrue(
            "and a slot past the rail's own end is unreadable rather than a throw",
            ask.contains("slots.getOrNull(column)")
        )
    }

    @Test
    fun `every row the chain can aim at has a scroll state, reviews included`() {
        assertTrue(
            "the reveal's rail-scroll step reads this mapping, so a row missing " +
                "from it could only be entered while the card in the press's " +
                "column happened to be composed",
            detail.contains("fun railStateFor(rowKey: String): LazyListState? = when (rowKey)") &&
                detail.contains("REVIEWS_ROW_KEY -> reviewsRowState") &&
                // Every row state carries the idle pre-composition window now
                // (spec 2026-11-18, F4); the mapping is what this pin is about.
                detail.contains("val reviewsRowState = rememberIdleLazyListState()")
        )
        assertTrue(
            "and the review rail itself is scrolled by it",
            detail.contains("item(key = REVIEWS_ROW_KEY, contentType = \"section-row\") {") &&
                detail.contains("state = reviewsRowState,")
        )
    }

    // --- F6: the episode latch -------------------------------------------

    @Test
    fun `the episode effects stop placing the focus once the viewer steers away`() {
        assertEquals(
            "one of them is left - the rail's auto-SCROLL. The per-card " +
                "auto-FOCUS is gone entirely (2026-11-21, rule 2: data arrival " +
                "never moves focus); the scroll still has to respect the latch, " +
                "because a late episode delivery dragging the rail back after " +
                "the viewer walked away is the reported snap-back",
            1,
            Regex("episodeAutoFocusAllowed\\(\\) &&").findAll(detail).count()
        )
        assertFalse(
            "and nothing asks an episode card for focus when a list lands",
            detail.contains("shouldFocusThisCard")
        )
        assertTrue(
            "the record is the REQUESTED target, written where every chain move " +
                "passes, so a walk that had to step over a row still says where " +
                "the press meant to go",
            detail.contains("fun episodeAutoFocusAllowed(): Boolean =") &&
                detail.contains(
                    "DetailFocusChain.episodeSectionAutoFocusAllowed(lastChainLandingRow)"
                )
        )
        val move = detail.substringAfter("suspend fun moveFocusVertical(")
            .substringBefore("fun detailRowVerticalFocus(")
        assertTrue(
            "recorded in the one funnel",
            move.contains("lastChainLandingRow = target")
        )
        assertFalse(
            "card UP no longer hand-writes the landing row; the generic funnel does",
            detail.contains("lastChainLandingRow = DetailRow.EPISODES") ||
                detail.contains("lastChainLandingRow = DetailRow.EPISODE_ORDER")
        )
        assertTrue(
            "and a new title starts with no record at all",
            titleEffect.contains("lastChainLandingRow = null")
        )
    }

    // --- F7: the season-swap sink ----------------------------------------

    /** The sink's arm-and-park helper. */
    private val sink: String by lazy {
        detail.substringAfter("fun armSeasonSwapSink(")
            .substringBefore(
                "LaunchedEffect( effectiveSeason, episodesLoading, episodes, " +
                    "episodeTransitionState.edge )"
            )
    }

    /** The edge-restore effect. */
    private val edgeEffect: String by lazy {
        detail.substringAfter(
            "LaunchedEffect( effectiveSeason, episodesLoading, episodes, " +
                "episodeTransitionState.edge ) {"
        ).substringBefore("fun detailRowKey(")
    }

    /** The one place an edge is cleared. */
    private val clearState: String by lazy {
        detail.substringAfter("fun clearEpisodeTransitionState() {")
            .substringBefore("val hasStreamAddons")
    }

    @Test
    fun `the sink parks after a frame and is disarmed centrally`() {
        assertEquals(
            "both edge handlers arm through it - LEFT at the season boundary and " +
                "RIGHT at the other end - plus its own definition",
            3,
            Regex("armSeasonSwapSink\\(").findAll(detail).count()
        )
        assertTrue(
            "the park follows a frame, because the arm is a recomposition away " +
                "from the canFocus the park reads: parking in the same frame asked " +
                "a still-unfocusable node and the answer was thrown away",
            sink.contains("seasonSwapSinkArmed = true") &&
                sink.contains("awaitFrame()") &&
                sink.contains("runCatching { seasonSwapFocusSink.requestFocus() }")
        )
        assertTrue(
            "and the answer is LOGGED - silence is what left the field unable to " +
                "say whether the park had engaged",
            sink.contains("Log.i( TAG, \"season swap sink park: edge=")
        )
        assertTrue(
            "the single place an edge is cleared disarms the sink with it, so an " +
                "armed zero-size node cannot be left behind for the default search " +
                "to park the D-pad on",
            clearState.contains("seasonSwapSinkArmed = false")
        )
    }

    @Test
    fun `a swap whose season fails to load does not leave the sink armed`() {
        assertTrue(
            "a terminal error means no card will ever take this swap's focus, so " +
                "the sink is disarmed and the edge cleared - the error card's own " +
                "retry is the retry path",
            edgeEffect.contains("episodeError != null") &&
                edgeEffect.contains("clearEpisodeTransitionState()") &&
                edgeEffect.contains("season swap abandoned")
        )
    }

    // --- F8: the Media strip's DOWN anchor --------------------------------

    @Test
    fun `DOWN off the Media strip is anchored on the strip's own index`() {
        assertTrue(
            "the strip is on screen whenever this runs, so its index is a hint " +
                "the reveal can use; anchored on the cards' key the hint collapsed " +
                "to the top of the list, and the reveal's window of eight could " +
                "not reach a media row below a long review rail",
            detail.contains(
                "revealAndFocusChipColumn(MEDIA_ROW_KEY, MEDIA_STRIP_KEY, " +
                    "lastMediaCardColumn)"
            )
        )
        assertFalse(
            "the cards' own key is no longer the anchor",
            detail.contains("revealAndFocusChipColumn(MEDIA_ROW_KEY, MEDIA_ROW_KEY,")
        )
    }

    // --- F10: episode mark/unmark focus return ----------------------------

    @Test
    fun `both auto-scroll effects and the derived reclaim carry the mark-return gate`() {
        assertTrue(
            "the suppression gate is one named function read by every steering path",
            detail.contains(
                "fun markReturnSteeringSuppressed(): Boolean = markReturnPending != null"
            )
        )
        val firstScroll = detail.substringAfter(
            "LaunchedEffect( type, effectiveSeason, episodesLoading, targetEpisodeIndex, userManuallyChangedSeason ) {"
        ).substringBefore(
            "LaunchedEffect( type, effectiveSeason, episodesLoading, episodes, targetEpisodeIndex, userManuallyChangedSeason ) {"
        )
        assertTrue(
            "the resume-target auto-scroll effect must not steer during a pending mark return",
            firstScroll.contains("!markReturnSteeringSuppressed() &&")
        )
        val secondScroll = detail.substringAfter(
            "LaunchedEffect( type, effectiveSeason, episodesLoading, episodes, targetEpisodeIndex, userManuallyChangedSeason ) {"
        ).substringBefore("fun seasonChipIndex(")
        assertTrue(
            "the manual-season auto-scroll effect must not steer during a pending mark return",
            secondScroll.contains("!markReturnSteeringSuppressed() &&")
        )
        val reclaim = detail.substringAfter("suspend fun focusEpisodeCard(): Boolean {")
            .substringBefore("private suspend fun")
        assertTrue(
            "the derived reclaim target must not steer during a pending mark return",
            reclaim.startsWith("if (markReturnSteeringSuppressed()) return false") ||
                reclaim.contains("if (markReturnSteeringSuppressed()) return false")
        )
        assertEquals(
            "both auto-scroll gates are present, not just one",
            2,
            Regex("!markReturnSteeringSuppressed\\(\\) &&").findAll(detail).count()
        )
    }

    @Test
    fun `a mark action pins the pressed season and captured card identity`() {
        val episodeMenu = normalized(stripComments(read("DetailEpisodeMenu.kt")))
        assertTrue(
            "all four episode mark rows announce the mark window before marking",
            Regex("onMarkAction\\(\\)").findAll(episodeMenu).count() >= 4
        )
        assertTrue(
            "the episode mark pins selectedSeason to the pressed card's season instead of letting resume republication re-derive season 1",
            detail.contains("selectedSeason = target.season") &&
                detail.contains("season = target.season") &&
                detail.contains("episode = target.episode") &&
                detail.contains("streamId = target.streamId")
        )
        assertTrue(
            "the season-chip menu twin pins the chip's season too",
            detail.contains("selectedSeason = target.seasonNumber") &&
                detail.contains("kind = DetailMarkReturnKind.SEASON_CHIP") &&
                detail.contains("beginSeasonMarkReturn(selected)")
        )
        assertTrue(
            "card requesters are unfiled on dispose and title-change clearing stays",
            detail.contains("DisposableEffect(slot, focusRequester)") &&
                detail.contains("episodeFocusRequesters.remove(slot)") &&
                detail.contains("seasonFocusRequesters.remove(season)") &&
                detail.contains("episodeFocusRequesters.clear()") &&
                detail.contains("seasonFocusRequesters.clear()")
        )
        assertTrue(
            "the hand-back resolver falls back to scrolling the pinned index when a live requester is dead",
            driver.contains("dead-requester fallback") &&
                driver.contains("handBack.scrollFallback") &&
                driver.contains("handBack.traceContext()") &&
                detail.contains("handFocusBack.recordPinned(")
        )
    }

    @Test
    fun `mark return timeout release traces and TalkBack no-steer are bounded and announced`() {
        assertEquals(
            "the timeout is a named bounded constant, not an infinite wait",
            2_500L,
            DETAIL_MARK_RETURN_TIMEOUT_MS
        )
        assertEquals(
            "settled is the release when a quiet window finishes before the timeout",
            DetailMarkReturnReleaseReason.SETTLED,
            detailMarkReturnReleaseReason(1_000L, 350L)
        )
        assertEquals(
            "timeout is the release when the bounded budget is reached",
            DetailMarkReturnReleaseReason.TIMEOUT,
            detailMarkReturnReleaseReason(2_300L, 350L)
        )
        assertTrue(
            "the release reason names settled, timeout and user-input in the trace",
            detail.contains("reason=\${reason.trace}") &&
                detail.contains("DetailMarkReturnReleaseReason.USER_INPUT.trace") &&
                listOf("settled", "timeout", "user-input")
                    .all { DetailMarkReturnReleaseReason.values().any { reason -> reason.trace == it } }
        )
        assertTrue(
            "a D-pad press during the pending window cancels the return immediately",
            detail.contains("isDetailMarkCancelKey(event.key)") &&
                detail.contains("markReturnPending = null")
        )
        assertTrue(
            "TalkBack marks through the semantics helper without focusing or scrolling and uses the existing watched labels",
            detail.contains("liveRegion = LiveRegionMode.Polite") &&
                detail.contains("beginSemanticsMarkNoSteer(") &&
                detail.contains("markAnnouncement = announcement") &&
                normalized(stripComments(read("DetailEpisodeMenu.kt"))).contains(
                    "onSemanticsMark?.invoke(season, episode, streamId, announcement)"
                )
        )
    }

    // --- F9: the abandoned hand-back --------------------------------------

    @Test
    fun `an abandoned hand-back lands on the page's own controls`() {
        assertTrue(
            "the driver reports the abandon instead of leaving the framework to " +
                "restart the focus at the top of the screen",
            driver.contains("var abandoned by mutableStateOf<String?>(null)") &&
                driver.contains("driver.recordAbandoned(handBack.label)")
        )
        assertTrue(
            "and the page answers it with the landing a restart would have made: " +
                "its own controls, through focusTopOfPage",
            detail.contains("LaunchedEffect(handFocusBack.abandoned)") &&
                detail.contains("hand-back abandoned (\$label): landing on the page's controls") &&
                detail.contains("handFocusBack.clearedAbandoned()")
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
        const val DRIVER_FILE = "DetailHandBack.kt"
        const val ORDER_SECTION_FILE = "EpisodeOrderSection.kt"
    }
}
