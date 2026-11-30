package com.kennyb1201.kbstream.data.tmdb

import com.kennyb1201.kbstream.data.network.ParkUntilStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * TMDB's read park (spec 2026-11-30, F1): what a 429 means, and what it must
 * never mean.
 *
 * These are the four numbers the spec fixes - header honoured whole, a 5 s floor,
 * a 60 s default, and nothing at all for a non-429 - plus the two properties
 * that make the park survive a restart and two racing 429s.
 */
class TmdbReadParkTest {

    private val now = 1_700_000_000_000L

    @Before
    fun setUp() {
        tmdbReadGuard.resetForTest()
    }

    @After
    fun tearDown() {
        tmdbReadGuard.resetForTest()
    }

    @Test
    fun `a 429 honours its Retry-After whole, with the shared floor and default`() {
        noteTmdbRateLimit("120", nowMs = now)
        assertEquals(
            "a two-minute Retry-After parks two minutes - never clamped below it",
            120_000L,
            tmdbReadGuard.parkedForMs(now)
        )
        assertEquals(
            "and the park is over exactly when it said",
            0L,
            tmdbReadGuard.parkedForMs(now + 120_000L)
        )

        tmdbReadGuard.resetForTest()
        noteTmdbRateLimit("1", nowMs = now)
        assertEquals(
            "a 1 s header is lifted to the shared 5 s floor, not obeyed literally",
            5_000L,
            tmdbReadGuard.parkedForMs(now)
        )

        tmdbReadGuard.resetForTest()
        noteTmdbRateLimit(null, nowMs = now)
        assertEquals(
            "no header means the shared 60 s default",
            60_000L,
            tmdbReadGuard.parkedForMs(now)
        )

        tmdbReadGuard.resetForTest()
        noteTmdbRateLimit("soon", nowMs = now)
        assertEquals(
            "a header that is not a number is no header",
            60_000L,
            tmdbReadGuard.parkedForMs(now)
        )
    }

    @Test
    fun `a 429 with an hours-long header is not clamped`() {
        noteTmdbResponse(429, "7200", nowMs = now)
        assertEquals(
            "the Simkl lesson: a daily quota answers with hours and clamping it " +
                "is what turns one 429 into a polling loop",
            7_200_000L,
            tmdbReadGuard.parkedForMs(now)
        )
    }

    @Test
    fun `only a 429 parks`() {
        listOf(400, 401, 403, 404, 500, 502, 503).forEach { code ->
            assertEquals(
                "a $code is not the server asking for quiet: parking it would delay " +
                    "the next legitimate retry for no quota reason",
                0L,
                noteTmdbResponse(code, "120", nowMs = now)
            )
            assertEquals("$code parks nothing", 0L, tmdbReadGuard.parkedForMs(now))
        }

        assertTrue(
            "while the 429 itself does park",
            noteTmdbResponse(429, "30", nowMs = now) == now + 30_000L
        )
        assertEquals(30_000L, tmdbReadGuard.parkedForMs(now))
    }

    @Test
    fun `a shorter second park never shortens a longer one`() {
        noteTmdbRateLimit("300", nowMs = now)
        noteTmdbRateLimit("5", nowMs = now)
        assertEquals(
            "two 429s arriving together must not pull each other's deadline in",
            300_000L,
            tmdbReadGuard.parkedForMs(now)
        )
    }

    @Test
    fun `a parked deadline is restored by a fresh guard`() {
        val store = FakeParkStore()
        val first = TmdbReadGuard(clock = { now }, parkStore = store)
        first.parkFor(120_000L, nowMs = now)

        val afterRestart = TmdbReadGuard(clock = { now }, parkStore = store)
        assertEquals(
            "F1.4: a restart must not re-learn the 429 by firing the fan-out that " +
                "earned it",
            120_000L,
            afterRestart.parkedForMs(now)
        )
        assertEquals(
            "and the deadline is what was persisted, in epoch millis",
            now + 120_000L,
            store.readParkUntilMs()
        )
    }

    @Test
    fun `attaching a store adopts a park already in it`() {
        val store = FakeParkStore(now + 60_000L)
        val guard = TmdbReadGuard(clock = { now })
        assertEquals("nothing installed yet", 0L, guard.parkedForMs(now))

        guard.attachParkStore(store)
        assertEquals(
            "the install at app start is what makes F1.4 reach the process guard",
            60_000L,
            guard.parkedForMs(now)
        )
    }

    @Test
    fun `an expired stored deadline is simply no park`() {
        val store = FakeParkStore(now - 1L)
        val guard = TmdbReadGuard(clock = { now }, parkStore = store)
        assertEquals(0L, guard.parkedForMs(now))
        assertFalse(tmdbReadParked(now))
    }

    @Test
    fun `the process guard reports parked while the deadline stands`() {
        assertFalse(tmdbReadParked(now))
        noteTmdbRateLimit("60", nowMs = now)
        assertTrue(tmdbReadParked(now))
        assertFalse(
            "membership is a deadline, not a flag",
            tmdbReadParked(now + 60_001L)
        )
    }

    private class FakeParkStore(private var untilMs: Long = 0L) : ParkUntilStore {
        override fun readParkUntilMs(): Long = untilMs

        override fun writeParkUntilMs(untilMs: Long) {
            this.untilMs = untilMs
        }
    }

}
