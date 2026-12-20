package com.kennyb1201.kbstream.ui.sports

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "It says every game is not in my playlist, then a minute later half of them
 * have channels."
 *
 * Matching reads the paged lineup, builds a guide index over five figures of
 * channels and runs an EPG query, which on a large provider is 40-60 seconds.
 * For all of that time every card's channel line used to read "Not in your
 * playlist" - indistinguishable from a genuine no-match, and how a slow hub gets
 * read as a broken one. The fix is a `matchingDone` flag that words the window as
 * a loading state instead, and the invariants here are what keep it honest: a
 * pass never claims a no-match before it finishes, the card stays pressable
 * throughout, and the flag resets on every pass that re-runs matching.
 *
 * There is no TV in CI, so - like the hub's other contracts - the wiring is read
 * out of the source.
 */
class SportsHubMatchLoadingContractTest {

    private val vm: String by lazy { flat(VM) }
    private val hub: String by lazy { flat(HUB) }
    private val diag: String by lazy { flat(DIAG) }

    @Test
    fun `the hub publishes whether a matching pass has finished`() {
        assertTrue(
            "a StateFlow starts life as not-done",
            vm.contains("private val _matchingDone = MutableStateFlow(false)")
        )
        assertTrue(
            "and it is exposed for the screen to read",
            vm.contains("val matchingDone: StateFlow<Boolean> = _matchingDone.asStateFlow()")
        )
    }

    @Test
    fun `every pass starts by looking again and ends by saying it is done`() {
        val resolve = slice(vm, "private suspend fun resolveMatches(", "private suspend fun cachedGuideIndex(")
        assertTrue(
            "the top of the pass drops the flag, so a refresh or the live tick restarts the loading state",
            resolve.contains("_matchingDone.value = false")
        )
        assertTrue(
            "the ordinary way out finishes the pass",
            resolve.contains("_matches.value = matches")
        )
        // Five, not four: the unchanged-lineup skip is a way out too. It looks
        // like it cannot need the flag (nothing was dropped when it returned
        // early) - but a pass that was CANCELLED after dropping the flag leaves
        // the cards reading "Finding channel…", and the next beat against the
        // same lineup is the skip. Finishing there is what unsticks them. The
        // fifth is the C7 case: a playlist that exists but holds nothing this
        // profile may see. That is an answer about every card ("not in your
        // playlist" is true of what the kid may play), so the pass must not sit
        // on "Finding channel…" over it either.
        assertEquals(
            "every way out finishes it too - the skip, an empty slate, a missing lineup and " +
                "a lineup with nothing visible are answers, not a wait",
            5,
            Regex("_matchingDone\\.value = true").findAll(resolve).count()
        )
    }

    @Test
    fun `the card line says it is still looking, and never claims a no-match early`() {
        val line = slice(hub, "private fun ChannelLine(", "private fun TournamentCard(")
        assertTrue(
            "with matching unfinished the line says it is looking",
            line.contains("!matchingDone -> stringResource(R.string.sports_finding_channel)")
        )
        assertTrue(
            "and only once it is done do the two settled facts appear, the missing lineup first",
            line.contains("lineupMissing -> stringResource(R.string.sports_lineup_not_loaded)") &&
                line.contains("else -> stringResource(R.string.sports_not_in_your_playlist)")
        )
        assertTrue(
            "the loading branch is tested before the no-match ones, or the claim would show first",
            line.indexOf("!matchingDone") < line.indexOf("R.string.sports_not_in_your_playlist")
        )
    }

    @Test
    fun `a card is still one focus stop while matching runs`() {
        val card = slice(hub, "private fun GameCard(", "private fun TeamColumn(")
        assertTrue("the card takes the flag", card.contains("matchingDone: Boolean"))
        assertTrue(
            "and still opens the sheet, so a press during the load has somewhere to go",
            card.contains("onClick = { onOpenDetail(game) }")
        )
        assertFalse(
            "the press is never gated on matching - the loading state does not block interaction",
            card.contains("if (matchingDone)")
        )
    }

    @Test
    fun `the detail sheet shows the same loading state on its watch row`() {
        val sheet = slice(hub, "private fun GameDetailSheet(", "private fun BackupChannelLabel(")
        assertTrue("the sheet is told whether matching is done", sheet.contains("matchingDone: Boolean"))
        assertTrue(
            "and its disabled Watch row reads the same loading label, not the no-match one",
            sheet.contains("SportsDetailRules.watchLabel(false, lineupMissing, matchingDone)")
        )
    }

    @Test
    fun `the screen hands the flag from the hub down to every card`() {
        assertTrue(
            "the screen collects it",
            hub.contains("val matchingDone by viewModel.matchingDone.collectAsStateWithLifecycle()")
        )
        assertTrue(
            "the sheet is told",
            hub.contains("channels = matches[game.id].orEmpty(), lineupMissing = lineupMissing, matchingDone = matchingDone,")
        )
        assertTrue(
            "and the game card is told, through the row that builds them",
            hub.contains("lineupMissing = lineupMissing, matchingDone = matchingDone, onOpenDetail = onOpenDetail,")
        )
    }

    @Test
    fun `a beat over the same slate does not redo the channel lookups`() {
        val resolve = slice(vm, "private suspend fun resolveMatches(", "private suspend fun cachedGuideIndex(")
        assertTrue(
            "the pass is keyed on which cards exist, not on their scores",
            resolve.contains("val matchKey = matchKeyOf(games, events)")
        )
        assertTrue(
            "and the same slate against the same lineup leaves it early, instead of flipping every " +
                "card back to a loading line for the length of an EPG pass",
            resolve.contains("if (matchKey == lastMatchKey &&") &&
                resolve.contains("lastMatchLineupGeneration == lineupGeneration &&") &&
                resolve.contains("lastMatchGuideGeneration == guideAtPassStart")
        )
        assertFalse(
            "including the slate the playlist matches nothing in: requiring a NON-EMPTY map made " +
                "the skip unreachable exactly there, so every beat re-ran the pass and re-blinked " +
                "the loading line on every card (see SportsHubMinorsContractTest)",
            resolve.contains("_matches.value.isNotEmpty()")
        )
        val skip = resolve.indexOf("PerfTrace.record(\"sports.match.skipped\"")
        assertTrue(
            "the skip still finishes the pass: a pass cancelled after dropping the flag is the " +
                "one way the flag can be down with nothing left to raise it",
            skip >= 0 && resolve.indexOf("_matchingDone.value = true", skip) > skip
        )
        // The skip is only safe while the pass has nothing new to read. The
        // memory IS new (a pick written, or a clear that must be noticed), and it
        // is read inside the pass - so ALL THREE writers drop the key and the
        // next beat runs in full.
        val gamePick = slice(vm, "fun rememberChannel(game: SportsGame", "fun rememberTournamentChannel(")
        assertTrue(
            "a remembered game pick is written",
            gamePick.contains("SportsChannelMemory.rememberPick(getApplication(), game, channelId)")
        )
        assertTrue(
            "and it invalidates the skip, so the next beat reads it",
            gamePick.contains("lastMatchKey = null")
        )
        val eventPick = slice(vm, "fun rememberTournamentChannel(", "fun clearChannelMemory(")
        assertTrue(
            "the tournament pick is written",
            eventPick.contains("SportsChannelMemory.rememberTournamentPick(getApplication(), event, channelId)")
        )
        assertTrue(
            "and invalidates the skip too",
            eventPick.contains("lastMatchKey = null")
        )
        // T1 (audit finding 2, 2026-12-01): the third writer to the same memory.
        //
        // Clearing it changes no card id, no lineup generation and no guide
        // generation, so every skip condition stayed true and every 30-second
        // beat returned early with the stale `_matches` map still published - the
        // cards kept playing the remembered channels the viewer had just
        // deleted, until something else happened to break the skip (a game
        // appearing or leaving the slate, a guide import, a profile switch).
        // Before this pin the slice held the clear and nothing else.
        val clearMemory = slice(vm, "fun clearChannelMemory(", "fun refresh(")
        assertTrue(
            "the clear still empties the store",
            clearMemory.contains("SportsChannelMemory.clear(getApplication())")
        )
        assertTrue(
            "and it invalidates the skip like its two siblings, or the clear is invisible " +
                "to the pass and the cards keep playing the picks it just deleted",
            clearMemory.contains("lastMatchKey = null")
        )
    }

    // ── Audit finding 4 (2026-12-01): a failed guide stage must not be filed ──
    //
    // The skip above is only safe while the key it reads describes a pass that
    // ANSWERED. Both halves of the guide stage swallowed their failures into an
    // empty answer - the index build into `emptyMap()`, the EPG query into
    // `emptyList()` - so a transient read (a locked DB, an I/O error mid-FTS)
    // ran to completion on tier 2/3 and filed the slate as matched. Every card
    // that needed the guide then sat on its fallback for the life of the slate,
    // through any number of 30s beats and manual refreshes, because no input to
    // the skip had changed. Only a slate change or a lineup/guide generation
    // change re-opened it.

    /** The `resolveMatches` body, which holds the stages, the flag and the filing. */
    private fun resolvePass(): String =
        slice(vm, "private suspend fun resolveMatches(", "private suspend fun cachedGuideIndex(")

    @Test
    fun `a failed guide stage nulls the match key instead of filing it`() {
        val resolve = resolvePass()
        // F1: the EPG result is BOUND. The bug is exactly the discard.
        assertTrue(
            "the EPG query keeps its Result instead of discarding the throw into an empty list",
            resolve.contains("val epgResult = runCatchingCancellable {") &&
                resolve.contains("epgResult.getOrDefault(emptyList())")
        )
        assertFalse(
            "the bare discard the finding is about is gone",
            resolve.contains("}.getOrDefault(emptyList())")
        )
        // F1: and the flag is fed by BOTH stages - the index build throws before
        // the query branch is ever entered, so it needs its own feed.
        assertTrue(
            "the index build reports its failure to the same flag",
            resolve.contains("val indexResult = cachedGuideIndex(channels)") &&
                resolve.contains("if (indexResult.isFailure) epgFailed = true")
        )
        assertTrue(
            "and so does the query",
            resolve.contains("if (epgResult.isFailure) epgFailed = true")
        )
        assertEquals(
            "nothing else may set it - a cancellation must not read as a failure",
            2,
            Regex("epgFailed = true").findAll(resolve).count()
        )
        assertTrue(
            "the flag is declared once for the pass, before the block that sets it",
            resolve.contains("var epgFailed = false") &&
                resolve.indexOf("var epgFailed = false") < resolve.indexOf("val matches = withContext")
        )
        // F2: the filing itself. A failed pass NULLS the key - skipping the
        // filing alone would leave a previous successful pass's key matching,
        // the skip would fire, and the retry would never run.
        val filing = resolve.substring(resolve.indexOf("_matches.value = matches"))
        assertTrue("the filing is gated on the flag", filing.contains("if (epgFailed) {"))
        assertTrue(
            "a failed pass nulls the key, the escape rememberChannel uses",
            filing.contains("lastMatchKey = null") &&
                filing.indexOf("if (epgFailed) {") < filing.indexOf("lastMatchKey = null")
        )
        // ... and the generation stamps go with it, because a nulled key alone
        // does not reach the pass: the 30s tick only calls resolveMatches on a
        // slate, lineup or guide change, so the same slate would never come back
        // - the retry would wait for the next slate change, which is the field
        // symptom this finding is about.
        assertTrue(
            "a failed pass also clears both generation stamps, so the live tick's own gate re-runs the pass",
            filing.contains("lastMatchLineupGeneration = -1") &&
                filing.contains("lastMatchGuideGeneration = -1")
        )
        assertTrue(
            "and a clean pass still files the key with the generations it ran against",
            filing.contains("lastMatchKey = matchKey") &&
                filing.contains("lastMatchLineupGeneration = lineupGeneration") &&
                filing.contains("lastMatchGuideGeneration = guideAtPassStart")
        )
        // F4: the failure is distinguishable in Copy Diagnostics.
        assertTrue(
            "the failed stage is recorded as a count, so the report can tell it from an empty answer",
            resolve.contains(
                "PerfTrace.recordCount(\"sports.match.epg_failed\", if (epgFailed) 1L else 0L)"
            )
        )
    }

    @Test
    fun `a lineup with no guide URL is still a fileable answer`() {
        val guide = slice(vm, "private suspend fun cachedGuideIndex(", "private suspend fun channelsOrEmpty()")
        assertTrue(
            "the build keeps its Result, so a throw and an empty map stay distinguishable",
            guide.contains("runCatchingCancellable { guideChannelIndex(channels, epgUrls) }") &&
                guide.contains("if (built.isFailure) return built")
        )
        assertFalse(
            "emptiness is never a failure: keying the flag on an empty build would re-run every " +
                "guideless slate every 30 seconds and re-blink the loading line for nothing",
            guide.contains("built.isEmpty()")
        )
        assertTrue(
            "an empty build returns success, so a guideless slate keeps its key and does not re-run every 30s",
            guide.contains("val index = built.getOrDefault(emptyMap())") &&
                guide.contains("return built")
        )
        assertTrue(
            "and the empty build is still not cached, so a guide URL arriving later is picked up",
            guide.contains("if (index.isNotEmpty()) {") &&
                guide.contains("guideIndexCache = index")
        )
        assertTrue(
            "a cache hit is a success: nothing was built, so nothing failed",
            guide.contains("guideIndexCache?.let { return Result.success(it) }")
        )
    }

    @Test
    fun `a cancelled pass still never reaches the filing`() {
        val resolve = resolvePass()
        val guide = slice(vm, "private suspend fun cachedGuideIndex(", "private suspend fun channelsOrEmpty()")
        assertTrue(
            "the EPG stage keeps the cancellation-safe catch",
            resolve.contains("val epgResult = runCatchingCancellable {")
        )
        assertTrue(
            "and so does the index build",
            guide.contains("runCatchingCancellable { guideChannelIndex(channels, epgUrls) }")
        )
        assertFalse(
            "neither stage fell back to a plain runCatching, which would file a cancelled pass as failed-but-done",
            resolve.contains("runCatching {") || guide.contains("runCatching {")
        )
        assertFalse(
            "runCatchingCancellable rethrows the cancellation, so the flag is never the cancellation path",
            resolve.contains("catch (cancellation: CancellationException)")
        )
    }

    @Test
    fun `an index failure alone blocks the filing`() {
        val resolve = resolvePass()
        assertTrue(
            "the index failure is read BEFORE the emptiness branch that skips the query entirely - " +
                "otherwise an index-only failure would leave the flag untouched and still file",
            resolve.indexOf("if (indexResult.isFailure) epgFailed = true") >= 0 &&
                resolve.indexOf("if (indexResult.isFailure) epgFailed = true") <
                resolve.indexOf("val programs = if (guideIndex.isEmpty())")
        )
        assertTrue(
            "and the flag is read by the filing, not only by the diagnostics line",
            resolve.substring(resolve.indexOf("_matches.value = matches")).contains("if (epgFailed) {")
        )
    }

    @Test
    fun `the skip comment states the invariant the filing now keeps`() {
        val resolve = resolvePass()
        assertTrue(
            "the comment says only a pass whose guide stage succeeded files the key",
            resolve.contains("the key is filed only") &&
                resolve.contains("by a pass whose guide stage succeeded")
        )
        assertTrue(
            "and that a failed stage nulls it, which is what re-opens the pass",
            resolve.contains("guide stage FAILED nulls it instead")
        )
        assertFalse(
            "the old claim is gone: a swallowed failure DID reach the filing",
            resolve.contains("at the end of a pass that ran to completion")
        )
        assertTrue(
            "the cancelled half stays, because a cancellation really does rethrow out of the pass",
            resolve.contains("cancellation rethrows out of the pass")
        )
    }

    @Test
    fun `copy diagnostics can tell a failed guide stage from an empty one`() {
        assertTrue(
            "the report line notes the failure instead of showing the same 0 programs" +
                " an unmatched slate shows",
            diag.contains("count(\"sports.match.epg_failed\") > 0")
        )
        assertTrue(
            "in words, so the next field capture needs no decoder ring",
            diag.contains("EPG FAILED")
        )
    }

    // ── Audit finding 10 (2026-12-01): the key covers what is matched on ──
    //
    // The pass is skipped while the key, the lineup and the guide generation are
    // unchanged, and the key was ids only. Broadcast names are a channel-lookup
    // input - tier 2, the broadcast-agreement grouping and the fill-in all read
    // them - so a game ESPN names late, or flexes to another network, kept its
    // stale answer through every live tick: the tick's gate fired on the changed
    // section, and the skip then threw the pass away.

    /** The `matchKeyOf` body, which decides what a re-match is about. */
    private fun matchKeyBody(): String = slice(vm, "private fun matchKeyOf(", "init {")

    @Test
    fun `the match key covers the broadcast names, not just the ids`() {
        val key = matchKeyBody()
        val hash = key.indexOf("append('#')")
        assertTrue("the key is still one comparable string, split by the separator", hash > 0)
        assertTrue(
            "the games side carries the networks with the ids",
            key.substring(0, hash).contains("broadcastNames")
        )
        assertTrue(
            "and so does the events side - golf and F1 are matched on the same rule",
            key.substring(hash).contains("broadcastNames")
        )
    }

    @Test
    fun `the match key still excludes scores and game states`() {
        // Pinned as an exclusion, not just currently true: the cards read these
        // from the sections, so re-running 200 EPG queries for a moving score
        // would blink every card for nothing.
        val key = matchKeyBody()
        assertFalse("no score in the key", key.contains(".score"))
        assertFalse("no status line in the key", key.contains("statusDetail"))
        assertFalse("no state word in the key", key.contains(".state"))
    }

    @Test
    fun `an order-only flip of the broadcast names does not re-match`() {
        assertTrue(
            "the names are joined in a canonical order, so the feed's own order is not a " +
                "lookup input and an order-only flip does not pay for a pass",
            matchKeyBody().contains("broadcastNames.sorted().joinToString(\"|\")")
        )
    }

    @Test
    fun `a broadcast change re-matches through the existing tick gate`() {
        // The gate already fires: `LeagueSection` is a data class holding the
        // games, so a broadcast change makes the sections differ. What was broken
        // was the skip behind it, never the gate.
        assertTrue(
            "the tick re-runs the pass when the sections changed",
            vm.contains("if (sectionsChanged ||") && vm.contains("resolveMatches(updated)")
        )
    }

    @Test
    fun `the skip still has its three terms and no more`() {
        val resolve = resolvePass()
        val start = resolve.indexOf("if (matchKey == lastMatchKey &&")
        assertTrue("the skip still compares the key first", start >= 0)
        val condition = resolve.substring(start, resolve.indexOf(") {", start))
        assertEquals(
            "the key, the lineup and the guide - widening the key added no fourth term",
            3,
            Regex("==").findAll(condition).count()
        )
    }

    private fun slice(source: String, startMarker: String, endMarker: String): String {
        val start = source.indexOf(startMarker)
        assertTrue("$startMarker is missing", start >= 0)
        val end = source.indexOf(endMarker, start)
        assertTrue("$endMarker must follow $startMarker", end > start)
        return source.substring(start, end)
    }

    private fun flat(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText().replace(Regex("\\s+"), " ")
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
        const val VM = "com/kennyb1201/kbstream/ui/sports/SportsHubViewModel.kt"
        const val HUB = "com/kennyb1201/kbstream/ui/sports/SportsHubScreen.kt"
        const val DIAG = "com/kennyb1201/kbstream/data/reporting/Diagnostics.kt"
    }
}
