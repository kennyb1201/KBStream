package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.addon.StreamBehaviorHints
import com.kennyb1201.kbstream.data.badges.StreamBadge
import com.kennyb1201.kbstream.data.debrid.TorBoxCachedBadges
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The overlay catch-up's wiring (spec 2026-12-11, overlay badges, F2).
 *
 * Runs the helper with an unconfined scope and an injected clock, so the facts
 * are the helper's own: the result is applied once, a superseded one is not,
 * a row that already carries pack chips is left alone, and nothing is cleared
 * when the pack answers empty.
 */
class PlayerBadgeCatchUpTest {

    private val fourK = StreamBadge(name = "4K", imageURL = "https://packs/4k.png")
    private val cached = StreamBadge(name = TorBoxCachedBadges.BADGE_NAME, proven = true)

    private fun stream(url: String = "https://cdn.example/a.mp4", badges: List<StreamBadge> = emptyList()) =
        Stream(name = "Provider 1080p", url = url, badges = badges)

    private class Recorder {
        val applied = mutableListOf<List<StreamBadge>>()
        val notes = mutableListOf<String>()
        var clock = 0L
        fun now(): Long = clock
        fun apply(badges: List<StreamBadge>) {
            applied += badges
        }
    }

    private fun catchUp(
        recorder: Recorder,
        currentUrl: () -> String?,
        resolve: suspend (Stream) -> List<StreamBadge>
    ): PlayerBadgeCatchUp = PlayerBadgeCatchUp(
        scope = CoroutineScope(Dispatchers.Unconfined),
        resolve = resolve,
        currentUrl = currentUrl,
        note = { recorder.notes += it },
        now = recorder::now
    )

    @Test
    fun `a resolved row is applied and traced`() {
        val recorder = Recorder()
        recorder.clock = 10L
        val catchUp = catchUp(recorder, currentUrl = { "https://cdn.example/a.mp4" }) { _ ->
            recorder.clock = 17L
            listOf(fourK, cached)
        }

        catchUp.sourceChanged(stream(badges = listOf(cached)), recorder::apply)

        assertEquals(listOf(listOf(fourK, cached)), recorder.applied)
        assertEquals(
            listOf("overlay.badges resolved=2 ms=7 keptCached=true"),
            recorder.notes
        )
    }

    @Test
    fun `a result for a source the viewer left does not paint`() {
        val recorder = Recorder()
        var currentUrl = "https://cdn.example/a.mp4"
        val catchUp = catchUp(recorder, currentUrl = { currentUrl }) { _ ->
            // The viewer switches while this resolve is in flight.
            currentUrl = "https://cdn.example/b.mp4"
            listOf(fourK)
        }

        catchUp.sourceChanged(stream(badges = listOf(cached)), recorder::apply)

        assertEquals(emptyList<List<StreamBadge>>(), recorder.applied)
        assertTrue(recorder.notes.single().contains("reason=superseded"))
    }

    @Test
    fun `a late result for the previous generation does not paint`() {
        val recorder = Recorder()
        val gate = CompletableDeferred<List<StreamBadge>>()
        var calls = 0
        val catchUp = catchUp(recorder, currentUrl = { "https://cdn.example/a.mp4" }) { _ ->
            calls++
            if (calls == 1) gate.await() else listOf(fourK)
        }

        catchUp.sourceChanged(stream(badges = listOf(cached)), recorder::apply)
        // A second adoption bumps the generation while the first is in flight.
        catchUp.sourceChanged(stream(url = "https://cdn.example/a.mp4", badges = listOf(cached)), recorder::apply)
        gate.complete(listOf(StreamBadge(name = "stale")))

        assertEquals("only the newest adoption may paint", listOf(listOf(fourK)), recorder.applied)
    }

    @Test
    fun `a row that already carries pack chips skips the resolve`() {
        val recorder = Recorder()
        var resolved = 0
        val catchUp = catchUp(recorder, currentUrl = { "https://cdn.example/a.mp4" }) { _ ->
            resolved++
            listOf(fourK)
        }

        catchUp.sourceChanged(stream(badges = listOf(fourK, cached)), recorder::apply)

        assertEquals(0, resolved)
        assertEquals(emptyList<List<StreamBadge>>(), recorder.applied)
        assertTrue(recorder.notes.single().contains("reason=incoming"))
    }

    @Test
    fun `an empty resolve leaves the row as it is`() {
        val recorder = Recorder()
        recorder.clock = 5L
        val catchUp = catchUp(recorder, currentUrl = { "https://cdn.example/a.mp4" }) { _ ->
            recorder.clock = 9L
            emptyList()
        }

        catchUp.sourceChanged(stream(badges = listOf(cached)), recorder::apply)

        assertEquals("the Cached chip must never be cleared", emptyList<List<StreamBadge>>(), recorder.applied)
        assertEquals(
            listOf("overlay.badges resolved=0 ms=4 keptCached=true"),
            recorder.notes
        )
    }

    @Test
    fun `a Cached-only hash row runs the catch-up instead of bailing on its missing link`() {
        // The TorBox Instant shape (spec 2026-12-14, F2): an infohash, no link,
        // and one Cached chip. The catch-up returned here without a trace line,
        // so the overlay kept a lone Cached chip whatever the pack could match.
        val recorder = Recorder()
        recorder.clock = 3L
        var resolved: Stream? = null
        val catchUp = catchUp(recorder, currentUrl = { "" }) { stream ->
            resolved = stream
            recorder.clock = 6L
            listOf(fourK, cached)
        }
        val hashRow = Stream(
            name = "AIOStreams Instant",
            infoHash = "abc123def456",
            behaviorHints = StreamBehaviorHints(filename = "Some.Show.S01E01.2160p.mkv"),
            badges = listOf(cached)
        )

        catchUp.sourceChanged(hashRow, recorder::apply)

        assertEquals("a hash row is the row this catch-up exists for", hashRow, resolved)
        assertEquals(listOf(listOf(fourK, cached)), recorder.applied)
        assertEquals(
            listOf("overlay.badges resolved=2 ms=3 keptCached=true"),
            recorder.notes
        )
    }

    @Test
    fun `a hash row's result does not paint after the viewer moves on`() {
        val recorder = Recorder()
        val gate = CompletableDeferred<List<StreamBadge>>()
        val catchUp = catchUp(recorder, currentUrl = { "https://cdn.example/a.mp4" }) { row ->
            // The hash row is the one held in flight: it has no URL of its own,
            // so the generation is the only fence that can stop it.
            if (row.infoHash != null) gate.await() else listOf(fourK)
        }
        val hashRow = Stream(name = "Instant", infoHash = "abc", badges = listOf(cached))

        catchUp.sourceChanged(hashRow, recorder::apply)
        catchUp.sourceChanged(stream(badges = listOf(cached)), recorder::apply)
        gate.complete(listOf(StreamBadge(name = "stale")))

        assertEquals(
            "only the newest adoption may paint",
            listOf(listOf(fourK)),
            recorder.applied
        )
        assertTrue(recorder.notes.any { it.contains("reason=superseded") })
    }

    @Test
    fun `a throwing resolve is silent and changes nothing`() {
        val recorder = Recorder()
        val catchUp = catchUp(recorder, currentUrl = { "https://cdn.example/a.mp4" }) { _ ->
            error("pack unreadable")
        }

        catchUp.sourceChanged(stream(badges = listOf(cached)), recorder::apply)

        assertEquals(emptyList<List<StreamBadge>>(), recorder.applied)
        assertEquals("overlay.badges resolved=0 ms=0 keptCached=true", recorder.notes.single())
    }
}
