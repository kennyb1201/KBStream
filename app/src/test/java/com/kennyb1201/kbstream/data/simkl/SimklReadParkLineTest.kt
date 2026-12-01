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

    private companion object {
        const val NOW = 1_798_000_000_000L
    }
}
