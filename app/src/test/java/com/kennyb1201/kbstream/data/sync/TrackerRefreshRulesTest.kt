package com.kennyb1201.kbstream.data.sync

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F6 (release blocker spec 2026-12-11): rotating refresh tokens, shared by an
 * account, cannot be spent twice.
 *
 * Trakt, Kitsu and MAL rotate the refresh token on every refresh. Two devices
 * refreshing before the winner's pair syncs both present the same token; the
 * loser's is already consumed, and the server answers `invalid_grant` - a
 * verdict on the token, not on the grant. The rules here are BingeCat's, shared
 * so the three cannot drift apart.
 */
class TrackerRefreshRulesTest {

    private fun readSource(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    @Test
    fun `a mint takes one generation past everything seen`() {
        assertEquals(1L, TrackerRefreshRules.nextGeneration(0L, 0L))
        assertEquals(5L, TrackerRefreshRules.nextGeneration(4L, 0L))
        assertEquals(
            "an account pair ahead of this device still only moves forward",
            6L,
            TrackerRefreshRules.nextGeneration(2L, 5L)
        )
        assertEquals("a negative account value cannot move it back", 2L, TrackerRefreshRules.nextGeneration(1L, -3L))
    }

    @Test
    fun `the loser of a refresh race adopts the winner's pair`() {
        assertTrue(
            "a higher generation, still usable, is the sibling's rotated pair",
            TrackerRefreshRules.shouldAdopt(before = 2L, after = 3L, usable = true)
        )
        assertFalse(
            "an expired pair is never adopted - it buys another refusal",
            TrackerRefreshRules.shouldAdopt(before = 2L, after = 3L, usable = false)
        )
        assertFalse(
            "an older generation is a pair this device already replaced",
            TrackerRefreshRules.shouldAdopt(before = 3L, after = 2L, usable = true)
        )
        assertFalse(
            "the same pair is not an answer",
            TrackerRefreshRules.shouldAdopt(before = 3L, after = 3L, usable = true)
        )
    }

    @Test
    fun `a refused device never publishes and an adopter publishes nothing`() {
        assertFalse(
            "a pair the server refused must not overwrite the account's live one",
            TrackerRefreshRules.shouldPublish(hasUsablePair = false, adopted = false, generation = 4L)
        )
        assertFalse(
            "adopting is not minting",
            TrackerRefreshRules.shouldPublish(hasUsablePair = true, adopted = true, generation = 4L)
        )
        assertTrue(
            TrackerRefreshRules.shouldPublish(hasUsablePair = true, adopted = false, generation = 4L)
        )
    }

    @Test
    fun `only a grant refusal may end a session`() {
        assertTrue(TrackerRefreshRules.isGrantRefusal(TrackerRefreshRules.REFUSED))
        assertFalse(TrackerRefreshRules.isGrantRefusal(TrackerRefreshRules.TRANSIENT))
        assertFalse(TrackerRefreshRules.isGrantRefusal(TrackerRefreshRules.ADOPTED))
    }

    @Test
    fun `the diagnostics line names generation, adoption and outcome`() {
        assertEquals(
            "tracker.refresh trakt gen=3 adopted=false outcome=refreshed",
            TrackerRefreshRules.line("trakt", 3L, adopted = false, outcome = TrackerRefreshRules.REFRESHED)
        )
        assertEquals(
            "tracker.refresh kitsu gen=4 adopted=true outcome=adopted",
            TrackerRefreshRules.line("kitsu", 4L, adopted = true, outcome = TrackerRefreshRules.ADOPTED)
        )
    }

    @Test
    fun `recovery and publish outcomes name the wait and the push`() {
        val recovered = TrackerRefreshRules.line(
            tracker = "bingecat",
            generation = 7L,
            adopted = true,
            outcome = TrackerRefreshRules.ADOPTED,
            generationBefore = 5L,
            recovery = TrackerRefreshRules.RECOVERY_WAITED_ADOPTED,
            publish = TrackerRefreshRules.PUBLISHED,
            publishGeneration = 7L
        )
        assertTrue(recovered.contains("genBefore=5 genAfter=7"))
        assertTrue(recovered.contains("recovery=waited-adopted"))
        assertTrue(recovered.contains("publish=published"))
        assertTrue(recovered.contains("publishGen=7"))

        val failed = TrackerRefreshRules.line(
            tracker = "bingecat",
            generation = 6L,
            adopted = false,
            outcome = TrackerRefreshRules.REFRESHED,
            publish = TrackerRefreshRules.PUBLISH_FAILED,
            publishGeneration = 6L
        )
        assertTrue(failed.contains("gen=6"))
        assertTrue(failed.contains("publish=publish-failed"))
        assertTrue(failed.contains("publishGen=6"))

        val refused = TrackerRefreshRules.line(
            tracker = "bingecat",
            generation = 5L,
            adopted = false,
            outcome = TrackerRefreshRules.REFUSED,
            generationBefore = 5L,
            recovery = TrackerRefreshRules.RECOVERY_WAITED_REFUSED,
            publish = TrackerRefreshRules.GATED,
            publishGeneration = 5L
        )
        assertTrue(refused.contains("recovery=waited-refused"))
        assertTrue(refused.contains("publish=gated"))
    }

    @Test
    fun `all three trackers carry a generation into the account blob`() {
        val source = readSource("app/src/main/java/com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt")
        listOf(
            "TraktTokenStore.KEY_GENERATION",
            "KitsuTokenStore.KEY_GENERATION",
            "MalTokenStore.KEY_GENERATION"
        ).forEach { key ->
            assertTrue("the blob carries $key", source.contains("put($key, session?.generation ?: 0L)"))
        }
        val trakt = readSource("app/src/main/java/com/kennyb1201/kbstream/data/trakt/TraktRepository.kt")
        assertTrue(
            "the refresh adopts a sibling's pair under the lock",
            trakt.contains("TrackerRefreshRules.shouldAdopt(")
        )
        assertTrue(
            "and records the outcome",
            trakt.contains("TrackerRefreshTrace.TRAKT")
        )
        assertTrue(
            "a refused refresh re-reads once before anything declares the grant dead",
            trakt.contains("One recovery re-read") || trakt.contains("One recovery re-read before anything declares")
        )
        val diagnostics = readSource("app/src/main/java/com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")
        assertTrue(
            "the paste carries the refresh lines",
            diagnostics.contains("TrackerRefreshTrace.line(context)")
        )
    }
}
