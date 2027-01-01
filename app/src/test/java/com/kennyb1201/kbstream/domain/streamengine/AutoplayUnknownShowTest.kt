package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.addon.StreamBehaviorHints
import com.kennyb1201.kbstream.ui.home.UNKNOWN_SHOW_NAME
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ticket 2027-01-01, Batch A: a placeholder/raw id is never the expected title.
 *
 * Field case: an autoplay launch that started nameless carried the placeholder
 * name as its display name, the title fence compared every real release against that
 * placeholder, called it DIFFERENT, and handed the viewer the picker. These
 * tests pin the no-title verdict and the fixture (The Studio S01E03 picks under
 * the placeholder, still refuses under a genuine different show).
 */
class AutoplayUnknownShowTest {

    private fun stream(title: String, url: String = "https://cdn.example/file") = Stream(
        title = title,
        url = url,
        behaviorHints = StreamBehaviorHints(filename = title)
    )

    private val studio = stream("The Studio S01E03 1080p WEB-DL")
    private val other = stream("Breaking Bad S01E03 1080p WEB-DL")

    @Test
    fun `placeholder and raw id are no-title verdicts like blank`() {
        for (noTitle in listOf(
            null,
            "",
            "   ",
            UNKNOWN_SHOW_NAME,
            UNKNOWN_SHOW_NAME.lowercase(),
            UNKNOWN_SHOW_NAME.uppercase(),
            "tmdb:12345",
            "tt1234567",
            "12345",
            "tmdb:12345:1:3",
            "kitsu:123:1:3"
        )) {
            assertEquals(
                "expected title=$noTitle to be no-title",
                EpisodeMatch.Verdict.UNKNOWN,
                EpisodeMatch.titleCheck(studio, noTitle).verdict
            )
            assertNull(EpisodeMatch.matchableShowTitle(noTitle))
        }
    }

    @Test
    fun `The Studio S01E03 is picked under Unknown Show and refused under Breaking Bad`() {
        val placeholderContext = EpisodeMatch.Context(showTitle = UNKNOWN_SHOW_NAME)
        assertEquals(
            EpisodeMatch.Verdict.UNKNOWN,
            EpisodeMatch.titleVerdict(studio, placeholderContext)
        )
        assertEquals(
            EpisodeMatch.Verdict.UNKNOWN,
            EpisodeMatch.titleVerdict(other, placeholderContext)
        )
        assertEquals(
            EpisodeMatch.Verdict.MATCHES,
            EpisodeMatch.verdict(studio, 1, 3, placeholderContext)
        )
        val picked = EpisodeMatch.autoplayPick(
            streams = listOf(studio, other),
            season = 1,
            episode = 3,
            context = placeholderContext
        )
        assertEquals(studio, picked)

        val breakingBadContext = EpisodeMatch.Context(showTitle = "Breaking Bad")
        assertEquals(
            EpisodeMatch.Verdict.DIFFERENT,
            EpisodeMatch.titleVerdict(studio, breakingBadContext)
        )
        assertEquals(
            EpisodeMatch.Verdict.DIFFERENT,
            EpisodeMatch.verdict(studio, 1, 3, breakingBadContext)
        )
        assertNull(
            EpisodeMatch.autoplayPick(
                streams = listOf(studio),
                season = 1,
                episode = 3,
                context = breakingBadContext
            )
        )
        assertEquals(
            other,
            EpisodeMatch.autoplayPick(
                streams = listOf(studio, other),
                season = 1,
                episode = 3,
                context = breakingBadContext
            )
        )
    }

    @Test
    fun `a real show title is still usable as expected title`() {
        assertEquals("The Studio", EpisodeMatch.matchableShowTitle("The Studio"))
        assertEquals(
            EpisodeMatch.Verdict.MATCHES,
            EpisodeMatch.titleVerdict(studio, "The Studio")
        )
        assertTrue(EpisodeMatch.isNoTitleShowName(UNKNOWN_SHOW_NAME))
        assertTrue(EpisodeMatch.isNoTitleShowName("tmdb:42"))
        assertTrue(!EpisodeMatch.isNoTitleShowName("The Studio"))
    }
}
