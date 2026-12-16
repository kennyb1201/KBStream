package com.kennyb1201.kbstream.data.player

import com.kennyb1201.kbstream.ui.player.MpvHostTally

/**
 * Which CDN families have refused a link recently, across presses (spec
 * 2026-12-14, F5).
 *
 * [MpvHostTally] already remembers a family for the length of ONE session, and
 * the field shows why that is not enough: tb-cdn's nexus edges failed in the
 * morning and again in the afternoon, on different subdomains of the same
 * service, each time as a fresh session that had learned nothing. The fix is a
 * memory that survives the player, so the next press can probe a row on that
 * family first, and can lead with the other engine there.
 *
 * Deliberately NOT a blacklist:
 *
 *  - it only ever orders work (which candidate is probed, which engine leads) -
 *    a row is never skipped on this memory alone, because a CDN comes back and
 *    the viewer paid for the row;
 *  - it expires: [TTL_MS] minutes after the last refusal of that family, which
 *    is long enough to cover one evening's viewing and short enough that
 *    tomorrow's session is not judged by tonight's outage;
 *  - it is per PROCESS, so a restart forgets it, and nothing is written to disk
 *    or to the account. Hosts only: no URLs, no tokens, no titles.
 *
 * The pure half ([noteIn], [recentlyFailedIn]) is what the tests drive; the
 * object half is the process's single store.
 */
internal object HostFailureMemory {

    /**
     * How long a family's last refusal is remembered.
     *
     * Fifteen minutes: a CDN edge that is refusing now is worth avoiding for the
     * rest of a viewing session, and an outage that ended is not worth avoiding
     * into the next film. Chosen, not derived - there is no field data that would
     * pick a better figure, and this one is short enough that being wrong costs
     * one probe.
     */
    const val TTL_MS = 15 * 60_000L

    /** family -> when it last refused, in elapsed-realtime ms. */
    private val recent = HashMap<String, Long>()

    /** family -> engine that last failed there (`mpv`, `exo`, `probe`). */
    private val failedEngines = HashMap<String, String>()

    /** family -> engine that last worked there. */
    private val workedEngines = HashMap<String, String>()

    /** Records one refusal of [host]'s family. Returns the family, or null. */
    @Synchronized
    fun note(host: String?, nowMs: Long): String? = noteFailure(host, null, nowMs)

    /** Records a refusal and the engine that failed; keeps the working engine if any. */
    @Synchronized
    fun noteFailure(host: String?, engine: String?, nowMs: Long): String? {
        val family = noteIn(recent, host, nowMs) ?: return null
        if (!engine.isNullOrBlank()) failedEngines[family] = engine
        return family
    }

    /** Records a success: clears the failure stamp and remembers [engine]. */
    @Synchronized
    fun noteSuccess(host: String?, engine: String?, nowMs: Long) {
        val family = MpvHostTally.registrableDomain(host) ?: return
        recent.remove(family)
        failedEngines.remove(family)
        if (!engine.isNullOrBlank()) workedEngines[family] = engine
    }

    /** The engine that last worked for [host]'s family, or null. */
    @Synchronized
    fun workedEngineFor(host: String?): String? {
        val family = MpvHostTally.registrableDomain(host) ?: return null
        return workedEngines[family]
    }

    @Synchronized
    fun workedEngineForUrl(url: String?): String? = workedEngineFor(hostOfUrl(url))

    /** The engine that last failed for [host]'s family, or null. */
    @Synchronized
    fun failedEngineFor(host: String?): String? {
        val family = MpvHostTally.registrableDomain(host) ?: return null
        return failedEngines[family]
    }

    /** True when the URL's family refused inside the window. */
    @Synchronized
    fun recentlyFailedUrl(url: String?, nowMs: Long = android.os.SystemClock.elapsedRealtime()): Boolean =
        recentlyFailed(hostOfUrl(url), nowMs)

    /** One line for COPY DIAGNOSTICS: family counts and the most recent one. */
    @Synchronized
    fun statusLine(nowMs: Long = android.os.SystemClock.elapsedRealtime()): String {
        val live = recent.filterValues { at ->
            val age = nowMs - at
            age in 0 until TTL_MS
        }
        val family = live.maxByOrNull { it.value }?.key ?: "none"
        val engine = failedEngines[family] ?: "none"
        val worked = workedEngines[family] ?: "none"
        return "failure-memory: failed=${live.size} family=$family failedEngine=$engine workedEngine=$worked"
    }

    private fun hostOfUrl(url: String?): String? {
        val trimmed = url?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val withoutScheme = trimmed.substringAfter("://", trimmed)
        val authority = withoutScheme.substringBefore('/').substringAfter('@')
        return authority.substringBefore(':').ifBlank { null }
    }

    /** True when [host]'s family refused a link inside the window. */
    @Synchronized
    fun recentlyFailed(host: String?, nowMs: Long): Boolean =
        recentlyFailedIn(recent, host, nowMs)

    /** The family that refused most recently, for the paste. */
    @Synchronized
    fun lastFamily(): String? =
        recent.maxByOrNull { it.value }?.key

    /** Drops everything: a test's reset. */
    @Synchronized
    fun clear() {
        recent.clear()
        failedEngines.clear()
        workedEngines.clear()
    }

    /**
     * The pure note: stamps [family] with [nowMs] and returns it.
     *
     * A blank or unparseable host is not evidence and is not counted - the same
     * posture [MpvHostTally.noteFailure] takes, so the two memories cannot
     * disagree about what a host is.
     */
    fun noteIn(store: MutableMap<String, Long>, host: String?, nowMs: Long): String? {
        val family = MpvHostTally.registrableDomain(host) ?: return null
        // Only move a stamp forward: a stray older sample must not shorten a
        // window a later refusal opened.
        val previous = store[family]
        if (previous == null || nowMs > previous) store[family] = nowMs
        return family
    }

    /**
     * The pure read: true when this family refused inside [ttlMs] of [nowMs].
     *
     * A stamp in the FUTURE is a clock that moved, not evidence about a CDN, so
     * it reads as expired rather than as "failed forever".
     */
    fun recentlyFailedIn(
        store: Map<String, Long>,
        host: String?,
        nowMs: Long,
        ttlMs: Long = TTL_MS
    ): Boolean {
        val family = MpvHostTally.registrableDomain(host) ?: return false
        val at = store[family] ?: return false
        val age = nowMs - at
        return age in 0 until ttlMs
    }
}
