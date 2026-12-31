package com.kennyb1201.kbstream.ui.screensaver

import com.kennyb1201.kbstream.data.addon.MetaPreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The screensaver's rotation: a shown title leaves the set until the cycle
 * completes (spec 2026-11-30, "Screensaver shuffles the same ~30 titles").
 *
 * The bug was that both shuffles existed and the SET never changed: every show
 * drew every warmed title, and the warm pass could not grow that set, so the
 * same ~30 titles came back in a new order all evening. These tests pin the
 * answer - two consecutive shows share no titles until the warmed set is
 * exhausted, the shown-set clears only at the end of a cycle, and a stored
 * shown-set resumes the cycle after a cold start instead of restarting it.
 */
class ScreensaverRotationTest {

    private fun item(id: String, type: String = "movie") =
        MetaPreview(id = id, type = type, name = "Title $id")

    private fun pool(size: Int, prefix: String = "t") =
        (1..size).map { index -> item("$prefix$index") }

    private fun keys(items: List<MetaPreview>) = items.map(::screensaverRotationKey)

    @Test
    fun `two consecutive shows share no titles until the warmed set is exhausted`() {
        val warmed = pool(60)

        val first = screensaverRotation(arming = warmed, shown = emptyList())
        assertEquals("a show draws the limit, not the whole warmed set", 30, first.slides.size)

        val second = screensaverRotation(arming = warmed, shown = first.shown)
        assertEquals("the next show is a fresh draw of the same size", 30, second.slides.size)
        assertFalse(
            "and it shares nothing with the one just shown: ${
                keys(first.slides)
            } vs ${keys(second.slides)}",
            keys(first.slides).any { it in keys(second.slides) }
        )

        val third = screensaverRotation(arming = warmed, shown = second.shown)
        assertFalse(
            "nor with the show before it",
            keys(third.slides).any { it in keys(second.slides) }
        )
        assertEquals(
            "every warmed title was shown exactly once across the cycle",
            warmed.map { screensaverRotationKey(it) }.toSet(),
            (first.shown + second.shown + third.shown).toSet()
        )
    }

    @Test
    fun `the cycle clears only after every warmed title has been shown`() {
        val warmed = pool(30)
        val first = screensaverRotation(arming = warmed, shown = emptyList())
        assertEquals("a pool of exactly the limit is one show", 30, first.slides.size)
        assertEquals(
            "the whole warmed set is now shown",
            warmed.map(::screensaverRotationKey).toSet(),
            first.shown.toSet()
        )

        val second = screensaverRotation(arming = warmed, shown = first.shown)
        assertEquals(
            "with nothing unseen left, the cycle clears and starts over rather " +
                "than arming nothing",
            30,
            second.slides.size
        )
        assertEquals(
            "and the new cycle's shown set is that draw, not the old one plus it",
            second.slides.map(::screensaverRotationKey).toSet(),
            second.shown.toSet()
        )
    }

    @Test
    fun `a cold start resumes the cycle, unseen first, then tops up from oldest shown`() {
        val warmed = pool(20)
        val shownBeforeRestart = warmed.take(12).map(::screensaverRotationKey)

        val resumed = screensaverRotation(arming = warmed, shown = shownBeforeRestart)

        assertEquals(
            "a warmed pool smaller than the limit draws the whole warmed set, " +
                "not the remainder alone",
            20,
            resumed.slides.size
        )
        assertEquals(
            "the eight unseen titles lead the show",
            warmed.drop(12).map(::screensaverRotationKey),
            keys(resumed.slides).take(8)
        )
        assertEquals(
            "the oldest shown titles fill the rest",
            warmed.take(12).map(::screensaverRotationKey),
            keys(resumed.slides).drop(8)
        )
        assertEquals("twelve slides are topped up", 12, resumed.toppedUp)
    }

    @Test
    fun `35 warmed and 30 shown draws 30 next time with the 5 unseen first`() {
        val warmed = pool(35)
        val shown = warmed.take(30).map(::screensaverRotationKey)

        val next = screensaverRotation(arming = warmed, shown = shown)

        assertEquals(
            "the next show is 30 slides, never the 5-title remainder",
            30,
            next.slides.size
        )
        assertEquals(
            "the five unseen titles lead",
            (31..35).map { "t$it:movie" },
            keys(next.slides).take(5)
        )
        assertEquals(
            "the oldest shown titles top up the remaining 25 slots",
            25,
            next.toppedUp
        )
        assertEquals(
            "the shown set now covers the whole warmed pool",
            warmed.map(::screensaverRotationKey).toSet(),
            next.shown.toSet()
        )
    }

    @Test
    fun `a title that left the pool loses its place in the rotation`() {
        val shown = listOf("t1:movie", "t2:movie", "gone:movie")

        val draw = screensaverRotation(arming = pool(6), shown = shown)

        assertEquals(
            "the stale key is pruned as the rotation records the new set",
            pool(6).map(::screensaverRotationKey),
            draw.shown
        )
        assertFalse("and nothing stale survives", "gone:movie" in draw.shown)
        assertEquals("the oldest shown titles top up the small pool", 2, draw.toppedUp)
        assertEquals("and unseen titles still lead", listOf("t3:movie", "t4:movie"), keys(draw.slides).take(2))
    }

    @Test
    fun `a pool smaller than the limit is the whole show`() {
        val draw = screensaverRotation(arming = pool(5), shown = emptyList())

        assertEquals(
            "rotation cannot invent titles - which is why F1 grows the warmed set",
            5,
            draw.slides.size
        )
        assertEquals(pool(5).map(::screensaverRotationKey), keys(draw.slides))
    }

    @Test
    fun `an empty pool or a zero limit draws nothing and keeps the shown set`() {
        assertEquals(
            emptyList<MetaPreview>(),
            screensaverRotation(arming = emptyList(), shown = listOf("a:movie")).slides
        )
        assertEquals(
            listOf("a:movie"),
            screensaverRotation(arming = emptyList(), shown = listOf("a:movie")).shown
        )
        assertEquals(
            emptyList<MetaPreview>(),
            screensaverRotation(arming = pool(4), shown = emptyList(), limit = 0).slides
        )
    }

    @Test
    fun `the draw is the order it was handed, deduped by title and type`() {
        val handed = listOf(item("b"), item("a"), item("b"), item("1399", "series"), item("1399", "movie"))

        val draw = screensaverRotation(arming = handed, shown = emptyList())

        assertEquals(
            "the caller shuffles, the rule preserves - and one title is one slide",
            listOf("b:movie", "a:movie", "1399:series", "1399:movie"),
            keys(draw.slides)
        )
        assertTrue(
            "the show limit is the warm budget, so a show is five minutes of " +
                "unique slide",
            SCREENSAVER_SHOW_LIMIT == 30
        )
    }
}
