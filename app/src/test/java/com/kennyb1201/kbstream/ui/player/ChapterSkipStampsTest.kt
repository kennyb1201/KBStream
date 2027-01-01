package com.kennyb1201.kbstream.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chapter-title skip stamps (spec 2026-12-08, F4).
 *
 * The field case: an episode with named chapters and no IntroDB row at all, so
 * the skip chain answered nothing. Its chapters said "Intro", "Ending" and
 * "Preview", which is exactly what a button needs - and exactly the kind of
 * guess that must never move the playhead on its own.
 */
class ChapterSkipStampsTest {

    // ── F4: titles ──────────────────────────────────────────────────

    @Test
    fun `the titles releases actually use name their segment`() {
        val intro = listOf(
            "Intro",
            "intro",
            "  INTRO  ",
            "Chapter 1: Intro",
            "Opening",
            "The Opening",
            "OP",
            "OP 1",
            "OP2",
            "NCOP",
            "Introduction"
        )
        intro.forEach { title ->
            assertEquals(
                "<$title> should be the intro",
                IntroDbMarkerType.Intro,
                ChapterSkipTitles.kind(title)
            )
        }
        assertEquals(IntroDbMarkerType.Credits, ChapterSkipTitles.kind("Ending"))
        assertEquals(IntroDbMarkerType.Credits, ChapterSkipTitles.kind("End Credits"))
        assertEquals(IntroDbMarkerType.Credits, ChapterSkipTitles.kind("ED"))
        assertEquals(IntroDbMarkerType.Credits, ChapterSkipTitles.kind("ED 1"))
        assertEquals(IntroDbMarkerType.Outro, ChapterSkipTitles.kind("Outro"))
        assertEquals(IntroDbMarkerType.Recap, ChapterSkipTitles.kind("Recap"))
        assertEquals(IntroDbMarkerType.Recap, ChapterSkipTitles.kind("Previously on…"))
        assertEquals(IntroDbMarkerType.Preview, ChapterSkipTitles.kind("Preview"))
        assertEquals(IntroDbMarkerType.Preview, ChapterSkipTitles.kind("PV"))
        assertEquals(IntroDbMarkerType.Preview, ChapterSkipTitles.kind("Next Episode"))
        assertEquals(IntroDbMarkerType.Preview, ChapterSkipTitles.kind("Next Time on KBStream"))
    }

    @Test
    fun `non-English titles classify and Opening Credits is Credits`() {
        assertEquals(IntroDbMarkerType.Intro, ChapterSkipTitles.kind("Vorspann"))
        assertEquals(IntroDbMarkerType.Credits, ChapterSkipTitles.kind("Générique"))
        assertEquals(IntroDbMarkerType.Credits, ChapterSkipTitles.kind("Generique de fin"))
        assertEquals(IntroDbMarkerType.Intro, ChapterSkipTitles.kind("オープニング"))
        assertEquals(IntroDbMarkerType.Credits, ChapterSkipTitles.kind("Opening Credits"))
        assertEquals(IntroDbMarkerType.Credits, ChapterSkipTitles.kind("Opening Credit"))
    }

    @Test
    fun `titles that only look like one do not match`() {
        listOf(
            "",
            "   ",
            null,
            "Cold Open",           // content, not an intro card
            "Chapter 1",
            "The Wedding",
            "Top of the Morning",  // \"op\" inside a word
            "Credo",
            "Editing Room",        // \"ed\" inside a word
            "Post-Credits Scene",  // content the viewer waits for
            "After Credits",
            "Canon",
            "Main Story"
        ).forEach { title ->
            assertNull("<$title> must not name a segment", ChapterSkipTitles.kind(title))
        }
    }

    @Test
    fun `a bare OP or ED is the whole title, never a word inside one`() {
        // The ambiguity the convention resolves: OP/ED as a WORD is a fansub
        // marker, but the same letters inside a longer title are ordinary
        // English (or a name) and must be left alone.
        assertEquals(IntroDbMarkerType.Intro, ChapterSkipTitles.kind("OP"))
        assertEquals(IntroDbMarkerType.Credits, ChapterSkipTitles.kind("ED"))
        assertNull(ChapterSkipTitles.kind("The OP"))
        assertNull(ChapterSkipTitles.kind("OP Detective"))
        assertNull(ChapterSkipTitles.kind("Ed"))
        assertNull(ChapterSkipTitles.kind("Special ED"))
    }

    // ── F4: spans and bounds ────────────────────────────────────────

    @Test
    fun `each matched chapter runs to the next one and carries its own start`() {
        val stamps = ChapterSkipTitles.stamps(
            listOf(
                ChapterTitleSpan(0L, "Recap"),
                ChapterTitleSpan(90_000L, "OP"),
                ChapterTitleSpan(180_000L, "Part One"),
                ChapterTitleSpan(1_380_000L, "Ending"),
                ChapterTitleSpan(1_440_000L, "Post-Credits Scene")
            ),
            durationMs = 1_500_000L
        )
        assertEquals(3, stamps.size)
        val recap = stamps.first { it.type == IntroDbMarkerType.Recap }
        assertEquals(0L, recap.startMs)
        assertEquals(90_000L, recap.endMs)
        val intro = stamps.first { it.type == IntroDbMarkerType.Intro }
        assertEquals(90_000L, intro.startMs)
        assertEquals(180_000L, intro.endMs)
        val credits = stamps.first { it.type == IntroDbMarkerType.Credits }
        assertEquals(1_380_000L, credits.startMs)
        assertEquals(
            "and it stops at the post-credits chapter, not at the end of the file",
            1_440_000L,
            credits.endMs
        )
        assertTrue(
            "every chapter-derived row says where it came from",
            stamps.all { it.source == IntroDbSource.ChapterTitles }
        )
        assertTrue(
            "and it never states a confidence it does not have",
            stamps.all { it.confidence == null }
        )
    }

    @Test
    fun `implausible lengths and positions are rejected, not offered`() {
        // A chapter called "Intro" that runs 40 minutes is a title over an act.
        assertTrue(
            ChapterSkipTitles.stamps(
                listOf(ChapterTitleSpan(0L, "Intro"), ChapterTitleSpan(2_400_000L, "Part One")),
                durationMs = 3_000_000L
            ).isEmpty()
        )
        // A credits chapter covering an hour is the same mistake.
        assertTrue(
            ChapterSkipTitles.stamps(
                listOf(ChapterTitleSpan(0L, "Credits"), ChapterTitleSpan(3_600_000L, "End")),
                durationMs = 3_700_000L
            ).isEmpty()
        )
        // Two chapters at the same time are a zero-length segment.
        assertTrue(
            ChapterSkipTitles.stamps(
                listOf(ChapterTitleSpan(60_000L, "Intro"), ChapterTitleSpan(60_000L, "Part One")),
                durationMs = 600_000L
            ).isEmpty()
        )
        // A chapter past the end of the file cannot be acted on.
        assertTrue(
            ChapterSkipTitles.stamps(
                listOf(ChapterTitleSpan(700_000L, "Intro")),
                durationMs = 600_000L
            ).isEmpty()
        )
        // The last chapter with no known duration is open-ended: the end would
        // have to be invented, so no stamp.
        assertTrue(
            ChapterSkipTitles.stamps(
                listOf(ChapterTitleSpan(0L, "Credits")),
                durationMs = 0L
            ).isEmpty()
        )
    }

    @Test
    fun `a plausible credits roll of ten minutes is offered`() {
        val stamps = ChapterSkipTitles.stamps(
            listOf(ChapterTitleSpan(5_000_000L, "Credits")),
            durationMs = 5_600_000L
        )
        assertEquals(1, stamps.size)
        assertEquals(5_000_000L, stamps.single().startMs)
        assertEquals(5_600_000L, stamps.single().endMs)
        assertEquals(IntroDbMarkerType.Credits, stamps.single().type)
    }

    @Test
    fun `position bounds reject an intro at 90 percent and credits before halfway`() {
        assertTrue(
            "Intro at 90% of the file is not an intro",
            ChapterSkipTitles.stamps(
                listOf(ChapterTitleSpan(900_000L, "Intro"), ChapterTitleSpan(1_000_000L, "End")),
                durationMs = 1_000_000L
            ).isEmpty()
        )
        assertTrue(
            "Credits before 50% are not the end credits",
            ChapterSkipTitles.stamps(
                listOf(ChapterTitleSpan(100_000L, "Credits"), ChapterTitleSpan(900_000L, "End")),
                durationMs = 1_000_000L
            ).isEmpty()
        )
    }

    @Test
    fun `one row per kind, the earliest chapter wins`() {
        val stamps = ChapterSkipTitles.stamps(
            listOf(
                ChapterTitleSpan(0L, "Opening"),
                ChapterTitleSpan(300_000L, "Opening Two"),
                ChapterTitleSpan(600_000L, "Part One")
            ),
            durationMs = 1_200_000L
        )
        assertEquals(1, stamps.count { it.type == IntroDbMarkerType.Intro })
        assertEquals(0L, stamps.first { it.type == IntroDbMarkerType.Intro }.startMs)
    }

    // ── F4: precedence and the auto-skip hard rule ──────────────────

    @Test
    fun `every real source wins its kind, chapters only fill what is empty`() {
        val real = listOf(
            IntroDbStamp(15_000L, 90_000L, IntroDbMarkerType.Intro, source = IntroDbSource.SkipDb)
        )
        val merged = real.withChapterStamps(
            listOf(
                ChapterTitleSpan(0L, "Intro"),
                ChapterTitleSpan(95_000L, "Part One"),
                ChapterTitleSpan(1_300_000L, "Ending")
            ),
            durationMs = 1_400_000L
        )
        val intro = merged.filter { it.type == IntroDbMarkerType.Intro }
        assertEquals(1, intro.size)
        assertEquals(
            "SkipDB's intro, not the chapter's",
            IntroDbSource.SkipDb,
            intro.single().source
        )
        assertEquals(
            "the chapter still fills the missing kind",
            IntroDbSource.ChapterTitles,
            merged.first { it.type == IntroDbMarkerType.Credits }.source
        )
    }

    @Test
    fun `a chapter-derived stamp is button-only at every toggle`() {
        val stamp = ChapterSkipTitles.stamps(
            listOf(ChapterTitleSpan(0L, "Intro"), ChapterTitleSpan(90_000L, "Part One")),
            durationMs = 1_400_000L
        ).single()
        val settings = AutoSkipRules.Settings(skipIntros = true, skipCredits = true)
        assertFalse(
            "a title match must never move the playhead",
            AutoSkipRules.shouldAutoSkip(stamp, settings, durationMs = 1_400_000L)
        )
        assertTrue(
            "but it is a perfectly offerable segment",
            AutoSkipRules.isSkippableSegment(stamp, durationMs = 1_400_000L)
        )
        assertTrue(IntroDbSource.ChapterTitles.buttonOnly)
        assertTrue(IntroDbSource.AniSkip.buttonOnly)
        assertTrue(IntroDbSource.AnimeSkip.buttonOnly)
        assertFalse(IntroDbSource.SkipDb.buttonOnly)
        assertFalse(IntroDbSource.IntroDbApp.buttonOnly)
    }
}
