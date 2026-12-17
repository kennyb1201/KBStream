package com.kennyb1201.kbstream.data.reporting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The line a paste is read from (spec F7).
 *
 * "Loading is slow" was unanswerable: a cold resolve and a warm one both said
 * nothing, so a capture could not tell a memo hit from five serial calls. Every
 * stage now names its own answer, and a resolve past the budget names the stage
 * that spent it. What must never appear in the line is as important as what
 * must: no hash, no link, no torrent id, no key.
 */
class ResolveStoryTest {

    @Test
    fun `a warm play says every stage came from the memo`() {
        val line = ResolveStory(
            cached = "memo",
            account = "memo",
            files = "memo",
            dlAttempts = 1,
            totalMs = 180L,
            outcome = "played"
        ).line()
        assertEquals(
            "resolve cached=memo account=memo files=memo dl=1 total=180ms " +
                "outcome=played premint=none",
            line
        )
    }

    @Test
    fun `a reused pre-mint names itself and a raced one names the race`() {
        val hit = ResolveStory(premint = "hit", outcome = "played").line()
        assertTrue(hit.contains("premint=hit"))
        assertTrue("a resolve that was not raced says nothing about a race", !hit.contains("race="))
        val raced = ResolveStory(race = "won", outcome = "raced").line()
        assertTrue(raced.contains("race=won"))
        assertTrue(raced.contains("premint=none"))
    }

    @Test
    fun `a cold play names the net and the full list`() {
        val line = ResolveStory(
            cached = "net",
            account = "mylist",
            files = "memo",
            dlAttempts = 1,
            totalMs = 2_400L,
            outcome = "played"
        ).line()
        assertTrue(line.contains("cached=net account=mylist"))
        assertTrue("a fast resolve is not blamed on a stage", !line.contains("slow="))
    }

    @Test
    fun `a resolve past the budget names the stage that spent it`() {
        val story = ResolveStory(
            cached = "net",
            account = "mylist",
            files = "net",
            dlAttempts = 2,
            cachedMs = 200L,
            accountMs = 4_100L,
            dlMs = 1_000L,
            totalMs = 5_300L,
            outcome = "played"
        )
        assertEquals("account", story.slowStage())
        // Spec 2026-12-11, F4: a slow line carries the stage times, so the next
        // paste says which stage to shorten without another repro.
        assertTrue(story.line().contains("slow=account"))
        assertTrue("the stages are timed", story.line().contains("cachedMs=200 accountMs=4100"))
    }

    @Test
    fun `a failure still prints the stages it got through`() {
        val line = ResolveStory(
            cached = "net",
            account = "create",
            files = "net",
            dlAttempts = 3,
            dlMs = 2_500L,
            totalMs = 6_000L,
            outcome = "failed:requestdl-http-429-active_limit"
        ).line()
        assertTrue(line.contains("account=create"))
        assertTrue(line.contains("outcome=failed:requestdl-http-429-active_limit"))
        assertEquals("dl", ResolveStory(
            cachedMs = 0L,
            accountMs = 1_000L,
            dlMs = 4_000L,
            totalMs = 5_000L
        ).slowStage())
    }

    @Test
    fun `an uncached row is named before any account work happens`() {
        val line = ResolveStory(cachedMs = 90L, outcome = "not-cached").line()
        assertTrue(line.contains("outcome=not-cached"))
        assertTrue("nothing was asked of the account", line.contains("account=-"))
        assertNull(ResolveStory(totalMs = 90L).slowStage())
    }

    @Test
    fun `the budget is the spec's three seconds`() {
        assertEquals(3_000L, ResolveStory.SLOW_MS)
    }

    @Test
    fun `a memo hit names its age and a miss says so`() {
        val hit = ResolveStory(
            cached = "net",
            account = "memo",
            files = "memo",
            dlAttempts = 1,
            totalMs = 400L,
            outcome = "played",
            memo = "hit",
            memoAgeHours = 26L
        ).line()
        assertTrue(
            "the age is what decides whether seven days is the right window",
            hit.contains("memo=hit age=26h")
        )
        assertTrue("and a miss is its own answer", ResolveStory(memo = "miss").line().contains("memo=miss"))
    }

    @Test
    fun `a resolve names the file pick verdict and the no-match failure`() {
        assertTrue(ResolveStory(pick = "match", outcome = "played").line().contains("pick=match"))
        assertTrue(ResolveStory(pick = "none", outcome = "no-file-match").line().contains("pick=none"))
        assertTrue("paths that never pick keep the old line", !ResolveStory(outcome = "played").line().contains("pick="))
    }

    @Test
    fun `a resolve that never looked at the memo says nothing about it`() {
        // The cloud-file path builds a throwaway story; its line must read as it
        // did before this round.
        val line = ResolveStory(cached = "net", account = "mylist", outcome = "played").line()
        assertTrue("no memo field", !line.contains("memo="))
    }
}
