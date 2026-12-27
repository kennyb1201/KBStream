package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The head that earns a short wait (spec F6).
 *
 * With auto-play on, the collection waited the viewer's whole Auto-play Wait
 * after the first STRONG answer, and "strong" only meant "a link exists" - so a
 * 480p hoster copy held a press open for the 20 s set in Settings while a 1080p
 * English row was already in hand. The reported case is the other end of the
 * same rule: a good source answering fast must START, and a slow add-on that
 * might hold a marginally better row must not hold the press hostage.
 *
 * What "good enough" deliberately excludes is the point of these tests: an
 * unlabeled resolution is not evidence (the 4K remux hiding behind a silent
 * label), and an uncached hash is a create and a wait rather than an instant
 * start.
 */
class AutoplayFastGraceTest {

    private val hash = "cccccccccccccccccccccccccccccccccccccccc"

    private fun row(title: String, hash: String? = null, url: String? = "https://cdn/f.mp4") =
        Stream(title = title, name = title, url = url, infoHash = hash)

    /** The add-ons the ranker treats as debrid-backed, as the ViewModel hands them over. */
    private val debridAddons = DebridAddons.normalizedIds()

    private companion object {
        const val AIO_MANIFEST = "https://aiostreams.elfhosted.com/manifest.json"
    }

    private fun manifestFor(addon: String?): String? =
        if (addon == "AIOStreams") AIO_MANIFEST else addon

    private fun goodEnough(
        rows: List<Stream>,
        cap: Int = AutoPlayQuality.CAP_AUTO,
        cached: Set<String> = emptySet(),
        season: Int? = null,
        episode: Int? = null,
        addon: String? = null,
        outstanding: Int = 0
    ) = AutoPlayQuality.goodEnoughHead(
        rows = rows,
        season = season,
        episode = episode,
        runtimeMinutes = null,
        cap = cap,
        cachedHashes = cached,
        addonOf = { stream -> manifestFor(addon ?: stream.name) },
        debridAddons = debridAddons,
        debridOutstanding = outstanding
    )

    // ── what qualifies ───────────────────────────────────────────────────────

    @Test
    fun `a 1080p English link is good enough`() {
        val row = row("Show S01E02 1080p WEB-DL English")
        assertSame(row, goodEnough(listOf(row)))
    }

    @Test
    fun `a 2160p English link is good enough under no ceiling`() {
        val row = row("Show S01E02 2160p English WEB-DL")
        assertSame(row, goodEnough(listOf(row)))
    }

    @Test
    fun `a cached hash row is startable now`() {
        val row = row("Show S01E02 1080p English WEB-DL", hash = hash, url = null)
        assertSame(row, goodEnough(listOf(row), cached = setOf(hash)))
    }

    @Test
    fun `an uncached hash row is not startable now`() {
        val row = row("Show S01E02 1080p English WEB-DL", hash = hash, url = null)
        assertNull(
            "a hash nobody proved cached is a create and a wait - the thing the grace " +
                "exists to keep off the path to the first frame",
            goodEnough(listOf(row))
        )
    }

    // ── what is deliberately not enough ──────────────────────────────────────

    @Test
    fun `an unlabeled resolution is not good-enough evidence`() {
        assertNull(goodEnough(listOf(row("Movie WEB-DL English"))))
        assertNull(goodEnough(listOf(row("Movie DH WEB-DL English"))))
    }

    @Test
    fun `a low-quality row keeps the full wait`() {
        assertNull(goodEnough(listOf(row("Movie 720p English WEB-DL"))))
        assertNull(goodEnough(listOf(row("Movie 480p English WEB-DL"))))
    }

    @Test
    fun `a row that says nothing about English keeps the full wait`() {
        assertNull(goodEnough(listOf(row("Movie 1080p WEB-DL"))))
    }

    @Test
    fun `a known-bad row keeps the full wait`() {
        assertNull(goodEnough(listOf(row("Movie 1080p CAM English"))))
    }

    @Test
    fun `a row that declares another episode keeps the full wait`() {
        assertNull(
            goodEnough(
                listOf(row("Show S01E05 1080p English WEB-DL")),
                season = 1,
                episode = 2
            )
        )
    }

    @Test
    fun `a season pack keeps the full wait`() {
        assertNull(
            goodEnough(
                listOf(row("Show S01 Complete Season 1080p English")),
                season = 1,
                episode = 2
            )
        )
    }

    // ── the ceiling ──────────────────────────────────────────────────────────

    @Test
    fun `under a 720p ceiling, 720p is enough and 1080p is not`() {
        val hd = row("Movie 720p English WEB-DL")
        assertSame(hd, goodEnough(listOf(hd), cap = AutoPlayQuality.CAP_720))
        assertNull(
            "the viewer's ceiling is still their ceiling",
            goodEnough(listOf(row("Movie 1080p English WEB-DL")), cap = AutoPlayQuality.CAP_720)
        )
    }

    @Test
    fun `under a 1080p ceiling, 4K is not a fast start`() {
        assertNull(
            goodEnough(listOf(row("Movie 2160p English WEB-DL")), cap = AutoPlayQuality.CAP_1080)
        )
        assertNotNull(
            goodEnough(listOf(row("Movie 1080p English WEB-DL")), cap = AutoPlayQuality.CAP_1080)
        )
    }

    // ── the report line ──────────────────────────────────────────────────────

    @Test
    fun `the line names the reason, the wait, the add-ons and the head`() {
        val line = AutoPlayQuality.graceLine(
            reason = "fast-good",
            waitedMs = 1_500L,
            answered = 2,
            addons = 4,
            head = row("Movie 1080p English WEB-DL")
        )
        assertEquals(
            // Spec 2026-12-11, F2: the collection line names its HEAD, not the
            // pick (the pick is ranked/deduped afterwards and has its own
            // `autoplay.pick` line), and the clock that closed it.
            "autoplay.start reason=fast-good closeClock=none waited=1500ms addons=2/4 " +
                "cachedChecked=0 fastHead=none debridOutstanding=0 outstanding=none " +
                "head=1080p/english/url " +
                "waitSetting=0 debridCapable=0 debridAnswered=none headAddon=unknown " +
                // Spec 2026-12-14, F2: the pool word rides the end of the line.
                "headClass=none headLang=english ranker=on torboxKey=none pool=all " +
                "probe=skipped family=none demoted=0",
            line
        )
    }

    @Test
    fun `the line counts the hashes checked during collection`() {
        val line = AutoPlayQuality.graceLine(
            reason = "fast-good",
            waitedMs = 1_500L,
            answered = 1,
            addons = 4,
            head = null,
            cachedChecked = 37
        )
        assertTrue("a cold fast close is distinguishable from a memo-warm one", line.contains("cachedChecked=37"))
    }

    @Test
    fun `the pick description never carries a link or a hash`() {
        val line = AutoPlayQuality.graceLine(
            reason = "wait-expired",
            waitedMs = 20_000L,
            answered = 4,
            addons = 4,
            head = row("Movie 1080p English WEB-DL", hash = hash, url = null)
        )
        assertTrue(line.contains("head=1080p/english/hash"))
        assertTrue("no hash in the report", !line.contains(hash))
        assertTrue(AutoPlayQuality.graceLine("wait-expired", 1L, 0, 2, null).contains("head=none"))
    }

    // ── the pick the line describes is the pick the walk takes ───────────────

    @Test
    fun `a strong head is the same row headPick names`() {
        val rows = listOf(row("Movie 1080p English WEB-DL"))
        assertTrue(AutoPlayQuality.hasStrongHead(rows, null, null, null, AutoPlayQuality.CAP_AUTO))
        assertSame(rows.first(), AutoPlayQuality.headPick(rows, null, null, null, AutoPlayQuality.CAP_AUTO))
    }

    // ── debrid above HTTP: WHO serves the fast row (2026-12-10) ──────────────
    //
    // The reported bug: HDHub or Penguplay answered first with a 1080p English
    // HTTP link, the 1.5 s window opened, and the collection closed before
    // AIOStreams answered - so the ranker's debrid-over-HTTP tier never ran,
    // because the debrid rows were absent rather than demoted.

    @Test
    fun `a fast HTTP row does not close the window while a debrid add-on is out`() {
        val http = row("Show S01E02 1080p English WEB-DL")
        assertNull(
            "HDHub's 1080p closing the window is how the AIOStreams rows never landed",
            goodEnough(listOf(http), addon = "HDHub", outstanding = 1)
        )
    }

    @Test
    fun `the same HTTP row fast-closes once the last debrid add-on has answered`() {
        val http = row("Show S01E02 1080p English WEB-DL")
        assertSame(
            "an empty or failed debrid answer must not cost the viewer the full wait",
            http,
            goodEnough(listOf(http), addon = "HDHub", outstanding = 0)
        )
    }

    @Test
    fun `no debrid account configured leaves the HTTP fast start as it was`() {
        // The caller hands the same set the ranker gets, which is EMPTY without
        // an account (DebridAddons.servedIds), so nothing is outstanding.
        val http = row("Show S01E02 1080p English WEB-DL")
        assertSame(
            http,
            AutoPlayQuality.goodEnoughHead(
                rows = listOf(http),
                season = null,
                episode = null,
                runtimeMinutes = null,
                cap = AutoPlayQuality.CAP_AUTO,
                cachedHashes = emptySet(),
                addonOf = { "AIOStreams" },
                debridAddons = DebridAddons.servedIds(false),
                debridOutstanding = 0
            )
        )
    }

    @Test
    fun `a debrid-backed row opens the window although debrid is still out`() {
        val aio = row("Show S01E02 1080p English WEB-DL", hash = hash, url = null)
        assertSame(
            "the row that answers IS the debrid source; waiting longer cannot beat it",
            aio,
            goodEnough(listOf(aio), cached = setOf(hash), addon = "AIOStreams", outstanding = 1)
        )
    }

    @Test
    fun `a debrid-served link from an unlisted add-on opens the window by its host`() {
        val served = row("Show S01E02 1080p English WEB-DL", url = "https://cdn.torbox.app/x.mkv")
        assertSame(
            "the URL rule is the ranker's own evidence, not the add-on's name",
            served,
            goodEnough(listOf(served), addon = "FlixStreams", outstanding = 3)
        )
    }

    @Test
    fun `a weak HTTP row is never a fast start, debrid outstanding or not`() {
        assertNull(goodEnough(listOf(row("Show S01E02 720p English WEB-DL")), addon = "HDHub", outstanding = 0))
        assertNull(goodEnough(listOf(row("Show S01E02 1080p WEB-DL")), addon = "HDHub", outstanding = 0))
        assertNull(goodEnough(listOf(row("Show S01E02 1080p CAM English")), addon = "HDHub", outstanding = 0))
    }

    @Test
    fun `the class the report names is the class the rule decided on`() {
        fun classOf(stream: Stream, cached: Set<String> = emptySet(), addon: String? = null) =
            AutoPlayQuality.fastClass(stream, { manifestFor(addon) }, debridAddons, cached)

        assertEquals(
            "a cached hash row is the pre-mint's own word",
            AutoPlayQuality.CLASS_HASH,
            classOf(row("Movie 1080p English", hash = hash, url = null), setOf(hash), "AIOStreams")
        )
        assertEquals(
            "a debrid-backed add-on's link is debrid class even with no debrid host in it",
            AutoPlayQuality.CLASS_DEBRID,
            classOf(row("Movie 1080p English"), addon = "AIOStreams")
        )
        assertEquals(
            "a debrid host is the ranker's own URL evidence",
            AutoPlayQuality.CLASS_DEBRID,
            classOf(row("Movie 1080p English", url = "https://store-030.akm.torbox.app/x"), addon = "HDHub")
        )
        assertEquals(
            "a plain hoster link is the class the window must not close on",
            AutoPlayQuality.CLASS_HTTP,
            classOf(row("Movie 1080p English"), addon = "HDHub")
        )
    }
}
