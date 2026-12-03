package com.kennyb1201.kbstream.data.simkl

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The read-park line (spec 2026-12-01, F1), on the formatter itself.
 *
 * The 23:59 expiry handed out on 2026-11-30 was the playback park's, but the
 * counts read the read leg - the wrong clock, and no paste could show it. The
 * line has to carry three facts: is the read leg parked, for how long, and on
 * which quota. The fourth case matters just as much: "free" must be printed, not
 * left as the absence of a line.
 */
class SimklReadParkLineTest {

    @Test
    fun `a parked read line names the remaining time and the quota`() {
        assertEquals(
            "simkl reads: parked 12min (429 USER_DAILY)",
            SimklReadParkLine.format(
                untilMs = NOW + 12L * 60_000L + 30_000L,
                limitName = "USER_DAILY",
                nowMs = NOW
            )
        )
    }

    @Test
    fun `an app-daily park is named as such`() {
        assertEquals(
            "simkl reads: parked 3min (429 APP_DAILY)",
            SimklReadParkLine.format(
                untilMs = NOW + 3L * 60_000L,
                limitName = "APP_DAILY",
                nowMs = NOW
            )
        )
    }

    @Test
    fun `a park recorded before the class was persisted prints the time and no name`() {
        assertEquals(
            "simkl reads: parked 45min (429)",
            SimklReadParkLine.format(
                untilMs = NOW + 45L * 60_000L,
                limitName = null,
                nowMs = NOW
            )
        )
        assertEquals(
            "a blank stored value is no name either",
            "simkl reads: parked 1min (429)",
            SimklReadParkLine.format(untilMs = NOW + 90_000L, limitName = "", nowMs = NOW)
        )
    }

    @Test
    fun `a past or absent deadline is free, never a stale class`() {
        assertEquals(
            "a class stored beside an expired deadline must not print",
            "simkl reads: free",
            SimklReadParkLine.format(
                untilMs = NOW - 1_000L,
                limitName = "USER_DAILY",
                nowMs = NOW
            )
        )
        assertEquals(
            "never parked is free too - the line always prints",
            "simkl reads: free",
            SimklReadParkLine.format(untilMs = 0L, limitName = null, nowMs = NOW)
        )
    }

    @Test
    fun `the remaining time rounds down to whole minutes like the playback line`() {
        assertEquals(
            "simkl reads: parked 0min (429 BURST)",
            SimklReadParkLine.format(
                untilMs = NOW + 59_000L,
                limitName = "BURST",
                nowMs = NOW
            )
        )
        assertEquals(
            "simkl reads: parked 1min (429)",
            SimklReadParkLine.format(untilMs = NOW + 60_000L, limitName = null, nowMs = NOW)
        )
    }

    @Test
    fun `a failed library read names its reason on the same line`() {
        // 2026-12-03: sixteen library attempts and no way to tell a timeout from
        // a 5xx, because nothing on the paste carried the failure. The class of
        // the fault rides on the read line instead of a line of its own, so a
        // trimmed paste still has it.
        assertEquals(
            "simkl reads: free · library last error=HTTP 504",
            SimklReadParkLine.format(
                untilMs = 0L,
                limitName = null,
                nowMs = NOW,
                libraryError = "HTTP 504"
            )
        )
        assertEquals(
            "simkl reads: parked 5min (429 USER_DAILY) · " +
                "library last error=SocketTimeoutException: timeout",
            SimklReadParkLine.format(
                untilMs = NOW + 5L * 60_000L,
                limitName = "USER_DAILY",
                nowMs = NOW,
                libraryError = "SocketTimeoutException: timeout"
            )
        )
        assertEquals(
            "a read that answered adds nothing to the line",
            "simkl reads: free",
            SimklReadParkLine.format(
                untilMs = 0L,
                limitName = null,
                nowMs = NOW,
                libraryError = "  "
            )
        )
    }

    private companion object {
        const val NOW = 1_798_000_000_000L
    }
}
