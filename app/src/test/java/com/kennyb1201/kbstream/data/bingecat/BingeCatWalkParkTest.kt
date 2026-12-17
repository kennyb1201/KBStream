package com.kennyb1201.kbstream.data.bingecat

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The walk's own park (2026-12-03), from the 2026-12-02 18:13 field paste.
 *
 * That paste: `historyWalk=5 historyPages=155 historyCached=0` with
 * `read_park=0s` and `last_error=429`, in a six-minute session. Five walks is
 * one per caller that outran the 429's own short park; 155 pages is fifteen
 * thousand history entries bought and certified as nothing. The failure
 * backoff already covers the automatic path, so the walk was restarted by the
 * FORCED path - which is exactly what the park is allowed to outrank, and what
 * these assertions pin.
 */
class BingeCatWalkParkTest {

    private var now = 1_000_000L

    private fun gate() = BingeCatWalkGate(clock = { now })

    // ── the arithmetic ────────────────────────────────────────────────────

    @Test
    fun `a walk may run until a failure arms the gate, and again once it lapses`() {
        val gate = gate()
        assertEquals("nothing is parked before a walk fails", 0L, gate.blockedForMs())

        gate.arm(BINGECAT_WALK_PARK_MS)
        assertEquals(
            "the whole park, and shorter than the resume's window (2026-12-09, F4)",
            BINGECAT_WALK_PARK_MS,
            gate.blockedForMs()
        )
        assertTrue(
            "a park that outlasted the held place made `resumed=0` inevitable",
            BINGECAT_WALK_PARK_MS < 30L * 60_000L
        )

        now += BINGECAT_WALK_PARK_MS - 1L
        assertTrue("still parked a millisecond before", gate.blockedForMs() > 0L)

        now += 1L
        assertEquals(
            "and free the millisecond after - a limit that cleared is read again",
            0L,
            gate.blockedForMs()
        )
    }

    @Test
    fun `one account's park does not stop another account's walk`() {
        // 2026-12-03: every profile can hold its own BingeCat connection, so the
        // gate is keyed by the token - a single deadline stopped all of them.
        val gate = gate()
        gate.arm(BINGECAT_WALK_PARK_MS, "account-one")

        assertTrue("the account that earned the 429 sits out", gate.blockedForMs("account-one") > 0L)
        assertEquals(
            "and the other profile's connection is untouched",
            0L,
            gate.blockedForMs("account-two")
        )
        assertTrue(
            "while the paste still sees that some account is walking nowhere",
            gate.blockedForMs() > 0L
        )
    }

    @Test
    fun `a later park always wins, and a zero park never shortens one`() {
        val gate = gate()
        gate.arm(BINGECAT_WALK_PARK_MS)

        now += 60_000L
        gate.arm(5L * 60_000L)
        assertEquals(
            "a second, shorter failure must not pull the first one's park in",
            BINGECAT_WALK_PARK_MS - 60_000L,
            gate.blockedForMs()
        )

        gate.arm(0L)
        assertEquals(
            "and neither must an arm with nothing to wait for",
            BINGECAT_WALK_PARK_MS - 60_000L,
            gate.blockedForMs()
        )
    }

    // ── the wiring, pinned at the source ──────────────────────────────────

    @Test
    fun `the walk checks the gate for its own account, and it outranks a forced read`() {
        val walk = repository()
            .substringAfter("suspend fun watchedHistorySnapshot(")
            .substringBefore("private fun servesWatchedHistory(")

        assertTrue(
            "the gate is checked against this connection's own tag",
            walk.contains("walkParked = bingeCatWalkParkMs(walkParkTag(token)) > 0L")
        )
        assertTrue(
            "and its answer is the read's one decision (F3, 2026-12-13), which " +
                "serves the kept walk instead of reaching the network",
            walk.contains("BingeCatWalkServeRules.decide(") &&
                walk.contains("return@withLock serveKept(kept, nowMs)")
        )
        val readParkAt = walk.indexOf(
            "bingeCatReadParkMs() > 0L || (resumable == null && " +
                "failedRecently(nowMs))"
        )
        val walkGateAt = walk.indexOf("bingeCatWalkParkMs(walkParkTag(token))", readParkAt)
        assertTrue(
            "and that check sits between the read park and the walk itself, so " +
                "a forced read cannot reach the network past it",
            readParkAt >= 0 && walkGateAt > readParkAt &&
                walkGateAt < walk.indexOf("watchedHistoryWalk.walk(", walkGateAt)
        )
        assertTrue(
            "and the tag is a hash of the token, never the token itself",
            repository().contains("Integer.toHexString(it.hashCode())")
        )
    }

    @Test
    fun `only a rate-limited walk with pages on disk arms it`() {
        val failed = repository()
            .substringAfter("BingeCatHistoryWalk.Outcome.Failed ->")
            .substringBefore("// m24")

        assertTrue(
            "a 429 is the read park authorisedBody armed when the page was refused",
            failed.contains("val rateLimited = bingeCatReadParkMs() > 0L")
        )
        assertTrue(
            "and there must be something to answer from, or the arm would just " +
                "delay the one attempt that could still succeed",
            failed.contains("val holdingPages = watchedHistoryWalk.resume?.items?.isNotEmpty() == true")
        )
        assertTrue(
            "the arm is conditional on both, and lands on this account's key",
            failed.contains("if (rateLimited && holdingPages)") &&
                failed.contains("bingeCatWalkGate.armRateLimited(") &&
                failed.contains("account = walkParkTag(token)")
        )
        assertTrue(
            "F3 (2026-12-13): repeated failures climb the ladder, so the arm is " +
                "the ladder entry point and not a flat ten minutes",
            failed.contains("BingeCatWalkParkRules.parkFor(") ||
                failed.contains("armRateLimited(")
        )
        assertTrue(
            "the pages still reach disk on the same path - they are what Detail answers from",
            failed.contains("persistWatchedPrefix(mapped, activeProfile, token)")
        )
    }

    @Test
    fun `the paste shows the gate, beside the other two parks`() {
        val trace = read("data/bingecat/BingeCatTrace.kt")
        assertTrue(
            "one line must say whether the walk is parked, or the next capture " +
                "cannot tell \"over the limit\" from \"still grinding\"",
            trace.contains("\" walk_park=\${parkSeconds(bingeCatWalkParkMs())}s\"")
        )
        assertTrue(
            "after read_park and write_park, so the three parks read as one group",
            trace.indexOf("\" walk_park=") > trace.indexOf("\" write_park=")
        )
    }

    // ── helpers ───────────────────────────────────────────────────────────

    private fun repository(): String =
        read("data/bingecat/BingeCatRepository.kt").replace(Regex("\\s+"), " ")

    private fun read(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(
                    dir,
                    "${prefix}src/main/java/com/kennyb1201/kbstream/$relative"
                )
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source not found: $relative")
    }
}
