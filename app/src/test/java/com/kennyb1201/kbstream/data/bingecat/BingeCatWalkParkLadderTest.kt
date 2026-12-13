package com.kennyb1201.kbstream.data.bingecat

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * F3 of the 2026-12-13 tracker spec: the walk's park climbs a ladder.
 *
 * The park was a flat ten minutes, so an account whose ceiling is below what a
 * full history walk needs re-walked every ten minutes, for ever - the paste's
 * `pages=42 outcome=failed parked=1` on every Home entry. Ten minutes stays the
 * FIRST rung (it is deliberately shorter than one cache window, so a one-off
 * limit is picked up with the resume place still held); a second failure in a
 * row means the limit is not one-off, and the waits climb.
 */
class BingeCatWalkParkLadderTest {

    private val minute = 60_000L
    private val hour = 60L * minute

    @Test
    fun `the ladder climbs and caps`() {
        assertEquals(10L * minute, BingeCatWalkParkRules.parkFor(1))
        assertEquals(30L * minute, BingeCatWalkParkRules.parkFor(2))
        assertEquals(2L * hour, BingeCatWalkParkRules.parkFor(3))
        assertEquals(6L * hour, BingeCatWalkParkRules.parkFor(4))
        assertEquals("a fifth run does not invent a longer rung", 6L * hour, BingeCatWalkParkRules.parkFor(5))
        assertEquals("a zero run is the first rung, never an index error", 10L * minute, BingeCatWalkParkRules.parkFor(0))
    }

    @Test
    fun `a server Retry-After is a floor, never a shortening`() {
        assertEquals(
            "an hour asked for beats the ten-minute rung",
            hour,
            BingeCatWalkParkRules.honoured(ladderMs = 10L * minute, retryAfterMs = hour)
        )
        assertEquals(
            "and a short one does not shorten the rung",
            30L * minute,
            BingeCatWalkParkRules.honoured(ladderMs = 30L * minute, retryAfterMs = 5_000L)
        )
        assertEquals(
            "no header at all keeps the rung",
            2L * hour,
            BingeCatWalkParkRules.honoured(ladderMs = 2L * hour, retryAfterMs = null)
        )
    }

    @Test
    fun `a completed walk puts the account back on the first rung`() {
        val clock = longArrayOf(1_000L)
        val gate = BingeCatWalkGate(clock = { clock[0] })

        val first = gate.armRateLimited(null, account = "acct")
        assertEquals(10L * minute, first)
        assertEquals(10L * minute, gate.blockedForMs("acct"))

        clock[0] += 10L * minute
        val second = gate.armRateLimited(null, account = "acct")
        assertEquals("a second failure in a row climbs", 30L * minute, second)
        assertEquals(2, gate.rateLimitRun("acct"))

        gate.noteWalkCompleted("acct")
        assertEquals(0, gate.rateLimitRun("acct"))
        clock[0] += 60L * minute
        assertEquals(
            "the next failure after a good walk starts the ladder again",
            10L * minute,
            gate.armRateLimited(null, account = "acct")
        )
    }

    @Test
    fun `one account's park never stops another account's walk`() {
        val clock = longArrayOf(1_000L)
        val gate = BingeCatWalkGate(clock = { clock[0] })

        gate.armRateLimited(hour, account = "acct-a")
        assertEquals(hour, gate.blockedForMs("acct-a"))
        assertEquals("a different connection walks on", 0L, gate.blockedForMs("acct-b"))
        assertEquals(0, gate.rateLimitRun("acct-b"))
    }
}
