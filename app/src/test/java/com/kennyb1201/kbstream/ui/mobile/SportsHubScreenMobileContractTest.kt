package com.kennyb1201.kbstream.ui.mobile

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sports hub's turn at Phase 2's rule: one `FormFactor` branch at the TV
 * entry, the phone layout in a tv-free file under `ui/mobile/`, and the same
 * activity-scoped ViewModel behind both.
 *
 * A JVM test cannot compose either layout, so what is pinned here is the
 * contract: the dispatch and what it hands over, the touch widget layer, the
 * list of ViewModel actions a phone can reach, and the parts that must not be
 * lost in the port - the shared rule objects (so a phone card and a TV card
 * cannot disagree), the sheet's pinned WATCH, the long-press follow, and the
 * one-shot reopen of a sheet after the player.
 */
class SportsHubScreenMobileContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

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

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText().replace(Regex("\\s+"), " ")
    }

    private fun tvScreen(): String =
        source("com/kennyb1201/kbstream/ui/sports/SportsHubScreen.kt")

    private fun mobileScreen(): String =
        source("com/kennyb1201/kbstream/ui/mobile/SportsHubScreenMobile.kt")

    @Test
    fun `the TV entry dispatches on the form factor and hands the launch over`() {
        val tv = tvScreen()
        val dispatch = tv.indexOf("if (!com.kennyb1201.kbstream.FormFactor.isTv)")
        val call = tv.indexOf("SportsHubScreenMobile(")
        assertTrue("SportsHubScreen must branch on FormFactor.isTv", dispatch >= 0)
        assertTrue("the mobile branch must call SportsHubScreenMobile", call > dispatch)
        val branch = tv.substring(call).substringBefore("return")
        listOf(
            "viewModel = viewModel",
            "onPlayChannels = onPlayChannels",
            "initialDetailGameId = initialDetailGameId",
            "initialDetailTournamentId = initialDetailTournamentId"
        ).forEach { handover ->
            assertTrue("the branch must hand over $handover", branch.contains(handover))
        }
        assertTrue(
            "the branch must return, so the TV page never composes on a phone",
            tv.substring(call).substringBefore("val ").contains("return")
        )
        assertTrue(
            "the TV page must still be below the branch",
            tv.substringAfter("if (!com.kennyb1201.kbstream.FormFactor.isTv)")
                .substringAfter("return")
                .contains("val enabled by viewModel.enabledLeagues")
        )
    }

    @Test
    fun `the phone page is built on the touch twins and the mobile theme`() {
        val mobile = mobileScreen()
        assertTrue("the phone page must apply MobileTheme", mobile.contains("MobileTheme {"))
        assertTrue(
            "the phone page must not branch on the form factor itself",
            !mobile.contains("FormFactor")
        )
        listOf(
            "ui.components.touch.KBTextField",
            "ui.components.touch.KBButton",
            "ui.components.touch.KBCard",
            "ui.components.touch.KBDialogPanel"
        ).forEach { component ->
            assertTrue("the phone page must use $component", mobile.contains(component))
        }
        assertFalse(
            "no tv material in a phone page",
            mobile.contains("androidx.tv.material3")
        )
        assertFalse(
            "and no D-pad key plumbing",
            mobile.contains("onPreviewKeyEvent") || mobile.contains("focusProperties")
        )
        assertFalse(
            "nor the TV page's entry-focus claim, which has no D-pad walk to place here",
            mobile.contains("selectedTabFocus")
        )
        assertTrue(
            "the one focus request is the expanded search field's own, so the magnifier " +
                "can move focus into it and raise the keyboard",
            mobile.contains("val searchFieldFocus = remember { FocusRequester() }")
        )
        assertTrue(
            "the phone page must drive the shared SportsHubViewModel",
            mobile.contains("viewModel: SportsHubViewModel")
        )
    }

    @Test
    fun `every hub action a TV viewer has is reachable on a phone`() {
        val mobile = mobileScreen()
        // One entry per ViewModel action the TV page wires.
        val actions = listOf(
            "selectLeague",
            "setView",
            "refresh",
            "retryLineup",
            "retryStandings",
            "setTeamFavorite",
            "setLeagueEnabled",
            "setGameReminders",
            "moveLeague",
            "clearChannelMemory",
            "rememberChannel",
            "rememberTournamentChannel",
            "openDetail",
            "closeDetail",
            "rememberHubScroll",
            "forgetHubScroll",
            "resumeLivePoll",
            "pauseLivePoll"
        )
        actions.forEach { action ->
            assertTrue(
                "the phone hub must reach viewModel.$action",
                mobile.contains("viewModel::$action") || mobile.contains(".${action}(")
            )
        }
    }

    @Test
    fun `the phone slate is judged by the TV rules, not a second copy`() {
        val mobile = mobileScreen()
        listOf(
            "SportsDetailRules",
            "SportsGameOrder",
            "SportsSearchRules",
            "SportsReopenRules",
            "SportsStandingsLayout"
        ).forEach { rule ->
            assertTrue("the phone hub must import $rule", mobile.contains(rule))
        }
        assertFalse(
            "a local status-line spelling is how the card and the sheet drift apart",
            mobile.contains("fun statusLine(")
        )
        assertTrue(
            "the partition and favourites-first order must be the shared rule",
            mobile.contains("SportsGameOrder.favoritesFirst(")
        )
        assertTrue(
            "the sheet's status, score, rows and watch label must come from the shared rules",
            mobile.contains("SportsDetailRules.statusLine(") &&
                mobile.contains("SportsDetailRules.scoreLine(") &&
                mobile.contains("SportsDetailRules.detailRows(") &&
                mobile.contains("SportsDetailRules.watchLabel(")
        )
        assertTrue(
            "search must read across the loaded leagues, as on TV",
            mobile.contains("SportsSearchRules.results(searchSections, searchQuery, searchLeague)")
        )
        assertTrue(
            "a return from the player must reopen the same sheet",
            mobile.contains("SportsReopenRules.game(") &&
                mobile.contains("SportsReopenRules.tournament(")
        )
        assertFalse(
            "a phone has no room for the two-conference split",
            mobile.contains("SportsStandingsLayout.columns(")
        )
        assertTrue(
            "but a long table is narrowed by the shared rule, not a phone-only list of conferences",
            mobile.contains("SportsStandingsLayout.needsConferenceFilter(groups)") &&
                mobile.contains("SportsStandingsLayout.filter(groups, conference)")
        )
    }

    @Test
    fun `the card opens its sheet on a tap and the follow dialog on a long press`() {
        val mobile = mobileScreen()
        assertTrue(
            "a tap opens the sheet the card belongs to",
            mobile.contains("onClick = onOpenDetail") &&
                mobile.contains("onLongClick = onEditFavorites")
        )
        assertTrue(
            "a played tournament hands the same launch callback to the guide's player",
            mobile.contains("onPlayChannels(null, null, channels)") ||
                mobile.contains("onPlayChannels(")
        )
        assertTrue(
            "a tournament the playlist cannot carry opens its sheet instead",
            mobile.contains("if (channel != null) onPlayChannels(null, null, channels)")
        )
        assertTrue(
            "a manually picked backup is remembered as a correction",
            mobile.contains("viewModel.rememberChannel(game, chosen.id)") &&
                mobile.contains("viewModel.rememberTournamentChannel(event, chosen.id)")
        )
    }

    @Test
    fun `the sheet pins WATCH below the scrolling body`() {
        val mobile = mobileScreen()
        val sheet = mobile.substringAfter("private fun GameDetailSheetMobile(")
            .substringBefore("private fun DetailHeaderMobile(")
        val scroll = sheet.indexOf("verticalScroll(rememberScrollState())")
        val watch = sheet.lastIndexOf("label = SportsDetailRules.watchLabel(true)")
        assertTrue("the sheet must scroll its middle", scroll >= 0)
        assertTrue("and pin the WATCH action after it", watch > scroll)
        assertTrue(
            "the disabled action must carry the honest reason, not a bare label",
            mobile.contains(
                "SportsDetailRules.watchLabel( hasChannel = false, lineupMissing = lineupMissing, " +
                    "matchingDone = matchingDone )"
            )
        )
        assertTrue(
            "stats are drawn under the shared hasStats gate, so an empty summary draws nothing",
            mobile.contains("takeIf { SportsDetailRules.hasStats(it) }")
        )
        assertTrue(
            "the LIVE beat is one shared value, paused while a sheet is open",
            mobile.contains("rememberLivePulseMobile(enabled = pulseEnabled)") &&
                mobile.contains("rememberReducedMotion()")
        )
    }

    @Test
    fun `a search miss names the day on the phone, and a loading day shows the wait`() {
        // Audit finding 12 (2026-12-01): the search reads the selected day's slate,
        // so the miss has to say which day it searched and where to look next - and
        // a query held across a day switch must show the wait, never "No games
        // found" for the length of the load.
        val mobile = mobileScreen()
        assertTrue(
            "the miss is the shared day sentence, so both surfaces say the same words",
            mobile.contains("message = SportsDayRules.searchEmptyMessage(selectedDay, searchQuery)")
        )
        assertFalse(
            "not the old whole-schedule wording",
            mobile.contains("is on the loaded schedule.")
        )
        val miss = mobile.indexOf("if (results == null) {")
        assertTrue("the search has its miss branch", miss >= 0)
        val guard = mobile.indexOf("if (isLoading && sections.isEmpty()) {", miss)
        val empty = mobile.indexOf("R.string.sports_no_games_found", miss)
        assertTrue("with the loading guard inside it", guard > miss)
        assertTrue("before the empty state", guard < empty)
        assertTrue(
            "and the wait is the phone's own day-named status",
            mobile.contains(
                "title = stringResource(R.string.sports_loading_scores), message = if " +
                    "(selectedDay == SportsDayRules.TODAY)"
            )
        )
        assertEquals(
            "one empty state, shared by both tabs",
            1,
            Regex("R.string.sports_no_games_found").findAll(mobile).count()
        )
    }

    @Test
    fun `a short slate says so quietly on both surfaces, never as an error`() {
        // Audit findings 7 (2026-12-01): a secondary scoreboard window (the
        // viewer's own day, the carry-over day, the FCS half) failing leaves the
        // cards on screen - so the hub says some may be missing instead of
        // replacing the tab with "Couldn't reach ESPN".
        val mobile = mobileScreen()
        val tv = tvScreen()
        assertTrue(
            "the phone draws the note above the cards, and only when the section says it is short",
            mobile.contains(
                "if (section.partialFailed) { item(key = \"partial-slate\") " +
                    "{ PartialSlateNoteMobile() } }"
            )
        )
        assertTrue(
            "the TV pane draws it in its grid, full width",
            tv.contains(
                "if (section.partialFailed) { item(key = \"partial-slate\", span = " +
                    "{ GridItemSpan(maxLineSpan) }) { PartialSlateNote() } }"
            )
        )
        assertTrue(
            "both read the one shared sentence, so the two surfaces say the same words",
            mobile.contains("text = PARTIAL_SLATE_NOTE") && tv.contains("text = PARTIAL_SLATE_NOTE")
        )
        assertFalse(
            "and neither promotes it into the error state, which stays gated on failed",
            mobile.contains("partialFailed -> SportsStatusMobile") ||
                tv.contains("partialFailed -> KBStatusMessage")
        )
    }
}
