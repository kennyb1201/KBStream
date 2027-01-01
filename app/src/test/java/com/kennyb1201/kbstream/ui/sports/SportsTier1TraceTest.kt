package com.kennyb1201.kbstream.ui.sports

import com.kennyb1201.kbstream.data.iptv.EpgTermLookup
import com.kennyb1201.kbstream.data.iptv.IptvChannel
import com.kennyb1201.kbstream.data.iptv.db.EpgProgramRow
import com.kennyb1201.kbstream.data.iptv.likeTermsQuery
import com.kennyb1201.kbstream.data.sports.GameState
import com.kennyb1201.kbstream.data.sports.MatcherProgram
import com.kennyb1201.kbstream.data.sports.SportsChannelMatcher
import com.kennyb1201.kbstream.data.sports.SportsGame
import com.kennyb1201.kbstream.data.sports.SportsTeam
import com.kennyb1201.kbstream.data.sports.SportsTier1Ledger
import com.kennyb1201.kbstream.data.sports.SportsTier1Trace
import com.kennyb1201.kbstream.data.sports.TIER1_GATE_GUIDE_INDEX
import com.kennyb1201.kbstream.data.sports.TIER1_UNASKED_CEILING
import com.kennyb1201.kbstream.data.sports.TIER1_UNASKED_TERMS
import com.kennyb1201.kbstream.data.sports.TournamentEvent
import com.kennyb1201.kbstream.data.sports.TeamVariants
import com.kennyb1201.kbstream.data.sports.TIER1_GATE_CHANNEL_BY_ID
import com.kennyb1201.kbstream.data.sports.TIER1_GATE_NONE_GRADE
import com.kennyb1201.kbstream.data.sports.Tier1Drop
import com.kennyb1201.kbstream.data.sports.Tier1GameTrace
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tier-1 trace, the `LIKE` fallback behind it, and the report that carries
 * them.
 *
 * The field case this exists for (Kenny, 2026-10-29): Lightning vs Jets, and the
 * hub listed three ESPN+ feeds while the guide's own STRONG row for the working
 * TSN feed - "NHL Hockey - Winnipeg Jets at Tampa Bay Lightning" - was never
 * listed. Every gate between that row and the card drops it silently, so the
 * first attempt at an explanation was a theory (a weak-name grading rule) that
 * the row itself refuted. The contracts below pin the two things that make the
 * next miss explainable instead of arguable:
 *
 *  1. the grades the case turned on (both teams STRONG, a city alone WEAK),
 *  2. a ledger and a log line that NAME the gate that dropped a row, and a
 *     second search stage for the branch where the index answered nothing.
 *
 * There is no TV and no guide in CI, so the diagnostics wiring is read out of
 * the source, the way the hub's other contracts are.
 */
class SportsTier1TraceTest {

    private val puckDrop = 1_700_000_000_000L
    private val minute = 60_000L

    // ── The grades the field case turned on ───────────────────────────

    @Test
    fun `the row the photo showed grades STRONG, in either team order`() {
        val jetsFirst = tier1For(title = "NHL Hockey - Winnipeg Jets at Tampa Bay Lightning")
        assertEquals("both teams by name is the STRONG grade the field row earned", 1, jetsFirst.strong)
        assertEquals(0, jetsFirst.weak)
        assertEquals(0, jetsFirst.near)
        assertEquals(
            "and the feed it airs on is attributed to the guide's title",
            listOf("TSN3" to "guide-title"),
            jetsFirst.listed
        )

        val lightningFirst = tier1For(
            title = "NHL Hockey - Tampa Bay Lightning at Winnipeg Jets",
            away = lightning(),
            home = jets(),
        )
        assertEquals("the row names both sides whatever order the feed writes them in", 1, lightningFirst.strong)
    }

    @Test
    fun `a city-only title stays WEAK, which is the distinction the miss turned on`() {
        val trace = tier1For(title = "NHL Hockey - Winnipeg at Tampa Bay")
        assertEquals(
            "a city alone is not the game's name: the matcher grades it WEAK and keeps it behind real hits",
            1,
            trace.weak
        )
        assertEquals(0, trace.strong)
        assertEquals(
            "and a card playing it is labelled with that weaker grade, not as a title hit",
            listOf("TSN3" to "guide-weak"),
            trace.listed
        )
    }

    @Test
    fun `a row that names one side is recorded as a near miss, not silently dropped`() {
        val trace = tier1For(title = "NHL Hockey - Jets")
        assertEquals("one side named is NONE for matching purposes, and counted as the near miss it is", 1, trace.near)
        assertEquals(
            "and the row is named in the trace, with the grade as the gate: it is the shape a viewer expects to have matched",
            listOf(Tier1Drop(TIER1_GATE_NONE_GRADE, "tsn3", "NHL Hockey - Jets")),
            trace.drops
        )
    }

    @Test
    fun `a row whose channel is not in the playlist is a named drop`() {
        val trace = tier1For(
            title = "NHL Hockey - Winnipeg Jets at Tampa Bay Lightning",
            playlistChannel = null,
            programChannelId = "g-tsn",
        )
        assertEquals(
            "the guide has the row and the pass cannot resolve it - the gate that has to be visible",
            listOf(
                Tier1Drop(
                    TIER1_GATE_CHANNEL_BY_ID,
                    "g-tsn",
                    "NHL Hockey - Winnipeg Jets at Tampa Bay Lightning",
                )
            ),
            trace.drops
        )
        assertEquals("nothing is listed for a card with no resolvable feed", emptyList<String>(), trace.listed.map { it.first })
    }

    @Test
    fun `the tier that produced each listed feed is named`() {
        // A broadcast-name feed and a matchup-named feed, neither of which has a
        // guide row: exactly the ESPN+ style hits the field case listed beside
        // the one that was missing.
        val network = channel("espn", "ESPN")
        val matchup = channel("lp", "Jets @ Lightning")
        val fixture = game(broadcasts = listOf("ESPN"))
        val trace = SportsChannelMatcher.traceTier1(
            game = fixture,
            programs = emptyList(),
            channelById = mapOf(network.id to network, matchup.id to matchup),
            variants = variants(fixture),
            channelIndex = SportsChannelMatcher.ChannelIndex.of(listOf(network, matchup)),
            listed = listOf(network, matchup),
        )
        assertEquals("no guide rows at all means no grades", 0, trace.strong + trace.weak + trace.near)
        assertEquals(
            "the named network is attributed to the broadcast list, the matchup name to the channel",
            listOf("ESPN" to "network", "Jets @ Lightning" to "name-matchup"),
            trace.listed
        )
    }

    // ── The ledger ────────────────────────────────────────────────────

    @Test
    fun `the ledger reports exact totals and caps the detail, newest first`() {
        val ledger = SportsTier1Ledger()
        repeat(SportsTier1Ledger.MAX_LINES + 4) { index ->
            ledger.matchup(
                label = "matchup-$index",
                terms = listOf("a", "b"),
                rows = 2,
                kept = 1,
                fallback = index == 0,
                drops = listOf(Tier1Drop("GUIDE_INDEX", "ch-$index", "title-$index")),
            )
        }
        val block = ledger.render()
        assertTrue("the header is the block's first line", block.startsWith("sports tier1: matchups=14"))
        assertTrue("totals are exact, not capped", block.contains("rows=28") && block.contains("kept=14"))
        assertTrue("dropped counts every gate", block.contains("dropped=14"))
        assertTrue("and the fallback stage is counted", block.contains("fallback=1"))
        assertTrue(
            "the newest matchup is the first detail line, because a capture is about the game just missed",
            block.indexOf("matchup-13") in 0 until block.indexOf("matchup-12")
        )
        assertTrue("and the oldest are the ones left out", !block.contains("matchup-0 "))
        assertTrue(
            "a dropped row names its gate, its channel and its title",
            // ch=ch-13: the fixture's channel id IS "ch-13", and the line names
            // the row's own channel verbatim (a guide id, as the field rows are).
            // The old expectation said "ch=13", which the renderer never printed,
            // so this assertion failed every release build from v0.9.107 on.
            block.contains("drop GUIDE_INDEX ch=ch-13 \"title-13\"")
        )
    }

    @Test
    fun `a game's trace is rendered with its grades and its listed feeds`() {
        val ledger = SportsTier1Ledger()
        ledger.game(
            "Jets @ Lightning",
            Tier1GameTrace(
                strong = 2,
                weak = 1,
                near = 3,
                drops = emptyList(),
                listed = listOf("TSN3" to "guide-title", "ESPN+3" to "network"),
            )
        )
        val block = ledger.render()
        assertTrue(block.contains("game Jets @ Lightning strong=2 weak=1 near=3"))
        assertTrue(block.contains("TSN3=guide-title"))
        assertTrue(block.contains("ESPN+3=network"))
    }

    @Test
    fun `the game line names the broadcast names and the rows the sheet left out`() {
        // Kenny, 2026-11-03: four kids channels filled a Red Wings @ Lightning
        // sheet, and a capture could neither name the broadcast name that resolved
        // them nor show that stronger guide rows existed. Both are printed now:
        // every graded channel the card does NOT list, best grade first and
        // nearest kick-off first inside a grade, capped at four.
        val network = channel("espn", "ESPN")
        val titleRow = channel("tsn3", "TSN3")
        val descriptionRow = channel("alt", "Altitude Sports")
        val weakNear = channel("local1", "Local One")
        val weakNext = channel("local2", "Local Two")
        val weakCapped = channel("local3", "Local Three")
        val fixture = game(broadcasts = listOf("ESPN", "DSN"))
        val byId = listOf(network, titleRow, descriptionRow, weakNear, weakNext, weakCapped)
            .associateBy { it.id }

        val trace = SportsChannelMatcher.traceTier1(
            game = fixture,
            programs = listOf(
                program("NHL Hockey - Winnipeg Jets at Tampa Bay Lightning", "tsn3"),
                program(
                    "NHL Hockey",
                    "alt",
                    description = "The Winnipeg Jets visit the Tampa Bay Lightning.",
                    startMs = puckDrop + 5 * minute,
                ),
                program("NHL Hockey - Winnipeg at Tampa Bay", "local1"),
                program("NHL Hockey - Winnipeg at Tampa Bay", "local2", startMs = puckDrop + 20 * minute),
                program("NHL Hockey - Winnipeg at Tampa Bay", "local3", startMs = puckDrop + 40 * minute),
            ),
            channelById = byId,
            variants = variants(fixture),
            channelIndex = SportsChannelMatcher.ChannelIndex.of(byId.values.toList()),
            listed = listOf(network),
        )

        assertEquals(listOf("ESPN", "DSN"), trace.broadcasts)
        assertEquals(
            "the four best displaced rows, in guideFeeds' own order",
            listOf(
                "TSN3" to "guide-title",
                "Altitude Sports" to "guide-description",
                "Local One" to "guide-weak",
                "Local Two" to "guide-weak",
            ),
            trace.lost
        )

        val ledger = SportsTier1Ledger()
        ledger.game("Jets @ Lightning", trace)
        val block = ledger.render()
        assertTrue(
            "the line carries both fields after the listed feeds",
            block.contains(
                "ESPN=network broadcasts=ESPN|DSN lost=TSN3:guide-title " +
                    "Altitude Sports:guide-description Local One:guide-weak Local Two:guide-weak"
            )
        )
    }

    @Test
    fun `a card with nothing displaced and no broadcast names says so`() {
        val ledger = SportsTier1Ledger()
        ledger.game(
            "Jets @ Lightning",
            Tier1GameTrace(
                strong = 0,
                weak = 0,
                near = 0,
                drops = emptyList(),
                listed = listOf("TSN3" to "guide-title"),
            )
        )
        assertTrue(ledger.render().contains("TSN3=guide-title broadcasts=none lost=none"))
    }

    @Test
    fun `a game trace is not read until the block is rendered`() {
        val ledger = SportsTier1Ledger()
        var reads = 0
        ledger.game("Jets @ Lightning") {
            reads++
            Tier1GameTrace(
                strong = 1,
                weak = 0,
                near = 0,
                drops = emptyList(),
                listed = listOf("TSN3" to "guide-title"),
            )
        }
        assertEquals("matching itself must not pay for diagnostics", 0, reads)
        assertTrue(ledger.render().contains("game Jets @ Lightning strong=1"))
        assertEquals("the block reads the trace exactly once", 1, reads)
    }

    // ── Tournaments and the unasked tail (audit finding 18, 2026-12-01) ──
    //
    // A golf/F1 card reading "Not in your playlist" while Golf Channel carried
    // it left NOTHING in the capture: the tournament lookup took no ledger, the
    // events loop traced no card, and a matchup the 200-lookup ceiling never
    // reached was indistinguishable from a slate the guide had no rows for.

    @Test
    fun `a tournament lookup that drops its only row leaves a named matchup line`() {
        val ledger = SportsTier1Ledger()
        val drop = Tier1Drop(TIER1_GATE_GUIDE_INDEX, "golf-guide-id", "The Players Championship - Round 3")
        ledger.matchup(
            label = "The Players Championship",
            terms = listOf("the", "players", "championship"),
            rows = 1,
            kept = 0,
            fallback = false,
            drops = listOf(drop),
        )
        val block = ledger.render()

        assertTrue(
            "the event has its own matchup line - the lookup used to record none at all",
            block.contains("matchup The Players Championship terms=the|players|championship rows=1 kept=0")
        )
        assertTrue(
            "and the row it could not resolve names its gate, channel and title",
            block.contains("drop GUIDE_INDEX ch=golf-guide-id \"The Players Championship - Round 3\"")
        )
    }

    @Test
    fun `a tournament card is traced with grades, listed feeds and displaced evidence`() {
        val trace = golfTrace(
            programs = listOf(
                // The card's own listed feed, graded STRONG by its title.
                program("The Players Championship - Round 3", "golf2"),
                // A generic title, the event named only in the synopsis: WEAK.
                program("Golf Today", "alt", description = "Live from The Players Championship."),
                // Part of the name, never the whole of it: the near miss.
                program("The Players", "golf3"),
            )
        )

        assertEquals("a title carrying the whole event name grades STRONG", 1, trace.strong)
        assertEquals("a description-only hit is WEAK", 1, trace.weak)
        assertEquals("a title carrying part of the name is the near miss", 1, trace.near)
        assertEquals(
            "the card's own network is named with the tier that produced it",
            listOf("Golf Channel" to "network", "Golf Extra" to "guide-title"),
            trace.listed
        )
        assertEquals(listOf("Golf Channel"), trace.broadcasts)
        assertEquals(
            "and a graded feed the card did not list is the displaced evidence",
            listOf("Golf Alt" to "guide-description"),
            trace.lost
        )

        val ledger = SportsTier1Ledger()
        ledger.event("The Players Championship", trace)
        val block = ledger.render()
        assertTrue(
            "the event line reads like a game line, with the kind that says so",
            block.contains("event The Players Championship strong=1 weak=1 near=1")
        )
        assertTrue(block.contains("Golf Extra=guide-title"))
        assertTrue(block.contains("broadcasts=Golf Channel lost=Golf Alt:guide-description"))
    }

    @Test
    fun `a tournament row whose channel is not in the playlist is a named drop`() {
        val trace = golfTrace(
            programs = listOf(program("The Players Championship", "golf-guide")),
            channelId = "golf-guide",
            inPlaylist = false,
        )

        assertEquals(
            "the gate the game path names, for a tournament's row too",
            listOf(Tier1Drop(TIER1_GATE_CHANNEL_BY_ID, "golf-guide", "The Players Championship")),
            trace.drops
        )
        assertEquals(
            "and the card's own feeds are still listed, with no guide grade to attribute",
            listOf("network", "other"),
            trace.listed.map { it.second }
        )
    }

    @Test
    fun `an event trace is not read until the block is rendered, and is read once`() {
        val ledger = SportsTier1Ledger()
        var reads = 0
        ledger.event("The Players Championship") {
            reads++
            Tier1GameTrace(
                strong = 1,
                weak = 0,
                near = 0,
                drops = emptyList(),
                listed = listOf("Golf Channel" to "guide-title"),
            )
        }
        assertEquals("matching must not pay for diagnostics", 0, reads)
        assertTrue(ledger.render().contains("event The Players Championship strong=1"))
        assertEquals("the block reads the trace exactly once", 1, reads)
    }

    @Test
    fun `a matchup the pass never asked is counted and named`() {
        val ledger = SportsTier1Ledger()
        ledger.notAsked("Jets @ Lightning", TIER1_UNASKED_CEILING)
        ledger.notAsked("The Players Championship", TIER1_UNASKED_TERMS)
        val block = ledger.render()

        assertTrue("the header counts what was never asked", block.contains("unasked=2"))
        assertTrue(
            "newest first, each with its reason",
            block.indexOf("unasked The Players Championship reason=terms") in 0 until
                block.indexOf("unasked Jets @ Lightning reason=ceiling")
        )
        assertTrue(
            "and it is not a matchup line - nothing was asked, so there are no rows to report",
            !block.contains("matchup Jets @ Lightning")
        )
    }

    @Test
    fun `the unasked tail is capped, newest first, while its total stays exact`() {
        val ledger = SportsTier1Ledger()
        repeat(SportsTier1Ledger.MAX_LINES + 3) { index ->
            ledger.notAsked("game-$index", TIER1_UNASKED_CEILING)
        }
        val block = ledger.render()

        assertTrue("exact, uncapped total", block.contains("unasked=13"))
        assertTrue(
            "the newest is the first detail line",
            block.indexOf("game-12") in 0 until block.indexOf("game-11")
        )
        assertTrue("and the oldest are left out", !block.contains("unasked game-0 "))
    }

    @Test
    fun `the totals keep games, events and unasked apart`() {
        val ledger = SportsTier1Ledger()
        ledger.matchup("Jets @ Lightning", listOf("jets", "lightning"), 2, 1, false, emptyList())
        ledger.matchup("The Players Championship", listOf("the", "players"), 1, 1, false, emptyList())
        ledger.game("Jets @ Lightning", trace(strong = 1))
        ledger.event("The Players Championship", trace(strong = 1))
        ledger.notAsked("Sun @ Mercury", TIER1_UNASKED_CEILING)
        val header = ledger.render().lineSequence().first()

        assertTrue(
            "matchups counts both kinds of question, games and events only their own lines",
            header.startsWith("sports tier1: matchups=2 games=1 events=1 unasked=1 rows=3 kept=2")
        )
        assertTrue("and a game line still says game", ledger.render().contains("  · game Jets @ Lightning"))
        assertTrue(
            "while the event line is its own kind",
            ledger.render().contains("  · event The Players Championship")
        )
    }

    @Test
    fun `a deferred pass block is built once, on first read`() {
        SportsTier1Trace.clear()
        var builds = 0
        SportsTier1Trace.record {
            builds++
            "sports tier1: matchups=0 games=0"
        }
        assertEquals("recording a pass must not build diagnostics", 0, builds)
        assertEquals("sports tier1: matchups=0 games=0", SportsTier1Trace.block())
        assertEquals("the cached answer is not rebuilt", 1, builds)
        assertEquals("sports tier1: matchups=0 games=0", SportsTier1Trace.block())
        assertEquals(1, builds)
    }

    @Test
    fun `the last pass's block is what diagnostics reads`() {
        SportsTier1Trace.clear()
        assertNull("a process that has not matched yet has no block", SportsTier1Trace.block())
        SportsTier1Trace.record("sports tier1: matchups=0 games=0")
        assertEquals("sports tier1: matchups=0 games=0", SportsTier1Trace.block())
        SportsTier1Trace.record("sports tier1: matchups=1 games=1")
        assertEquals(
            "recording a pass replaces the previous one - the ledger promises the last pass only",
            "sports tier1: matchups=1 games=1",
            SportsTier1Trace.block()
        )
        SportsTier1Trace.clear()
    }

    // ── The LIKE fallback ─────────────────────────────────────────────

    @Test
    fun `the scan runs only when the index answered nothing`() = runBlocking {
        var scans = 0
        val served = EpgTermLookup(
            indexed = { _, _ -> listOf(row("c1", "NHL Hockey - Winnipeg Jets at Tampa Bay Lightning")) },
            like = { _, _ -> scans++; emptyList() },
        )
        val hit = served.rows(listOf("jets", "lightning"), 60)
        assertEquals("a matchup the index served keeps its rows", 1, hit.rows.size)
        assertFalse("and pays nothing for a scan", hit.fallback)
        assertEquals("no LIKE query is issued at all", 0, scans)

        var scanned: List<String>? = null
        val missed = EpgTermLookup(
            indexed = { _, _ -> emptyList() },
            like = { terms, limit -> scans++; scanned = terms; listOf(row("c2", "NHL Hockey - Winnipeg Jets at Tampa Bay Lightning")) },
        )
        val fallback = missed.rows(listOf("jets", "lightning"), 60)
        assertEquals("the empty answer is retried", 1, fallback.rows.size)
        assertTrue("and the stage that answered is reported", fallback.fallback)
        assertEquals("with the same terms the index was asked", listOf("jets", "lightning"), scanned)
    }

    @Test
    fun `the scan is bounded per pass, and never runs for a single team`() = runBlocking {
        var scans = 0
        val lookup = EpgTermLookup(
            indexed = { _, _ -> emptyList() },
            like = { _, _ -> scans++; emptyList() },
            maxFallbacks = 1,
        )
        repeat(3) { lookup.rows(listOf("jets", "lightning"), 60) }
        assertEquals("one scan a pass, however many matchups come back empty", 1, scans)
        assertEquals(0, lookup.fallbacksRemaining)

        val single = EpgTermLookup(
            indexed = { _, _ -> scans++; emptyList() },
            like = { _, _ -> scans++; emptyList() },
        )
        single.rows(listOf("jets"), 60)
        assertEquals("one team is not a matchup question: neither stage runs", 1, scans)

        lookup.resetBudget()
        assertEquals("a new pass gets its budget back", 1, lookup.fallbacksRemaining)
    }

    @Test
    fun `the LIKE statement asks for every term in the title only`() {
        val query = likeTermsQuery(listOf("jets", "lightning"), fromMillis = 1_000L, limit = 60)
        assertTrue("a single-term query is not a matchup question", likeTermsQuery(listOf("jets"), 1_000L, 60) == null)
        val prepared = query!!
        assertEquals(
            "one title test per term, ANDed, so a row must name both sides in the title",
            2,
            Regex("""p\.title LIKE \? ESCAPE '\\'""")
                .findAll(prepared.sql).count()
        )
        assertFalse(
            "Batch A1: the description is excluded from the fallback scan",
            prepared.sql.contains("p.description LIKE")
        )
        assertTrue("only programs that have not finished", prepared.sql.contains("p.endUtcMillis > ?"))
        assertTrue("soonest first, and limited, exactly as the indexed stage is", prepared.sql.contains("ORDER BY p.startUtcMillis ASC") && prepared.sql.contains("LIMIT ?"))
        assertTrue(
            "the bind arguments are the clock, then one title pattern per term, then the limit",
            prepared.args.toList() == listOf<Any?>(1_000L, "%jets%", "%lightning%", 60)
        )
    }

    // ── Wiring (read out of the source, as the hub's contracts do) ─────

    @Test
    fun `the hub traces every card and publishes the ledger`() {
        val viewModel = flat(VIEW_MODEL)
        assertTrue(
            "the pass owns one ledger, and the lookup's scan budget starts with it",
            viewModel.contains("val tier1 = SportsTier1Ledger()") && viewModel.contains("tier1Lookup.resetBudget()")
        )
        assertTrue(
            "every game is traced, matched or not - a miss is what the trace is for",
            viewModel.contains("tier1.game(") && viewModel.contains("SportsChannelMatcher.traceTier1(") &&
                viewModel.contains("tier1.game(gameTraceLabel(game)) {")
        )
        assertTrue(
            "the guide-index gate names what it dropped instead of returning silently",
            viewModel.contains("Tier1Drop(TIER1_GATE_GUIDE_INDEX, row.channelId, row.title)")
        )
        assertTrue(
            "and the finished pass is what the report reads",
            viewModel.contains("SportsTier1Trace.record { tier1.render() }")
        )
        assertTrue(
            "the per-matchup lookup goes through the staged lookup, not the index alone",
            viewModel.contains("tier1Lookup.rowsStaged(lookupQuestions, EPG_SEARCH_LIMIT)")
        )
        assertTrue(
            "and failed staged batches return no rows instead of aborting the pass",
            viewModel.contains("return epgResult.getOrDefault(emptyList())")
        )
    }

    @Test
    fun `the tournament lookup and the unasked returns are wired`() {
        val viewModel = flat(VIEW_MODEL)
        assertTrue(
            "the staged plan reserves an event question, and the canonical pass records its ledger row",
            viewModel.contains("kind = EpgQuestionKind.TOURNAMENT") &&
                viewModel.contains("byEventKey[key] = question") &&
                viewModel.contains("ledger.matchup( label = event.name,")
        )
        assertTrue(
            "and its guide-index gate names the row it dropped, as the games path does",
            viewModel.contains("drops += Tier1Drop(TIER1_GATE_GUIDE_INDEX, row.channelId, row.title)")
        )
        assertTrue(
            "every tournament card is traced, lazily, with the event trace",
            viewModel.contains("tier1.event(event.name) {") &&
                viewModel.contains(
                    "SportsChannelMatcher.traceTier1( event, programs, channelById, channelIndex, matchedFeeds,"
                )
        )
        assertTrue(
            "and both early returns record WHY a matchup was never asked",
            viewModel.contains("ledger.notAsked(gameTraceLabel(game), TIER1_UNASKED_TERMS)") &&
                viewModel.contains("ledger.notAsked(gameTraceLabel(game), TIER1_UNASKED_CEILING)") &&
                viewModel.contains("ledger.notAsked(event.name, TIER1_UNASKED_TERMS)") &&
                viewModel.contains("ledger.notAsked(event.name, TIER1_UNASKED_CEILING)")
        )
    }

    @Test
    fun `the report carries the block`() {
        val diagnostics = flat(DIAGNOSTICS)
        assertTrue(
            "COPY DIAGNOSTICS includes the ledger's block",
            diagnostics.contains("SportsTier1Trace.block()?.lines()?.forEach")
        )
        val ledger = flat(LEDGER)
        assertTrue(
            "and the drop log line names the gate, the channel and the title, so live logcat is as decisive as the report",
            ledger.contains("Log.d(TAG") && ledger.contains(": channel=") && ledger.contains("title=")
        )
    }

    // ── Fixtures ──────────────────────────────────────────────────────

    private fun channel(id: String, name: String) = IptvChannel(
        id = id,
        name = name,
        displayName = name,
        streamUrl = "http://playlist.test/$id",
        groupTitle = null,
        logoUrl = null,
        tvgId = null,
        tvgName = null,
        tvgChno = null,
        catchup = null,
        catchupDays = null,
        catchupSource = null,
        providerChannelId = null,
    )

    private fun team(abbreviation: String, name: String, shortName: String, home: Boolean) = SportsTeam(
        abbreviation = abbreviation,
        displayName = name,
        logoUrl = null,
        score = null,
        isHome = home,
        record = null,
        shortName = shortName,
        league = "hockey/nhl",
    )

    private fun jets() = team("WPG", "Winnipeg Jets", "Jets", home = false)

    private fun lightning() = team("TB", "Tampa Bay Lightning", "Lightning", home = true)

    private fun trace(strong: Int) = Tier1GameTrace(
        strong = strong,
        weak = 0,
        near = 0,
        drops = emptyList(),
        listed = emptyList(),
    )

    private fun golfEvent() = TournamentEvent(
        id = "golf-1",
        league = "golf/pga",
        name = "The Players Championship",
        dateMs = puckDrop,
        state = GameState.UPCOMING,
        statusDetail = "Round 3",
        leaders = emptyList(),
        broadcastNames = listOf("Golf Channel"),
    )

    /**
     * A tournament card's trace: the card lists Golf Channel (its broadcast) and
     * Golf Extra (the guide's title row), with Golf Alt's description row graded
     * but not listed.
     */
    private fun golfTrace(
        programs: List<MatcherProgram>,
        channelId: String = "golf",
        inPlaylist: Boolean = true,
    ): Tier1GameTrace {
        val golf = channel("golf", "Golf Channel")
        val extra = channel("golf2", "Golf Extra")
        val alt = channel("alt", "Golf Alt")
        val all = listOf(golf, extra, alt).associateBy { it.id }
        val byId = if (inPlaylist) all else all - channelId
        return SportsChannelMatcher.traceTier1(
            event = golfEvent(),
            programs = programs,
            channelById = byId,
            channelIndex = SportsChannelMatcher.ChannelIndex.of(byId.values.toList()),
            listed = listOf(golf, extra),
        )
    }

    private fun game(
        away: SportsTeam = jets(),
        home: SportsTeam = lightning(),
        broadcasts: List<String> = listOf("ESPN"),
    ) = SportsGame(
        id = "401",
        league = "hockey/nhl",
        name = "${away.displayName} at ${home.displayName}",
        dateMs = puckDrop,
        state = GameState.UPCOMING,
        statusDetail = "7:00 PM ET",
        away = away,
        home = home,
        broadcastNames = broadcasts,
    )

    private fun variants(game: SportsGame) = TeamVariants(
        away = SportsChannelMatcher.strongVariants(game.away),
        home = SportsChannelMatcher.strongVariants(game.home),
    )

    private fun program(
        title: String,
        channelId: String = "tsn3",
        description: String? = null,
        startMs: Long = puckDrop,
    ) = MatcherProgram(
        channelId = channelId,
        title = title,
        startMs = startMs,
        endMs = startMs + 150 * minute,
        description = description,
    )

    /** The trace for the field row, with the TSN feed in (or out of) the playlist. */
    private fun tier1For(
        title: String,
        playlistChannel: IptvChannel? = channel("tsn3", "TSN3"),
        programChannelId: String = "tsn3",
        away: SportsTeam = jets(),
        home: SportsTeam = lightning(),
    ): Tier1GameTrace {
        val fixture = game(away = away, home = home)
        val byId = playlistChannel?.let { mapOf(it.id to it) }.orEmpty()
        return SportsChannelMatcher.traceTier1(
            game = fixture,
            programs = listOf(program(title, channelId = programChannelId)),
            channelById = byId,
            variants = variants(fixture),
            channelIndex = SportsChannelMatcher.ChannelIndex.of(byId.values.toList()),
            listed = byId.values.toList(),
        )
    }

    private fun row(channelId: String, title: String) = EpgProgramRow(
        channelId = channelId,
        title = title,
        description = null,
        category = null,
        startUtcMillis = puckDrop,
        endUtcMillis = puckDrop + 150 * minute,
    )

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
        const val VIEW_MODEL = "com/kennyb1201/kbstream/ui/sports/SportsHubViewModel.kt"
        const val DIAGNOSTICS = "com/kennyb1201/kbstream/data/reporting/Diagnostics.kt"
        const val LEDGER = "com/kennyb1201/kbstream/data/sports/SportsTier1Trace.kt"
    }
}
