package com.kennyb1201.kbstream.data.bingecat

import com.kennyb1201.kbstream.data.bingecat.BingeCatWalkServeRules.Decision
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The order in which a watched-history read's reasons not to walk are honoured
 * (F3 of the 2026-12-13 tracker spec, "the burn and the walk").
 *
 * The repository cannot run on the JVM, and the four reasons used to be four
 * `if`s spread across one function - so a wrong order could not be caught by a
 * test, only by a field paste. The rule is its own object now, and these are the
 * orderings that cost an account requests when they are wrong.
 */
class BingeCatWalkServeRulesTest {

    private fun decide(
        forced: Boolean = false,
        readParked: Boolean = false,
        failedRecently: Boolean = false,
        walkParked: Boolean = false,
        removesDue: Boolean = false
    ) = BingeCatWalkServeRules.decide(
        forced = forced,
        readParked = readParked,
        failedRecently = failedRecently,
        walkParked = walkParked,
        removesDue = removesDue
    )

    @Test
    fun `nothing parked walks`() {
        assertEquals(Decision.WALK, decide())
    }

    @Test
    fun `a read park is answered from the kept walk, and a forced read still walks`() {
        assertEquals(Decision.KEPT, decide(readParked = true))
        assertEquals(
            "the explicit-refresh door skips the read park - that is what it is for",
            Decision.WALK,
            decide(forced = true, readParked = true)
        )
    }

    @Test
    fun `a recent failure is answered from the kept walk, and a forced read still walks`() {
        assertEquals(Decision.KEPT, decide(failedRecently = true))
        assertEquals(
            "a forced read skips the failure backoff, exactly as it did before this rule",
            Decision.WALK,
            decide(forced = true, failedRecently = true)
        )
    }

    @Test
    fun `the walk's own park outranks the forced door`() {
        assertEquals(
            "a parked walk performs zero requests, even for a forced read",
            Decision.KEPT,
            decide(forced = true, walkParked = true)
        )
        assertEquals(
            "and it outranks a due remove too: the park is the account's own instruction",
            Decision.KEPT,
            decide(walkParked = true, removesDue = true)
        )
    }

    @Test
    fun `a due remove stands the walk aside, even for a forced read`() {
        assertEquals(
            "a forced refresh buys pages the drain is about to need - the remove goes first",
            Decision.YIELD_REMOVES,
            decide(forced = true, removesDue = true)
        )
        assertEquals(Decision.YIELD_REMOVES, decide(removesDue = true))
    }
}
