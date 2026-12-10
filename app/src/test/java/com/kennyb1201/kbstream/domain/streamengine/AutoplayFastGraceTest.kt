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

    private fun goodEnough(
        rows: List<Stream>,
        cap: Int = AutoPlayQuality.CAP_AUTO,
        cached: Set<String> = emptySet(),
        season: Int? = null,
        episode: Int? = null
    ) = AutoPlayQuality.goodEnoughHead(
        rows = rows,
        season = season,
        episode = episode,
        runtimeMinutes = null,
        cap = cap,
        cachedHashes = cached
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
    fun `the line names the reason, the wait, the add-ons and the pick`() {
        val line = AutoPlayQuality.graceLine(
            reason = "fast-good",
            waitedMs = 1_500L,
            answered = 2,
            addons = 4,
            pick = row("Movie 1080p English WEB-DL")
        )
        assertEquals(
            "autoplay.start reason=fast-good waited=1500ms addons=2/4 " +
                "cachedChecked=0 pick=1080p/english/url",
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
            pick = null,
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
            pick = row("Movie 1080p English WEB-DL", hash = hash, url = null)
        )
        assertTrue(line.contains("pick=1080p/english/hash"))
        assertTrue("no hash in the report", !line.contains(hash))
        assertTrue(AutoPlayQuality.graceLine("wait-expired", 1L, 0, 2, null).endsWith("pick=none"))
    }

    // ── the pick the line describes is the pick the walk takes ───────────────

    @Test
    fun `a strong head is the same row headPick names`() {
        val rows = listOf(row("Movie 1080p English WEB-DL"))
        assertTrue(AutoPlayQuality.hasStrongHead(rows, null, null, null, AutoPlayQuality.CAP_AUTO))
        assertSame(rows.first(), AutoPlayQuality.headPick(rows, null, null, null, AutoPlayQuality.CAP_AUTO))
    }
}
