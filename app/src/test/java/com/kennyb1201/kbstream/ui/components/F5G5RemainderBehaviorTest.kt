package com.kennyb1201.kbstream.ui.components

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.reporting.Redaction
import com.kennyb1201.kbstream.ui.streams.SourceRowMenuRecord
import com.kennyb1201.kbstream.ui.streams.SourceRowMenuRules
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class F5G5RemainderBehaviorTest {

    @Test
    fun `shown label removes URL including suffix and keeps surrounding punctuation`() {
        assertEquals(
            "1080p stream",
            Redaction.label("1080p https://cdn.example/live/user/secret.m3u8?token=abc stream")
        )
        assertEquals(
            "see ().",
            Redaction.label("see (https://cdn.example/live/u/p.m3u8?token=secret).")
        )
        assertEquals(
            "URL-only label with trailing punctuation is empty",
            "",
            Redaction.label("https://cdn.example/live/u/p.m3u8?token=secret.")
        )
        assertEquals("", Redaction.label("https://cdn.example/file"))
        assertEquals(
            "Source: .",
            Redaction.label("Source: https://cdn.example/live/u/p.m3u8?token=secret.")
        )
        val cleaned = Redaction.label(
            "1080p www.addon.example/stream/user/pass?api_key=secret, ready"
        )
        assertFalse(cleaned, cleaned.contains("www."))
        assertFalse(cleaned, cleaned.contains("addon.example"))
        assertFalse(cleaned, cleaned.contains("secret"))
        assertTrue(cleaned, cleaned.startsWith("1080p"))
        assertTrue(cleaned, cleaned.endsWith("ready"))
    }

    @Test
    fun `source row shown label heading and addon never paint URLs for any profile`() {
        val stream = Stream(
            name = "1080p https://cdn.example/live/user/pass/1.ts?token=secret",
            title = "1080p Addon https://cdn.example/file.mkv",
            description = "Description https://cdn.example/desc",
            url = "https://cdn.example/file"
        )
        val adult = SourceRowMenuRules.recordOf(
            stream = stream,
            addonLabel = "Provider https://addon.example/a?api_key=secret,",
            isLiveChannel = true,
            kidsProfile = false
        )
        listOf(adult.label, adult.heading, adult.addonLabel.orEmpty()).forEach { shown ->
            assertFalse(shown, shown.contains("http"))
            assertFalse(shown, shown.contains("cdn.example"))
            assertFalse(shown, shown.contains("addon.example"))
            assertFalse(shown, shown.contains("secret"))
        }
        assertTrue(adult.label, adult.label.contains("1080p"))
        assertEquals(adult.label, SourceRowMenuRules.shownLabel(adult))
        assertEquals(adult.heading, SourceRowMenuRules.shownHeading(adult))

        val rawAdult = SourceRowMenuRecord(
            rowKey = "row",
            stream = stream,
            addonLabel = "Addon https://cdn.example/a?token=secret",
            heading = "Heading https://cdn.example/b?token=secret",
            label = "Label https://cdn.example/c?token=secret",
            isLiveChannel = false,
            kidsProfile = false,
            wrongEpisode = false,
            knownBad = false
        )
        assertEquals("Label", SourceRowMenuRules.shownLabel(rawAdult))
        assertEquals("Heading", SourceRowMenuRules.shownHeading(rawAdult))

        val kids = SourceRowMenuRules.recordOf(
            stream = stream,
            addonLabel = "Blocked https://addon.example/a?api_key=secret",
            isLiveChannel = true,
            kidsProfile = true
        )
        assertEquals("", kids.label)
        assertEquals("", kids.heading)
        assertNull(kids.addonLabel)
        assertEquals("", SourceRowMenuRules.shownLabel(kids))
        assertEquals("", SourceRowMenuRules.shownHeading(kids))

        // A URL-only heading with trailing punctuation must not survive as a
        // lone dot; the sanitized label is the fallback on both profiles.
        val urlOnlyHeading = SourceRowMenuRecord(
            rowKey = "row",
            stream = stream,
            addonLabel = null,
            heading = "https://cdn.example/file.",
            label = "Paw Patrol 1080p",
            isLiveChannel = false,
            kidsProfile = false,
            wrongEpisode = false,
            knownBad = false
        )
        assertEquals("Paw Patrol 1080p", SourceRowMenuRules.shownHeading(urlOnlyHeading))
        assertEquals(
            "Paw Patrol 1080p",
            SourceRowMenuRules.shownHeading(urlOnlyHeading.copy(kidsProfile = true))
        )
        assertEquals("", SourceRowMenuRules.shownLabel(urlOnlyHeading.copy(label = "https://cdn.example/file.")))
        assertEquals(
            "blocked kids heading falls back to the safe label",
            "Paw Patrol 1080p",
            SourceRowMenuRules.shownHeading(
                urlOnlyHeading.copy(kidsProfile = true, heading = "Blocked https://cdn.example/file")
            )
        )
    }

    @Test
    fun `landscape disk keys carry concrete language partitions and the production tag`() {
        assertEquals(
            "landscape_art_v6:fr:movie:tt0111161",
            landscapeArtDiskKey("movie:tt0111161", "fr")
        )
        assertEquals(
            "landscape_art_v6:fr_fr:movie:tt0111161",
            landscapeArtDiskKey("movie:tt0111161", "fr-FR")
        )
        assertEquals(
            "landscape_art_v6:en_strict:top10:tv:5",
            landscapeArtMemoKey("tv:5", "en_strict", tmdbOnly = true)
        )
        assertNotEquals(
            "Auto en and explicit English must not share artwork rows",
            landscapeArtDiskKey("movie:tt0111161", "en"),
            landscapeArtDiskKey("movie:tt0111161", "en_strict")
        )
        assertNotEquals(
            "different languages must not share artwork rows",
            landscapeArtDiskKey("movie:tt0111161", "fr"),
            landscapeArtDiskKey("movie:tt0111161", "de")
        )
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.FRANCE)
            // Concrete production default under a French device locale: the
            // cache row is keyed by the resolved tag, not a tautology.
            assertEquals(
                "landscape_art_v6:fr_fr:movie:tt0111161",
                landscapeArtDiskKey("movie:tt0111161")
            )
            assertEquals(
                landscapeArtDiskKey("movie:tt0111161"),
                landscapeArtMemoKey("movie:tt0111161")
            )
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun `shared decoder queue diagnostics count each queued request once across re-waits`() = runBlocking {
        val arbiter = DecoderArbiter(totalSlots = 2, reservedHeroSlots = 1)
        arbiter.resetForTest()
        val releaseHolder = CompletableDeferred<Unit>()
        val holderStarted = CompletableDeferred<Unit>()
        val holder = launch(start = CoroutineStart.UNDISPATCHED) {
            arbiter.withSlot("holder", DecodePriority.RAIL) {
                holderStarted.complete(Unit)
                releaseHolder.await()
            }
        }
        holderStarted.await()

        val releaseA = CompletableDeferred<Unit>()
        val aStarted = CompletableDeferred<Unit>()
        val bStarted = CompletableDeferred<Unit>()
        val a = launch(start = CoroutineStart.UNDISPATCHED) {
            arbiter.withSlot("a", DecodePriority.VISIBLE) {
                aStarted.complete(Unit)
                releaseA.await()
            }
        }
        val b = launch(start = CoroutineStart.UNDISPATCHED) {
            arbiter.withSlot("b", DecodePriority.VISIBLE) {
                bStarted.complete(Unit)
            }
        }
        assertFalse(aStarted.isCompleted)
        assertFalse(bStarted.isCompleted)
        assertEquals(2, arbiter.waitingCountForTest())
        assertTrue(arbiter.line().contains("queue=2 queueMax=2"))

        // The hero takes the reserved slot and its release wakes both lower
        // waiters. They cannot take the still-held lower slot and re-wait.
        val hero = launch(start = CoroutineStart.UNDISPATCHED) {
            arbiter.withSlot("hero", DecodePriority.HERO) { }
        }
        hero.join()
        repeat(10) { yield() }
        assertEquals(1, arbiter.activeCountForTest())
        assertEquals(2, arbiter.waitingCountForTest())
        assertTrue(
            "re-waiting must not count the same request again: ${arbiter.line()}",
            arbiter.line().contains("queue=2")
        )

        releaseHolder.complete(Unit)
        holder.join()
        aStarted.await()
        assertEquals(1, arbiter.activeCountForTest())
        assertEquals(1, arbiter.waitingCountForTest())
        assertTrue(
            "A woke and acquired, B still waits once: ${arbiter.line()}",
            arbiter.line().contains("queue=2 queueMax=2")
        )

        releaseA.complete(Unit)
        a.join()
        b.join()
        assertTrue(bStarted.isCompleted)
        val line = arbiter.line()
        assertTrue(line, line.contains("queue=2 queueMax=2"))
        assertEquals(0, arbiter.waitingCountForTest())
        assertEquals(0, arbiter.activeCountForTest())
    }
}
