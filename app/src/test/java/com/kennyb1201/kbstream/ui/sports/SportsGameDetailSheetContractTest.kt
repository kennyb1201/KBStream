package com.kennyb1201.kbstream.ui.sports

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The game detail sheet: the tap that raises it, what is on it, and the one
 * action it has.
 *
 * A sheet is chrome over the hub, so there is no TV in CI to look at it - the
 * wiring is read out of the source, as the hub's other contracts are. What is
 * pinned: a tap opens the sheet rather than playing, the sheet renders the
 * already-loaded game (no fetch, no spinner), its Watch button is focused by
 * default and hands the matched channel to the one existing launch, and with no
 * matched channel the button is disabled and says so.
 */
class SportsGameDetailSheetContractTest {

    private val hub: String by lazy { source(HUB).replace(Regex("\\s+"), " ") }

    @Test
    fun `a tap opens the sheet and the long press still follows a team`() {
        assertTrue(
            "the card opens the sheet rather than playing",
            hub.contains("onClick = { onOpenDetail(game) }")
        )
        assertTrue(
            "and the long press still raises the follow dialog",
            hub.contains("onClick = { onOpenDetail(game) }") &&
                hub.contains("onLongClick = onEditFavorites")
        )
        assertTrue(
            "the screen raises the sheet from a tapped game",
            hub.contains("onOpenDetail = { detailGame = it }") &&
                hub.contains("val sheetGame: SportsGame? = remember(detailGame?.id, sections)") &&
                hub.contains("sheetGame?.let { game ->")
        )
        assertTrue(
            "and the sheet is drawn from the game RE-RESOLVED out of the polled sections, so its score " +
                "and clock keep moving while it is open; the tapped snapshot is only the fallback once " +
                "the game has left the slate",
            hub.contains(".firstOrNull { it.id == open.id }") &&
                hub.contains("?: open")
        )
    }

    @Test
    fun `the card answers the press whether or not it matched`() {
        val card = slice("private fun GameCard(", "private fun TeamColumn(")
        assertFalse(
            "the press is never gated on a matched channel",
            card.contains("if (playable) {")
        )
        assertTrue(
            "every card opens the sheet, so an unmatched one has somewhere to go",
            card.contains("onClick = { onOpenDetail(game) }")
        )
        assertTrue(
            "and the long press follows a team from any card",
            card.contains("onLongClick = onEditFavorites")
        )
    }

    @Test
    fun `the sheet is a bottom sheet, not a centred dialog`() {
        val sheet = sheetSource()
        assertTrue(
            "it takes the whole window so the sheet can sit on the bottom edge",
            sheet.contains("usePlatformDefaultWidth = false")
        )
        assertTrue(
            "and the plate is aligned to the bottom centre",
            sheet.contains("contentAlignment = Alignment.BottomCenter")
        )
    }

    @Test
    fun `the sheet renders the loaded game and fetches nothing`() {
        val sheet = sheetSource()
        assertTrue(
            "the status line is the shared one, in the viewer's clock",
            sheet.contains("SportsDetailRules.statusLine(game, rememberUse24HourClock())")
        )
        assertTrue(
            "the score line too",
            sheet.contains("SportsDetailRules.scoreLine(game)")
        )
        assertTrue(
            "the detail rows come from the pure rules",
            sheet.contains("SportsDetailRules.detailRows(game).forEach")
        )
        assertTrue(
            "and the leaders section is drawn only when the feed had some",
            sheet.contains("val leaderLines = SportsDetailRules.leaderLines(game)") &&
                sheet.contains("if (leaderLines.isNotEmpty()) {")
        )
        assertFalse(
            "the sheet takes no ViewModel, so it cannot fetch: there is no spinner in it",
            sheet.contains("viewModel")
        )
        assertFalse(
            "and no loading state either",
            sheet.contains("loading = true")
        )
    }

    @Test
    fun `the watch button plays through the one existing path, and is focused on open`() {
        val sheet = sheetSource()
        assertTrue(
            "enabled, the button plays the ordered feed list - head first, backups behind it",
            sheet.contains("onClick = { onPlay(channels) }")
        )
        assertTrue(
            "the screen hands that to the same launch a card tap used to take",
            hub.contains("onPlay = { feeds -> detailGame = null onPlayChannels(game.id, null, feeds) }")
        )
        assertTrue(
            "and it is focused by default, so one press watches",
            sheet.contains(".focusRequester(watchButton)") &&
                sheet.contains("watchButton.requestFocus()")
        )
    }

    @Test
    fun `with no matched channel the button is disabled and says why`() {
        val sheet = sheetSource()
        assertTrue(
            "the disabled label is the rules' own, told which of the two facts this is",
            sheet.contains("SportsDetailRules.watchLabel(false, lineupMissing, matchingDone)")
        )
        assertTrue(
            "the enabled label too",
            sheet.contains("SportsDetailRules.watchLabel(")
        )
        assertTrue(
            "and the disabled branch is a plain, non-focusable surface",
            sheet.contains("Surface(") && sheet.contains("enabled = false")
        )
    }

    @Test
    fun `back dismisses the sheet and returns focus to the card`() {
        assertTrue(
            "Back closes the sheet before it can leave the hub",
            hub.contains("BackHandler { detailGame = null }")
        )
        assertTrue(
            "and onDismissRequest does the same",
            hub.contains("onClose = { detailGame = null }")
        )
    }

    @Test
    fun `a game the playlist holds on several feeds offers the others`() {
        val sheet = sheetSource()
        assertTrue(
            "the sheet takes the whole ordered list",
            sheet.contains("channels: List<IptvChannel>")
        )
        assertTrue(
            "the Watch button is the head of it, so a backup cannot displace the feed a card plays",
            sheet.contains("val channel = channels.firstOrNull()")
        )
        assertTrue(
            "and the rest are the sheet's own rows",
            sheet.contains("val backups = channels.drop(1)")
        )
        assertTrue(
            "under a heading drawn only when there is something under it",
            sheet.contains("if (backups.isNotEmpty()) {") &&
                sheet.contains("text = stringResource(R.string.sports_backup_channels)")
        )
        assertTrue(
            "each row switches to that feed and keeps the others behind it",
            sheet.contains("onPlay(listOf(backup) + channels.filter { it.id != backup.id })")
        )
        assertTrue(
            "and is named by the feed it plays",
            sheet.contains("BackupChannelLabel(channel = backup)") &&
                sheet.contains("text = channel.displayName.ifBlank { channel.name }.uppercase()")
        )
        assertTrue(
            "the screen resolves them from the hub's own match map, not a second one",
            hub.contains("channels = matches[game.id].orEmpty()")
        )
    }

    @Test
    fun `a hub with no lineup says so instead of accusing every game`() {
        assertTrue(
            "the card's line says it is still looking before it claims a no-match",
            hub.contains("!matchingDone -> stringResource(R.string.sports_finding_channel)")
        )
        assertTrue(
            "and then distinguishes the two settled facts",
            hub.contains("lineupMissing -> stringResource(R.string.sports_lineup_not_loaded)") &&
                hub.contains("else -> stringResource(R.string.sports_not_in_your_playlist)")
        )
        assertTrue(
            "driven by the hub's own status rather than by the game",
            hub.contains("val lineupMissing = lineupStatus == LineupStatus.MISSING")
        )
        assertTrue(
            "said once, at the top, instead of on every card",
            hub.contains("if (lineupMissing) {") &&
                hub.contains("LineupMissingNotice(") &&
                hub.contains("onRetry = viewModel::retryLineup")
        )
        assertTrue(
            "and the notice is a pressable card with the retry on it",
            hub.contains("onClick = onRetry") &&
                hub.contains("R.string.sports_load_lineup")
        )
    }

    @Test
    fun `the body's scroll keeps a landing margin, so the last row is not sheared`() {
        // Reported: "when u scroll down to the last backup game the bottom of
        // the focus ring is clipped a little bit." A scroll container clips to
        // its own bounds, and Compose's default landing leaves the focused
        // card's LAYOUT rectangle flush with the bottom edge - inside the 2dp
        // border and 12dp glow it draws outside that rectangle. The body's
        // scroll therefore gets the same focus landing the hub's card lists
        // use, plus slack past its last row for that landing to exist in.
        val sheet = sheetSource()
        assertTrue(
            "the scrolling body installs the hub's card focus landing",
            sheet.contains(
                "CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoViewSpec)"
            ) && sheet.contains("SportsCardBringIntoViewSpec(")
        )
        assertTrue(
            "and ends with slack of that same margin, or the last row cannot reach it",
            sheet.contains("Spacer(modifier = Modifier.height(KBFocusRowInset))")
        )
    }

    // ── Who has the ball (the sheet's ball marker) ───────────────────

    @Test
    fun `the possessing side wears the ball, and neither does when the feed is silent`() {
        val sheet = sheetSource()
        assertTrue(
            "each header column asks the shared rule about its own side",
            sheet.contains("possession = SportsDetailRules.possesses(game, game.away),") &&
                sheet.contains("possession = SportsDetailRules.possesses(game, game.home),")
        )
        val column = slice("private fun TeamColumn(", "private fun ScoreRow(")
        assertTrue(
            "a column the rule says nothing about draws no marker at all, so the absence of the " +
                "ball means the feed did not say rather than \"this side does not have it\"",
            column.contains("if (possession) {") && column.contains("PossessionBall()")
        )
        val ball = slice("private fun PossessionBall(", "private fun ScoreRow(")
        assertTrue(
            "the marker is one drawn accent shape, not a glyph the platform colours",
            ball.contains("KBAccent") && !ball.contains("Text(")
        )
        // The card used to be left out of this on purpose, and the field report
        // of 2026-10-10 is why that changed: "i see where the ball and [what] yd
        // on the matchup sheet but not who has ball, but the detail sheet has
        // who has ball." The card's situation row names WHERE the ball is, never
        // whose it is, so the card was the one surface asking the viewer to infer
        // the possessor from the yardage. It now asks the same shared rule the
        // sheet does, of both of its own sides.
        val card = slice("private fun GameCard(", "private fun TeamColumn(")
        assertTrue(
            "the card asks the rule about each of its sides, exactly as the sheet's header does, " +
                "so the ball beside the code means the same thing on both surfaces",
            card.contains("possession = SportsDetailRules.possesses(game, game.away),") &&
                card.contains("possession = SportsDetailRules.possesses(game, game.home),")
        )
        assertFalse(
            "and it never invents one: the flag is the rule's answer, not a literal - a feed that " +
                "named no possessor, and every upcoming or final card, resolves to neither side",
            card.contains("possession = true")
        )
    }

    // ── The D-pad chain ─────────────────────────────────────────────

    @Test
    fun `the D-pad walks the backup pills by an explicit chain, and the WATCH footer hands Up to the last one`() {
        // Reported: with the sheet open, Down from WATCH never reached the
        // BACKUP CHANNELS pills. Directional search across a scroll container is
        // a guess, and the fix is to stop guessing: each stop names the next.
        // WATCH itself has since moved out of the body into the sheet's pinned
        // footer (see SportsDetailSheetWatchFooterContractTest), so what remains
        // inside the scroll is the pill-to-pill chain, and the footer's WATCH
        // names the LAST pill as the stop above it.
        val sheet = sheetSource()
        assertTrue(
            "one requester per backup pill, remade if the list grows while the sheet is open",
            sheet.contains("val backupButtons = remember(backups.size) { List(backups.size) { FocusRequester() } }")
        )
        assertTrue(
            "WATCH sits below the list now, so it hands Up to the last pill - or the last stat row " +
                "when the sheet has no backups",
            sheet.contains(
                ".focusRequester(watchButton) " +
                    ".focusUpTo( if (reminderActionable && game.state == GameState.UPCOMING) " +
                    "reminderFocus else backupButtons.lastOrNull() ?: statRows.lastOrNull() " +
                    "?: seasonButtons.lastOrNull() )"
            )
        )
        assertTrue(
            "and each pill hands Down to the one under it, in the order they are drawn",
            sheet.contains("backups.forEachIndexed { index, backup ->") &&
                sheet.contains(
                    ".focusRequester(backupButtons[index]) " +
                        ".focusDownTo(backupButtons.getOrNull(index + 1) ?: reminderFocus)"
                )
        )
        val down = slice("private fun Modifier.focusDownTo(", "private fun Modifier.focusUpTo(")
        assertTrue(
            "the chain overrides Down and only Down - every other direction keeps the search that worked",
            down.contains("focusProperties { down = next }") && !down.contains("up =")
        )
        val up = slice("private fun Modifier.focusUpTo(", "private fun ColumnScope.DetailSheetBody(")
        assertTrue(
            "and the mirror overrides Up and only Up, for the stop that now sits below the list",
            up.contains("focusProperties { up = previous }") && !up.contains("down =")
        )
        assertTrue(
            "a stop with nowhere to go is left exactly as it was",
            down.contains("if (next == null) this else") &&
                up.contains("if (previous == null) this else")
        )
        assertTrue(
            "nothing about the scroll-follow changed: the body still lands the focused pill clear of the edge",
            hub.contains("Spacer(modifier = Modifier.height(KBFocusRowInset))") &&
                hub.contains("SportsCardBringIntoViewSpec(")
        )
        assertTrue(
            "and focus-on-open still lands on WATCH - and is CONFIRMED rather than assumed, as the " +
                "hub's own entry focus is: the footer composes a frame after the sheet opens, so a " +
                "single request whose answer is thrown away would leave the D-pad on the card " +
                "behind the scrim whenever it lost that race",
            sheet.contains("while (!landed && attempts < HUB_ENTRY_FOCUS_ATTEMPTS) {") &&
                sheet.contains("watchButton.requestFocus()") &&
                sheet.contains("getOrDefault(false)")
        )
    }

    // ── The scrim, and the paused beat behind it ─────────────────────

    @Test
    fun `the hub is veiled and its beat held while the sheet is open`() {
        val sheet = sheetSource()
        assertTrue(
            "the plate keeps its inset through its own padding, so the veil covers the whole window " +
                "instead of stopping short of it",
            sheet.contains(".padding(horizontal = 24.dp, vertical = 16.dp) .fillMaxWidth(0.72f)")
        )
        assertTrue(
            "black at 60%, drawn as one shape",
            sheet.contains(".background(Color.Black.copy(alpha = SHEET_SCRIM_ALPHA))")
        )
        assertTrue(
            "and the scrim is a drawing, not a control: it has no click handling of its own, so " +
                "tap-out dismissing is still the dialog's",
            hub.contains(
                "Box( modifier = Modifier .fillMaxSize() " +
                    ".background(Color.Black.copy(alpha = SHEET_SCRIM_ALPHA)) )"
            ) && sheet.contains("onDismissRequest = onClose")
        )
        assertTrue(
            "the screen knows a sheet is up",
            hub.contains("val sheetOpen = detailGame != null || detailTournament != null")
        )
        assertTrue(
            "and every section body is told, so the search results and favourites tabs hold too",
            3 == Regex("pulseEnabled = !sheetOpen").findAll(hub).count()
        )
    }

    /**
     * The game sheet AND the helpers it calls - without the team schedule sheet.
     *
     * The span runs from the sheet to `DetailRow`, which is what "the whole
     * sheet" always meant, but the team schedule sheet (spec audit 2026-11-18,
     * Sports M2) was inserted inside that span. It is a different sheet, so it is
     * cut out rather than allowed to satisfy - or to contradict - these pins.
     */
    private fun sheetSource(): String {
        val all = slice("private fun GameDetailSheet(", "private fun DetailRow(")
        return all.substringBefore("private fun TeamScheduleSheet(") +
            all.substringAfter("private fun ColumnScope.SheetScrollBody(")
    }

    private fun slice(startMarker: String, endMarker: String): String {
        val start = hub.indexOf(startMarker)
        assertTrue("$startMarker is missing", start >= 0)
        val end = hub.indexOf(endMarker, start)
        assertTrue("$endMarker must follow $startMarker", end > start)
        return hub.substring(start, end)
    }

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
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
        const val HUB = "com/kennyb1201/kbstream/ui/sports/SportsHubScreen.kt"
    }
}
