package com.kennyb1201.kbstream.data.sports

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The guide grid's live-score pass, pinned as wiring (audit finding 14,
 * 2026-12-01).
 *
 * The field: on a cold grid open the scores for leagues late in the enabled list
 * arrived a cycle or two late, because `pollOnce` awaited each league's
 * scoreboard in turn - one hung league (15s connect + 15s read) held every
 * league behind it, and the next 30s beat started late for all of them.
 *
 * There is no behavioural unit test to write: `pollOnce` is private, reads
 * `AppPreferences` and the `EspnSportsRepository.shared()` singleton, and the
 * feed wants an Android `Context`. So, like the hub's loops, the pass is read
 * out of the source. The timing the source cannot show is the point of the fix
 * and is stated here instead: no league's fetch starts after another's finishes,
 * so a league that stalls to its read timeout delays nothing but itself.
 */
class LiveScoreFeedContractTest {

    private val feed: String by lazy { flat(FEED) }

    /** The one pass, from its declaration to the end of the object. */
    private fun pollOnce(): String {
        val start = feed.indexOf("private suspend fun pollOnce(")
        assertTrue("the pass is still declared", start >= 0)
        return feed.substring(start)
    }

    /** The concurrent region: the per-league map through the single join. */
    private fun concurrentRegion(): String {
        val body = pollOnce()
        val map = body.indexOf("leagues.map { league ->")
        assertTrue("the pass maps over the leagues", map >= 0)
        val join = body.indexOf("}.awaitAll()", map)
        assertTrue("and joins them once", join > map)
        return body.substring(map, join)
    }

    @Test
    fun `the pass fetches the leagues concurrently and joins once`() {
        val body = pollOnce()
        val region = concurrentRegion()
        assertTrue("one async per league", region.contains("async {"))
        assertFalse(
            "the sequential forEach is gone - that is the bug: each scoreboard awaited before the next started",
            body.contains("leagues.forEach { league ->")
        )
        val join = body.indexOf(".awaitAll()")
        val publish = body.indexOf("_games.value = fresh")
        assertTrue("the join happens before the pass is published", join > 0 && publish > join)
        // The pass now RETURNS its joined answer so the caller can set the next
        // beat from it (spec 2026-12-08, polling only while visible), and the
        // upcoming filter still runs over that one joined list - not per league.
        assertTrue(
            "and the leaks-free filter still runs over the joined answer, not per league",
            body.contains("_games.value = fresh.filter { it.state != GameState.UPCOMING }") &&
                body.contains("return fresh")
        )
    }

    @Test
    fun `one league's failure cannot take the pass`() {
        val body = pollOnce()
        assertEquals(
            "one guard, and `awaitAll` rethrows a failed child, so a guard outside the async would " +
                "abort every league's scores on one failure",
            1,
            Regex("runCatchingCancellable").findAll(body).count()
        )
        assertTrue(
            "the guard sits inside the async body",
            concurrentRegion().contains("runCatchingCancellable {") &&
                concurrentRegion().contains("async {")
        )
        assertTrue(
            "a failed league contributes an empty list, so its siblings still land",
            concurrentRegion().contains("}.getOrDefault(emptyList())")
        )
    }

    @Test
    fun `a poll that answers nothing still never blanks the grid`() {
        val body = pollOnce()
        assertTrue("the empty answer is still caught", body.contains("if (fresh.isEmpty()) {"))
        assertTrue(
            "and still logs that last-good scores are being kept",
            body.contains("keeping \${_games.value.size} last-good")
        )
        assertEquals(
            "one publish per pass, after the join - never league by league as each async completes",
            1,
            Regex("_games\\.value =").findAll(body).count()
        )
    }

    @Test
    fun `a league that is not an ESPN head-to-head league is still never asked`() {
        val body = pollOnce()
        val filter = body.indexOf("it.kind == SportsKind.HEAD_TO_HEAD && !it.isTheSportsDb")
        assertTrue("the head-to-head, non-tsdb filter is still there", filter >= 0)
        assertTrue(
            "and it gates the list the concurrent map runs over - a tsdb league stays out of the pass",
            filter < body.indexOf("leagues.map { league ->")
        )
    }

    @Test
    fun `the beat is still poll-then-sleep, so passes cannot overlap`() {
        val attach = feed
            .substringAfter("fun attach(context: Context) {")
            .substringBefore("/** Releases the caller's interest")
        val poll = attach.indexOf("pollOnce(app)")
        // The sleep after the pass is the slate's now (spec 2026-12-08: a final
        // score is not re-read every 30s), and a failed pass keeps the old beat.
        val sleep = attach.indexOf("LiveScorePollWindow.nextDelayMs(", poll)
        assertTrue("attach still polls", poll >= 0)
        assertTrue(
            "then sleeps - a fixed-rate timer would let two passes double-spend a cold cache",
            sleep > poll && attach.contains("if (slate == null)")
        )
        assertEquals("one pass per beat", 1, Regex("pollOnce\\(").findAll(attach).count())
        assertFalse("no fixed-rate timer crept in", feed.contains("fixedRateTimer"))
    }

    private fun flat(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText().replace(Regex("\\s+"), " ")
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private companion object {
        const val FEED = "com/kennyb1201/kbstream/data/sports/LiveScoreFeed.kt"
    }
}
