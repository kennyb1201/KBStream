package com.kennyb1201.kbstream.data.library

import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The queue carries PROGRESS as well as ratings (spec 2026-11-28).
 *
 * AniList and Kitsu progress writes used to be sent once and dropped on failure,
 * so a network blip at the moment an episode finished lost the write. They are
 * queued now, through the same store, backoff and attempt cap the rating leg
 * already uses - which makes two things load-bearing and worth pinning:
 *
 *  - a stored row written BEFORE the kind existed still decodes as the rating it
 *    was, or upgrading the app would silently lose whatever the queue held;
 *  - a progress entry and a rating entry for the SAME title are two different
 *    writes to the same tracker library row, so they must never coalesce into
 *    one another.
 */
class TasteRatingProgressQueueTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun rating(attempts: Int = 0) = TasteRatingQueueEntry(
        tracker = TasteRatingTracker.KITSU.name,
        keys = listOf("tt123"),
        title = "A Show",
        rating = 8,
        signal = "LIKE",
        attempts = attempts
    )

    private fun progress(episode: Int, attempts: Int = 0, key: String = "kitsu:42") =
        TasteRatingQueueEntry(
            tracker = TasteRatingTracker.KITSU.name,
            keys = listOf(key),
            title = "A Show",
            kind = TasteRatingQueueEntry.KIND_PROGRESS,
            progress = episode,
            totalEpisodes = 12,
            attempts = attempts
        )

    // ── F1: the kind, and what a stored row means ──────────────────────────

    @Test
    fun `an entry that names no kind is the rating it always was`() {
        val stored = """{"tracker":"KITSU","keys":["tt123"],"title":"A Show","rating":8}"""
        val entry = json.decodeFromString(TasteRatingQueueEntry.serializer(), stored)

        assertEquals(TasteRatingQueueEntry.KIND_RATING, entry.kind)
        assertFalse("a row written before the field existed is not progress", entry.isProgress)
        assertNull(entry.progress)
        assertNull(entry.totalEpisodes)
        assertEquals(8, entry.rating)
    }

    @Test
    fun `a progress entry round-trips with its count and total`() {
        val encoded = json.encodeToString(
            TasteRatingQueueEntry.serializer(),
            progress(6)
        )
        val decoded = json.decodeFromString(TasteRatingQueueEntry.serializer(), encoded)

        assertTrue("the kind survives the blob", decoded.isProgress)
        assertEquals(6, decoded.progress)
        assertEquals(12, decoded.totalEpisodes)
    }

    // ── F1: coalescing, and the line between the two kinds ────────────────

    @Test
    fun `a newer episode supersedes a queued older one`() {
        // E5 queued while offline, then E6 finishes (acceptance S5): ONE write
        // goes out, and it is E6.
        val pending = listOf(progress(5))
        val merged = TasteRatingQueueRules.coalesce(pending, progress(6))

        assertEquals(1, merged.size)
        assertEquals(6, merged.single().progress)
    }

    @Test
    fun `a progress entry never coalesces with a rating for the same title`() {
        val pending = listOf(rating())
        val merged = TasteRatingQueueRules.coalesce(pending, progress(6, key = "tt123"))

        assertEquals(
            "two different writes to the same tracker row - dropping either " +
                "would lose the viewer's work",
            2,
            merged.size
        )
        assertTrue(merged.any { it.isProgress })
        assertTrue(merged.any { !it.isProgress })
    }

    @Test
    fun `the attempt count still carries forward, so the cap stays reachable`() {
        val merged = TasteRatingQueueRules.coalesce(listOf(progress(5, attempts = 3)), progress(6))
        assertEquals(
            "a newer episode says nothing about the tracker accepting this title",
            3,
            merged.single().attempts
        )
    }

    @Test
    fun `a rating is still coalesced the way it always was`() {
        val pending = listOf(rating(attempts = 2))
        val merged = TasteRatingQueueRules.coalesce(pending, rating())

        assertEquals(1, merged.size)
        assertEquals(2, merged.single().attempts)
        assertFalse(merged.single().isProgress)
    }

    @Test
    fun `progress entries are per tracker`() {
        val kitsu = progress(6)
        val anilist = kitsu.copy(tracker = TasteRatingTracker.ANILIST.name)
        assertFalse(kitsu.sameTargetAs(anilist))
    }

    // ── F3/F4: the drain owns the send, the store owns the discard ─────────

    @Test
    fun `the drain dispatches by kind, and both legs map the same outcomes`() {
        val submission = source(SUBMISSION)

        assertTrue(
            "a progress entry must not go through the rating legs",
            submission.contains("if (entry.isProgress) {") &&
                submission.contains("drainProgress(app, tracker, entry, now)")
        )
        // Landed removes, unmatched drops with a cause, refused closes the leg,
        // a park spends nothing, silence spends an attempt - for both legs.
        listOf("drainProgressKitsu", "drainProgressAniList").forEach { leg ->
            val body = submission.substringAfter("private suspend fun $leg(")
                .substringBefore("\n    /**")
            assertTrue("$leg does not remove on success", body.contains("removeEntry(app, entry)"))
            assertTrue("$leg does not drop with a cause", body.contains("dropEntry("))
            assertTrue("$leg does not close the leg on auth", body.contains("closeLeg("))
            assertTrue("$leg does not spend an attempt", body.contains("markAttempt("))
            assertTrue(
                "$leg must not count a park as a failure",
                !body.contains("PAUSED -> TasteRatingQueue.markAttempt")
            )
        }
    }

    @Test
    fun `a disconnect discards progress with the ratings`() {
        val submission = source(SUBMISSION)
        val disconnect = submission.substringAfter("fun onTrackerDisconnected(")
            .substringBefore("\n    /**")

        assertTrue(
            "the same store call drops both kinds: clearTracker takes the " +
                "tracker, not a kind",
            disconnect.contains("TasteRatingQueue.clearTracker(app, tracker)") &&
                !disconnect.contains("KIND_PROGRESS")
        )
    }

    // ── F2: the player-facing write enqueues instead of sending ────────────

    @Test
    fun `both anime writes enqueue and no longer dedup in memory`() {
        for (path in listOf(ANILIST_WRITES, KITSU_WRITES)) {
            val writes = source(path)
            assertTrue("$path does not queue", writes.contains("submitProgress("))
            assertTrue("$path does not name its tracker", writes.contains("TasteRatingTracker."))
            assertFalse(
                "$path still sends progress itself",
                writes.contains("pushProgress(")
            )
            assertFalse(
                "$path still keeps the per-process dedup set - the queue's " +
                    "coalescing owns once-per-episode",
                writes.contains("written.add(") || writes.contains("written.remove(")
            )
        }
    }

    @Test
    fun `the players still reach the one write path`() {
        // Unchanged call sites: this spec is the retry's ownership, not the fan-out.
        for (player in listOf("NativePlayerActivity", "MpvPlayerActivity", "ExternalPlayerActivity")) {
            val text = source("$PLAYER/$player.kt")
            assertTrue(
                "$player must keep calling the wrappers",
                text.contains("KitsuWrites.markEpisodeWatched(") &&
                    text.contains("AniListWrites.markEpisodeWatched(")
            )
        }
    }

    private fun source(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, path)
                    if (file.isFile) return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private companion object {
        const val SUBMISSION = "com/kennyb1201/kbstream/data/library/TasteRatingSubmission.kt"
        const val ANILIST_WRITES = "com/kennyb1201/kbstream/data/anime/AniListWrites.kt"
        const val KITSU_WRITES = "com/kennyb1201/kbstream/data/kitsu/KitsuWrites.kt"
        const val PLAYER = "com/kennyb1201/kbstream/ui/player"
    }
}
