package com.kennyb1201.kbstream.data.download

import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * How a stored download record and the downloader's own view of it are turned
 * into the one row the app shows.
 *
 * Split out of the manager and kept pure - no Context, no media3 - because this
 * is where §7's state rules actually live, and they are the rules a device pass
 * cannot reproduce on demand:
 *
 *  - a partial never reads Downloaded, whatever a stored record happens to say;
 *  - a partial the downloader no longer knows about is Failed, not Downloaded
 *    and not silently gone;
 *  - a completed download the downloader no longer has is Failed with the
 *    "no longer on this phone" reason, which is also what the player says when
 *    it cannot find the bytes;
 *  - a download waiting on its network requirement keeps its own state and
 *    gains the waiting qualifier, so a unmetered-only start reads "Queued" with the
 *    reason under it rather than looking stalled;
 *  - a failure carries the REAL reason code the downloader reported (Batch C1):
 *    free space is never used to guess a cause, and a stopped row carries WHY
 *    it stopped (Batch C2) while keeping its last-known progress (Batch C3).
 */
internal enum class LiveDownloadState {
    QUEUED,
    DOWNLOADING,
    /** Stopped short of the end, by the viewer or by the platform. Resumable. */
    STOPPED,
    COMPLETED,
    FAILED,
    /** Removed from the downloader's index: its bytes are gone. */
    REMOVED
}

/** The downloader's view of one download, in this module's own vocabulary. */
internal data class LiveDownload(
    val state: LiveDownloadState,
    val percent: Float? = null,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = DownloadSpace.UNKNOWN_LENGTH,
    val waitingForNetwork: Boolean = false,
    /** The reason code the failing exception classified to, when one was seen. */
    val failureCode: String? = null,
    /** Media3's stop reason (viewer, budget, or network hold), 0 for none. */
    val stopReason: Int = 0
)

/**
 * Persisted failure reason codes (Batch C1).
 *
 * These are what a record stores. Batch E localizes the paint from these codes;
 * the old English strings stay only as the current English paint and as the
 * legacy shape old records may still carry.
 */
internal object DownloadFailureCode {
    const val NETWORK = "network"
    const val OUT_OF_SPACE = "out_of_space"
    const val MISSING = "missing"
    const val INTERRUPTED = "interrupted"
    const val FAILED = "failed"
    const val RESOLVE_FAILED = "resolve_failed"
    const val NO_SOURCE = "no_source"
    const val NOT_ENOUGH_SPACE = "not_enough_space"
    const val OFFLINE = "offline"
    const val NO_STORAGE = "no_storage"
    const val ALREADY_DOWNLOADED = "already_downloaded"
    const val NOT_FOUND = "not_found"
    /** Completion failed span/length/content-type verification (Batch D2). */
    const val INCOMPLETE = "incomplete"
    /** Saved storage location is unavailable; bytes are not missing (Batch D4). */
    const val STORAGE_UNAVAILABLE = "storage_unavailable"
    /** Platform background budget paused the transfer (Batch C2/E2). */
    const val BUDGET = "budget"
    /** Enqueue refused on television (phone only). */
    const val TV_REFUSED = "tv_refused"
    /** Enqueue refused for a live channel. */
    const val LIVE_REFUSED = "live_refused"
    /** Enqueue refused for a DRM-protected source. */
    const val DRM_REFUSED = "drm_refused"
    /** Enqueue refused because the active profile is a kids profile (SourcePicker B). */
    const val KIDS_REFUSED = "kids_refused"

    private val ALL = setOf(
        NETWORK,
        OUT_OF_SPACE,
        MISSING,
        INTERRUPTED,
        FAILED,
        RESOLVE_FAILED,
        NO_SOURCE,
        NOT_ENOUGH_SPACE,
        OFFLINE,
        NO_STORAGE,
        ALREADY_DOWNLOADED,
        NOT_FOUND,
        INCOMPLETE,
        STORAGE_UNAVAILABLE,
        BUDGET,
        TV_REFUSED,
        LIVE_REFUSED,
        DRM_REFUSED,
        KIDS_REFUSED
    )

    /** Maps an existing enqueue/retry refusal message to its persisted code. */
    fun fromMessage(message: String?): String {
        val value = message?.takeIf { it.isNotBlank() } ?: return FAILED
        if (value in ALL) return value
        return when (value) {
            DownloadGates.CONNECT_TO_DOWNLOAD -> OFFLINE
            DownloadGates.DRM_REASON -> DRM_REFUSED
            DownloadSpace.NOT_ENOUGH_SPACE -> NOT_ENOUGH_SPACE
            DownloadSpace.OUT_OF_SPACE_REASON -> OUT_OF_SPACE
            DownloadFailureReasons.RESOLVE_FAILED -> RESOLVE_FAILED
            DownloadFailureReasons.NO_SOURCE -> NO_SOURCE
            DownloadFailureReasons.MISSING -> MISSING
            DownloadFailureReasons.INTERRUPTED -> INTERRUPTED
            DownloadFailureReasons.FAILED -> FAILED
            DownloadBudget.REASON -> BUDGET
            DownloadText.legacyNoStorage() -> NO_STORAGE
            DownloadText.legacyAlreadyDownloaded() -> ALREADY_DOWNLOADED
            DownloadText.legacyNotFound() -> NOT_FOUND
            DownloadText.legacyTvRefused() -> TV_REFUSED
            DownloadText.legacyLiveRefused() -> LIVE_REFUSED
            else -> FAILED
        }
    }

    /**
     * Resolves a persisted reason code or a known legacy English sentence to
     * its code (Batch E2). Unknown legacy text returns null so the painter can
     * decide whether it is safe to show.
     */
    fun fromStored(reason: String?): String? {
        val value = reason?.takeIf { it.isNotBlank() } ?: return null
        if (value in ALL) return value
        return when (value) {
            DownloadFailureReasons.MISSING -> MISSING
            DownloadFailureReasons.INTERRUPTED -> INTERRUPTED
            DownloadFailureReasons.FAILED -> FAILED
            DownloadFailureReasons.RESOLVE_FAILED -> RESOLVE_FAILED
            DownloadFailureReasons.NO_SOURCE -> NO_SOURCE
            DownloadSpace.NOT_ENOUGH_SPACE -> NOT_ENOUGH_SPACE
            DownloadSpace.OUT_OF_SPACE_REASON -> OUT_OF_SPACE
            DownloadGates.CONNECT_TO_DOWNLOAD -> OFFLINE
            DownloadGates.DRM_REASON -> DRM_REFUSED
            DownloadBudget.REASON -> BUDGET
            DownloadText.legacyNoStorage() -> NO_STORAGE
            DownloadText.legacyAlreadyDownloaded() -> ALREADY_DOWNLOADED
            DownloadText.legacyNotFound() -> NOT_FOUND
            DownloadText.legacyTvRefused() -> TV_REFUSED
            DownloadText.legacyLiveRefused() -> LIVE_REFUSED
            else -> null
        }
    }
}

/**
 * Classifies a real downloader exception into a persisted reason code.
 *
 * Space is NEVER guessed from how full the device happens to be now: only an
 * exception that actually says ENOSPC / "no space left on device" (or carries
 * an ErrnoException with ENOSPC) counts as a space failure. Everything else is
 * reported as the failure class it is, with network as the default for an I/O
 * failure.
 */
internal object DownloadFailureClassifier {

    fun codeFor(error: Throwable?): String {
        if (error == null) return DownloadFailureCode.FAILED
        if (isOutOfSpace(error)) return DownloadFailureCode.OUT_OF_SPACE
        return if (isNetwork(error)) DownloadFailureCode.NETWORK else DownloadFailureCode.FAILED
    }

    fun isOutOfSpace(error: Throwable?): Boolean {
        if (error == null) return false
        return causes(error).any { cause ->
            cause.isErrnoNoSpace() || cause.message.orEmpty().let { message ->
                val lower = message.lowercase()
                lower.contains("enospc") ||
                    lower.contains("no space left") ||
                    lower.contains("out of space") ||
                    lower.contains("disk full")
            }
        }
    }

    fun isNetwork(error: Throwable?): Boolean {
        if (error == null) return false
        return causes(error).any { cause ->
            val name = cause.javaClass.simpleName
            val packageName = cause.javaClass.name
            cause is IOException ||
                packageName.startsWith("java.net.") ||
                name in NETWORK_CLASS_NAMES ||
                name.contains("HttpDataSource", ignoreCase = true) ||
                name.contains("InvalidResponseCode", ignoreCase = true) ||
                cause.message.orEmpty().let { message ->
                    val lower = message.lowercase()
                    NETWORK_WORDS.any { lower.contains(it) }
                }
        }
    }

    private fun Throwable.isErrnoNoSpace(): Boolean {
        if (!javaClass.simpleName.contains("ErrnoException", ignoreCase = true)) return false
        val errno = runCatching {
            javaClass.getField("errno").getInt(this)
        }.getOrNull()
        return errno == ENOSPC || message.orEmpty().contains("ENOSPC", ignoreCase = true)
    }

    private fun causes(error: Throwable): Sequence<Throwable> =
        generateSequence(error) { it.cause }.take(MAX_CAUSE_DEPTH)

    private const val ENOSPC = 28
    private const val MAX_CAUSE_DEPTH = 16

    private val NETWORK_CLASS_NAMES = setOf(
        "UnknownHostException",
        "ConnectException",
        "SocketTimeoutException",
        "NoRouteToHostException",
        "PortUnreachableException",
        "SSLException",
        "SSLHandshakeException",
        "EOFException"
    )

    private val NETWORK_WORDS = listOf(
        "network",
        "connection",
        "connect",
        "timeout",
        "timed out",
        "host",
        "socket",
        "unreachable",
        "reset by peer",
        "http"
    )
}

/**
 * The reasons a row can fail with, in the words the viewer reads. Kept together
 * so the player and the list cannot say different things about one failure.
 *
 * Batch C1 persists [DownloadFailureCode] values; [labelFor] keeps the current
 * English paint for those codes (Batch E replaces this lookup with localized
 * resources) and leaves legacy stored English reasons readable.
 */
internal object DownloadFailureReasons {

    /** The bytes are gone: cleared storage, an uninstall-and-reinstall, a partial delete. */
    val MISSING: String get() = DownloadText.legacyMissing()

    /** Cut off and not resumable - the downloader's index no longer holds it. */
    val INTERRUPTED: String get() = DownloadText.legacyInterrupted()

    /** The downloader gave up and this device is not out of room. */
    val FAILED: String get() = DownloadText.legacyFailed()

    /** Enqueue-time refusal when the row could not be prepared. */
    val RESOLVE_FAILED: String get() = DownloadText.legacyResolveFailed()

    /** Enqueue-time refusal when there is nothing resolvable in the row. */
    val NO_SOURCE: String get() = DownloadText.legacyNoSource()

    /** The localized paint for a persisted reason code; legacy English maps safely. */
    fun labelFor(reason: String?): String? = DownloadText.failureReason(reason)
}

/**
 * The merged row, or null when the record should be dropped entirely.
 *
 * @param indexReady whether the downloader's index was read successfully. A
 *   failed read must not be mistaken for "the downloader forgot this download",
 *   which would fail every row on a device that hiccuped - so with a false value
 *   the stored record is left exactly as it is.
 * @param lowOnSpace retained for legacy callers/tests and deliberately NOT used:
 *   Batch C1 forbids turning current free space into a guessed failure reason.
 *   The real exception carried in [LiveDownload.failureCode] is the only source
 *   of a space reason.
 */
@Suppress("UNUSED_PARAMETER")
internal fun reconcile(
    stored: DownloadRecord,
    live: LiveDownload?,
    indexReady: Boolean,
    lowOnSpace: Boolean,
    now: Long
): DownloadRecord? {
    // A failed index read must leave the stored record exactly as it was, even
    // when the caller supplied a placeholder live row.
    if (!indexReady) return stored
    if (live == null) {
        // The downloader does not know this download at all. A failed row keeps
        // the refusal/reason it already painted instead of having it silently
        // rewritten by the next refresh. Progress fields stay as last known.
        val reason = when {
            stored.state.isComplete -> DownloadFailureCode.MISSING
            stored.state == DownloadState.FAILED && !stored.reason.isNullOrBlank() ->
                stored.reason
            else -> DownloadFailureCode.INTERRUPTED
        }
        return stored.copy(
            state = DownloadState.FAILED,
            reason = reason,
            stopReason = DownloadStopReason.NONE,
            waitingForNetwork = false,
            updatedAt = now
        )
    }

    return when (live.state) {
        LiveDownloadState.REMOVED -> null

        LiveDownloadState.COMPLETED -> {
            if (stored.state == DownloadState.FAILED &&
                (stored.reason == DownloadFailureCode.INCOMPLETE ||
                    stored.reason == DownloadFailureCode.MISSING)
            ) {
                // Completion verification or a play-time cache miss already
                // failed this transfer; the index may still say COMPLETED for
                // a moment (or until cleanup). Never promote it back.
                stored.copy(updatedAt = now)
            } else {
                stored.copy(
                    state = DownloadState.DOWNLOADED,
                    percent = 100f,
                    // A completed download's size is the size of its bytes: prefer the
                    // downloader's figure, fall back to what was already known.
                    totalBytes = live.totalBytes.takeIf { it > 0L }
                        ?: stored.totalBytes.takeIf { it > 0L }
                        ?: DownloadSpace.UNKNOWN_LENGTH,
                    bytesDownloaded = maxOf(
                        live.bytesDownloaded,
                        live.totalBytes,
                        stored.bytesDownloaded,
                        0L
                    ),
                    // Batch D5 at-rest hygiene: completed rows no longer carry
                    // their request headers, and a namespaced row's URL drops
                    // its query/fragment. What remains is the cache address
                    // (stable URL/path + download id) needed for offline play.
                    // Failed rows keep source identity for A1 retry.
                    sourceHeaders = emptyMap(),
                    sourceUrl = if (stored.cacheNamespace.isNotBlank()) {
                        DownloadCacheKeys.stripSecrets(stored.sourceUrl)
                    } else {
                        stored.sourceUrl
                    },
                    reason = null,
                    stopReason = DownloadStopReason.NONE,
                    waitingForNetwork = false,
                    updatedAt = now
                )
            }
        }

        LiveDownloadState.FAILED -> stored.copy(
            state = DownloadState.FAILED,
            reason = when {
                !live.failureCode.isNullOrBlank() -> live.failureCode
                // A retry refusal is painted before the next refresh and must
                // survive it: the downloader still says FAILED for the old row.
                stored.state == DownloadState.FAILED && !stored.reason.isNullOrBlank() ->
                    stored.reason
                else -> DownloadFailureCode.FAILED
            },
            // Batch C3: a failed row keeps the last-known progress paint.
            percent = live.percent ?: stored.percent,
            bytesDownloaded = maxOf(live.bytesDownloaded, stored.bytesDownloaded, 0L),
            totalBytes = live.totalBytes.takeIf { it > 0L } ?: stored.totalBytes,
            stopReason = DownloadStopReason.NONE,
            waitingForNetwork = false,
            updatedAt = now
        )

        LiveDownloadState.DOWNLOADING -> {
            if (stored.state == DownloadState.PAUSED &&
                stored.stopReason == DownloadStopReason.USER &&
                live.stopReason == DownloadStopReason.NONE
            ) {
                // Pause was just pressed; the index still says downloading for
                // the moment before the stop reason lands. Keep the viewer's
                // pause and refresh its progress instead of undoing it.
                stored.copy(
                    percent = live.percent ?: stored.percent,
                    bytesDownloaded = maxOf(live.bytesDownloaded, stored.bytesDownloaded, 0L),
                    totalBytes = live.totalBytes.takeIf { it > 0L } ?: stored.totalBytes,
                    updatedAt = now
                )
            } else {
                stored.copy(
                    state = DownloadState.DOWNLOADING,
                    percent = live.percent ?: stored.percent,
                    bytesDownloaded = maxOf(live.bytesDownloaded, stored.bytesDownloaded, 0L),
                    totalBytes = live.totalBytes.takeIf { it > 0L } ?: stored.totalBytes,
                    reason = null,
                    stopReason = DownloadStopReason.NONE,
                    waitingForNetwork = false,
                    updatedAt = now
                )
            }
        }

        LiveDownloadState.QUEUED -> {
            if (stored.state == DownloadState.PAUSED &&
                stored.stopReason == DownloadStopReason.USER &&
                live.stopReason == DownloadStopReason.NONE
            ) {
                stored.copy(
                    percent = live.percent ?: stored.percent,
                    bytesDownloaded = maxOf(live.bytesDownloaded, stored.bytesDownloaded, 0L),
                    totalBytes = live.totalBytes.takeIf { it > 0L } ?: stored.totalBytes,
                    updatedAt = now
                )
            } else {
                val stopReason = live.stopReason.takeIf { it != DownloadStopReason.NONE }
                    ?: DownloadStopReason.NONE
                stored.copy(
                    state = DownloadState.QUEUED,
                    percent = live.percent ?: stored.percent,
                    bytesDownloaded = maxOf(live.bytesDownloaded, stored.bytesDownloaded, 0L),
                    totalBytes = live.totalBytes.takeIf { it > 0L } ?: stored.totalBytes,
                    reason = null,
                    stopReason = stopReason,
                    waitingForNetwork = live.waitingForNetwork ||
                        stopReason == DownloadStopReason.NETWORK,
                    updatedAt = now
                )
            }
        }

        LiveDownloadState.STOPPED -> {
            val stopReason = live.stopReason.takeIf { it != DownloadStopReason.NONE }
                ?: stored.stopReason
            val reason = when {
                stopReason == DownloadBudget.STOP_REASON -> DownloadFailureCode.BUDGET
                stopReason == DownloadStopReason.USER ||
                    stopReason == DownloadStopReason.NETWORK -> null
                stored.state == DownloadState.PAUSED && !stored.reason.isNullOrBlank() ->
                    stored.reason
                else -> null
            }
            stored.copy(
                state = DownloadState.PAUSED,
                percent = live.percent ?: stored.percent,
                bytesDownloaded = maxOf(live.bytesDownloaded, stored.bytesDownloaded, 0L),
                totalBytes = live.totalBytes.takeIf { it > 0L } ?: stored.totalBytes,
                reason = reason,
                stopReason = stopReason,
                waitingForNetwork = live.waitingForNetwork ||
                    stopReason == DownloadStopReason.NETWORK,
                updatedAt = now
            )
        }
    }
}

/**
 * Whether a record is whole enough to play.
 *
 * The download must say Downloaded AND the downloader must still be holding it
 * as completed - the second half is what keeps a record whose bytes were removed
 * behind the app's back from opening a player that then fails (spec §6).
 */
internal fun isPlayable(stored: DownloadRecord, live: LiveDownload?): Boolean =
    stored.state.isComplete &&
        live != null &&
        live.state == LiveDownloadState.COMPLETED

/**
 * The downloads a finished play may delete: exactly the one that finished.
 *
 * "Delete after finishing" is a per-DOWNLOAD promise - the switch's own words
 * are "remove a download once you have watched what it holds" - so the rule is
 * the finished record's id and nothing else. It matched on the record's
 * [DownloadRecord.mediaKey] instead, and on a series episode that key is the
 * SHOW's: one finished episode deleted every completed episode of that show,
 * silently, with no confirmation and nothing said afterwards (audit C2,
 * 2026-10-27). The state is still required: a retried row that is no longer
 * whole is not something a completion may take away.
 */
internal fun finishedDownloadIds(
    records: List<DownloadRecord>,
    finishedId: String
): List<String> = records
    .filter { it.id == finishedId && it.state.isComplete }
    .map { it.id }

/**
 * The waiting line a queued-for-network row shows under its state.
 *
 * Batch E3 names the real constraint (metered versus unmetered); the old
 * symbol stays for existing callers and tests, with the honest wording.
 */
internal val WAITING_FOR_UNMETERED: String get() = DownloadText.waitingUnmetered()
internal val WAITING_FOR_WIFI: String get() = WAITING_FOR_UNMETERED

/**
 * Live downloader index entries whose id has no record in ANY profile store.
 *
 * The sweep is profile-blind on purpose: a record in another profile protects
 * its own bytes from being treated as an orphan, while the ids returned here
 * are safe to cancel and remove without naming any profile's title.
 */
internal fun orphanDownloadIds(
    ownedRecordIds: Set<String>,
    liveDownloadIds: Collection<String>
): Set<String> = liveDownloadIds.filterNot { it in ownedRecordIds }.toSet()

/**
 * Bytes the orphan index entries hold right now, for the reclaimable count.
 *
 * Only live entries already known to be orphans are counted; an entry owned by
 * any profile's record contributes zero, whatever its size.
 */
internal fun reclaimableOrphanBytes(
    ownedRecordIds: Set<String>,
    live: Map<String, LiveDownload>
): Long = orphanDownloadIds(ownedRecordIds, live.keys)
    .sumOf { id -> live[id]?.bytesDownloaded?.coerceAtLeast(0L) ?: 0L }

/**
 * A tiny single-flight gate for user actions (Batch C4).
 *
 * The same key is refused while it is already running, so a double tap on
 * Enqueue, Retry or Delete cannot start the action twice. Tests pin the pure
 * gate; the manager and the phone UI each hold one so both layers are safe.
 */
internal class DownloadActionGate {
    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    fun tryBegin(key: String): Boolean = inFlight.add(key)

    fun end(key: String) {
        inFlight.remove(key)
    }

    fun isInFlight(key: String): Boolean = inFlight.contains(key)
}
