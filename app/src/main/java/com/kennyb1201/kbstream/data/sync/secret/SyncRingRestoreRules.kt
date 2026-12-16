package com.kennyb1201.kbstream.data.sync.secret

/**
 * Pure rules for the local sync key ring restore (spec 2026-12-15, F1/F2).
 *
 * An app update can leave the first key-store read empty or failing while the
 * stored key is still intact. The ring must retry a bounded number of times
 * before it settles as LOCKED, and diagnostics must name the outcome.
 */
internal object SyncRingRestoreRules {

    /** Extra read attempts after the first one. */
    const val MAX_RETRIES = 3

    /** Base delay between read attempts; short because this is on the launch path. */
    const val RETRY_DELAY_MS = 150L

    enum class Outcome(val word: String) {
        UNLOCKED("unlocked"),
        LOCKED_NO_KEY("locked-no-key"),
        LOCKED_READ_FAILED("locked-read-failed")
    }

    enum class ReadResult { UNLOCKED, NO_KEY, READ_FAILED }

    /** Delay before retry number [retry] (1-based): short, linear, bounded. */
    fun retryDelayMs(retry: Int): Long =
        RETRY_DELAY_MS * retry.coerceIn(1, MAX_RETRIES)

    /** Only a failed read is retried, and only until the bound is reached. */
    fun shouldRetry(result: ReadResult, retriesUsed: Int): Boolean =
        result == ReadResult.READ_FAILED && retriesUsed < MAX_RETRIES

    fun outcomeFor(result: ReadResult): Outcome = when (result) {
        ReadResult.UNLOCKED -> Outcome.UNLOCKED
        ReadResult.NO_KEY -> Outcome.LOCKED_NO_KEY
        ReadResult.READ_FAILED -> Outcome.LOCKED_READ_FAILED
    }
}
