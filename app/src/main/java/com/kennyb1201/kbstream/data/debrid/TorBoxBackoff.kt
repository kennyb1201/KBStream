package com.kennyb1201.kbstream.data.debrid

/**
 * How long to wait between the attempts a resolve makes (spec F2).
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

    /** Wait before retry N (1-based): 300 ms, then 600 ms, then the 1.2 s cap. */
    private val STEPS_MS = longArrayOf(300L, 600L, 1_200L)

    /** The wait before [retry], a 1-based retry number, clamped to the cap. */
    fun delayMs(retry: Int): Long = STEPS_MS[(retry - 1).coerceIn(0, STEPS_MS.lastIndex)]

    /** The whole schedule for [attempts] attempts, for a test to pin. */
    fun scheduleMs(attempts: Int = ATTEMPTS): List<Long> =
        (1 until attempts).map { delayMs(it) }
}
