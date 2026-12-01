package com.kennyb1201.kbstream.data.simkl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A budget hold is not a failed attempt (spec 2026-12-01, F3).
 *
 * The queue's own rule already says a 429 is not an attempt: walking an entry
 * down the five-step backoff for a park would drop a legitimate completion for
 * five answers that said nothing about the completion. The daily budget makes
 * the same demand, so the same rule is pinned here - an entry held by the budget
 * keeps its attempt count, and its due time is the reset.
 */
class SimklCompletionBudgetHoldTest {

    private fun entry(attempts: Int = 0) = SimklCompletionEntry(
        kind = "PUSH_EPISODE",
        imdbId = "tt123",
        season = 1,
        episodes = listOf(2),
        attempts = attempts
    )

    @Test
    fun `a held entry keeps its attempt count`() {
        val held = SimklCompletionQueueRules.heldForBudget(entry(attempts = 3), RESET_AT)
        assertEquals(
            "the hold says WHEN the leg may ask, not that the write is bad",
            3,
            held.attempts
        )
        assertEquals(RESET_AT, held.holdUntil)
        assertEquals("budget_exceeded", held.lastError)
    }

    @Test
    fun `a held entry is not due before the budget reset`() {
        val held = SimklCompletionQueueRules.heldForBudget(entry(), RESET_AT)
        assertFalse(
            "a never-attempted entry is normally due at once; a hold must outrank that",
            SimklCompletionQueueRules.isDue(held, RESET_AT - 1)
        )
        assertTrue(SimklCompletionQueueRules.isDue(held, RESET_AT))
    }

    @Test
    fun `a hold never shortens an existing one`() {
        val held = SimklCompletionQueueRules.heldForBudget(entry(), RESET_AT)
        val reHeld = SimklCompletionQueueRules.heldForBudget(held, RESET_AT - 60_000L)
        assertEquals(
            "two holds in one pass must not let the second cut the first short",
            RESET_AT,
            reHeld.holdUntil
        )
    }

    @Test
    fun `an entry held out past a backoff waits for the later of the two`() {
        val failed = entry(attempts = 1).copy(lastAttemptAt = 1_000L)
        val held = SimklCompletionQueueRules.heldForBudget(failed, RESET_AT)
        val retryAt = 1_000L + SimklCompletionQueueRules.backoffFor(1)
        assertEquals(
            "the due time is the later of the backoff and the reset",
            maxOf(retryAt, RESET_AT),
            SimklCompletionQueueRules.dueAt(held)
        )
    }

    private companion object {
        const val RESET_AT = 1_798_000_000_000L
    }
}
