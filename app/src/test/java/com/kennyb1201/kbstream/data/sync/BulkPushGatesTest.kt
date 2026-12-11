package com.kennyb1201.kbstream.data.sync

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F2 (release blocker spec 2026-12-11): the bulk-push blobs carry a last-edit
 * stamp and do not publish when this device has nothing to say.
 *
 * The field report is "a new TV signed in and my My List emptied": the bulk push
 * built those blobs with `updatedAt = now` and skipped every gate, so a device
 * with an empty library outranked the account's real one. The rule is pure; the
 * wiring is pinned at the source because it needs Android to run.
 */
class BulkPushGatesTest {

    private fun readSource(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    // ── the pure rule ────────────────────────────────────────────────

    @Test
    fun `a device that never edited publishes nothing`() {
        assertFalse(SyncEditStampRules.shouldPublish(StampState()))
        assertEquals(
            "and the stamp it would have used is 0, never build time",
            0L,
            SyncEditStampRules.stampFor(StampState())
        )
    }

    @Test
    fun `adopting the account copy is not an edit`() {
        val state = SyncEditStampRules.afterAdopt(StampState(), 5_000L)
        assertFalse(
            "a fresh install that pulled the library has no edit to publish",
            SyncEditStampRules.shouldPublish(state)
        )
        assertEquals(5_000L, state.floorMs)
    }

    @Test
    fun `an edit publishes with its own stamp`() {
        val state = SyncEditStampRules.afterEdit(StampState(adoptedMs = 5_000L), 9_000L)
        assertTrue(SyncEditStampRules.shouldPublish(state))
        assertEquals(9_000L, SyncEditStampRules.stampFor(state))
    }

    @Test
    fun `an older blob is rejected, an equal one keeps local, a newer one wins`() {
        val state = StampState(editMs = 9_000L, adoptedMs = 5_000L)
        assertFalse(SyncEditStampRules.shouldAdopt(state, 4_000L))
        assertFalse("equal keeps local", SyncEditStampRules.shouldAdopt(state, 9_000L))
        assertFalse("a legacy blob is the oldest claim", SyncEditStampRules.shouldAdopt(state, null))
        assertTrue(SyncEditStampRules.shouldAdopt(state, 9_001L))
    }

    @Test
    fun `adopting never moves the edit stamp`() {
        val state = SyncEditStampRules.afterAdopt(StampState(editMs = 3_000L), 7_000L)
        assertEquals(3_000L, state.editMs)
        assertEquals(7_000L, state.floorMs)
    }

    // ── the wiring ───────────────────────────────────────────────────

    @Test
    fun `the four blobs are stamped with the local edit`() {
        val source = readSource("app/src/main/java/com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt")
        listOf(
            "buildLibrary" to "LIBRARY",
            "buildLibraryLists" to "LIBRARY_LISTS",
            "buildDismissals" to "DISMISSALS",
            "buildBadgePack" to "BADGE_PACK"
        ).forEach { (builder, blob) ->
            val start = source.indexOf("fun $builder(")
            assertTrue("$builder not found", start >= 0)
            val stop = source.indexOf("\n    }", start).let { if (it < 0) source.length else it }
            val body = source.substring(start, stop)
            assertTrue(
                "$builder must carry SyncEditStamps.publishStamp($blob)",
                body.contains("SyncEditStamps.publishStamp(context, SyncEditStamps.$blob)")
            )
        }
    }

    @Test
    fun `the bulk push skips a blob this device never edited`() {
        val source = readSource("app/src/main/java/com/kennyb1201/kbstream/data/sync/SupabaseSync.kt")
        listOf("LIBRARY", "DISMISSALS", "BADGE_PACK", "LIBRARY_LISTS").forEach { blob ->
            assertTrue(
                "the push path must gate $blob on a local edit",
                source.contains("!SyncEditStamps.shouldPublish(context, SyncEditStamps.$blob)")
            )
        }
    }

    @Test
    fun `every local mutation marks the blob it writes`() {
        val library = readSource(
            "app/src/main/java/com/kennyb1201/kbstream/data/library/LibraryModels.kt"
        )
        assertTrue(
            "a My List write marks the library blob",
            library.contains("SyncEditStamps.LIBRARY")
        )
        assertTrue(
            "a personal-list write marks the lists blob",
            library.contains("SyncEditStamps.LIBRARY_LISTS")
        )
        val badges = readSource("app/src/main/java/com/kennyb1201/kbstream/data/badges/StreamBadges.kt")
        assertEquals(
            "both the import and the removal mark the badge pack",
            2,
            Regex("SyncEditStamps\\.BADGE_PACK").findAll(badges).count()
        )
        val home = readSource("app/src/main/java/com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
        assertTrue(
            "persisting a dismissal marks the dismissals blob",
            home.contains("SyncEditStamps.DISMISSALS")
        )
    }
}
