package com.kennyb1201.kbstream.data.simkl

import com.kennyb1201.kbstream.data.format.DateFormats
import java.time.Instant
import java.time.ZoneId

/**
 * Simkl's daily quota, as a budget (spec 2026-12-01, the daily budget).
 *
 * The quota is per USER account and shared by every device on it, but until this
 * file nothing in the app counted total daily volume: `SimklParkGuard` says so
 * twice, the CW TTL comment says so, and the Nov 30 paste proved the
 * consequence - one process spent 64 Simkl requests in an evening (32 movies
 * pair refreshes, ~8x its TTL allowance), Simkl answered 429 with an hours-long
 * `Retry-After`, and every read leg parked through a spent quota while the CW
 * counts corrupted to confident zeroes.
 *
 * A park is a safety net, not a budget: it engages after Simkl has already said
 * no, and a spent daily quota parks reads for the header's ~16 hours. This
 * object is what stops the account from spending itself into that park.
 *
 * ## The three numbers, and honesty about them
 *
 * [SimklDailyBudget.ENVELOPE_REQUESTS] is a CALIBRATION VALUE, not a documented
 * limit. No documented Simkl daily limit exists in-tree, and none is asserted
 * here; the only ground truth is the 429 body, which is still owed (the V7
 * field check). The starting value is derived from the post-cut TTLs: ~2 CW
 * reads/hour of Home use per device, four devices x 8 h ~= 130/day; library +
 * movies at their TTLs ~= 100-200/day; writes ~= 50-100 on a heavy day. 500
 * caps the pre-observation envelope at Simkl Free's daily allowance; a paid
 * tier is learned from server headers. The learning rule below corrects it within one
 * daily 429; a clean week creeps it up. Neither is a guess dressed as a fact.
 *
 * ## What counts
 *
 * REQUESTS, not `SimklLegMeter` events. The leg meter counts a movies pair as 1
 * and a CW fetch as 1 - that is what makes it readable in a paste. The budget
 * counts the pair as 2 and the CW fetch as 2 + pages + deletes, because those
 * are the requests Simkl actually charges for. The two numbers differ by
 * design; the diagnostics comment beside the spend line says so.
 *
 * Counting happens AFTER the request has left the app
 * ([charge] is called from the interceptor's success path, mirroring MDBList's
 * LS-P2-19 rule: a request that never reached the server must not burn budget).
 * `tryAcquire` only CHECKS - it never counts - so the interceptor's charge and
 * the call-site gate can never double-count the same request.
 *
 * ## Persistence, and why this departs from `TraktRateGuard`
 *
 * Trakt's sliding window is in memory on purpose: a 5-minute window forgotten
 * on a restart is harmless. A DAILY envelope forgotten on a restart re-opens
 * the whole day's spend - the Nov 30 update install at 22:46 started a fresh
 * process, and a memory-only count would have read 0 at 22:47 with the quota
 * already spent. The count (and the learned envelope, and an observed reset)
 * therefore persists per Simkl account through [SimklBudgetStore], written
 * every [SIMKL_BUDGET_PERSIST_EVERY] requests rather than per call.
 *
 * ## Cross-device
 *
 * The quota is the account's, so each device enforces the full envelope on its
 * own count, and best-effort shares that count through the profiles blob
 * ([sharedSpendForPublish] / [applySharedSpend], MAX semantics). Exact
 * accounting would need a server-side ledger; this spec does not invent one.
 * A device that never publishes (sync off) enforces only its own envelope and
 * can burn the day before anyone knows - the parks and the learning rule are
 * the fallback, and no code change fixes it. The overshoot bound is stated in
 * the spec: envelope + (publish interval + sync lag) x devices.
 *
 * Android-free and clock-injectable, like `TraktRateGuard`, so the whole of it
 * is pinned by a plain JVM test.
 */
internal object SimklDailyBudget {

    /**
     * The day's envelope: CALIBRATION, not a documented limit. See the class
     * comment for the derivation and for the learning rule that replaces it.
     */
    const val ENVELOPE_REQUESTS = 500

    /** Refetchable reads stop here, keeping the rest of the day for writes. */
    const val READ_BUDGET = 400

    /** Even essential writes queue here, short of the envelope, so a 429 is
     * never what stops us (the MDBList 980-vs-1000 rule). */
    const val TOTAL_CEILING = 480

    /** A learned envelope never drops below this (a daily 429 is evidence, but
     * one freak 429 must not freeze a device forever). */
    const val ENVELOPE_FLOOR = 200

    /**
     * The requests [TOTAL_CEILING] keeps back from the envelope, so an
     * envelope is honoured at any size rather than only at the calibration
     * value: 500 - 20 = the 480 above.
     */
    const val WRITE_RESERVE_REQUESTS = 20

    /**
     * How much of the ACCOUNT's day a refetchable read leaves alone (2026-12-11,
     * F5 of the 6880 report).
     *
     * The 6880 paste reads `spent=500/500 … server=0/500` with `reads stop
     * 400` - this device's own ledger was fine, and it still spent the account
     * dry, because the remainder belongs to every app on the account and this one
     * only kept the 20-request write reserve. A hundred is the point where a
     * Home session stops asking for refetchable data on its own, instead of
     * learning about it from the 429 that parks the rail: at that point every
     * surface already has a disk or memory copy, and a stale count is a better
     * answer than a dark rail. WRITES are unaffected - they keep their own
     * reserve and stay allowed to the account's last request.
     */
    const val READ_STOP_SERVER_REMAINING = 100

    /** A clean week never pushes the envelope past this. */
    const val ENVELOPE_CAP = 1200

    /** Persist every N requests - a kill loses at most N-1, far cheaper than an
     * `apply()` per call. */
    const val PERSIST_EVERY = 5

    /** Publish this device's spend with the next profiles-blob push every N. */
    const val PUBLISH_EVERY = 50

    /** A clean day at or above this share of the envelope steps it up 10%. */
    const val CLEAN_DAY_SHARE_PERCENT = 80

    /**
     * A server allowance above this is not a real number, so it is not trusted.
     * Simkl's largest plan is 10,000/day; the cap is room to spare, not a rule.
     */
    private const val SERVER_LIMIT_CAP = 100_000

    /**
     * How old a server-reported "nothing left" may get before ONE probe request.
     *
     * The allowance resets at midnight US Eastern, which this device cannot
     * derive from UTC alone (and must not hardcode: the offset moves with DST).
     * A stale zero is therefore never treated as permanent - it is checked by
     * spending exactly one request, whose response carries the real figures.
     */
    private const val SERVER_STALE_PROBE_MS = 60_000L

    private var store: SimklBudgetStore = NoSimklBudgetStore
    private var clock: () -> Long = System::currentTimeMillis
    private var accountKey: () -> String = { DEFAULT_ACCOUNT }

    private const val DEFAULT_ACCOUNT = "default"

    /**
     * Where Simkl's day starts (2026-12-13, F6). Not the viewer's timezone and
     * not UTC: the allowance is the SERVER's, and it resets at midnight Eastern
     * for every account in the world. See [budgetDay].
     */
    private val SIMKL_DAY_ZONE: ZoneId = ZoneId.of("America/New_York")

    // ── The day's state. Everything below is guarded by [this]. ─────────

    private var loadedAccount: String? = null
    private var day: String = ""
    private var spent: Int = 0
    private var envelope: Int = ENVELOPE_REQUESTS
    private var observedResetMs: Long = 0L
    private var hadDailyQuota429: Boolean = false
    private var persistBucket: Int = 0
    private var publishDue: Boolean = false
    private var publishedBucket: Int = 0

    /** The day's per-leg request counts, for the spend line's breakdown. In
     * memory only: the line is a paste diagnostic, and a per-leg tally is not
     * worth another persisted key. */
    private val legRequests = LinkedHashMap<SimklBudgetLeg, Int>()

    // ── What the server itself said (2026-12-06) ───────────────────────

    /**
     * The allowance and the remainder Simkl publishes on every V2 response.
     *
     * The app used to GUESS the allowance (a 600 calibration) and count its own
     * requests, then learn the real number from 429s. Simkl states it outright:
     * `X-RateLimit-Limit` is the account's daily allowance (Free 500, PRO 1000,
     * VIP 10000) and `X-RateLimit-Remaining` is what is left today, across every
     * app the account is connected to. Reading them is what keeps this app from
     * spending past the line the way its own guess always did.
     *
     * [serverRemaining] is -1 while nothing has been observed; [serverLimit] 0
     * likewise. Both survive the app's own UTC day rollover: they are the
     * ACCOUNT's figures, not this ledger's.
     */
    private var serverLimit: Int = 0
    private var serverRemaining: Int = -1
    private var serverAtMs: Long = 0L

    // ── Install / test hooks ───────────────────────────────────────────

    /** Points the budget at its persisted count and its account. App start. */
    fun install(
        store: SimklBudgetStore,
        clock: () -> Long = System::currentTimeMillis,
        accountKey: () -> String = { DEFAULT_ACCOUNT }
    ) {
        synchronized(this) {
            this.store = store
            this.clock = clock
            this.accountKey = accountKey
            loadedAccount = null
            day = ""
            spent = 0
            envelope = ENVELOPE_REQUESTS
            observedResetMs = 0L
            hadDailyQuota429 = false
            persistBucket = 0
            publishDue = false
            publishedBucket = 0
            legRequests.clear()
            serverLimit = 0
            serverRemaining = -1
            serverAtMs = 0L
            ensureDayLocked(clock())
        }
    }

    /** A fresh process's view, with no persistence: JVM tests only. */
    fun resetForTest() {
        synchronized(this) {
            store = NoSimklBudgetStore
            clock = System::currentTimeMillis
            accountKey = { DEFAULT_ACCOUNT }
            loadedAccount = null
            day = ""
            spent = 0
            envelope = ENVELOPE_REQUESTS
            observedResetMs = 0L
            hadDailyQuota429 = false
            persistBucket = 0
            publishDue = false
            publishedBucket = 0
            legRequests.clear()
            serverLimit = 0
            serverRemaining = -1
            serverAtMs = 0L
        }
    }

    // ── The gate ───────────────────────────────────────────────────────

    /**
     * Whether [leg] may issue its calls now.
     *
     * A REFETCHABLE leg stops at its own soft threshold (a fraction of the read
     * budget: the watchlist, the account settings and the activities feed at
     * 40%, detail playback at 55%, the CW tallies at 85%). An essential WRITE
     * stops at the total ceiling. The CW core, the library walk, the movies pair
     * and the connect page's counters flow to the full read budget: each of them
     * is a surface where a refusal reads as an empty account, and each answers a
     * cache first.
     *
     * Check only: the request that is actually sent is counted by [charge] after
     * it leaves the app, so a gate that says yes and a caller that changes its
     * mind cannot leave phantom spend behind.
     *
     * Auth calls are never refused: a user mid-connect must not be blocked by
     * the budget.
     */
    @Synchronized
    fun tryAcquire(
        leg: SimklBudgetLeg,
        expectedRequests: Int = leg.requestsPerTrigger,
        essential: Boolean = leg.essential
    ): Boolean {
        val now = clock()
        ensureDayLocked(now)
        if (leg == SimklBudgetLeg.AUTH) return true
        // A daily 429 named the server's reset. Resuming at this ledger's own
        // midnight when the server resets later would earn an immediate second
        // 429, so the day stays shut until the later of the two.
        if (now < observedResetMs) return false
        val expected = expectedRequests.coerceAtLeast(0)
        val remaining = serverRemaining
        // Nothing observed yet: the calibration and its learning rule are all
        // this device has, exactly as before.
        if (remaining < 0) {
            val limit = if (essential) totalCeilingFor(envelope) else readLimitForLocked(leg)
            return spent + expected <= limit
        }
        // A zero the server reported a while ago may predate Simkl's reset (US
        // Eastern midnight, which this app's UTC day cannot name). It is checked
        // by spending ONE request, not by waiting for an app-side midnight that
        // may already have passed in the wrong direction.
        if (remaining <= 0) {
            if (now - serverAtMs <= SERVER_STALE_PROBE_MS) return false
            serverAtMs = now
            return true
        }
        // The remainder IS the gate once it is known (2026-12-06). The leg
        // fractions are NOT ANDed with it: they are shares of a guessed
        // envelope, and holding a read back because this device's own count of
        // an allowance it no longer uses looks spent is the double-conservatism
        // that parked the rail for days. What survives from them is the reserve
        // below - the last requests of a day belong to the WRITE legs, because
        // a missing scrobble or completion is what a viewer notices.
        // F5 (2026-12-11): a refetchable read now stops while the ACCOUNT still
        // has a hundred requests left, not while this device's ledger still has
        // its write reserve. An essential write keeps the smaller reserve - the
        // last requests of a day belong to the legs a viewer notices.
        val reserve =
            if (essential) {
                0
            } else {
                maxOf(WRITE_RESERVE_REQUESTS, READ_STOP_SERVER_REMAINING).coerceAtMost(remaining)
            }
        return remaining - expected >= reserve
    }

    /** Convenience for call sites that only need "may this leg run now". */
    @Synchronized
    fun allows(leg: SimklBudgetLeg): Boolean = tryAcquire(leg)

    /**
     * The read stop an envelope of this size allows: the same 400/500 split, so
     * the calibration value answers exactly [READ_BUDGET] and a learned 200
     * answers 160.
     *
     * The gate used to compare against the CONSTANTS, which made the learned
     * envelope inert: a device that Simkl had already refused at 68 requests
     * spent reads again the next day until it was refused again. The envelope
     * is the measurement; the constants are only the value it starts at.
     */
    fun readBudgetFor(envelope: Int): Int =
        (envelope.toLong() * READ_BUDGET / ENVELOPE_REQUESTS).toInt()

    /** The write ceiling an envelope of this size allows (2026-12-02). */
    fun totalCeilingFor(envelope: Int): Int =
        (envelope - WRITE_RESERVE_REQUESTS).coerceAtLeast(0)

    /** The absolute threshold a refetchable leg stops at, under today's envelope. */
    @Synchronized
    fun readLimitFor(leg: SimklBudgetLeg): Int {
        ensureDayLocked(clock())
        return readLimitForLocked(leg)
    }

    /**
     * The library leg's stop, this leg's own spend and the account's total, for
     * the read line.
     *
     * A paste could show `lib=0` and `spent=141/200` and still not say that the
     * leg was BLOCKED (its ceiling is a fraction of the read budget), so the one
     * line a paste always carries names it: the budget line's per-leg counts
     * cannot, because a refused read is never counted.
     *
     * It used to print `library spent=<total>/<stop>`, which read as "the library
     * leg spent 500 of its 400" - the 2026-12-13 paste says `library
     * spent=500/400 BLOCKED`, and that is a 500-request account total against a
     * 400-request leg stop, with the leg's own share unknown. Three facts, three
     * names: `req` is what this leg spent, `stop` is where it stops, `total` is
     * what the account has spent.
     */
    @Synchronized
    fun libraryCeilingLine(nowMs: Long = clock()): String {
        ensureDayLocked(nowMs)
        val limit = readLimitForLocked(SimklBudgetLeg.LIBRARY)
        val legSpend = legRequests[SimklBudgetLeg.LIBRARY] ?: 0
        return "library req=$legSpend stop=$limit total=$spent" +
            if (spent >= limit) " BLOCKED" else ""
    }

    private fun readLimitForLocked(leg: SimklBudgetLeg): Int {
        val readBudget = readBudgetFor(envelope)
        return if (leg == SimklBudgetLeg.CW_CORE || leg.readFraction >= 1.0) {
            readBudget
        } else {
            (readBudget * leg.readFraction).toInt()
        }
    }

    // ── The count ──────────────────────────────────────────────────────

    /**
     * Records [requests] Simkl requests that actually reached the server.
     *
     * Called from `SimklBudgetInterceptor` AFTER `chain.proceed` returns - a
     * request that threw before reaching Simkl (DNS, IOException) counts 0.
     *
     * Persists every [PERSIST_EVERY] requests and marks a publish every
     * [PUBLISH_EVERY]. One critical section with [tryAcquire], so a check and
     * the count that follows it cannot straddle a UTC-day rollover (the m28
     * rule MDBList learned the hard way).
     */
    @Synchronized
    fun charge(requests: Int = 1, leg: SimklBudgetLeg? = null) {
        if (requests <= 0) return
        val now = clock()
        ensureDayLocked(now)
        spent += requests
        // The server's remaining is the figure this app now trusts, so this
        // device's own requests come off it before the next response corrects
        // it. Between two responses the estimate is the best available; the
        // next header is the truth.
        if (serverRemaining >= 0) {
            serverRemaining = (serverRemaining - requests).coerceAtLeast(0)
        }
        if (leg != null) {
            legRequests[leg] = (legRequests[leg] ?: 0) + requests
        }
        if (spent / PERSIST_EVERY != persistBucket) persistLocked()
        if (spent / PUBLISH_EVERY != publishedBucket) {
            publishedBucket = spent / PUBLISH_EVERY
            publishDue = true
        }
    }

    /**
     * What a Simkl response said about the account's own allowance (2026-12-06).
     *
     * Called on EVERY response by `SimklBudgetInterceptor`, from the
     * `X-RateLimit-*` headers. It makes the server the authority in three ways:
     *
     *  - `limit` becomes the envelope. A Free account allows 500/day and a PRO
     *    1,000; the old 600 calibration sat ABOVE a Free allowance, so the app
     *    could never finish a day inside it;
     *  - `remaining` becomes the gate (see [tryAcquire]). It counts every app
     *    the account is connected to, which no per-device ledger can;
     *  - the reset is no longer this app's business: the remaining simply jumps
     *    back up when Simkl's own midnight (US Eastern) passes, and the gate
     *    follows it. That is what stops the evening collapse - the app used to
     *    open a fresh UTC day five hours before the server's and spend it into
     *    an exhausted allowance, earning a `user_limit_exceeded` whose 90% rule
     *    then pinned the envelope to its floor for days.
     *
     * A response without the headers (a V1 token, or the first call after a new
     * one) changes nothing: the calibration and its learning rule still stand in.
     */
    @Synchronized
    fun observeServerQuota(limit: Int?, remaining: Int?) {
        if (limit == null && remaining == null) return
        val now = clock()
        ensureDayLocked(now)
        var changed = false
        if (limit != null && limit > 0) {
            val trusted = limit.coerceAtMost(SERVER_LIMIT_CAP)
            if (trusted != serverLimit) {
                serverLimit = trusted
                changed = true
            }
            // The server's own figure IS the allowance. The learning rule stays
            // for the case where no figure has ever been published.
            if (envelope != trusted) {
                envelope = trusted
                changed = true
            }
        }
        if (remaining != null && remaining >= 0) {
            val ceiling = when {
                serverLimit > 0 -> serverLimit
                envelope > 0 -> envelope
                else -> remaining
            }
            val trusted = remaining.coerceIn(0, maxOf(ceiling, 0))
            val previous = serverRemaining
            if (trusted != serverRemaining) {
                serverRemaining = trusted
                changed = true
            }
            serverAtMs = now
            // The spend the server implies. Adopted when it is LARGER than this
            // ledger's (a sibling device, or another app on this account, spent
            // requests this device never sent) - and also when the remainder
            // GREW, which is a reset: the day's count must then fall back to
            // what the server says, or the paste would keep claiming yesterday's
            // spend inside today's label.
            val implied = (ceiling - trusted).coerceAtLeast(0)
            val grew = previous >= 0 && trusted > previous
            if (implied > spent || grew) {
                spent = implied
                changed = true
            }
        }
        if (changed) persistLocked()
    }

    // ── The learning rule ──────────────────────────────────────────────

    /**
     * Simkl answered 429. [kind] is the class its body named.
     *
     *  - USER_DAILY: this account's spend AT FIRE TIME is the measurement of the
     *    quota. The envelope becomes 90% of it (floor [ENVELOPE_FLOOR]), and the
     *    `Retry-After` is recorded as the day's reset. No code change is needed
     *    to learn the number - the spend at the 429 IS the number.
     *  - APP_DAILY: the V1 app's pool, spent by every user. This account's
     *    volume did not cause it, so the envelope does not move; only the reset
     *    is recorded (waiting is the whole response).
     *  - BURST / NONE: nothing. A burst is not a daily quota.
     */
    @Synchronized
    fun noteRateLimit(
        kind: SimklAuthV2Rules.RateLimit,
        retryAfterSeconds: Long? = null
    ) {
        val now = clock()
        ensureDayLocked(now)
        when (kind) {
            SimklAuthV2Rules.RateLimit.USER_DAILY -> {
                hadDailyQuota429 = true
                if (serverLimit > 0) {
                    // The server already named the allowance, and a 429 does not
                    // change it - the account is simply done for the day. This
                    // is the case the old rule got wrong: a refusal a few
                    // requests into a fresh UTC day (five hours before Simkl's
                    // own reset) looked like "your allowance is tiny" and pinned
                    // the envelope to its 200 floor for days.
                    envelope = serverLimit
                    serverRemaining = 0
                    serverAtMs = now
                } else {
                    // A refusal can only ever LOWER the envelope (2026-12-02):
                    // `spent` is this account's ledger at fire time, and a
                    // shared-spend merge or an envelope already learned lower
                    // can leave it above the current value. Raising the envelope
                    // from a 429 is how the account spent itself into the same
                    // park every evening.
                    envelope = minOf(
                        envelope,
                        maxOf(ENVELOPE_FLOOR, spent - spent / 10)
                    )
                }
                observeResetLocked(now, retryAfterSeconds)
            }
            SimklAuthV2Rules.RateLimit.APP_DAILY -> {
                observeResetLocked(now, retryAfterSeconds)
            }
            SimklAuthV2Rules.RateLimit.BURST,
            SimklAuthV2Rules.RateLimit.NONE -> return
        }
        persistLocked()
    }

    private fun observeResetLocked(nowMs: Long, retryAfterSeconds: Long?) {
        val seconds = retryAfterSeconds ?: 0L
        if (seconds <= 0L) return
        observedResetMs = maxOf(observedResetMs, nowMs + seconds * 1_000L)
    }

    // ── The day ────────────────────────────────────────────────────────

    /**
     * Rolls the persisted day over when it is stale, adopting the store's record
     * for today on a fresh process.
     *
     * A finished day is scored here: no daily-class 429 and at least 80% of the
     * envelope spent means the envelope was too conservative, so it steps up
     * 10% (capped at [ENVELOPE_CAP]). A day with a USER_DAILY 429 never steps
     * up - the envelope was already pulled down to the observed spend.
     */
    private fun ensureDayLocked(nowMs: Long) {
        val today = budgetDay(nowMs)
        val account = accountKey()
        if (loadedAccount != account) {
            loadedAccount = account
            day = ""
            spent = 0
            envelope = ENVELOPE_REQUESTS
            observedResetMs = 0L
            hadDailyQuota429 = false
            persistBucket = 0
            publishedBucket = 0
            legRequests.clear()
            // Another account's allowance is not this one's.
            serverLimit = 0
            serverRemaining = -1
            serverAtMs = 0L
        }
        if (day.isBlank()) {
            val record = runCatching { store.load(account) }.getOrNull()
            if (record != null && record.day == today) {
                day = today
                spent = record.spent.coerceAtLeast(0)
                envelope = record.envelope.coerceIn(ENVELOPE_FLOOR, ENVELOPE_CAP)
                observedResetMs = record.observedResetMs
                hadDailyQuota429 = record.hadDailyQuota429
                serverLimit = record.serverLimit
                serverRemaining = record.serverRemaining
                serverAtMs = record.serverAtMs
                persistBucket = spent / PERSIST_EVERY
                publishedBucket = spent / PUBLISH_EVERY
                // The breakdown, not just the total: see [persistLocked].
                legRequests.clear()
                record.legs.forEach { (token, requests) ->
                    if (requests <= 0) return@forEach
                    SimklBudgetLeg.fromToken(token)?.let { leg -> legRequests[leg] = requests }
                }
                return
            }
            // A PREVIOUS day's record still owns the learned envelope
            // (2026-12-02). Its COUNT is spent, but the envelope is this
            // account's own measurement of its quota and outlives the day it
            // was learned in. Starting the new day from the calibration value
            // instead is why `learned=` read 600 again every morning after a
            // 429 had taught 200 the evening before, and why the account was
            // parked again by the next evening: the day began with 480 reads
            // allowed against a quota that had already been measured at a
            // fifth of that.
            adoptEnvelopeLocked(record)
            scoreFinishedDayLocked(
                spent = record?.spent ?: 0,
                hadDailyQuota429 = record?.hadDailyQuota429 ?: false
            )
            // The account's own figures outlive this app's day label: if the
            // server said "500 left" at 23:50 UTC, that is still what is left
            // after this app's midnight. The next response corrects either way.
            startDayLocked(today, runCatching { store.loadShared(account) }.getOrNull(), nowMs)
            return
        }
        if (today == day) return
        // The day changed under this process: score it on the values it holds,
        // then start the new one.
        scoreFinishedDayLocked(spent = spent, hadDailyQuota429 = hadDailyQuota429)
        startDayLocked(today, runCatching { store.loadShared(account) }.getOrNull(), nowMs)
    }

    /**
     * Takes [record]'s envelope as this process's own.
     *
     * The clamp is the floor/cap the learning rule already enforces, applied
     * again on the way in: a record written by an older build carries whatever
     * that build stored.
     */
    private fun adoptEnvelopeLocked(record: SimklBudgetRecord?) {
        if (record == null) return
        envelope = record.envelope.coerceIn(ENVELOPE_FLOOR, ENVELOPE_CAP)
    }

    /**
     * Scores the day that just ended: no daily-class 429 and at least
     * [CLEAN_DAY_SHARE_PERCENT] of the envelope spent means the envelope was too
     * conservative, so it steps up 10% (capped at [ENVELOPE_CAP]). A day with a
     * USER_DAILY 429 never steps up - the envelope had already been pulled down
     * to the observed spend.
     *
     * Takes the day's figures as arguments because a fresh process scores the
     * record it loaded, not its own empty memory.
     */
    private fun scoreFinishedDayLocked(spent: Int, hadDailyQuota429: Boolean) {
        // A day scored against a figure the SERVER published has nothing to
        // learn: stepping the envelope up would spend past the account's
        // allowance, which is the one thing this number exists to prevent.
        if (serverLimit > 0) return
        if (hadDailyQuota429 || envelope <= 0) return
        if (spent.toLong() * 100L >= envelope.toLong() * CLEAN_DAY_SHARE_PERCENT) {
            envelope = minOf(ENVELOPE_CAP, envelope + envelope / 10)
        }
    }

    private fun startDayLocked(today: String, shared: SimklSharedSpend?, nowMs: Long) {
        day = today
        spent = shared
            ?.takeIf { it.day == today && it.accountHash == accountHash() }
            ?.spent
            ?: 0
        // An observed reset outlives the UTC day it was seen in: a 429 at 23:00
        // naming a 02:00 reset would otherwise be forgotten at midnight and earn
        // an immediate second 429. Only a reset already in the past is dropped -
        // the MDBList `ensureBudget` rule. The envelope is kept either way: it is
        // the learned value.
        observedResetMs = if (observedResetMs > nowMs) observedResetMs else 0L
        hadDailyQuota429 = false
        persistBucket = spent / PERSIST_EVERY
        publishedBucket = spent / PUBLISH_EVERY
        legRequests.clear()
        persistLocked()
    }

    private fun persistLocked() {
        persistBucket = spent / PERSIST_EVERY
        val account = loadedAccount ?: return
        runCatching {
            store.save(
                account,
                SimklBudgetRecord(
                    day = day,
                    spent = spent,
                    envelope = envelope,
                    observedResetMs = observedResetMs,
                    hadDailyQuota429 = hadDailyQuota429,
                    serverLimit = serverLimit,
                    serverRemaining = serverRemaining,
                    serverAtMs = serverAtMs,
                    // The day's BREAKDOWN travels with its total (2026-12-04).
                    // It used to be in-memory only, so a paste taken after a
                    // restart read `spent=161/200 ... cw=0 cwp=0 lib=0 mov=0
                    // cnt=0` - a spent day attributed to nothing, which is the
                    // one question the line exists to answer: whether the
                    // counts and the rail were starved by the budget or never
                    // asked for.
                    legs = legRequests.entries.associate { it.key.token to it.value }
                )
            )
        }
    }

    /**
     * The budget's day, in SIMKL'S day, not UTC's (2026-12-13, F6).
     *
     * Simkl resets its daily allowance at midnight Eastern, and this ledger
     * rolled at midnight UTC - four or five hours EARLIER. In that window the
     * ledger started a fresh 400-request read budget while the account still
     * had yesterday's spend against it, so every evening's first reads were
     * refused and the rail was starved by a budget that thought it was clean.
     *
     * The 21:30 TCL paste is what makes the size of the window matter:
     * `day=2026-12-14 ... spent=430/500 ... server=70/500` at 21:30 Eastern,
     * i.e. 02:30 UTC. The two figures agree tonight (430 + 70 = 500), so the
     * count is not wrong - the DAY is: 2 hours and 30 minutes into the UTC day
     * the ledger already read 430, because what it was counting is a day that
     * began 21 hours and 30 minutes earlier. Eastern is where Simkl's day
     * starts, so it is where this one has to start, whatever timezone the
     * viewer lives in: this is the server's midnight, not theirs.
     */
    private fun budgetDay(nowMs: Long): String =
        Instant.ofEpochMilli(nowMs)
            .atZone(SIMKL_DAY_ZONE)
            .toLocalDate()
            .toString()

    /** When this ledger's day next re-opens: Simkl's own midnight. */
    private fun nextBudgetMidnight(nowMs: Long): Long =
        Instant.ofEpochMilli(nowMs)
            .atZone(SIMKL_DAY_ZONE)
            .toLocalDate()
            .plusDays(1)
            .atStartOfDay(SIMKL_DAY_ZONE)
            .toInstant()
            .toEpochMilli()

    // ── Cross-device ───────────────────────────────────────────────────

    /**
     * A non-reversible tag for the account, so a sibling's published spend is
     * applied only to the same account. Two profiles can hold two Simkl
     * accounts; MAX-merging one account's spend into the other's ledger would
     * hold back a leg that is not spending.
     *
     * A string hash, not the account name: the blob is a sync document.
     */
    fun accountHash(): String =
        Integer.toHexString((loadedAccount ?: accountKey()).hashCode())

    /**
     * The tag of the account the app is bound to RIGHT NOW (2026-12-03).
     *
     * [accountHash] answers the same question, but from `loadedAccount ?:
     * accountKey()` - which is what the ledger must use, because the record it
     * writes has to name the account whose spend it counted. A park is read from
     * repositories that are asked before anything touches the budget under a new
     * profile, and there `loadedAccount` still names the previous one. So the
     * parks ask this: a deadline must never be filed under an account that is no
     * longer on screen.
     */
    fun activeAccountTag(): String = Integer.toHexString(accountKey().hashCode())

    /** This device's spend today, for the profiles blob. Null when nothing. */
    @Synchronized
    fun sharedSpendForPublish(): SimklSharedSpend? {
        val now = clock()
        ensureDayLocked(now)
        if (spent <= 0) return null
        return SimklSharedSpend(day = day, spent = spent, accountHash = accountHash())
    }

    /**
     * A sibling device's published spend for this account.
     *
     * MAX, never MIN: spend only grows inside a UTC day, so a lower figure
     * arriving late must not hand the household its allowance back. A stale
     * day's figure is ignored outright.
     */
    @Synchronized
    fun applySharedSpend(day: String, spent: Int, accountHash: String) {
        if (day.isBlank() || spent <= 0) return
        val now = clock()
        ensureDayLocked(now)
        if (day != this.day) return
        if (accountHash != accountHash()) return
        if (spent <= this.spent) return
        this.spent = spent
        persistBucket = this.spent / PERSIST_EVERY
        publishedBucket = this.spent / PUBLISH_EVERY
        persistLocked()
        runCatching {
            store.saveShared(
                loadedAccount ?: accountKey(),
                SimklSharedSpend(day = day, spent = spent, accountHash = accountHash)
            )
        }
    }

    /** True once per [PUBLISH_EVERY] requests: the caller pushes the blob. */
    @Synchronized
    fun takePublishDue(): SimklSharedSpend? {
        if (!publishDue) return null
        publishDue = false
        return sharedSpendForPublish()
    }

    // ── Diagnostics ────────────────────────────────────────────────────

    /** The spend, as requests, for the diagnostics line. */
    @Synchronized
    fun spentToday(): Int {
        ensureDayLocked(clock())
        return spent
    }

    @Synchronized
    fun envelopeToday(): Int {
        ensureDayLocked(clock())
        return envelope
    }

    /** When the day re-opens: the later of Simkl's midnight and an observed reset. */
    @Synchronized
    fun resetAtMs(): Long {
        val now = clock()
        ensureDayLocked(now)
        return maxOf(nextBudgetMidnight(now), observedResetMs)
    }

    /**
     * The spend line, printed immediately after `SimklLegMeter.line()`.
     *
     * [spent] is REQUESTS (the F0 weights); the leg line beside it is EVENTS. A
     * `movies=32` leg line is 64 budget requests on the same paste, and that is
     * not a leak - the two lines answer different questions by design.
     *
     * The per-leg breakdown attributes the total to the leg that spent it, so a
     * 429 can be read against `mov=` instead of against a number.
     */
    @Synchronized
    fun line(use24Hour: Boolean): String {
        val now = clock()
        ensureDayLocked(now)
        // Write before printing. The count is persisted every [PERSIST_EVERY]
        // requests, so the last few of a day can be in memory only - and a
        // breakdown that does not add up to the `spent=` beside it is worse than
        // no breakdown: this line is the audit, so the attribution it prints is
        // the one a restart would read.
        persistLocked()
        return buildString {
            append("simkl budget: spent=")
            append(spent)
            append("/")
            append(envelope)
            // The EFFECTIVE stops, not the calibration constants (2026-12-02):
            // once an envelope was learned the line stopped adding up -
            // `spent=76/200 (reads stop 480)` claimed an allowance the gate no
            // longer gave. What the paste shows is what the gate does.
            append(" (reads stop ")
            append(readBudgetFor(envelope))
            append(", writes stop ")
            append(totalCeilingFor(envelope))
            append(") day=")
            append(day)
            append(" learned=")
            append(envelope)
            // What Simkl itself says, when it has said anything. `server=-/500`
            // is a paste that still carries the allowance with no remainder
            // observed yet; `server=437/500` means 437 requests are left today
            // across every app on this account.
            append(" server=")
            append(if (serverRemaining >= 0) serverRemaining else "-")
            append("/")
            append(if (serverLimit > 0) serverLimit else "-")
            // F5 (2026-12-11): how old that figure is. `server=0/500` is two
            // different facts at 30 seconds and at 9 hours - the first is the
            // account burning now, the second may predate the Eastern reset this
            // UTC ledger cannot name. Printed only when a figure has been seen.
            if (serverAtMs > 0L) {
                val ageMin = ((now - serverAtMs).coerceAtLeast(0L) / 60_000L)
                append(" age=")
                append(ageMin)
                append("min")
            }
            append(" ")
            append(breakdownLocked())
            if (observedResetMs > now) {
                append(", limited until ")
                append(DateFormats.time(observedResetMs, DateFormats.monthDayClock(use24Hour)))
            }
        }
    }

    private fun breakdownLocked(): String =
        SimklBudgetLeg.displayOrder.joinToString(" ") { leg ->
            "${leg.token}=${legRequests[leg] ?: 0}"
        }
}

/**
 * One Simkl request leg, and what it costs.
 *
 * [requestsPerTrigger] is the cost of one cold trigger in REQUESTS: a CW fetch
 * is playback + watching (2) before its walk, a movies pair is 2, everything
 * else is one per request. [readFraction] is where a refetchable leg stops, as
 * a share of [SimklDailyBudget.READ_BUDGET]; essential writes ignore it and
 * stop at [SimklDailyBudget.TOTAL_CEILING] instead.
 */
internal enum class SimklBudgetLeg(
    val token: String,
    val requestsPerTrigger: Int,
    val essential: Boolean,
    val readFraction: Double
) {
    /** Continuation Watching's playback + watching-shows reads. The last read
     * to defer: the rail is what the app is for. */
    CW_CORE("cw", 2, false, 1.0),

    /** The completed-shows walk inside a CW fetch. First CW read to go (85%). */
    CW_TALLIES("cwp", 1, false, 0.85),

    /**
     * The shared all-shows walk: the connect page's counts, Continue
     * Watching's seeds, and both the completed and the partial show sets.
     *
     * It used to stop at 75% of the read budget - 120 of the learned 160 - on
     * the theory that it should yield to the detail and CW legs. The
     * 2026-12-03 paste is what that costs: `spent=141/200 (reads stop 160)`
     * with `simkl reads: free`, `lib=0 counts=0 act=0`, `cwload simkl=0`, and
     * "simkl says connected but no cw items and doesn't show the counts". One
     * guard had switched off every Simkl surface at 88% of the day's reads
     * while the account still had ~19 reads and all of its writes. The rail
     * and the counts are the app's whole use of the account, and this read is
     * cached for 12 h, so it now stops where reads stop ([CW_CORE]'s ceiling)
     * rather than at a fraction of it.
     */
    LIBRARY("lib", 1, false, 1.0),

    /**
     * The completed-movie pair: two requests per refresh, cached 15 min in
     * memory and 12 h on disk.
     *
     * It used to stop at 65% of the read budget - 104 of the learned 160 - on
     * the same "yield to the later legs" theory the library walk was written
     * with, and the 2026-12-03 report is what that costs. The connect page's
     * counters are BOTH legs or nothing, and the movie half is this pair, so a
     * refused pair hides "MOVIES WATCHED" beside a series count that did
     * answer - the empty-account shape the page exists to disprove. A refusal
     * answers [cached] while a memory or 12 h disk copy exists; once none does,
     * the refusal IS the empty answer. It now stops where reads stop, like
     * [LIBRARY] and [COUNTS].
     */
    MOVIES("mov", 2, false, 1.0),

    /**
     * The connect page's library totals, and the only place a viewer can see
     * that the account they just linked actually holds anything.
     *
     * It used to hide at 55% of the read budget - 88 of the learned 160 - and
     * the 2026-12-03 field report is what that costs: re-signing into Simkl
     * brought every episode marker back, and the connect page still said
     * "connected" with no counters under it, on a day that had spent 144. A
     * refusal here is indistinguishable from "this account is empty", which is
     * the one thing the page exists to disprove. Its two underlying reads are
     * the library walk and the movie pair, both of which answer a cache first,
     * so the leg is nearly free when the markers are lit; it now stops where
     * reads stop, like [LIBRARY] and [CW_CORE].
     */
    COUNTS("cnt", 0, false, 1.0),
    DETAIL_PLAYBACK("det", 1, false, 0.55),
    WATCHLIST("wl", 2, false, 0.40),
    SETTINGS("set", 1, false, 0.40),
    ACTIVITIES("act", 1, false, 0.40),

    /** Best-effort playback events: skipped at the ceiling (the next playback
     * event retries; the completion carries the durable state). */
    SCROBBLE("scr", 1, true, 1.0),
    RATINGS("rat", 1, true, 1.0),
    COMPLETIONS("wri", 1, true, 1.0),
    DELETES("del", 1, true, 1.0),

    /** Device code / poll / revoke: counted, never refused. */
    AUTH("auth", 1, false, 1.0);

    companion object {

        /** Printed in this order, so two pastes line up. */
        val displayOrder: List<SimklBudgetLeg> = listOf(
            CW_CORE,
            CW_TALLIES,
            LIBRARY,
            MOVIES,
            COUNTS,
            DETAIL_PLAYBACK,
            SCROBBLE,
            RATINGS,
            COMPLETIONS,
            DELETES,
            WATCHLIST,
            SETTINGS,
            ACTIVITIES,
            AUTH
        )

        /**
         * The leg a request belongs to, from its path - the interceptor's
         * backstop classification. The precise per-leg gates live at the call
         * sites, where the leg and its expected cost are known; this is only
         * what a leg that forgot to ask gets refused as.
         *
         * `method` matters for `sync/playback`: a GET is a read, a DELETE is the
         * per-session delete the repository queues at 32.
         */
        /**
         * The leg a persisted [token] names, or null for a token this build no
         * longer knows.
         *
         * A stored breakdown outlives the build that wrote it: a leg that was
         * renamed or removed must drop out of the restored map rather than throw
         * or land on the wrong leg. The spend it named stays in `spent` either
         * way, which is the number that decides what is allowed.
         */
        fun fromToken(token: String): SimklBudgetLeg? =
            entries.firstOrNull { it.token == token }

        fun forPath(path: String, method: String = "GET"): SimklBudgetLeg {
            val p = path.lowercase()
            return when {
                p.contains("oauth") -> AUTH
                p.contains("scrobble") -> SCROBBLE
                p.contains("ratings") -> RATINGS
                p.contains("playback") && method.equals("DELETE", ignoreCase = true) -> DELETES
                p.contains("playback") -> CW_CORE
                // Hold/dropped shelves are WATCHLIST-class (first to go under
                // read pressure, spec 2026-12-16 F2).
                p.contains("/hold") || p.contains("/dropped") -> WATCHLIST
                // Custom-list writes serialize under the completions write
                // budget; custom-list reads share the watchlist read class.
                p.contains("lists/") ->
                    if (method.equals("POST", ignoreCase = true)) COMPLETIONS else WATCHLIST
                p.contains("movies") -> MOVIES
                p.contains("all-items") -> LIBRARY
                p.contains("history") || p.contains("add-to-list") -> COMPLETIONS
                p.contains("settings") -> SETTINGS
                p.contains("activities") -> ACTIVITIES
                else -> LIBRARY
            }
        }
    }
}

/**
 * The day's per-leg request counts as one compact string: `cw=44,cwp=20,lib=5`.
 *
 * A map in prefs would be a key per leg per account; one row keeps the write a
 * single `putString` beside the count it belongs to, and the tokens are the ones
 * the paste already prints ([SimklBudgetLeg.token]), so the stored string and the
 * `simkl budget:` line cannot drift apart. Here rather than beside the prefs
 * store because it is pure: the JVM harness can round-trip it.
 *
 * Zero and negative entries are dropped - a leg with no requests is the absence
 * of a row, not a row of 0 - and a malformed pair is skipped rather than thrown:
 * the count it accompanies is the number that decides what is allowed, and a
 * corrupt breakdown must not take the ledger down with it.
 */
internal fun encodeSimklLegRequests(legs: Map<String, Int>): String =
    legs.entries
        .filter { it.value > 0 && it.key.isNotBlank() }
        .joinToString(",") { "${it.key}=${it.value}" }

/** Reads [encodeSimklLegRequests]'s string; null or garbage decodes to empty. */
internal fun decodeSimklLegRequests(raw: String?): Map<String, Int> {
    if (raw.isNullOrBlank()) return emptyMap()
    val out = LinkedHashMap<String, Int>()
    raw.split(',').forEach { entry ->
        val at = entry.indexOf('=')
        if (at <= 0) return@forEach
        val token = entry.substring(0, at).trim()
        val requests = entry.substring(at + 1).trim().toIntOrNull() ?: return@forEach
        if (token.isNotEmpty() && requests > 0) out[token] = requests
    }
    return out
}

/** The persisted day's state: one row per Simkl account. */
internal data class SimklBudgetRecord(
    val day: String,
    val spent: Int,
    val envelope: Int,
    val observedResetMs: Long,
    val hadDailyQuota429: Boolean,
    /**
     * The day's requests per leg token, so the spend survives a restart with its
     * breakdown. Empty on a record written before this was stored, which reads
     * as "spent, attribution unknown" - the same thing the old line said.
     */
    val legs: Map<String, Int> = emptyMap(),
    /**
     * The account's daily allowance as Simkl published it, or 0 when nothing
     * has been observed. Kept in the record so a restart does not go back to
     * guessing a number the server already stated (2026-12-06).
     */
    val serverLimit: Int = 0,
    /**
     * Requests left today per Simkl, or -1 while unknown. This is the gate's
     * ceiling once it is known: it counts every app the account is connected
     * to, which no per-device count can.
     */
    val serverRemaining: Int = -1,
    /** When [serverRemaining] was observed - the staleness of a zero. */
    val serverAtMs: Long = 0L
)

/** A spend figure as it travels through the profiles blob. */
internal data class SimklSharedSpend(
    val day: String,
    val spent: Int,
    val accountHash: String
)

/**
 * Where the day survives a restart. The app installs a `SharedPreferences`
 * implementation (`kbstream_simkl_daily_budget`); the tests install an
 * in-memory one, which is why this object has no Android types.
 */
internal interface SimklBudgetStore {
    fun load(account: String): SimklBudgetRecord?
    fun save(account: String, record: SimklBudgetRecord)
    fun loadShared(account: String): SimklSharedSpend?
    fun saveShared(account: String, spend: SimklSharedSpend)
}

/** Before app start (and in tests): nothing persists. */
internal object NoSimklBudgetStore : SimklBudgetStore {
    override fun load(account: String): SimklBudgetRecord? = null
    override fun save(account: String, record: SimklBudgetRecord) = Unit
    override fun loadShared(account: String): SimklSharedSpend? = null
    override fun saveShared(account: String, spend: SimklSharedSpend) = Unit
}
