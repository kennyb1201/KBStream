package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.domain.streamengine.SourceAddonPreference
import com.kennyb1201.kbstream.domain.streamengine.StreamRanker
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Who is dead for THIS playback session, and how the next source is chosen
 * around them.
 *
 * The reported problem: when a source fails to open, "try next source" walks
 * the ranked list in order - and that list is typically headed by several more
 * links from the SAME dead addon, so the viewer watches three or four failures
 * from one addon before reaching a working source from another. The persistent
 * memory ([com.kennyb1201.kbstream.data.player.SourceAddonMemory]) records the
 * failure for FUTURE sessions, but the current one learned nothing, and the
 * first failure was always user-visible: the player tried, timed out, and only
 * then moved on.
 *
 * This object is the in-session half. A set of normalized addon names, filled
 * two ways - by the pre-playback probe ([SourcePlaybackProbe]), which checks
 * the top-ranked sources before the player is asked to open one, and by the
 * open-failure paths, which mark an addon dead the moment a file fails to
 * open during playback.
 *
 * Deliberately NOT persisted: [com.kennyb1201.kbstream.data.player.SourceAddonMemory]
 * owns the cross-session record (per title, per profile, expiring). This owns
 * the next ten seconds of one session, and a new session starts empty.
 */
internal object SourceAddonSession {

    /**
     * How many candidates the probe will test, counting from the head of the
     * ranked list. Three, so the worst case is three short ranged GETs rather
     * than a walk down the whole list.
     */
    const val MAX_PROBES = 3

    /** The same normalization the persistent memory uses, for the same reason. */
    fun normalize(addon: String?): String = SourceAddonPreference.normalize(addon)

    /**
     * Marks [addon] dead for this session. A blank or null name is never added:
     * an unattributable failure must not be blamed on whatever source happens
     * to be first.
     *
     * @return true when the name was newly added, false when it was blank or
     * already dead.
     */
    fun markDead(dead: MutableSet<String>, addon: String?): Boolean {
        val key = normalize(addon)
        if (key.isEmpty()) return false
        return dead.add(key)
    }

    /** True when the source at [index] belongs to an addon dead this session. */
    fun isDead(addons: List<String?>, index: Int, dead: Set<String>): Boolean {
        if (dead.isEmpty()) return false
        val key = normalize(addons.getOrNull(index))
        return key.isNotEmpty() && key in dead
    }

    /**
     * The index the advance should land on, scanning from [fromIndex].
     *
     * Three passes, in this order (spec 2026-12-08 addendum, third paste):
     *
     *  1. the first HONEST row from an addon that is NOT dead - the whole point
     *     of the dead-skip, so a run of dead links from one addon is stepped
     *     over at once;
     *  2. the first honest row even from a dead-marked addon. A dead mark names
     *     the ADD-ON, and it was set by a different link. The 13:09 paste on
     *     2026-12-09 crossed to `#22/24 DUBBED/PL` over `17-21 dead-addon`, and
     *     the viewer confirmed those rows played: a stale mark is not
     *     exhaustion, and counting it as exhaustion is what put a foreign-only
     *     copy in the player while English rows still worked;
     *  3. only when no honest row is left at all, the sunk class ([sunk]) -
     *     live addon first, plain order behind that, because a dead link is
     *     still better than "no sources".
     *
     * Only ever FILTERS: the surviving indices keep their relative order, so the
     * ranker's own order is preserved inside each tier. An addon the app has no
     * name for (a null/blank entry, an extra that was absent or short) is never
     * skipped - [isDead] answers false for it.
     *
     * @param sunk whether the row at that index is one the ranker sank (a
     *   foreign-only dub, a CAM, a 3D pair - [StreamRanker.isKnownBadStream]).
     *   Default false keeps the caller that has no streams to read (a tab walk)
     *   on the old plain order.
     * @param prefer optional automatic-recovery preference, applied inside the
     *   existing tiers: the first honest live row satisfying it wins, and when
     *   none does the walk falls back to the plain order above unchanged.
     *   Default `{ true }` keeps every existing caller byte-identical.
     * @return null when [fromIndex] is outside the list (nothing left to try).
     */
    fun nextIndex(
        addons: List<String?>,
        fromIndex: Int,
        dead: Set<String>,
        sunk: (Int) -> Boolean = { false },
        prefer: (Int) -> Boolean = { true }
    ): Int? {
        if (fromIndex < 0 || fromIndex >= addons.size) return null
        for (i in fromIndex until addons.size) {
            if (!sunk(i) && !isDead(addons, i, dead) && prefer(i)) return i
        }
        for (i in fromIndex until addons.size) {
            if (!sunk(i) && !isDead(addons, i, dead)) return i
        }
        for (i in fromIndex until addons.size) {
            if (!sunk(i)) return i
        }
        for (i in fromIndex until addons.size) {
            if (!isDead(addons, i, dead)) return i
        }
        return fromIndex
    }

    /**
     * True when [candidate] is a genuine step down from [reference]: a lower
     * resolution tier, or the same tier with a materially smaller file (<= 70%
     * of the reference size). Same-tier rows that are not materially smaller -
     * the identical 7.68 GB 2160p encode family in the field list - are stepped
     * past by the automatic recovery preference. Missing metadata (rank 0 or no
     * size) is never treated as a reason to skip a row.
     */
    fun isGenuineStepDown(candidate: Stream, reference: Stream): Boolean {
        val candidateRank = StreamRanker.resolutionRank(candidate)
        val referenceRank = StreamRanker.resolutionRank(reference)
        if (candidateRank <= 0 || referenceRank <= 0) return true
        if (candidateRank < referenceRank) return true
        if (candidateRank > referenceRank) return false
        val candidateSize = StreamRanker.sizeGb(candidate) ?: return true
        val referenceSize = StreamRanker.sizeGb(reference) ?: return true
        if (referenceSize <= 0.0) return true
        return candidateSize <= referenceSize * 0.70
    }

    /** The resolution tier's label for a recovery trace, e.g. 5 -> "2160p". */
    fun tierLabel(rank: Int): String = when (rank) {
        5 -> "2160p"
        4 -> "1440p"
        3 -> "1080p"
        2 -> "720p"
        1 -> "480p"
        else -> "unknown"
    }

    /**
     * The rows an advance from [fromIndex] to [landed] stepped over, each with
     * the reason it was passed: `17 sunk`, `18 dead-addon`, `20 hash-row`.
     *
     * One line per automatic pick is only attributable if it can say this (spec
     * 2026-12-08 addendum: "8th down played" must be readable from one paste),
     * and until now the rows above a pick were described from OUTSIDE this walk
     * - so a row passed because it was sunk, and one passed because its addon
     * was marked dead, read the same. Both engines print this list.
     */
    fun passedAbove(
        sources: List<Stream>,
        addons: List<String?>,
        dead: Set<String>,
        fromIndex: Int,
        landed: Int,
        preferredLanguage: String,
        prefer: (Int) -> Boolean = { true }
    ): List<String> {
        if (landed <= fromIndex) return emptyList()
        return (fromIndex until landed).mapNotNull { position ->
            val row = sources.getOrNull(position) ?: return@mapNotNull null
            val reason = when {
                row.url.isNullOrBlank() -> "hash-row"
                isDead(addons, position, dead) -> "dead-addon"
                StreamRanker.isKnownBadStream(row, preferredLanguage) -> "sunk"
                !prefer(position) -> "same-encode"
                else -> "skipped"
            }
            "${position + 1} $reason"
        }
    }

    /**
     * The index a TAB-SCOPED advance lands on, or null when [tab] has nothing
     * left to give.
     *
     * The manual/automatic split. A press that names the tab the viewer is
     * looking at walks ONLY that tab's rows, so the advance cannot jump into
     * another add-on's links behind their back; every automatic recovery walks
     * the merged list ([nextIndex]) and crosses add-ons freely, because a dead
     * add-on must not strand recovery inside a tab.
     *
     * [nextIndex] is the merged half of the rule and this is the tabbed half,
     * and the differences are deliberate:
     *
     *  1. membership - an index counts only when its add-on normalizes
     *     ([normalize]) to [tab]'s name. A null/blank entry (an add-on the
     *     payload did not describe) is never a member of anything, and a [tab]
     *     matching no entry at all answers null at once: a stale name means the
     *     picker's tab is gone and the in-player SOURCES picker is the answer.
     *  2. no second pass - [nextIndex] falls back to plain order so that a dead
     *     link still beats "no sources". Inside one add-on every row IS that
     *     add-on, so that fallback could only hand back a link already known
     *     dead; this walk stops instead, and the engines surface the picker
     *     rather than switch to it.
     *
     * @param usable whether index `i` may be landed on at all - the engines'
     *   pre-existing blank-URL / same-URL guard. A row that fails it is stepped
     *   past exactly as the merged walk steps past it, so a hash row in the tab
     *   is not read as the tab's end while a url-bearing row still follows.
     * @return null when [tab] is blank, when [fromIndex] is outside the list,
     *   or when no member of the tab survives the dead-skip and [usable].
     */
    fun tabbedNextIndex(
        addons: List<String?>,
        fromIndex: Int,
        dead: Set<String>,
        tab: String?,
        usable: (Int) -> Boolean
    ): Int? {
        val key = normalize(tab)
        if (key.isEmpty()) return null
        if (fromIndex < 0) return null
        for (i in fromIndex until addons.size) {
            if (normalize(addons.getOrNull(i)) != key) continue
            if (isDead(addons, i, dead)) continue
            if (!usable(i)) continue
            return i
        }
        return null
    }
}

/**
 * The pre-playback probe: one cheap ranged GET against the head of the ranked
 * list, before the player is asked to open anything.
 *
 * A ranged GET, not HEAD: some hosts answer HEAD 200 and GET 500 (or refuse
 * HEAD outright), and one byte proves servability where a header reply may not.
 * Success is any 2xx (200 or 206); anything else - 4xx, 5xx, timeout,
 * connection failure - is a probe failure.
 *
 * The probe is a HINT, never a verdict:
 *
 *  - it walks [MAX_PROBES] candidates at most, in rank order, and stops at the
 *    first success;
 *  - every failure marks that candidate's addon dead for the session, so the
 *    advance that follows skips the rest of that addon's links without needing
 *    a user-visible failure;
 *  - when every probe fails it returns the top-ranked candidate anyway and lets
 *    the player try - the player is the real test, and the probe can be wrong;
 *  - it NEVER writes the persistent [com.kennyb1201.kbstream.data.player.SourceAddonMemory]:
 *    a transient 500 during a probe must not demote an addon for a month. Only
 *    an actual player open failure does that (existing behavior, unchanged);
 *  - a candidate with no URL cannot be probed at all - a torrent/infoHash-only
 *    row, say - so it is skipped without being counted or blamed, which is what
 *    keeps an unattributable link from demoting its addon.
 *
 * Debrid note: the probe spends a few seconds of a time-limited link's life.
 * That is accepted: the alternative is spending ten or more seconds on a player
 * timeout against a link that was already dead.
 */
internal class SourcePlaybackProbe(
    private val dead: MutableSet<String>,
    private val isServable: (url: String, headers: Map<String, String>, timeoutMs: Long) -> Boolean,
) {

    /** The production probe: a ranged GET on the shared app HTTP client. */
    constructor(dead: MutableSet<String>, client: OkHttpClient) : this(
        dead,
        { url, headers, timeoutMs -> rangedGetServable(client, url, headers, timeoutMs) }
    )

    /**
     * Returns the first source whose probe succeeds, or the top source if all
     * probes fail (the probe can be wrong; the player is the real test).
     * Probe failures mark the addon dead for the session.
     *
     * Runs on [Dispatchers.IO], all probes AT ONCE (audit P2).
     *
     * The probes used to run one after another, so a launch paid their sum -
     * up to three ceilings, ~9 s, before the player was even asked to open
     * anything. They are independent one-byte GETs against (usually) different
     * hosts, so the whole search now costs the SLOWEST probe rather than the
     * total. Rank order still decides the winner: the earliest index that
     * answered is the pick, so this can never prefer a lower-ranked source over
     * a higher-ranked one that also answered.
     */
    suspend fun pickLiveSource(
        candidates: List<Stream>,
        addons: List<String?>,
        headersFor: (Stream) -> Map<String, String>,
    ): Stream {
        // Nothing to choose between: a single source is what the player would
        // open anyway, so no request is spent proving it.
        if (candidates.size < 2) return candidates.first()

        return withContext(Dispatchers.IO) {
            // D4: switch on the first live verdict, in rank order. A lower-rank
            // live verdict waits at most LIVE_VERDICT_GRACE_MS for a higher-rank
            // probe still pending, then wins without waiting the full ceiling.
            val probed = candidates.indices
                .filter { !candidates[it].url.isNullOrBlank() }
                .take(SourceAddonSession.MAX_PROBES)
            if (probed.isEmpty()) return@withContext candidates.first()

            coroutineScope {
                val results = java.util.concurrent.ConcurrentHashMap<Int, Boolean>()
                val verdicts = Channel<Pair<Int, Boolean>>(Channel.UNLIMITED)
                val jobs = probed.map { index ->
                    val candidate = candidates[index]
                    val url = candidate.url.orEmpty()
                    val timeoutMs = probeTimeoutMsFor(isPinned = index == 0)
                    launch {
                        val live = runCatching {
                            isServable(url, headersFor(candidate), timeoutMs)
                        }.getOrDefault(false)
                        results[index] = live
                        verdicts.trySend(index to live)
                    }
                }
                var picked: Int? = null
                var received = 0
                while (received < probed.size && picked == null) {
                    val next = withTimeoutOrNull(
                        probeTimeoutMsFor(isPinned = false) + LIVE_VERDICT_GRACE_MS
                    ) { verdicts.receive() } ?: break
                    received++
                    val (index, live) = next
                    if (!live) {
                        SourceAddonSession.markDead(dead, addons.getOrNull(index))
                    } else {
                        val higherPending = probed.any { it < index && !results.containsKey(it) }
                        if (higherPending) {
                            val deadlineNs = System.nanoTime() + LIVE_VERDICT_GRACE_MS * 1_000_000L
                            while (true) {
                                val remainingMs = (deadlineNs - System.nanoTime()) / 1_000_000L
                                if (remainingMs <= 0L) break
                                val more = withTimeoutOrNull(remainingMs) { verdicts.receive() } ?: break
                                received++
                                if (!more.second) {
                                    SourceAddonSession.markDead(dead, addons.getOrNull(more.first))
                                }
                                if (probed.filter { it < index }.all { results.containsKey(it) }) break
                            }
                        }
                        // The map is authoritative: a higher-ranked probe can
                        // have stored its live verdict before this message was
                        // drained, so take the earliest live index seen.
                        picked = probed.filter { results[it] == true }.minOrNull() ?: index
                        break
                    }
                }
                if (picked == null) {
                    picked = probed.filter { results[it] == true }.minOrNull()
                }
                jobs.forEach { it.cancel() }
                // A failed probe may have written its verdict into `results`
                // before a higher-ranked live verdict was received and broke
                // the loop; that failure still marks its addon dead.
                probed.forEach { index ->
                    if (results[index] == false) {
                        SourceAddonSession.markDead(dead, addons.getOrNull(index))
                    }
                }
                picked?.let { candidates[it] } ?: candidates.first()
            }
        }
    }

    companion object {
        /** Per-probe ceiling, so one hanging host cannot stall the launch. */
        const val TIMEOUT_MS = 2500L

        /** D4: how long a lower-rank live verdict waits for a higher-rank probe. */
        const val LIVE_VERDICT_GRACE_MS = 500L

        /**
         * The ceiling for the PINNED candidate - the source the viewer chose.
         *
         * The ranked ceiling above is right for a candidate the probe is
         * choosing between: a host that has not answered in 2.5s is not worth
         * the launch. It is wrong for the one candidate whose answer decides
         * whether the viewer's own choice is honoured, because the failure
         * modes it produces are false negatives rather than dead links: a cold
         * TLS handshake plus a debrid redirect chain routinely lands between
         * 2.5s and 4s on the first request of a session, and the box is on a
         * home connection. A link that is genuinely dead does not answer at 4s
         * either, so this costs the extra second and a half only in the case
         * where the session was about to override the tap.
         */
        const val PINNED_TIMEOUT_MS = 4000L

        /** One byte proves the file is servable; nothing more is transferred. */
        private const val RANGE_VALUE = "bytes=0-0"

        /**
         * True when a ranged GET of [url] answers 2xx.
         *
         * The call gets its own timeout so a slow host cannot hold the shared
         * client's defaults hostage; the connection pool is still shared.
         */
        fun rangedGetServable(
            client: OkHttpClient,
            url: String,
            headers: Map<String, String>,
            timeoutMs: Long = TIMEOUT_MS
        ): Boolean = runCatching {
            val request = Request.Builder()
                .url(url)
                .header("Range", RANGE_VALUE)
                .apply { headers.forEach { (name, value) -> header(name, value) } }
                .get()
                .build()
            client.newBuilder()
                .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .build()
                .newCall(request)
                .execute()
                .use { response -> response.isSuccessful }
        }.getOrDefault(false)
    }
}

/**
 * How long the probe waits for the candidate at a given position.
 *
 * Only the head candidate is "pinned" - [probeCandidates] puts the source this
 * session is about to open there - and only that one gets
 * [SourcePlaybackProbe.PINNED_TIMEOUT_MS]; every other candidate the probe is
 * merely choosing between gets the shorter [SourcePlaybackProbe.TIMEOUT_MS].
 * Exposed as a rule so the policy is testable without an HTTP client.
 */
internal fun probeTimeoutMsFor(isPinned: Boolean): Long =
    if (isPinned) SourcePlaybackProbe.PINNED_TIMEOUT_MS else SourcePlaybackProbe.TIMEOUT_MS

/**
 * The order the pre-playback probe should test sources in, for one launch.
 *
 * [currentUrl] is the source this session is about to open - the explicitly
 * chosen one, whether it came from a "Play manually" tap or a played-link cache
 * hit. The probe walks its list from the head and takes the first live
 * candidate, so leaving the initial source wherever the ranker put it let the
 * probe override an explicit choice with a higher-ranked (but different) source
 * ("probe picked a different head source"). Pinning [currentUrl] to the head
 * makes the probe test the choice first: when it is live the probe returns it
 * and no override happens, and when it is dead the probe falls through to rank
 * order exactly as before - now genuinely because the pick was dead.
 *
 * The returned addons are index-aligned with the returned sources. When
 * [currentUrl] is not in [sources] at all (a cached URL absent from a fresh
 * resolve) a candidate is synthesized carrying the launch headers, with a null
 * addon so nothing is demoted off a stale name.
 */
internal fun probeCandidates(
    sources: List<Stream>,
    sourceAddons: List<String?>,
    currentUrl: String,
    currentAudioUrl: String?,
    streamHeaders: Map<String, String>
): Pair<List<Stream>, List<String?>> {
    if (currentUrl.isBlank()) return sources to sourceAddons
    val idx = sources.indexOfFirst { it.url == currentUrl }
    if (idx >= 0) {
        val candidates = sources.toMutableList()
        val addons = sourceAddons.toMutableList()
        val source = candidates.removeAt(idx)
        val addon = if (idx < addons.size) addons.removeAt(idx) else null
        return (listOf(source) + candidates) to (listOf(addon) + addons)
    }
    // Initial URL not in the list: synthesize a candidate carrying the launch
    // headers. Addon unknown -> null, so nothing is demoted off a stale name.
    val current = Stream(
        url = currentUrl,
        audioUrl = currentAudioUrl,
        headers = streamHeaders
    )
    return (listOf(current) + sources) to (listOf(null) + sourceAddons)
}
