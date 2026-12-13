package com.kennyb1201.kbstream.data.sync

import java.util.concurrent.ConcurrentHashMap

/**
 * When one outbox row stops being retried, and why (spec 2026-12-08, F1).
 *
 * The 18:36 paste is the argument: `sync flush loop: alive, last flush 2h ago,
 * 0 rows of 1 (no progress)` beside `flush: 200 attempted, 0 uploaded (no
 * progress)`. One row could never upload, nothing said which row or why, and
 * the loop woke every minute to spend the same doomed request - 200 of them -
 * while `pending=0` claimed there was nothing to send at all.
 *
 * Three answers, all pure so a unit test can hold them:
 *
 *  - [Failure] names WHY a chunk was refused, from the exception alone. The
 *    message is classified here and nowhere else, so two paths cannot disagree
 *    about what "403" meant.
 *  - [onFailure] paces the next try: exponential backoff for a transient
 *    failure (offline, 429, an unknown throw), two strikes for a permanent one
 *    (RLS/rejected, payload too large) - a row the server will never accept is
 *    not retried 200 times.
 *  - [RowState.quarantined] is the give-up state, and ONLY a permanent refusal
 *    reaches it. The row stays in the outbox (never lost, never re-queued
 *    behind the viewer's back), it is simply not offered to the network again,
 *    and the diagnostics name it once with its reason code.
 *
 * A transient failure is deliberately never parked: an offline write must still
 * land when the network comes back (the sync contract this layer is built on).
 * What changes for it is the RATE - one attempt per 15-minute cap instead of one
 * per minute - which is what turns the 200-attempt paste into a quiet line.
 *
 * The attempt count lives in the sync layer's own prefs (see [encode] /
 * [decode]), so a stuck row is still named after a force-stop instead of
 * starting its count over on every launch.
 */
internal object OutboxRetryPolicy {

    /**
     * Retries a permanent failure gets: one honest retry, then parked.
     *
     * Two, not one: a 4xx can be the tail of a session that was being restored
     * when the chunk left, and the retry is what tells a stale token apart from
     * a row the server will never take.
     */
    const val PERMANENT_ATTEMPTS = 2

    /**
     * The wait before each retry. The last entry is the cap: a row that keeps
     * failing transiently is tried at most once every 15 minutes, not once a
     * minute forever.
     */
    val BACKOFF_MS = longArrayOf(60_000L, 120_000L, 240_000L, 480_000L, 900_000L)

    /** What a refused upload was refused BY. */
    enum class Failure(val token: String, val permanent: Boolean) {
        /** RLS, 401/403/404: the cloud will never take this row as it stands. */
        REJECTED("rejected", true),

        /** 413 / a body over the request limit. */
        TOO_LARGE("too-large", true),

        /** 429: the server asked us to wait. */
        RATE_LIMITED("rate-limited", false),

        /** No network, timeout, DNS. */
        OFFLINE("offline", false),

        /** Anything else: paced like a transient failure, named as unknown. */
        UNKNOWN("unknown", false);

        companion object {
            /** Classifies one failed chunk from its exception. */
            fun of(error: Throwable?): Pair<Failure, String> {
                val message = error?.message.orEmpty()
                val code = HTTP_CODE.find(message)?.value
                val failure = when {
                    code == "413" -> TOO_LARGE
                    code == "429" -> RATE_LIMITED
                    code != null && code.startsWith("4") -> REJECTED
                    RLS.containsMatchIn(message) -> REJECTED
                    TOO_BIG.containsMatchIn(message) -> TOO_LARGE
                    NETWORK.containsMatchIn(message) -> OFFLINE
                    error is java.io.IOException -> OFFLINE
                    else -> UNKNOWN
                }
                // The reason code a paste reads: `rejected:403`, `offline:transport`.
                //
                // Never the exception's CLASS NAME: an R8 release build
                // renames it, and the 2026-12-13 paste carried
                // `reason=rejected:cx8` - a parked watch row whose cause no
                // reader could name, which is how a permanently parked row
                // stays invisible. The message is what survives minification,
                // and it is reduced to a short, safe fragment here.
                val detail = code ?: messageDetail(message)
                return failure to "${failure.token}:$detail"
            }
        }
    }

    /**
     * One row's retry state. [reason] is the code from [Failure.of] when the
     * row is parked, or the last failure that armed the backoff.
     */
    data class RowState(
        val attempts: Int = 0,
        val nextAttemptAtMs: Long = 0L,
        val quarantined: Boolean = false,
        val reason: String = "",
        /**
         * The app build that wrote this state (see [requeuedOnNewBuild]).
         *
         * Zero for every row persisted by a build before this field existed,
         * which is exactly the case a requeue is for.
         */
        val build: Int = 0
    ) {
        /** Only an un-parked row is offered to the network. */
        val uploadable: Boolean get() = !quarantined
    }

    /**
     * The state after one failed attempt.
     *
     * A permanent failure parks the row on its second strike; a transient one
     * only backs off, forever, capped at [BACKOFF_MS]'s last entry - an offline
     * write is not a dead one, so parking it would lose a legitimate write. The
     * cap keeps even that row to at most one attempt every 15 minutes.
     */
        fun onFailure(
        previous: RowState?,
        nowMs: Long,
        failure: Failure,
        reason: String,
        /** The build that observed the failure, stamped into the parked state. */
        build: Int = 0
    ): RowState {
        val attempts = (previous?.attempts ?: 0) + 1

        if (failure.permanent && attempts >= PERMANENT_ATTEMPTS) {
            return RowState(
                attempts = attempts,
                nextAttemptAtMs = 0L,
                quarantined = true,
                reason = reason,
                build = build
            )
        }
        val wait = BACKOFF_MS[(attempts - 1).coerceIn(0, BACKOFF_MS.lastIndex)]
        return RowState(
            attempts = attempts,
            nextAttemptAtMs = nowMs + wait,
            quarantined = false,
            reason = reason,
            build = build
        )
    }

    /**
     * [state] with its quarantine lifted when a NEW build reads it.
     *
     * A permanent refusal parks a row after two strikes, which is right for a
     * row the server will never take - and wrong for a row the OLD BUILD could
     * not send. The 2026-12-13 paste parked a watch row as `rejected:cx8`: the
     * reason was a minified class name, so the classifier had not read a status
     * code at all, and the row then sat on one device forever. A new build gets
     * to try it once more, from a clean count, because the code that judged it is
     * not the code that is running now.
     *
     * Deliberately per BUILD, not per launch: a row that this build parks stays
     * parked until the next version, so a genuinely refused row is still not
     * retried two hundred times.
     */
    fun requeuedOnNewBuild(state: RowState, currentBuild: Int): RowState =
        if (state.quarantined && state.build != currentBuild) {
            state.copy(attempts = 0, nextAttemptAtMs = 0L, quarantined = false, build = currentBuild)
        } else {
            state
        }

    /** Whether [state] may be offered to the network at [nowMs]. */
    fun isDue(state: RowState?, nowMs: Long): Boolean =
        state == null || (!state.quarantined && nowMs >= state.nextAttemptAtMs)

    /**
     * How long the flush loop should sleep now.
     *
     * A row waiting out its backoff is not due yet, so the loop sleeps until
     * it is (never less than [minDelayMs]); a set where every row is parked -
     * or empty - has no work in it at all, so it sleeps [maxDelayMs] instead of
     * waking every minute to find that out.
     */
    fun idleDelayMs(
        states: Collection<RowState>,
        nowMs: Long,
        minDelayMs: Long = 60_000L,
        maxDelayMs: Long = 15 * 60_000L
    ): Long {
        val next = states.filter { !it.quarantined }.minOfOrNull { it.nextAttemptAtMs }
            ?: return maxDelayMs
        return (next - nowMs).coerceIn(minDelayMs, maxDelayMs)
    }

    /** How many of [states] are parked. */
    fun parkedCount(states: Collection<RowState>): Int = states.count { it.quarantined }

    // ── durable form ──────────────────────────────────────────────────────
    //
    // One prefs string: `id<TAB>attempts<TAB>nextAt<TAB>q<TAB>reason` per
    // row, newline separated. Tab rather than a pipe because the row id is
    // itself `table|keyColumn|key`. SHAPE ONLY - the row id and a reason code,
    // never a payload or a credential, the same rule every other line in this
    // package follows.

    /** The prefs key the encoded map lives under, in the sync layer's own file. */
    const val PREFS_RETRY_STATES = "outbox:retry"

    private const val FIELD = "\t"

    fun encode(states: Map<String, RowState>): String =
        states.entries
            .sortedBy { it.key }
            .joinToString("\n") { (id, state) ->
                listOf(
                    id,
                    state.attempts.toString(),
                    state.nextAttemptAtMs.toString(),
                    if (state.quarantined) "1" else "0",
                    state.reason,
                    state.build.toString()
                ).joinToString(FIELD)
            }

    fun decode(raw: String?): Map<String, RowState> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = ConcurrentHashMap<String, RowState>()
        raw.lineSequence().forEach { line ->
            val parts = line.split(FIELD)
            if (parts.size < 5) return@forEach
            // Two shapes: the five-field line an older build wrote, and the
            // six-field one with the build stamped on the end. A legacy row
            // reads back with build 0, which is what a requeue keys on.
            val tagged = parts.size >= 6
            val state = RowState(
                attempts = parts[1].toIntOrNull() ?: return@forEach,
                nextAttemptAtMs = parts[2].toLongOrNull() ?: return@forEach,
                quarantined = parts[3] == "1",
                reason = if (tagged) {
                    parts.drop(4).dropLast(1).joinToString(FIELD)
                } else {
                    parts.drop(4).joinToString(FIELD)
                },
                build = if (tagged) parts.last().toIntOrNull() ?: 0 else 0
            )
            out[parts[0]] = state
        }
        return out
    }

    /**
     * A short, build-stable fragment of a failure message for [Failure.of].
     *
     * Three rules, and they are all about a line that is pasted into issue
     * threads: a URL is reduced to [TRANSPORT] rather than quoted (a signed URL
     * is a credential), anything outside a tiny alphabet goes, and the result is
     * capped. A message with nothing usable answers [NO_MESSAGE], which is still
     * better than a class name that means nothing.
     */
    fun messageDetail(message: String): String {
        if (message.isBlank()) return NO_MESSAGE
        val lowered = message.lowercase()
        if (lowered.contains("http://") || lowered.contains("https://")) return TRANSPORT
        val cleaned = message
            .replace(Regex("[^A-Za-z0-9 _.:-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(MAX_DETAIL_CHARS)
            .trim()
        return cleaned.ifBlank { NO_MESSAGE }
    }

    /** The token a message that quoted a URL is reduced to. */
    const val TRANSPORT = "transport"

    /** The token a failure with no readable message carries. */
    const val NO_MESSAGE = "no-message"

    /** Long enough to name a cause, short enough for one line. */
    private const val MAX_DETAIL_CHARS = 48

    private val HTTP_CODE = Regex("\\b([45]\\d\\d)\\b")

    private val RLS = Regex("(?i)(row-level security|violates|permission denied|jwt|unauthorized|forbidden)")

    private val TOO_BIG = Regex("(?i)(payload too large|request entity too large|too large)")

    private val NETWORK = Regex("(?i)(timeout|timed out|unable to resolve|unknown host|connection|network|socket|offline)")
}
