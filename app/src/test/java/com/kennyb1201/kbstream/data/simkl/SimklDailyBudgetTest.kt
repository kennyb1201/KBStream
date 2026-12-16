package com.kennyb1201.kbstream.data.simkl

import java.time.Instant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The Simkl daily budget, on the object itself (spec 2026-12-01, F1).
 *
 * No Android types and a replaceable clock, the `TraktRateGuard` shape, so the
 * arithmetic that decides whether a leg may spend - and how large the envelope
 * is after a 429 - is pinned by a test rather than read off source text. The
 * source pins (interceptor order, gate call sites) live in
 * `SimklDailyBudgetContractTest`.
 *
 * Every test names the field behaviour it stands for: a wrong number here is a
 * leg that either burns a spent quota or holds a rail back for no reason, and
 * neither is visible until it is too late in the day to matter.
 */
class SimklDailyBudgetTest {

    private var nowMs: Long = DAY_1_NOON
    private lateinit var store: MemoryBudgetStore

    @Before
    fun setUp() {
        store = MemoryBudgetStore()
        nowMs = DAY_1_NOON
        SimklDailyBudget.resetForTest()
        SimklDailyBudget.install(store, clock = { nowMs })
    }

    @After
    fun tearDown() {
        SimklDailyBudget.resetForTest()
    }

    // ── Constants ──────────────────────────────────────────────────────

    @Test
    fun `the three numbers are ordered read-under-total-under-envelope`() {
        assertEquals(500, SimklDailyBudget.ENVELOPE_REQUESTS)
        assertEquals(400, SimklDailyBudget.READ_BUDGET)
        assertEquals(480, SimklDailyBudget.TOTAL_CEILING)
        assertTrue(
            "a ceiling at or above the envelope leaves a 429 to be the thing that stops us",
            SimklDailyBudget.READ_BUDGET < SimklDailyBudget.TOTAL_CEILING &&
                SimklDailyBudget.TOTAL_CEILING < SimklDailyBudget.ENVELOPE_REQUESTS
        )
    }

    @Test
    fun `the soft thresholds are the spec's fractions of the read budget`() {
        assertEquals(160, SimklDailyBudget.readLimitFor(SimklBudgetLeg.WATCHLIST))
        assertEquals(220, SimklDailyBudget.readLimitFor(SimklBudgetLeg.DETAIL_PLAYBACK))
        assertEquals(340, SimklDailyBudget.readLimitFor(SimklBudgetLeg.CW_TALLIES))
        assertEquals(
            "the CW core runs to the whole read budget - it is the last read to go",
            SimklDailyBudget.READ_BUDGET,
            SimklDailyBudget.readLimitFor(SimklBudgetLeg.CW_CORE)
        )
        // The library and the connect page's counters both stop where reads
        // stop: each is a surface that makes a connected account look
        // disconnected when it answers nothing, and both answer a cache first.
        assertEquals(
            "the library walk runs to the read budget, not to 75% of it",
            SimklDailyBudget.READ_BUDGET,
            SimklDailyBudget.readLimitFor(SimklBudgetLeg.LIBRARY)
        )
        assertEquals(
            "the connect page's counters run to the read budget, not to 55% of it",
            SimklDailyBudget.READ_BUDGET,
            SimklDailyBudget.readLimitFor(SimklBudgetLeg.COUNTS)
        )
        assertEquals(
            "and so does the movies pair behind them - its half of the counters " +
                "is otherwise the leg that hides them at 65% of the reads",
            SimklDailyBudget.READ_BUDGET,
            SimklDailyBudget.readLimitFor(SimklBudgetLeg.MOVIES)
        )
    }

    // ── tryAcquire ─────────────────────────────────────────────────────

    @Test
    fun `a refetchable leg is refused at its soft threshold, not at the read budget`() {
        // Detail playback is ONE request, so 219 is the last spend at which it
        // fits under the 220 threshold - 220 already needs one request more
        // than the leg has left, and the gate is inclusive of the cost it is
        // asked about.
        SimklDailyBudget.charge(219, SimklBudgetLeg.LIBRARY)
        assertTrue(
            "219 + detail playback's 1 fits exactly at its 55% threshold",
            SimklDailyBudget.allows(SimklBudgetLeg.DETAIL_PLAYBACK)
        )
        SimklDailyBudget.charge(1, SimklBudgetLeg.LIBRARY)
        assertFalse(
            "220 + 1 would cross 220: a refetchable leg stops at its own soft stop",
            SimklDailyBudget.allows(SimklBudgetLeg.DETAIL_PLAYBACK)
        )
        assertTrue(
            "the CW tallies' threshold is later; the detail leg's must not speak for it",
            SimklDailyBudget.allows(SimklBudgetLeg.CW_TALLIES)
        )
        assertTrue(
            "the pair behind the counters is past 65% by design now: it still asks",
            SimklDailyBudget.allows(SimklBudgetLeg.MOVIES)
        )
    }

    @Test
    fun `the movies pair stops at the read budget, like the library and the counters`() {
        // TWO requests per refresh, so 398 is the last spend at which the pair
        // fits under the 400 read stop.
        SimklDailyBudget.charge(398, SimklBudgetLeg.LIBRARY)
        assertTrue(
            "398 + the pair's 2 fits exactly at the read stop",
            SimklDailyBudget.allows(SimklBudgetLeg.MOVIES)
        )
        SimklDailyBudget.charge(1, SimklBudgetLeg.LIBRARY)
        assertFalse(
            "399 + 2 would cross the read stop: even the counters' pair yields to it",
            SimklDailyBudget.allows(SimklBudgetLeg.MOVIES)
        )
        SimklDailyBudget.charge(1, SimklBudgetLeg.LIBRARY)
        assertFalse(
            "and 400 is the read stop for the library walk too",
            SimklDailyBudget.allows(SimklBudgetLeg.LIBRARY)
        )
    }

    @Test
    fun `the CW core keeps acquiring at 90 percent of the read budget`() {
        SimklDailyBudget.charge(360, SimklBudgetLeg.CW_CORE)
        assertTrue(
            "the rail is the last read to go: 360 + 2 is inside 400",
            SimklDailyBudget.allows(SimklBudgetLeg.CW_CORE)
        )
        assertFalse(
            "the same spend has passed the CW tallies' soft threshold",
            SimklDailyBudget.allows(SimklBudgetLeg.CW_TALLIES)
        )
        assertTrue(
            "the pair behind the counters runs to the read budget: 360 + 2 is inside 400",
            SimklDailyBudget.allows(SimklBudgetLeg.MOVIES)
        )
        assertTrue(
            "the library walk runs to the read budget: 360 + 1 is inside 400",
            SimklDailyBudget.allows(SimklBudgetLeg.LIBRARY)
        )
        assertTrue(
            "so do the connect page's counters - a hidden counter reads as an empty account",
            SimklDailyBudget.allows(SimklBudgetLeg.COUNTS)
        )
    }

    @Test
    fun `an essential write is allowed past the read budget and refused past the ceiling`() {
        SimklDailyBudget.charge(SimklDailyBudget.READ_BUDGET, SimklBudgetLeg.CW_CORE)
        assertFalse(
            "reads stop at the read budget",
            SimklDailyBudget.allows(SimklBudgetLeg.CW_CORE)
        )
        assertTrue(
            "writes keep the rest of the day - a completion must not be refused at 400",
            SimklDailyBudget.allows(SimklBudgetLeg.COMPLETIONS)
        )
        SimklDailyBudget.charge(SimklDailyBudget.TOTAL_CEILING - SimklDailyBudget.READ_BUDGET, SimklBudgetLeg.COMPLETIONS)
        assertFalse(
            "past the ceiling even an essential write queues for the reset",
            SimklDailyBudget.allows(SimklBudgetLeg.COMPLETIONS)
        )
        assertFalse(SimklDailyBudget.allows(SimklBudgetLeg.RATINGS))
        assertFalse(SimklDailyBudget.allows(SimklBudgetLeg.SCROBBLE))
    }

    @Test
    fun `auth is never refused, even past the ceiling`() {
        SimklDailyBudget.charge(SimklDailyBudget.ENVELOPE_REQUESTS + 10, SimklBudgetLeg.LIBRARY)
        assertTrue(
            "a user mid-connect must not be blocked by a budget that is already blown",
            SimklDailyBudget.allows(SimklBudgetLeg.AUTH)
        )
    }

    @Test
    fun `a cold CW fetch costs two plus its walk and its deletes`() {
        // The repository's fetch: playback + watching (the core), then pages,
        // then any deletes. The budget charges each request once, so the leg's
        // weight is the sum - not the leg meter's 1 per fetch.
        SimklDailyBudget.charge(SimklBudgetLeg.CW_CORE.requestsPerTrigger, SimklBudgetLeg.CW_CORE)
        SimklDailyBudget.charge(3, SimklBudgetLeg.CW_TALLIES)
        SimklDailyBudget.charge(2, SimklBudgetLeg.DELETES)
        assertEquals(7, SimklDailyBudget.spentToday())
        assertEquals(
            "one movies pair is two requests, not the leg meter's one event",
            2,
            SimklBudgetLeg.MOVIES.requestsPerTrigger
        )
        assertEquals(1, SimklBudgetLeg.LIBRARY.requestsPerTrigger)
    }

    // ── Persistence ────────────────────────────────────────────────────

    @Test
    fun `the count survives a process death on the same UTC day - the Trakt rule would fail this`() {
        // The deliberate departure from TraktRateGuard's in-memory window: a
        // forgotten daily envelope re-opens the whole day's spend, which is
        // exactly what the 22:46 Nov 30 update install would have done.
        SimklDailyBudget.charge(120, SimklBudgetLeg.MOVIES)
        assertNotNull("a charge past a persist bucket must have been written", store.record)

        // A new process: same store, same day, fresh object.
        SimklDailyBudget.resetForTest()
        SimklDailyBudget.install(store, clock = { nowMs })
        assertEquals(
            "a restart must resume the count, not read 0",
            120,
            SimklDailyBudget.spentToday()
        )
    }

    @Test
    fun `the breakdown survives a process death with the count`() {
        // The 2026-12-04 field paste is the reason: `spent=161/200` beside
        // `cw=0 cwp=0 lib=0 mov=0 cnt=0 det=0`. The day's total had been
        // restored from disk; its attribution had not, so the one question that
        // line exists to answer - were the counts and the rail starved by the
        // budget, or never asked for? - could not be answered from it.
        SimklDailyBudget.charge(120, SimklBudgetLeg.MOVIES)
        SimklDailyBudget.charge(6, SimklBudgetLeg.COUNTS)
        SimklDailyBudget.charge(5, SimklBudgetLeg.LIBRARY)

        // A new process: same store, same day, fresh object.
        SimklDailyBudget.resetForTest()
        SimklDailyBudget.install(store, clock = { nowMs })

        val line = SimklDailyBudget.line(use24Hour = true)
        assertEquals(131, SimklDailyBudget.spentToday())
        assertTrue("the movies pair is attributed after a restart", line.contains("mov=120"))
        assertTrue("and the counts leg", line.contains("cnt=6"))
        assertTrue("and the library walk", line.contains("lib=5"))
    }

    @Test
    fun `the printed breakdown adds up to the printed count`() {
        // The count is persisted every PERSIST_EVERY requests, so the last few
        // live in memory between writes. `line()` writes first for exactly this
        // reason: a breakdown that does not sum to the `spent=` beside it reads
        // as a leak in one of the legs rather than as an unwritten tail.
        SimklDailyBudget.charge(120, SimklBudgetLeg.MOVIES)
        SimklDailyBudget.charge(2, SimklBudgetLeg.COUNTS)
        SimklDailyBudget.charge(1, SimklBudgetLeg.LIBRARY)

        // Past `learned=<envelope> ` the rest of the line is the breakdown.
        val legs = SimklDailyBudget.line(use24Hour = true)
            .substringAfter(" learned=")
            .substringAfter(' ')
            .trim()
            .split(' ')
            .mapNotNull { entry ->
                val at = entry.indexOf('=')
                if (at <= 0) null else entry.substring(at + 1).toIntOrNull()
            }
            .sum()

        assertEquals(
            "every request in `spent=` is attributed to a leg on the same line",
            SimklDailyBudget.spentToday(),
            legs
        )
    }

    @Test
    fun `a new UTC day resets the count`() {
        SimklDailyBudget.charge(120, SimklBudgetLeg.MOVIES)
        nowMs = DAY_2_NOON
        assertEquals(0, SimklDailyBudget.spentToday())
    }

    @Test
    fun `an observed daily reset holds the budget out past UTC midnight`() {
        // 23:00 on day 1, the server says the quota resets in 3 hours (02:00 on
        // day 2). Resuming at 00:00 would earn an immediate second 429.
        nowMs = Instant.parse("2026-12-01T23:00:00Z").toEpochMilli()
        SimklDailyBudget.noteRateLimit(SimklAuthV2Rules.RateLimit.USER_DAILY, 3 * 3600L)

        nowMs = Instant.parse("2026-12-02T00:30:00Z").toEpochMilli()
        assertFalse(
            "past midnight but before the server's own reset: nothing may spend",
            SimklDailyBudget.allows(SimklBudgetLeg.CW_CORE)
        )
        nowMs = Instant.parse("2026-12-02T02:01:00Z").toEpochMilli()
        assertTrue(
            "after the observed reset the day is open again",
            SimklDailyBudget.allows(SimklBudgetLeg.CW_CORE)
        )
    }

    // ── The learning rule ─────────────────────────────────────────────

    @Test
    fun `a user-daily 429 sets the envelope to 90 percent of the spend that earned it`() {
        SimklDailyBudget.charge(500, SimklBudgetLeg.MOVIES)
        SimklDailyBudget.noteRateLimit(SimklAuthV2Rules.RateLimit.USER_DAILY, 3600L)
        assertEquals(
            "500 spent at fire time is the measurement: 90% of it is the new envelope",
            450,
            SimklDailyBudget.envelopeToday()
        )
    }

    @Test
    fun `a user-daily 429 never drops the envelope below its floor`() {
        SimklDailyBudget.charge(40, SimklBudgetLeg.LIBRARY)
        SimklDailyBudget.noteRateLimit(SimklAuthV2Rules.RateLimit.USER_DAILY, 3600L)
        assertEquals(SimklDailyBudget.ENVELOPE_FLOOR, SimklDailyBudget.envelopeToday())
    }

    @Test
    fun `an app-daily 429 leaves the envelope untouched`() {
        SimklDailyBudget.charge(300, SimklBudgetLeg.LIBRARY)
        val before = SimklDailyBudget.envelopeToday()
        SimklDailyBudget.noteRateLimit(SimklAuthV2Rules.RateLimit.APP_DAILY, 3600L)
        assertEquals(
            "the V1 app's pool is spent by every user; this account did not cause it",
            before,
            SimklDailyBudget.envelopeToday()
        )
    }

    @Test
    fun `a burst 429 never moves the envelope`() {
        SimklDailyBudget.charge(300, SimklBudgetLeg.LIBRARY)
        val before = SimklDailyBudget.envelopeToday()
        SimklDailyBudget.noteRateLimit(SimklAuthV2Rules.RateLimit.BURST, 1L)
        assertEquals(before, SimklDailyBudget.envelopeToday())
    }

    @Test
    fun `a clean day at 80 percent steps the envelope up ten percent`() {
        SimklDailyBudget.charge(400, SimklBudgetLeg.LIBRARY)
        nowMs = DAY_2_NOON
        assertEquals(
            "400 of 500 is a clean 80% day: the starting value was too conservative",
            550,
            SimklDailyBudget.envelopeToday()
        )
    }

    @Test
    fun `a clean day under 80 percent does not step the envelope`() {
        SimklDailyBudget.charge(300, SimklBudgetLeg.LIBRARY)
        nowMs = DAY_2_NOON
        assertEquals(500, SimklDailyBudget.envelopeToday())
    }

    @Test
    fun `the envelope never steps past its cap`() {
        SimklDailyBudget.charge(400, SimklBudgetLeg.LIBRARY)
        var day = 2L
        repeat(10) {
            nowMs = DAY_1_NOON + day * DAY_MS
            day++
            SimklDailyBudget.charge(SimklDailyBudget.envelopeToday(), SimklBudgetLeg.LIBRARY)
        }
        assertEquals(SimklDailyBudget.ENVELOPE_CAP, SimklDailyBudget.envelopeToday())
    }

    // ── The park's account tag ─────────────────────────────────────────

    @Test
    fun `the park tag follows the profile, not the ledger's loaded account`() {
        // 2026-12-03: the parks are keyed by account, and a profile switch must
        // file/read the deadline under the account that is on screen NOW. The
        // ledger cannot answer that - it keeps `loadedAccount` until something
        // spends under the new one - so the parks ask activeAccountTag().
        var account = "figure"
        SimklDailyBudget.install(store, clock = { nowMs }, accountKey = { account })
        SimklDailyBudget.spentToday()
        val figureTag = SimklDailyBudget.accountHash()

        account = "second-profile"
        assertEquals(
            "the ledger still names the account whose spend it counted",
            figureTag,
            SimklDailyBudget.accountHash()
        )
        assertTrue(
            "the park tag already names the new one",
            SimklDailyBudget.activeAccountTag() != figureTag
        )
        SimklDailyBudget.spentToday()
        assertEquals(
            "and once the ledger is touched, the two agree again",
            SimklDailyBudget.activeAccountTag(),
            SimklDailyBudget.accountHash()
        )
    }

    // ── Cross-device ───────────────────────────────────────────────────

    @Test
    fun `a sibling's higher spend raises the local count`() {
        SimklDailyBudget.charge(40, SimklBudgetLeg.LIBRARY)
        SimklDailyBudget.applySharedSpend(
            day = "2026-12-01",
            spent = 500,
            accountHash = SimklDailyBudget.accountHash()
        )
        assertEquals(
            "the household shares one quota: a sibling's 500 is this device's 500",
            500,
            SimklDailyBudget.spentToday()
        )
    }

    @Test
    fun `a sibling's lower spend never lowers the local count`() {
        SimklDailyBudget.charge(500, SimklBudgetLeg.LIBRARY)
        SimklDailyBudget.applySharedSpend(
            day = "2026-12-01",
            spent = 40,
            accountHash = SimklDailyBudget.accountHash()
        )
        assertEquals(
            "spend only grows inside a day; a late lower figure must not buy quota back",
            500,
            SimklDailyBudget.spentToday()
        )
    }

    @Test
    fun `a stale day's published spend is ignored`() {
        SimklDailyBudget.charge(10, SimklBudgetLeg.LIBRARY)
        SimklDailyBudget.applySharedSpend(
            day = "2026-11-30",
            spent = 500,
            accountHash = SimklDailyBudget.accountHash()
        )
        assertEquals(10, SimklDailyBudget.spentToday())
    }

    @Test
    fun `another account's published spend is ignored`() {
        SimklDailyBudget.charge(10, SimklBudgetLeg.LIBRARY)
        SimklDailyBudget.applySharedSpend(
            day = "2026-12-01",
            spent = 500,
            accountHash = "not-this-account"
        )
        assertEquals(
            "two profiles can hold two Simkl accounts; one account's spend is not the other's",
            10,
            SimklDailyBudget.spentToday()
        )
    }

    @Test
    fun `a publish is due every fifty requests`() {
        assertNull(SimklDailyBudget.takePublishDue())
        SimklDailyBudget.charge(49, SimklBudgetLeg.LIBRARY)
        assertNull("49 requests is not a publish interval", SimklDailyBudget.takePublishDue())
        SimklDailyBudget.charge(1, SimklBudgetLeg.LIBRARY)
        val published = SimklDailyBudget.takePublishDue()
        assertNotNull("50 requests is", published)
        assertEquals(50, published?.spent)
        assertEquals("2026-12-01", published?.day)
        assertNull("the due flag clears once taken", SimklDailyBudget.takePublishDue())
    }

    // ── The line ───────────────────────────────────────────────────────

    @Test
    fun `the spend line carries the total, the envelope, the day and the per-leg breakdown`() {
        SimklDailyBudget.charge(18, SimklBudgetLeg.CW_CORE)
        SimklDailyBudget.charge(128, SimklBudgetLeg.MOVIES)
        val line = SimklDailyBudget.line(use24Hour = true)
        assertTrue("total and envelope: $line", line.contains("spent=146/500"))
        assertTrue("the thresholds: $line", line.contains("(reads stop 400, writes stop 480)"))
        assertTrue("the day: $line", line.contains("day=2026-12-01"))
        assertTrue("the breakdown attributes the burn: $line", line.contains("cw=18"))
        assertTrue(line.contains("mov=128"))
        assertFalse("a day inside its budget is not limited", line.contains("limited until"))
    }

    @Test
    fun `the spend line names the observed reset when one is in force`() {
        SimklDailyBudget.noteRateLimit(SimklAuthV2Rules.RateLimit.USER_DAILY, 3600L)
        assertTrue(
            "a park in the future is what 'the day is gone' looks like",
            SimklDailyBudget.line(use24Hour = true).contains("limited until")
        )
    }

    // ── The refusal shape ──────────────────────────────────────────────

    @Test
    fun `the local refusal is a 429 with its own message and a body no classifier can learn from`() {
        assertEquals(429, SIMKL_LOCAL_BUDGET_CODE)
        assertTrue(isLocalBudgetRefusal(SIMKL_LOCAL_BUDGET_CODE, SIMKL_LOCAL_BUDGET_MESSAGE))
        assertFalse(
            "a real server 429 must keep the park path",
            isLocalBudgetRefusal(429, "Too Many Requests")
        )
        assertEquals(
            "the body error must classify as a burst at worst, never as a daily class",
            SimklAuthV2Rules.RateLimit.BURST,
            SimklAuthV2Rules.rateLimit(429, SIMKL_LOCAL_BUDGET_ERROR)
        )
        assertTrue(isLocalBudgetErrorBody("{\"error\":\"budget_exceeded\"}"))
    }

    // ── The day roll (field report 2026-12-02: parked every evening) ───

    @Test
    fun `a learned envelope survives the utc day roll`() {
        SimklDailyBudget.charge(500, SimklBudgetLeg.MOVIES)
        SimklDailyBudget.noteRateLimit(SimklAuthV2Rules.RateLimit.USER_DAILY, 3600L)
        assertEquals(450, SimklDailyBudget.envelopeToday())

        // A fresh process on the NEXT day, with last night's record still in
        // the store: the COUNT is yesterday's, the envelope is not. Starting
        // from the 500 calibration again is what re-parked the account every
        // evening - the day opened with 400 reads allowed against a quota that
        // had been measured at 450.
        nowMs = DAY_2_NOON
        SimklDailyBudget.install(store, clock = { nowMs })

        assertEquals(
            "midnight must not wipe the account's own measurement",
            450,
            SimklDailyBudget.envelopeToday()
        )
        assertEquals("a new day starts with no spend", 0, SimklDailyBudget.spentToday())
        assertTrue(
            "and the gate must be the learned one",
            SimklDailyBudget.line(use24Hour = true)
                .contains("(reads stop 360, writes stop 430)")
        )
    }

    @Test
    fun `the gate follows a learned envelope instead of the calibration constants`() {
        SimklDailyBudget.charge(40, SimklBudgetLeg.LIBRARY)
        SimklDailyBudget.noteRateLimit(SimklAuthV2Rules.RateLimit.USER_DAILY, null)

        assertEquals(SimklDailyBudget.ENVELOPE_FLOOR, SimklDailyBudget.envelopeToday())
        assertEquals(
            "400/500 of a 200 envelope is 160, and the CW core runs to that",
            160,
            SimklDailyBudget.readLimitFor(SimklBudgetLeg.CW_CORE)
        )
        assertTrue(
            "the line must print the stops the gate actually uses",
            SimklDailyBudget.line(use24Hour = true)
                .contains("(reads stop 160, writes stop 180)")
        )
    }

    @Test
    fun `a second 429 never raises an envelope already learned lower`() {
        SimklDailyBudget.charge(40, SimklBudgetLeg.LIBRARY)
        SimklDailyBudget.noteRateLimit(SimklAuthV2Rules.RateLimit.USER_DAILY, null)
        assertEquals(SimklDailyBudget.ENVELOPE_FLOOR, SimklDailyBudget.envelopeToday())

        // The ledger now reads far above the envelope it learned (a shared-spend
        // merge, or spend from before this rule shipped). 90% of 400 is 360, and
        // adopting it would raise the allowance on the strength of a refusal.
        SimklDailyBudget.charge(360, SimklBudgetLeg.CW_CORE)
        SimklDailyBudget.noteRateLimit(SimklAuthV2Rules.RateLimit.USER_DAILY, null)

        assertEquals(
            "a refusal is evidence the envelope is too high, never that it is too low",
            SimklDailyBudget.ENVELOPE_FLOOR,
            SimklDailyBudget.envelopeToday()
        )
    }

    // ── Path classification (the interceptor's backstop) ───────────────

    @Test
    fun `a request is classified to its leg by path and method`() {
        assertEquals(
            SimklBudgetLeg.CW_CORE,
            SimklBudgetLeg.forPath("/sync/playback", "GET")
        )
        assertEquals(
            SimklBudgetLeg.DELETES,
            SimklBudgetLeg.forPath("/sync/playback/123", "DELETE")
        )
        assertEquals(SimklBudgetLeg.LIBRARY, SimklBudgetLeg.forPath("/sync/all-items/shows"))
        assertEquals(
            SimklBudgetLeg.MOVIES,
            SimklBudgetLeg.forPath("/sync/all-items/movies/completed")
        )
        assertEquals(SimklBudgetLeg.AUTH, SimklBudgetLeg.forPath("/oauth2/token"))
        assertEquals(SimklBudgetLeg.SCROBBLE, SimklBudgetLeg.forPath("/scrobble/stop"))
        assertEquals(SimklBudgetLeg.SETTINGS, SimklBudgetLeg.forPath("/users/settings"))
        assertEquals(SimklBudgetLeg.ACTIVITIES, SimklBudgetLeg.forPath("/sync/activities"))
    }

    // ── Store ──────────────────────────────────────────────────────────

    // ── The server's own numbers (2026-12-06) ───────────────────────────

    @Test
    fun `the server's allowance replaces the calibration`() {
        assertEquals("starts at the calibration", 500, SimklDailyBudget.envelopeToday())
        SimklDailyBudget.observeServerQuota(limit = 1000, remaining = 980)
        assertEquals(
            "a PRO account allows 1000, and that is the number now",
            1000,
            SimklDailyBudget.envelopeToday()
        )
        assertEquals(
            "every derived stop scales with the real allowance",
            800,
            SimklDailyBudget.readBudgetFor(SimklDailyBudget.envelopeToday())
        )
    }

    @Test
    fun `the gate stops at the server's remaining, not this device's count`() {
        // 2026-12-11 (F5 of the 6880 report): the refetchable read stop moved
        // from the 20-request write reserve to 100 requests left on the ACCOUNT.
        // The 6880 paste read `spent=500/500 … server=0/500`: this device's
        // ledger was honest and the account was still spent dry by every app on
        // it, so a read that needs a refetch now leaves the last hundred alone.
        SimklDailyBudget.observeServerQuota(500, 150)
        assertTrue(
            "150 left is room for a CW read",
            SimklDailyBudget.allows(SimklBudgetLeg.CW_CORE)
        )
        SimklDailyBudget.observeServerQuota(500, 60)
        assertFalse(
            "60 left is inside the proactive stop: the rail serves its disk copy",
            SimklDailyBudget.allows(SimklBudgetLeg.CW_CORE)
        )
        assertTrue(
            "but the write legs still may - a scrobble is what a viewer notices",
            SimklDailyBudget.allows(SimklBudgetLeg.SCROBBLE)
        )
        SimklDailyBudget.observeServerQuota(500, 20)
        assertFalse(
            "20 left is the write reserve: no refetchable read may take it",
            SimklDailyBudget.allows(SimklBudgetLeg.CW_CORE)
        )
        SimklDailyBudget.observeServerQuota(500, 0)
        assertFalse(
            "nothing left is nothing left, for every leg",
            SimklDailyBudget.allows(SimklBudgetLeg.SCROBBLE)
        )
    }

    @Test
    fun `the line says how old the server's remainder is`() {
        SimklDailyBudget.observeServerQuota(limit = 500, remaining = 40)
        nowMs += 7 * 60_000L
        val line = SimklDailyBudget.line(use24Hour = true)
        assertTrue("the figure is printed: $line", line.contains("server=40/500"))
        assertTrue(
            "and so is its age - a zero observed 30 seconds ago and one observed " +
                "nine hours ago are two different facts about the account: $line",
            line.contains("age=7min")
        )
    }

    @Test
    fun `a stale zero is checked by exactly one probe`() {
        SimklDailyBudget.observeServerQuota(500, 0)
        assertFalse(SimklDailyBudget.allows(SimklBudgetLeg.CW_CORE))
        nowMs += 61_000L
        assertTrue(
            "Simkl's midnight is US Eastern, which this app cannot derive from " +
                "UTC: a zero is checked by spending one request, not by waiting",
            SimklDailyBudget.allows(SimklBudgetLeg.CW_CORE)
        )
        assertFalse(
            "and not twice in the same window",
            SimklDailyBudget.allows(SimklBudgetLeg.CW_CORE)
        )
        SimklDailyBudget.observeServerQuota(500, 499)
        assertTrue(
            "the probe's own response is what refills the day",
            SimklDailyBudget.allows(SimklBudgetLeg.CW_CORE)
        )
    }

    @Test
    fun `a 429 does not shrink an allowance the server stated`() {
        // The old rule read a refusal as a measurement of the quota, so a 429 a
        // few requests into a fresh UTC day pinned the envelope to its floor for
        // days. With the server's own limit known, a 429 only means the day is
        // over - the allowance is what Simkl said it was.
        SimklDailyBudget.observeServerQuota(500, 3)
        SimklDailyBudget.noteRateLimit(SimklAuthV2Rules.RateLimit.USER_DAILY, 3600L)
        assertEquals(500, SimklDailyBudget.envelopeToday())
        assertFalse(SimklDailyBudget.allows(SimklBudgetLeg.SCROBBLE))
    }

    @Test
    fun `this app's midnight does not hand the allowance back`() {
        nowMs = Instant.parse("2026-12-01T23:50:00Z").toEpochMilli()
        SimklDailyBudget.observeServerQuota(500, 15)
        // Ten minutes later this app's UTC day has rolled over, five hours
        // before Simkl's. The ledger must not read that as a fresh allowance.
        nowMs = Instant.parse("2026-12-02T00:10:00Z").toEpochMilli()
        SimklDailyBudget.spentToday()
        assertTrue(
            "the account's figure outlives the app's day label",
            SimklDailyBudget.line(use24Hour = true).contains("server=15/500")
        )
    }

    @Test
    fun `the line carries the server's numbers beside the learned one`() {
        SimklDailyBudget.observeServerQuota(limit = 500, remaining = 437)
        val line = SimklDailyBudget.line(use24Hour = true)
        assertTrue("the paste shows what Simkl says: $line", line.contains("server=437/500"))
        assertTrue("and what was observed before it: $line", line.contains("learned=500"))
    }

    // ── the day is Simkl's, not UTC's (2026-12-13, F6) ─────────────────────

    @Test
    fun `the day re-opens at Simkl's midnight, not at UTC's`() {
        // 21:30 Eastern on 13 December is 02:30 UTC on the 14th. Simkl has not
        // reset yet, so this ledger's day has not either - and the 21:30 TCL
        // paste is why: `day=2026-12-14 ... spent=430/500 ... server=70/500`
        // two and a half hours into a UTC day it had already filled, because
        // the day it was really counting began 21 hours earlier.
        nowMs = Instant.parse("2026-12-14T02:30:00Z").toEpochMilli()
        assertEquals(
            "the next reset is 05:00 UTC, i.e. midnight Eastern",
            Instant.parse("2026-12-14T05:00:00Z").toEpochMilli(),
            SimklDailyBudget.resetAtMs()
        )
    }

    @Test
    fun `spend across a UTC midnight stays in the same Eastern day`() {
        nowMs = Instant.parse("2026-12-13T23:00:00Z").toEpochMilli()
        assertTrue(SimklDailyBudget.tryAcquire(SimklBudgetLeg.LIBRARY))
        SimklDailyBudget.charge(leg = SimklBudgetLeg.LIBRARY)
        val spentBefore = SimklDailyBudget.spentToday()
        assertEquals("one request counted", 1, spentBefore)

        // 01:00 UTC on the 14th - a NEW UTC day, an hour into the old Eastern
        // one. The count must not start over here: the account's allowance has
        // not.
        nowMs = Instant.parse("2026-12-14T01:00:00Z").toEpochMilli()
        assertEquals(
            "the Eastern day did not end at UTC midnight",
            spentBefore,
            SimklDailyBudget.spentToday()
        )
    }

    private class MemoryBudgetStore : SimklBudgetStore {
        var record: SimklBudgetRecord? = null
        private val shared = mutableMapOf<String, SimklSharedSpend>()

        override fun load(account: String): SimklBudgetRecord? = record

        override fun save(account: String, record: SimklBudgetRecord) {
            this.record = record
        }

        override fun loadShared(account: String): SimklSharedSpend? = shared[account]

        override fun saveShared(account: String, spend: SimklSharedSpend) {
            shared[account] = spend
        }
    }

    private companion object {
        /** 2026-12-01T12:00:00Z, midday so a day boundary is unambiguous. */
        val DAY_1_NOON: Long = Instant.parse("2026-12-01T12:00:00Z").toEpochMilli()
        val DAY_2_NOON: Long = Instant.parse("2026-12-02T12:00:00Z").toEpochMilli()
        const val DAY_MS: Long = 24L * 60L * 60L * 1000L
    }
}
