package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.debrid.TorBoxCloudPicker
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Auto-play's walk down the ranked list, through the debrid resolver when it has
 * to.
 *
 * The field case: with a P2P add-on installed beside the URL-serving ones, the
 * fastest answer was a list of torrent HASHES. Auto-play's eligible set was
 * "rows with a URL", so it saw nothing to start and handed the viewer a picker;
 * the picker showed that one add-on, because the press-of-Play collection had
 * already stopped (see StreamsViewModel). The rows were not unplayable - the
 * viewer's own TorBox account could turn a cached one into a CDN link in a round
 * trip - the app simply never asked.
 *
 * So autoplay walks: a row with its own link starts immediately (the common case
 * and the untouched one), and a hash row goes through [resolve]. A failure moves
 * to the NEXT candidate rather than stopping, because autoplay's job is to find A
 * working source, not to defend one. RESOLVES are capped: a cached torrent's
 * check is one round trip, but a create on an uncached one is not, and the path
 * to the first frame has to stay bounded - but the cap bounds the round trips,
 * not the walk. Once it is spent the walk keeps going over the remaining
 * candidates WITHOUT resolving them, so a url-bearing row behind a pile of
 * hashes still starts instead of handing the viewer a picker.
 *
 * [pick] is the caller's own choice of the next candidate (episode rules, season
 * packs, the quality ceiling - see [EpisodeMatch.autoplayPick] and
 * [AutoPlayQuality]) evaluated against what is LEFT, so removing a candidate that
 * would not resolve cannot change which rules apply to the rest. MANUAL presses
 * do not come through here: one attempt and a message is the right answer to a
 * press on a row the viewer chose.
 *
 * Round 2 overlaps one wait it used to pay serially: when the pick and the row
 * behind it are a pair the caller allows to RACE ([start]'s `canRace`), both are
 * resolved at once and the first link wins. One race at a time, two resolves at
 * most, one budget charge for the pair, and never across a tier, a URL row or a
 * row whose resolve could create - the caller owns those facts and passes the
 * answer in.
 */
object AutoplayWalk {

    /** How many hash rows one autoplay may try to prepare. */
    const val MAX_RESOLVE_ATTEMPTS = 3

    /**
     * One TOTAL time budget for a walk (spec C20).
     *
     * Each attempt keeps the per-call timeouts it always had; this bounds their
     * SUM, which is what the viewer actually waits through. Three resolves are
     * three round trips at best, and an evening of a slow debrid host made
     * "Finding sources…" run for minutes with Back as the only way out. Twenty
     * seconds is generous for three calls and still leaves the picker as the
     * worst case.
     */
    const val DEFAULT_BUDGET_MS = 20_000L

    /**
     * Batch E (2027-01-01): one candidate's slice of the walk budget. A hung
     * TorBox candidate used to consume the whole 20 s before the next row (often
     * a free HTTP link) was tried; each candidate now stops at this slice.
     */
    const val CANDIDATE_SLICE_MS = 7_000L

    /**
     * What to start.
     *
     * [sources] is [candidates] with the prepared stream substituted in place of
     * the hash row it came from - the same substitution the picker's manual press
     * makes, so the player's list holds the link it is actually playing (and the
     * "next source" walk continues from the right place).
     *
     * A row the walk was answered NO by is NOT in it: a hash that would not
     * resolve, or one the budget never got to, is a row the player cannot start,
     * and leaving it in made "next source" walk onto a dead link the walk had
     * already refused. Every other row keeps its order, so the player's list is
     * still a subsequence of [candidates]; names are resolved by stream identity
     * rather than by index (see `addonsFor`), which is what makes the removal
     * safe for the parallel add-on array.
     */
    data class Start(
        val stream: Stream,
        val sources: List<Stream>,
        val resolved: Boolean
    )

    /**
     * Walks [candidates] in order and answers what to start, or null when
     * nothing in the list can be started.
     */
    suspend fun start(
        candidates: List<Stream>,
        pick: (remaining: List<Stream>) -> Stream?,
        resolve: suspend (Stream) -> Stream?,
        maxAttempts: Int = MAX_RESOLVE_ATTEMPTS,
        budgetMs: Long = DEFAULT_BUDGET_MS,
        /** Per-candidate slice of the walk budget (Batch E). */
        candidateSliceMs: Long = CANDIDATE_SLICE_MS,
        /**
         * Whether the picked row and the row behind it may be resolved at the
         * same time (spec round 2, F2). The caller owns the rule because it is
         * the caller that knows the account's cached verdict and whether a
         * resolve could create; the walk only knows what it was handed.
         */
        canRace: (Stream, Stream) -> Boolean = { _, _ -> false },
        /** `won` or `lost`, once per race, for the resolve line (spec F4). */
        onRace: (String) -> Unit = {}
    ): Start? {
        var remaining = candidates
        var attempts = 0
        // Wall clock rather than a timer coroutine: the budget has to describe
        // the wait the VIEWER is paying, and each attempt can spend an arbitrary
        // slice of it.
        val deadline = System.currentTimeMillis() + budgetMs
        // The rows the walk abandoned, by identity - a failed hash and a hash the
        // spent budget skipped both count. [sourcesFor] leaves them out of the
        // list the player is handed.
        val abandoned = ArrayList<Stream>()
        var torBoxFailures = 0
        val isTorBoxRow: (Stream) -> Boolean = { row ->
            (row.url.isNullOrBlank() && !row.infoHash.isNullOrBlank()) ||
                TorBoxCloudPicker.isCloudRow(row)
        }
        // Batch E: after the first TorBox failure, look for the best HTTP row
        // the caller's own pick rules would accept. This interleaves free links
        // between hash attempts instead of spending the budget on TorBox only.
        val pickHttpFallback: (List<Stream>) -> Stream? = { pool ->
            var scan = pool
            var found: Stream? = null
            val skipped = ArrayList<Stream>()
            while (true) {
                val next = pick(scan) ?: break
                if (!next.url.isNullOrBlank() && !TorBoxCloudPicker.isCloudRow(next)) {
                    // The hash rows the fallback skipped are abandoned for this
                    // walk too, so the player's source list matches the walk.
                    abandoned += skipped
                    found = next
                    break
                }
                skipped += next
                val rest = scan.without(next) ?: break
                scan = rest
            }
            found
        }
        val sourcesFor: (prepared: Stream?, from: Stream) -> List<Stream> = { prepared, from ->
            candidates
                .filterNot { row -> abandoned.any { it === row } }
                .map { row -> if (prepared != null && row === from) prepared else row }
        }
        while (true) {
            val candidate = if (torBoxFailures > 0) {
                pickHttpFallback(remaining) ?: pick(remaining)
            } else {
                pick(remaining)
            } ?: return null
            // E6: a fuzzy cloud match must confirm with its filename before it
            // plays, so auto-play leaves it to the picker (the manual press that
            // owns the confirm dialog). Exact cloud matches still auto-start.
            if (TorBoxCloudPicker.needsConfirm(candidate)) return null
            // A cloud row carries a reference rather than a link (see
            // TorBoxCloudPicker), so it is prepared like a hash row: handing its
            // `kbstream-torbox-cloud:` address to the player would be a dead
            // link the walk itself declared ready.
            if (!candidate.url.isNullOrBlank() && !TorBoxCloudPicker.isCloudRow(candidate)) {
                return Start(
                    candidate,
                    TorBoxCloudPicker.forPlayer(sourcesFor(null, candidate)),
                    resolved = false
                )
            }
            // The resolve budget (attempts OR time) is spent, but the LIST is
            // not: skip this hash and ask again, so a url-bearing row anywhere
            // behind it still starts. Returning null here was how a hash-heavy
            // list whose first three hashes had failed abandoned the free rows
            // after them.
            val leftMs = deadline - System.currentTimeMillis()
            if (attempts >= maxAttempts || leftMs <= 0L) {
                abandoned += candidate
                remaining = remaining.without(candidate) ?: return null
                continue
            }
            // F2: the row the pick would reach NEXT is read here only for a
            // hash candidate (a URL row starts without a resolve, so there is
            // nothing to race). The rule that decides whether the pair may
            // race is the caller's.
            val hashCandidate = candidate.url.isNullOrBlank() && !candidate.infoHash.isNullOrBlank()
            val rival = if (hashCandidate) {
                remaining.without(candidate)?.let { rest ->
                    pick(rest)?.takeIf { row ->
                        row.url.isNullOrBlank() && !TorBoxCloudPicker.isCloudRow(row)
                    }
                }
            } else {
                null
            }
            val race = rival != null && canRace(candidate, rival)
            // One attempt for the pair, not one each: the budget bounds the
            // WAIT, and the two legs share it.
            attempts++
            if (race) {
                val second = rival
                val raced = if (second == null) null else withTimeoutOrNull(
                    minOf(leftMs, candidateSliceMs * 2)
                ) {
                    raceTopTwo(candidate, second, resolve)
                }
                val winner = raced?.winner
                val winnerRow = raced?.winnerRow
                if (winner != null && winnerRow != null) {
                    onRace("won")
                    return Start(
                        stream = winner,
                        sources = TorBoxCloudPicker.forPlayer(sourcesFor(winner, winnerRow)),
                        resolved = true
                    )
                }
                // Both legs failed (or the budget ran out): this is exactly the
                // serial walk's outcome for these two rows, in one wait. Both
                // are abandoned, and the reasons are already in the trace from
                // each resolve.
                onRace("lost")
                if (isTorBoxRow(candidate) || isTorBoxRow(second)) torBoxFailures++
                abandoned += candidate
                if (second != null) abandoned += second
                val rest = remaining.without(candidate)
                remaining = (if (second == null) rest else rest?.without(second)) ?: return null
                continue
            }
            // The attempt is bounded by its own slice (Batch E) AND what is LEFT
            // of the overall budget. A timeout cancels the resolve (which cancels
            // its HTTP call - see Call.awaitResponse), so a hung host cannot
            // outlive the budget and cannot starve a free HTTP row behind it.
            val sliceMs = minOf(leftMs, candidateSliceMs)
            val prepared = withTimeoutOrNull(sliceMs) { resolve(candidate) }
            if (prepared != null) {
                return Start(
                    stream = prepared,
                    // Every OTHER cloud row is cleared out of the hand-off for
                    // the same reason: the player must not be given a reference
                    // in place of a link.
                    sources = TorBoxCloudPicker.forPlayer(sourcesFor(prepared, candidate)),
                    resolved = true
                )
            }
            // Identity, not equality: two add-ons can serve the same torrent,
            // and the rows the picker ranks are the objects in this list.
            if (isTorBoxRow(candidate)) torBoxFailures++
            abandoned += candidate
            remaining = remaining.without(candidate) ?: return null
        }
    }

    /** A race's answer: the stream to start and the row it came from. */
    private class RaceOutcome(val winner: Stream?, val winnerRow: Stream?)

    /**
     * Resolves [first] and [second] at the same time, and starts the first
     * playable link. Both must already be allowed to race (see [start]'s
     * `canRace`), and the loser is cancelled: its minted link, if it already
     * completed, is in the resolver's link memo and is never played or filed.
     *
     * A channel rather than `select`: a leg that answers NULL is not a race
     * result, so the other leg keeps running - the first SUCCESS wins.
     */
    private suspend fun raceTopTwo(
        first: Stream,
        second: Stream,
        resolve: suspend (Stream) -> Stream?
    ): RaceOutcome = coroutineScope {
        val results = Channel<Pair<Stream, Stream?>>(2)
        val legs = listOf(first, second).map { row ->
            launch { results.send(row to resolve(row)) }
        }
        var answered = 0
        var winner: Stream? = null
        var winnerRow: Stream? = null
        while (answered < 2 && winner == null) {
            val (row, prepared) = results.receive()
            answered++
            if (prepared != null) {
                winner = prepared
                winnerRow = row
            }
        }
        legs.forEach { it.cancel() }
        RaceOutcome(winner, winnerRow)
    }

    /**
     * [this] without [candidate], or null when it was not in the list at all.
     *
     * The null is the loop's termination guard: [pick] is the caller's function
     * and a pick that names a row it was not offered would otherwise leave
     * `remaining` unchanged and spin forever.
     */
    private fun List<Stream>.without(candidate: Stream): List<Stream>? {
        val next = filterNot { it === candidate }
        return next.takeIf { it.size < size }
    }
}
