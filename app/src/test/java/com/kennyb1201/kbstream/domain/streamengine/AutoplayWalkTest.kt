package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Auto-play's walk down the list: what it starts, and what it may spend.
 *
 * Pinned by behaviour because the rules are pure suspend functions: a url row
 * starts without a round trip, a hash row is prepared and substituted in place,
 * a failure moves to the next candidate, and the resolve budget bounds the
 * ROUND TRIPS rather than the walk - so url rows behind a pile of hashes still
 * start once the budget is spent. That last one is the reported failure: the
 * cap used to `return null` before the walk had looked at the free rows after
 * it, which handed the viewer a picker while playable links sat in the list.
 */
class AutoplayWalkTest {

    private fun hash(title: String) = Stream(name = title, title = title, infoHash = "hash-$title")

    private fun link(title: String) = Stream(name = title, title = title, url = "https://host/$title")

    /** Always the head of what is left, like the real episode pick. */
    private val headPick: (List<Stream>) -> Stream? = { it.firstOrNull() }

    @Test
    fun `a url row starts without a resolve`() = runBlocking {
        val free = link("free")
        val hashRow = hash("slow")
        var resolves = 0
        val start = AutoplayWalk.start(
            candidates = listOf(free, hashRow),
            pick = headPick,
            resolve = { resolves++; null }
        )
        assertSame("the url-bearing head is what starts", free, start?.stream)
        assertFalse("and it was not resolved", start!!.resolved)
        assertEquals("nobody paid a round trip", 0, resolves)
    }

    @Test
    fun `a prepared hash is substituted in place, so the player list lines up`() = runBlocking {
        val hashRow = hash("first")
        val behind = link("behind")
        val prepared = link("prepared")
        val start = AutoplayWalk.start(
            candidates = listOf(hashRow, behind),
            pick = headPick,
            resolve = { prepared }
        )
        assertSame(prepared, start?.stream)
        assertTrue("the caller is told it was prepared", start!!.resolved)
        assertSame(
            "the prepared row replaces the hash where it stood",
            prepared,
            start.sources[0]
        )
        assertSame("and every other row keeps its place", behind, start.sources[1])
    }

    @Test
    fun `a failed hash interleaves the HTTP row before the next hash`() = runBlocking {
        val first = hash("first")
        val second = hash("second")
        val free = link("free")
        val tried = mutableListOf<Stream>()
        val start = AutoplayWalk.start(
            candidates = listOf(first, second, free),
            pick = headPick,
            resolve = { tried += it; null }
        )
        assertEquals("Batch E: the first TorBox failure hands the walk to the HTTP row", listOf(first), tried)
        assertSame("the free row starts ahead of the second hash", free, start?.stream)
        assertFalse(start!!.resolved)
    }

    @Test
    fun `a failed hash still starts a url row behind the hashes, without spending the budget`() = runBlocking {
        val hashes = (1..4).map { hash("h$it") }
        val free = link("free")
        var resolves = 0
        val start = AutoplayWalk.start(
            candidates = hashes + free,
            pick = headPick,
            resolve = { resolves++; null },
            maxAttempts = AutoplayWalk.MAX_RESOLVE_ATTEMPTS
        )
        assertEquals(
            "HTTP interleave means the first TorBox failure is enough",
            1,
            resolves
        )
        assertSame(
            "and the free row after them still starts - a picker here was the bug",
            free,
            start?.stream
        )
    }

    @Test
    fun `a hash the walk refused is not handed to the player`() = runBlocking {
        val dead = hash("dead")
        val alsoDead = hash("also-dead")
        val free = link("free")
        val start = AutoplayWalk.start(
            candidates = listOf(dead, alsoDead, free),
            pick = headPick,
            resolve = { null }
        )
        assertSame(free, start?.stream)
        assertEquals(
            "the rows the walk gave up on are gone, not left for next-source to try",
            listOf(free),
            start!!.sources
        )
    }

    @Test
    fun `nothing startable is still a null answer`() = runBlocking {
        var resolves = 0
        val start = AutoplayWalk.start(
            candidates = listOf(hash("only")),
            pick = headPick,
            resolve = { resolves++; null }
        )
        assertNull("no free row and no prepared hash means the picker", start)
        assertEquals(1, resolves)
    }

    // ── the two-row race (spec round 2, F2) ─────────────────────────────────

    @Test
    fun `two cached same-tier hashes resolve together and the first link wins`() = runBlocking {
        val first = hash("first")
        val second = hash("second")
        val won = link("second-link")
        var active = 0
        var most = 0
        val raced = mutableListOf<String>()
        val start = AutoplayWalk.start(
            candidates = listOf(first, second),
            pick = headPick,
            resolve = { row ->
                active++
                most = maxOf(most, active)
                kotlinx.coroutines.delay(20)
                active--
                if (row === second) won else null
            },
            canRace = { _, _ -> true },
            onRace = { raced += it }
        )
        assertEquals("both legs ran at the same time, not one after the other", 2, most)
        assertSame(won, start?.stream)
        assertTrue(start!!.resolved)
        assertEquals(listOf("won"), raced)
    }

    @Test
    fun `a race the rule forbids stays serial`() = runBlocking {
        val first = hash("first")
        val second = hash("second")
        var active = 0
        var most = 0
        val tried = mutableListOf<Stream>()
        AutoplayWalk.start(
            candidates = listOf(first, second),
            pick = headPick,
            resolve = { row ->
                tried += row
                active++
                most = maxOf(most, active)
                kotlinx.coroutines.delay(10)
                active--
                null
            },
            canRace = { _, _ -> false },
            onRace = { error("no race was allowed") }
        )
        assertEquals("the walk never ran two resolves at once", 1, most)
        assertEquals("and it still tried the rows in order", listOf(first, second), tried)
    }

    @Test
    fun `a raced pair that both fail continues the walk`() = runBlocking {
        val first = hash("first")
        val second = hash("second")
        val free = link("free")
        val raced = mutableListOf<String>()
        val start = AutoplayWalk.start(
            candidates = listOf(first, second, free),
            pick = headPick,
            resolve = { kotlinx.coroutines.delay(10); null },
            canRace = { _, _ -> true },
            onRace = { raced += it }
        )
        assertSame("the walk goes on exactly as the serial walk would", free, start?.stream)
        assertEquals(listOf("lost"), raced)
    }

    @Test
    fun `a race charges the budget once`() = runBlocking {
        val first = hash("first")
        val second = hash("second")
        val third = hash("third")
        val free = link("free")
        val resolved = mutableListOf<Stream>()
        val start = AutoplayWalk.start(
            candidates = listOf(first, second, third, free),
            pick = headPick,
            resolve = { row ->
                resolved += row
                kotlinx.coroutines.delay(5)
                null
            },
            maxAttempts = 1,
            canRace = { _, _ -> true },
            onRace = {}
        )
        assertEquals(
            "one attempt spent the whole race - two legs, one charge",
            listOf(first, second),
            resolved
        )
        assertSame("the third hash is never reached, and the link still starts", free, start?.stream)
    }

    @Test
    fun `a url rival behind a failed hash is still started`() = runBlocking {
        val hashRow = hash("first")
        val free = Stream(
            name = "free",
            title = "free",
            url = "https://host/free",
            infoHash = "hash-free"
        )
        val tried = mutableListOf<Stream>()
        val start = AutoplayWalk.start(
            candidates = listOf(hashRow, free),
            pick = headPick,
            resolve = { tried += it; null },
            canRace = { _, _ -> error("a url rival must not be raced") },
            onRace = { error("no race was allowed") }
        )
        assertEquals("only the hash was resolved", listOf(hashRow), tried)
        assertSame("the url row behind it is the answer", free, start?.stream)
        assertFalse(start!!.resolved)
    }

    @Test
    fun `a url head never races the hash behind it`() = runBlocking {
        val free = link("free")
        var resolves = 0
        val start = AutoplayWalk.start(
            candidates = listOf(free, hash("behind")),
            pick = headPick,
            resolve = { resolves++; null },
            canRace = { _, _ -> true },
            onRace = { error("a url row has nothing to race") }
        )
        assertSame(free, start?.stream)
        assertEquals(0, resolves)
    }

    @Test
    fun `a pick that never leaves the list cannot spin the walk`() = runBlocking {
        val row = hash("only")
        val start = AutoplayWalk.start(
            candidates = listOf(row),
            pick = { row },
            resolve = { null },
            maxAttempts = 1
        )
        // One attempt, then the spent-budget branch must remove the row. A pick
        // that keeps naming a row already removed is the caller's bug, and the
        // walk answers null instead of looping forever.
        assertNull(start)
    }
}
