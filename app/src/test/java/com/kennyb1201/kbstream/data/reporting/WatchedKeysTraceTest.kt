package com.kennyb1201.kbstream.data.reporting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The watched-episode trace's own shape (spec 2026-12-02).
 *
 * The field report was an eye lit on the poster with bare episode cards on the
 * TV, while the phone on the same account ticked them: the eye reads the
 * persisted show-level cache, the ticks read live per-show legs, and every line
 * that could tell "a leg went quiet" from "the merge held it back" was
 * logcat-only. This pins the one report line those legs and the merge print.
 */
class WatchedKeysTraceTest {

    @Test
    fun `no line before a detail page has read anything`() {
        WatchedKeysTrace.reset()

        assertNull(WatchedKeysTrace.summary())
    }

    @Test
    fun `a leg prints its episode count, or that it could not answer`() {
        WatchedKeysTrace.reset()
        WatchedKeysTrace.noteLeg("simkl", setOf(1 to 1, 1 to 2))
        WatchedKeysTrace.noteLeg("mdblist", emptySet())
        WatchedKeysTrace.noteLeg("trakt", null)
        WatchedKeysTrace.noteLeg("bingecat", null, IllegalStateException("429"))

        assertEquals(
            "watched: simkl=2 mdblist=0 trakt=no-answer bingecat=no-answer(IllegalStateException)",
            WatchedKeysTrace.summary()
        )
    }

    @Test
    fun `a set replayed from the fallback says so instead of claiming a live answer`() {
        // The parked leg answers from [WatchedTickFallback] now, and the line
        // must not read as if the walk had succeeded: "cached" is the whole
        // difference between a leg that read and one that could not (2026-12-02).
        WatchedKeysTrace.reset()
        WatchedKeysTrace.noteLeg("bingecat", setOf(3 to 13, 3 to 14), detail = "cached")

        assertEquals("watched: bingecat=2(cached)", WatchedKeysTrace.summary())
    }

    @Test
    fun `the merge prints what it read, what it published and how it decided`() {
        WatchedKeysTrace.reset()
        WatchedKeysTrace.noteLeg("simkl", null)

        WatchedKeysTrace.notePublish(
            localRows = 1,
            mergedKeys = 1,
            replaced = false,
            complete = false
        )

        assertEquals(
            "watched: simkl=no-answer | local=1 keys=1 swap=held all-legs=no",
            WatchedKeysTrace.summary()
        )
    }

    @Test
    fun `a complete publish names the swap`() {
        WatchedKeysTrace.reset()
        WatchedKeysTrace.noteLeg("simkl", setOf(38 to 10))
        WatchedKeysTrace.notePublish(
            localRows = 13,
            mergedKeys = 794,
            replaced = true,
            complete = true
        )

        assertEquals(
            "watched: simkl=1 | local=13 keys=794 swap=yes all-legs=yes",
            WatchedKeysTrace.summary()
        )
    }

    @Test
    fun `a publish with no legs still says so instead of an empty list`() {
        WatchedKeysTrace.reset()
        WatchedKeysTrace.notePublish(
            localRows = 0,
            mergedKeys = 0,
            replaced = true,
            complete = false
        )

        assertTrue(WatchedKeysTrace.summary()!!.startsWith("watched: no-legs | "))
    }

    @Test
    fun `the line says what the legs were asked with`() {
        // The 16:27 paste: every leg empty and `local=0`, which reads the same
        // whether the page had two ids no tracker answered for or one id no
        // tracker knows. Kinds and count only (2026-12-02).
        WatchedKeysTrace.reset()
        WatchedKeysTrace.noteIds(listOf("tt0903747", "tmdb:1396"))
        WatchedKeysTrace.noteLeg("simkl", null)
        WatchedKeysTrace.noteLeg("trakt", emptySet())
        WatchedKeysTrace.notePublish(
            localRows = 0,
            mergedKeys = 0,
            replaced = true,
            complete = false
        )

        assertEquals(
            "watched: simkl=no-answer trakt=0 | ids=2(tt,tmdb) | " +
                "local=0 keys=0 swap=yes all-legs=no",
            WatchedKeysTrace.summary()
        )
    }

    @Test
    fun `a route id with no twin says so`() {
        WatchedKeysTrace.reset()
        WatchedKeysTrace.noteIds(listOf("show-42"))
        WatchedKeysTrace.noteLeg("trakt", emptySet())

        assertEquals("watched: trakt=0 | ids=1(route)", WatchedKeysTrace.summary())
    }

    @Test
    fun `a new title clears the previous one's legs`() {
        WatchedKeysTrace.reset()
        WatchedKeysTrace.noteLeg("simkl", setOf(1 to 1))
        WatchedKeysTrace.notePublish(
            localRows = 1,
            mergedKeys = 1,
            replaced = true,
            complete = true
        )

        WatchedKeysTrace.noteIds(listOf("tt0903747"))
        WatchedKeysTrace.beginLoad()

        assertNull(WatchedKeysTrace.summary())
    }
}
