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
    fun `mark queued then unmark before drain leaves only the unmark`() {
        val mark = progress(5, key = "anilist:1")
        val unmark = progress(0, key = "anilist:1").copy(
            explicitUnmark = true,
            enqueuedAt = 2_000L
        )
        val merged = TasteRatingQueueRules.coalesce(listOf(mark), unmark)
        assertEquals(1, merged.size)
        assertTrue("the unmark is the one write that remains", merged.single().explicitUnmark)
        assertEquals(0, merged.single().progress)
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

    // ── MAL: the third anime leg (spec 2026-11-29, F1-F4) ──────────────────

    @Test
    fun `MAL is the last tracker, so every stored row still names its own`() {
        val queue = source(QUEUE)
        val anilist = queue.indexOf("ANILIST(\"AniList\")")
        val mal = queue.indexOf("MAL(\"MAL\")")
        assertTrue("the MAL value is missing", mal > 0)
        assertTrue(
            "a stored queue names its tracker by name, so the new value goes last",
            anilist in 0 until mal
        )
    }

    @Test
    fun `the queue dispatches MAL as a rating leg and as a progress leg`() {
        val submission = source(SUBMISSION)
        assertTrue(
            "the rating when must route MAL, or its ratings are never sent",
            submission.contains("TasteRatingTracker.MAL -> drainMal(app, entry, now)")
        )
        assertTrue(
            "and the progress walk must route it too, or every queued episode is " +
                "dropped as a tracker with no progress leg",
            submission.contains("TasteRatingTracker.MAL -> drainProgressMal(app, entry, now)")
        )
        assertTrue(
            "the leg is enabled like the others, not gated shut",
            submission.contains("TasteRatingTracker.MAL -> MAL_RATINGS_ENABLED")
        )
        assertTrue(
            "and it answers PAUSED for the client's own park, like Kitsu and AniList",
            submission.contains("TasteRatingTracker.MAL -> 0L")
        )
        assertTrue(
            "its grant is the stored token, so a refresh re-opens a closed leg",
            submission.contains("TasteRatingTracker.MAL -> MalAuth.accessTokenSnapshot(app)")
        )
    }

    @Test
    fun `the three players fan MAL out beside Kitsu and AniList`() {
        for (player in listOf("NativePlayerActivity", "MpvPlayerActivity", "ExternalPlayerActivity")) {
            val text = source("$PLAYER/$player.kt")
            assertTrue(
                "$player must call scrobbleMal",
                text.contains("scrobbleMal()")
            )
            assertTrue(
                "$player's scrobbleMal must reach the one MAL write path",
                text.contains("MalWrites.markEpisodeWatched(")
            )
            assertTrue(
                "$player must keep the other two anime legs beside it",
                text.contains("KitsuWrites.markEpisodeWatched(") &&
                    text.contains("AniListWrites.markEpisodeWatched(")
            )
        }
    }

    @Test
    fun `MalWrites enqueues progress and never sends it`() {
        val writes = source(MAL_WRITES)
        assertTrue(
            "the progress write must go through the queue",
            writes.contains("submitProgress(") &&
                writes.contains("tracker = TasteRatingTracker.MAL")
        )
        // Scoped to the progress entry point: `setStatus`/`removeFromList` are
        // deliberate client wrappers (spec F1), and they are the only callers of
        // the client in this file.
        val progress = writes.substringAfter("suspend fun markEpisodeWatched(")
            .substringBefore("\n    /**")
        assertFalse(
            "a completed episode must not cost a network round trip",
            progress.contains("updateListStatus(") || progress.contains("pushProgress(")
        )
        assertTrue(
            "no session and no id are both silent: the id comes from the hub",
            writes.contains("identityFor(showTitle, season)") &&
                writes.contains("identity.malId") &&
                writes.contains("if (!connected(context)) return")
        )
        assertTrue(
            "the profile guard is the one the other legs use",
            writes.contains("sessionStillActive")
        )
        assertFalse(
            "ratings reach MAL through the queue only - no dead rate() wrapper",
            writes.contains("suspend fun rate(")
        )
    }

    @Test
    fun `the MAL leg maps the client's answer to the queue's vocabulary`() {
        val rating = source(MAL_RATING_WRITES)
        assertTrue("a written row landed", rating.contains("is MalWriteResult.Written -> MalRatingOutcome.LANDED"))
        assertTrue("a refused grant closes the leg", rating.contains("401 -> MalRatingOutcome.AUTH"))
        assertTrue("a park spends no attempt", rating.contains("429 -> MalRatingOutcome.PAUSED"))
        assertTrue(
            "a lost id drops the entry with a cause",
            rating.contains("is MalWriteResult.Skipped -> MalRatingOutcome.NO_IDS")
        )
        assertTrue(
            "clearing a rating is MAL's own score=0, not a DELETE of the entry",
            rating.contains("mapOf(\"score\" to \"0\")")
        )
        assertTrue(
            "progress sends the authoritative count and the status it implies",
            rating.contains("\"num_watched_episodes\" to target.toString()") &&
                rating.contains("MalWriteRules.progressStatus(target, totalEpisodes)") &&
                rating.contains("AnimeSeasonRules.maxProgress(last, progress)")
        )
        assertTrue(
            "and reaching the total is what completes the title",
            source(MAL_WRITE_RULES).contains("if (progress >= total) \"completed\" else \"watching\"")
        )
    }

    @Test
    fun `a MAL session adopted from the account drains the pending queue`() {
        assertTrue(
            "an adopted auth row names its tracker, or the TV never drains it",
            source(SYNC_PREFS).contains("PrefsPayloadBuilder.KEY_MAL_AUTH -> TasteRatingTracker.MAL")
        )
        assertTrue(
            "the connect hook re-opens the leg",
            source(MAIN_ACTIVITY).contains("TasteRatingTracker.MAL")
        )
        val dialog = source(MAL_CONNECT_DIALOG)
        assertTrue(
            "and a disconnect drops MAL's pending writes, not the other legs'",
            dialog.contains("TasteRatingSubmission.onTrackerDisconnected(") &&
                dialog.contains("TasteRatingTracker.MAL")
        )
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
        const val QUEUE = "com/kennyb1201/kbstream/data/library/TasteRatingQueue.kt"
        const val ANILIST_WRITES = "com/kennyb1201/kbstream/data/anime/AniListWrites.kt"
        const val KITSU_WRITES = "com/kennyb1201/kbstream/data/kitsu/KitsuWrites.kt"
        const val MAL_WRITES = "com/kennyb1201/kbstream/data/mal/MalWrites.kt"
        const val MAL_WRITE_RULES = "com/kennyb1201/kbstream/data/mal/MalWriteRules.kt"
        const val MAL_RATING_WRITES = "com/kennyb1201/kbstream/data/mal/MalRatingWrites.kt"
        const val MAL_CONNECT_DIALOG = "com/kennyb1201/kbstream/ui/settings/MalConnectDialog.kt"
        const val SYNC_PREFS = "com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt"
        const val MAIN_ACTIVITY = "com/kennyb1201/kbstream/MainActivity.kt"
        const val PLAYER = "com/kennyb1201/kbstream/ui/player"
    }
}
