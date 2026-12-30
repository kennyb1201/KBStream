package com.kennyb1201.kbstream.data.debrid

import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * How long to wait between the attempts a resolve makes (spec F2), and how a
 * 429's Retry-After header is bounded (Batch H4).
 *
 * Both waits used to be flat 1.2 s, and the file list after a create used
 * `Thread.sleep` - three of those is 2.4 s of the tap spent asleep, on a
 * thread that cannot be cancelled. The first retry is now 300 ms: the common
 * case is TorBox registering a torrent a beat after the call returns, not a
 * whole second later, and the backoff doubles only when it was genuinely not
 * ready. 1.2 s stays the cap, so the worst case is no worse than before.
 *
 * Pure, and pinned by a test, because "how long before the second attempt" is
 * the one number that trades time-to-first-frame against a failed play.
 */
internal object TorBoxBackoff {

    /** Attempts at one route (the file list, the download link). */
    const val ATTEMPTS = 3

    /** A 429 never parks background sync for longer than one minute (Batch H4). */
    const val MAX_RETRY_AFTER_MS = 60_000L

    /**
     * Retry-After is bounded to seconds for a viewer-facing resolve.
     *
     * A long server park belongs to background sync only: a press must fail
     * fast and let the walk move to the next source or show its toast.
     */
    const val INTERACTIVE_MAX_RETRY_AFTER_MS = 3_000L

    /** Alias for callers that name the interactive cap explicitly. */
    const val MAX_INTERACTIVE_RETRY_AFTER_MS = INTERACTIVE_MAX_RETRY_AFTER_MS

    /** Interactive resolve: seconds, never the one-minute background park. */
    fun delayMs(retry: Int, retryAfterMs: Long?, interactive: Boolean): Long =
        delayMs(
            retry,
            retryAfterMs,
            if (interactive) INTERACTIVE_MAX_RETRY_AFTER_MS else MAX_RETRY_AFTER_MS
        )

    /** Interactive Retry-After parse helper. */
    fun retryAfterMs(
        header: String?,
        nowMs: Long,
        interactive: Boolean
    ): Long? = retryAfterMs(
        header,
        nowMs,
        if (interactive) INTERACTIVE_MAX_RETRY_AFTER_MS else MAX_RETRY_AFTER_MS
    )

    /** Wait before retry N (1-based): 300 ms, then 600 ms, then the 1.2 s cap. */
    private val STEPS_MS = longArrayOf(300L, 600L, 1_200L)

    /** The wait before [retry], a 1-based retry number, clamped to the cap. */
    fun delayMs(retry: Int): Long = STEPS_MS[(retry - 1).coerceIn(0, STEPS_MS.lastIndex)]

    /**
     * The wait before [retry], honoring a 429's Retry-After when it is longer
     * than the normal step. Both inputs are bounded, so a bad header can never
     * turn a tap into an unbounded sleep.
     */
    fun delayMs(
        retry: Int,
        retryAfterMs: Long?,
        maxRetryAfterMs: Long = MAX_RETRY_AFTER_MS
    ): Long {
        val base = delayMs(retry)
        if (retryAfterMs == null) return base
        return maxOf(base, retryAfterMs.coerceIn(0L, maxRetryAfterMs))
    }

    /**
     * Parses a Retry-After header: delta seconds or an HTTP date. Answers null
     * when absent or unusable, always clamped to [0, MAX_RETRY_AFTER_MS].
     */
    fun retryAfterMs(
        header: String?,
        nowMs: Long = System.currentTimeMillis(),
        maxRetryAfterMs: Long = MAX_RETRY_AFTER_MS
    ): Long? {
        val raw = header?.trim().orEmpty()
        if (raw.isEmpty()) return null
        raw.toLongOrNull()?.let { seconds ->
            if (seconds < 0L) return null
            val cap = maxRetryAfterMs.coerceAtLeast(0L)
            if (seconds >= cap / 1_000L) return cap
            return seconds * 1_000L
        }
        val epochMs = runCatching {
            ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
        }.getOrNull() ?: runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()
            ?: return null
        return (epochMs - nowMs).coerceIn(0L, maxRetryAfterMs.coerceAtLeast(0L))
    }

    /** The whole schedule for [attempts] attempts, for a test to pin. */
    fun scheduleMs(attempts: Int = ATTEMPTS): List<Long> =
        (1 until attempts).map { delayMs(it) }
}
