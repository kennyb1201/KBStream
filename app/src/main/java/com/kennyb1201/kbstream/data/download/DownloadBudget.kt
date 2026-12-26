package com.kennyb1201.kbstream.data.download

/**
 * What the app does when Android's own background budget runs out.
 *
 * `DownloadsService` declares `dataSync`, and Android 15 and later give a
 * `dataSync` service six hours of cumulative foreground time per 24. When the
 * budget runs out the platform calls `Service.onTimeout` and, if nothing
 * answers it, kills the process. A 4 GB download on a slow link is exactly the
 * case that reaches the limit, so this is a field path, not a hypothetical.
 *
 * The answer is "pause, say why, and be resumable", never "crash" and never a
 * retry loop: every running transfer gets [STOP_REASON], its row says [REASON],
 * the service leaves the foreground, and the launch path leaves transfers alone
 * for [QUIET_AFTER_TIMEOUT_MS] so a viewer who reopens the app immediately does
 * not restart a job the system just stopped. A viewer's own Resume press is
 * always honoured.
 */
object DownloadBudget {

    /**
     * The stop reason stored on a download the platform's budget paused.
     *
     * Distinct from the app's viewer-pause reason, because the two need
     * different copy: one is "you pressed Pause", the other is "Android stopped
     * this for the day".
     */
    const val STOP_REASON = 2

    /** The plain-words reason a paused row carries after a timeout. */
    const val REASON =
        "Android paused downloads for today. Apps get six hours of background " +
            "transfer a day; press Resume to continue, or they pick up on a later launch."

    /** How long the launch path leaves transfers alone after a timeout. */
    const val QUIET_AFTER_TIMEOUT_MS = 6 * 60 * 60 * 1000L

    /**
     * True when [DownloadsManager.start] may start transfers again.
     *
     * A device that has never hit the limit (no stamp) always may. After a
     * timeout, the launch path waits out the quiet window rather than walking
     * straight back into a budget the platform has already spent.
     */
    fun mayAutoResume(exhaustedAtMs: Long, nowMs: Long): Boolean =
        exhaustedAtMs <= 0L || nowMs - exhaustedAtMs >= QUIET_AFTER_TIMEOUT_MS
}

/**
 * Persisted stop reasons (Batch C2).
 *
 * The record carries the same value Media3's download index holds, so a stopped
 * row can tell a viewer's own pause from a platform-budget pause or a network
 * hold even after the process dies.
 */
object DownloadStopReason {
    const val NONE = 0

    /** The viewer pressed Pause: never auto-resumed. */
    const val USER = 1

    /** Same value as [DownloadBudget.STOP_REASON]. */
    const val BUDGET = 2

    /** Same value as [DownloadOwnership.STOP_REASON_CELLULAR]. */
    const val NETWORK = 3
}
