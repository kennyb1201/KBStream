package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Round 2 of "autoplay is still only picking http links" (spec 2026-12-11).
 *
 * Round 1 gated the 1.5 s fast-good window and the report still came back: the
 * collection loop has two clocks, and the viewer's own Auto-play Wait - opened
 * by the first STRONG row of any class - closed on an HTTP row while AIOStreams
 * was outstanding. These tests pin the extension, the class evidence, the one
 * identity rule and the two reorders that could cross the debrid tier.
 */
class AutoplayDebridRound2Test {

    private fun httpRow(url: String = "https://hoster.example/film.mkv", title: String = "1080p") =
        Stream(url = url, title = title, name = "HDHub")

    private fun hashRow(hash: String = "abc123", title: String = "1080p") =
        Stream(infoHash = hash, title = title, name = "AIOStreams")

    // ── F1: the wait clock may not shut the debrid add-on out ──────────────

    @Test
    fun `the wait is held open only while a debrid add-on is out and no debrid head is in hand`() {
        assertTrue(
            "an outstanding debrid add-on with only an HTTP row in hand is worth waiting for",
            AutoplayDebridWait.holdOpen(debridOutstanding = 1, hasDebridHead = false)
        )
        assertFalse(
            "a debrid head in hand is what the press was waiting for",
            AutoplayDebridWait.holdOpen(debridOutstanding = 1, hasDebridHead = true)
        )
        assertFalse(
            "no debrid add-on installed: the wait setting is untouched",
            AutoplayDebridWait.holdOpen(debridOutstanding = 0, hasDebridHead = false)
        )
    }

    @Test
    fun `a short wait is extended to the press plus one add-on timeout`() {
        val press = 1_000L
        val opened = 2_000L
        assertEquals(
            "wait=4s at 1s: the clock may not close before press+15s",
            press + AutoplayDebridWait.DEBRID_WAIT_MS,
            AutoplayDebridWait.graceCloseAtMs(
                graceOpenedAtMs = opened,
                waitMs = 4_000L,
                pressStartedAtMs = press,
                hold = true
            )
        )
    }

    @Test
    fun `a long wait is never shortened by the extension`() {
        val press = 1_000L
        assertEquals(
            "wait=20s already runs past press+15s, so it keeps its own 20s",
            2_000L + 20_000L,
            AutoplayDebridWait.graceCloseAtMs(
                graceOpenedAtMs = 2_000L,
                waitMs = 20_000L,
                pressStartedAtMs = press,
                hold = true
            )
        )
        assertEquals(
            "and without the hold the setting is exactly the setting",
            2_000L + 4_000L,
            AutoplayDebridWait.graceCloseAtMs(
                graceOpenedAtMs = 2_000L,
                waitMs = 4_000L,
                pressStartedAtMs = press,
                hold = false
            )
        )
    }

    @Test
    fun `a close the extension reached is named for it`() {
        assertEquals(
            "a debrid timeout must not read as the viewer's own limit",
            AutoplayDebridWait.CLOSE_DEBRID,
            AutoplayDebridWait.closeReason(AutoplayDebridWait.CLOCK_WAIT, heldOpen = true)
        )
        assertEquals(
            AutoplayDebridWait.CLOSE_WAIT,
            AutoplayDebridWait.closeReason(AutoplayDebridWait.CLOCK_WAIT, heldOpen = false)
        )
        assertEquals(
            AutoplayDebridWait.CLOSE_FAST,
            AutoplayDebridWait.closeReason(AutoplayDebridWait.CLOCK_FAST, heldOpen = false)
        )
        assertEquals(
            "and a fast close that overlaps a held-open extension is still fast",
            AutoplayDebridWait.CLOSE_FAST,
            AutoplayDebridWait.closeReason(AutoplayDebridWait.CLOCK_FAST, heldOpen = true)
        )
    }

    @Test
    fun `the clock is the deadline that actually reached zero`() {
        // Spec 2026-12-11, F1: read AFTER the wait, from the remainders as they
        // stand. A press with 1.5 s of fast window and 5 s of wait left, whose
        // wait timed out at 1.5 s, is a fast-good close.
        assertEquals(
            AutoplayDebridWait.CLOCK_FAST,
            AutoplayDebridWait.closeClock(fastLeftMs = 0L, graceLeftMs = 3_500L)
        )
        assertEquals(
            AutoplayDebridWait.CLOCK_WAIT,
            AutoplayDebridWait.closeClock(fastLeftMs = 3_500L, graceLeftMs = 0L)
        )
        assertEquals(
            "a fast window that is exactly as late is the shorter one",
            AutoplayDebridWait.CLOCK_FAST,
            AutoplayDebridWait.closeClock(fastLeftMs = 0L, graceLeftMs = 0L)
        )
        assertEquals(
            "no fast window ever opened",
            AutoplayDebridWait.CLOCK_WAIT,
            AutoplayDebridWait.closeClock(fastLeftMs = null, graceLeftMs = 0L)
        )
        assertEquals(
            "no wait window: a fast close",
            AutoplayDebridWait.CLOCK_FAST,
            AutoplayDebridWait.closeClock(fastLeftMs = 0L, graceLeftMs = null)
        )
    }

    @Test
    fun `the reported impossible combination is now readable`() {
        // The 6880 paste: `reason=wait-expired waited=4147ms waitSetting=10`
        // beside `debridOutstanding=1`. With the clocks read after the wait it
        // is a fast-good close, and the debrid add-on still being out is legal
        // under round 2's own rule (a cached hash head is a debrid head).
        val clock = AutoplayDebridWait.closeClock(fastLeftMs = 0L, graceLeftMs = 9_800L)
        assertEquals(AutoplayDebridWait.CLOCK_FAST, clock)
        assertEquals(
            AutoplayDebridWait.CLOSE_FAST,
            AutoplayDebridWait.closeReason(clock, heldOpen = false)
        )
    }

    @Test
    fun `the debrid answers collapse to one word`() {
        assertEquals(
            AutoplayDebridWait.ANSWER_ROWS,
            AutoplayDebridWait.answeredWord(listOf(AutoplayDebridWait.ANSWER_ROWS))
        )
        assertEquals(
            "a timeout is its own answer: the collection closed while it was out",
            AutoplayDebridWait.ANSWER_TIMEOUT,
            AutoplayDebridWait.answeredWord(listOf(AutoplayDebridWait.ANSWER_TIMEOUT))
        )
        assertEquals(
            AutoplayDebridWait.ANSWER_MIXED,
            AutoplayDebridWait.answeredWord(
                listOf(AutoplayDebridWait.ANSWER_ROWS, AutoplayDebridWait.ANSWER_TIMEOUT)
            )
        )
        assertEquals(
            AutoplayDebridWait.ANSWER_NONE,
            AutoplayDebridWait.answeredWord(emptyList())
        )
    }

    // ── F6: a completion tag alone cannot open the fast window ─────────────

    @Test
    fun `a tagged HTTP row from a non-debrid add-on is not a debrid fast head`() {
        val tagged = Stream(
            url = "https://hoster.example/film.mkv",
            title = "1080p [TB+]",
            name = "HDHub"
        )
        assertEquals(
            "the tag is evidence about the file, not about who serves it",
            AutoPlayQuality.CLASS_HTTP,
            AutoPlayQuality.fastClass(
                stream = tagged,
                addonOf = { "HDHub" },
                debridAddons = DebridAddons.normalizedIds(),
                cachedHashes = emptySet()
            )
        )
    }

    @Test
    fun `a debrid host or a verified manifest URL is a debrid fast head`() {
        val host = Stream(url = "https://real-debrid.example/file", title = "1080p", name = "Torrentio")
        assertEquals(
            AutoPlayQuality.CLASS_DEBRID,
            AutoPlayQuality.fastClass(
                stream = host,
                addonOf = { "Torrentio" },
                debridAddons = DebridAddons.normalizedIds(),
                cachedHashes = emptySet()
            )
        )
        val manifest = "https://aiostreams.elfhosted.com/manifest.json"
        val backed = Stream(url = "https://cdn.example/file", title = "1080p", name = "Decorated")
        assertEquals(
            "a verified URL identity earns debrid class",
            AutoPlayQuality.CLASS_DEBRID,
            AutoPlayQuality.fastClass(
                stream = backed,
                addonOf = { manifest },
                debridAddons = DebridAddons.normalizedIds(),
                cachedHashes = emptySet()
            )
        )
        val spoof = Stream(url = "https://cdn.example/file", title = "1080p", name = "AIOStreamsInstant")
        assertEquals(
            "a display name alone never holds the autoplay window",
            AutoPlayQuality.CLASS_HTTP,
            AutoPlayQuality.fastClass(
                stream = spoof,
                addonOf = { "AIOStreamsInstant" },
                debridAddons = DebridAddons.normalizedIds(),
                cachedHashes = emptySet()
            )
        )
    }

    @Test
    fun `a proven-cached hash is its own class`() {
        assertEquals(
            AutoPlayQuality.CLASS_HASH,
            AutoPlayQuality.fastClass(
                stream = hashRow("abc123"),
                addonOf = { "AIOStreams" },
                debridAddons = DebridAddons.normalizedIds(),
                cachedHashes = setOf("abc123")
            )
        )
    }

    // ── F3: one identity rule for the ranking half ─────────────────────────

    @Test
    fun `the ranker's debrid tier reads URL identity, not a display name`() {
        val family = DebridAddons.normalizedIds()
        assertTrue(
            StreamRanker.isDebridBackedByAddon(
                "https://aiostreams.elfhosted.com/manifest.json",
                family
            )
        )
        assertFalse(
            StreamRanker.isDebridBackedByAddon("AIOStreamsInstant", family)
        )
        assertFalse(
            StreamRanker.isDebridBackedByAddon("AIOStreams | ElfHosted", family)
        )
        assertFalse(
            "a scraper add-on is never debrid-backed",
            StreamRanker.isDebridBackedByAddon("HDHub", family)
        )
        assertFalse(
            "no debrid add-on installed means no tier, whatever the name",
            StreamRanker.isDebridBackedByAddon("AIOStreams", emptySet())
        )
    }

    // ── F5: a reorder may not cross the debrid class ───────────────────────

    @Test
    fun `the fence keeps debrid rows above HTTP rows and is stable inside each class`() {
        val httpA = httpRow("https://a.example/1.mkv")
        val debridA = Stream(url = "https://real-debrid.example/2", title = "1080p", name = "AIOStreams")
        val httpB = httpRow("https://b.example/3.mkv")
        val debridB = Stream(url = "https://real-debrid.example/4", title = "1080p", name = "AIOStreams")
        val fenced = SourceAddonPreference.fenceByDebridClass(
            streams = listOf(httpA, debridA, httpB, debridB),
            addonOf = { row -> row.name },
            debridAddons = DebridAddons.normalizedIds(),
            preferredLanguage = "en"
        )
        assertEquals(
            "the class order is debrid first, and each class keeps the order it had",
            listOf(debridA, debridB, httpA, httpB),
            fenced
        )
    }

    @Test
    fun `the fence leaves a list with no debrid row exactly as it was`() {
        val rows = listOf(httpRow("https://a.example/1.mkv"), httpRow("https://b.example/2.mkv"))
        assertEquals(
            rows,
            SourceAddonPreference.fenceByDebridClass(
                streams = rows,
                addonOf = { row -> row.name },
                debridAddons = DebridAddons.normalizedIds(),
                preferredLanguage = "en"
            )
        )
    }

    // ── F4: a proven-cached hash outranks a plain playable link ────────────

    @Test
    fun `a proven-cached hash ranks above a playable HTTP row, an unproven one below`() {
        val http = httpRow("https://hoster.example/film.mkv", "1080p English")
        val cached = hashRow("cachedhash", "1080p English")
        val uncached = hashRow("unknownhash", "1080p English")
        val ranked = StreamRanker.rank(
            streams = listOf(http, cached, uncached),
            cachedHashes = setOf("cachedhash"),
            preferredLanguage = "en"
        )
        assertEquals(
            "the cached hash starts now, so it is not under a hoster link",
            cached,
            ranked.first()
        )
        assertEquals(
            "an unproven hash still needs a create and a wait",
            uncached,
            ranked.last()
        )
    }

    @Test
    fun `without the memo the order is exactly the old one`() {
        val http = httpRow("https://hoster.example/film.mkv", "1080p English")
        val hash = hashRow("cachedhash", "1080p English")
        val ranked = StreamRanker.rank(streams = listOf(hash, http), preferredLanguage = "en")
        assertEquals(
            "no cached set handed in: playable still leads, as before",
            http,
            ranked.first()
        )
    }

    // ── F5: a remembered HTTP play does not replay over a debrid install ───

    @Test
    fun `an HTTP-only remembered set resolves fresh when a debrid add-on is installed`() {
        val sources = listOf(httpRow())
        assertTrue(
            PlayedLinkDebridRules.shouldResolveFresh(
                sources = sources,
                addons = listOf("HDHub"),
                debridInstalled = true
            )
        )
        assertFalse(
            "no debrid add-on installed: the replay is unchanged",
            PlayedLinkDebridRules.shouldResolveFresh(
                sources = sources,
                addons = listOf("HDHub"),
                debridInstalled = false
            )
        )
        assertFalse(
            "a remembered debrid row replays as before",
            PlayedLinkDebridRules.shouldResolveFresh(
                sources = listOf(Stream(url = "https://real-debrid.example/x", title = "1080p")),
                addons = listOf("Torrentio"),
                debridInstalled = true
            )
        )
    }
}
