package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * The 6918 press-2 fixture: the three rows the ranker liked best were Comet
 * hashes (`[Dubbin…` score 194, `[ENG-Dubbing PL]` 191, silent 174) and the pick
 * was a silent HTTP row at 42/53 because binge identity outranked everything.
 *
 * Two rules keep that from happening again: language is a tier above the score
 * and the debrid class (F3), and a binge row is a tie-break inside its own
 * (tier, class) cell (F4).
 */
class AutoplayLanguageFenceTest {

    private val hash = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"

    private fun row(title: String, hash: String? = null, url: String? = "https://cdn/f.mp4") =
        Stream(title = title, name = title, url = url, infoHash = hash)

    @Test
    fun `english http keeps the head over a silent debrid row`() {
        // The paste's crossing: a silent row that a debrid add-on can serve was
        // allowed above an English link.
        val englishHttp = row("PAW.Patrol.S05E12.1080p.ENG.WEB-DL")
        val silentDebrid = row(
            "PAW.Patrol.S05E12.1080p.WEB-DL",
            hash = hash,
            url = null
        )
        val fenced = SourceAddonPreference.fenceByDebridClass(
            streams = listOf(silentDebrid, englishHttp),
            addonOf = { stream -> if (stream === silentDebrid) "aiostreams" else "http-addon" },
            debridAddons = DebridAddons.normalizedIds(),
            cachedHashes = setOf(hash),
            preferredLanguage = "en"
        )
        assertEquals("the English row heads the list", englishHttp, fenced.first())
        assertSame(silentDebrid, fenced.last())
    }

    @Test
    fun `a dub row still sorts under a plain english row`() {
        val english = row("PAW.Patrol.S05E12.1080p.ENG.WEB-DL")
        val dub = row("PAW.Patrol.S05E12.1080p.[ENG-Dubbing PL].WEB-DL")
        val fenced = SourceAddonPreference.fenceByDebridClass(
            streams = listOf(dub, english),
            addonOf = { null },
            debridAddons = emptySet(),
            preferredLanguage = "en"
        )
        assertEquals(english, fenced.first())
        assertEquals(dub, fenced.last())
    }

    @Test
    fun `a silent binge row cannot beat english rows above it`() {
        val englishMatch = row("PAW.Patrol.S05E12.1080p.ENG")
        val silentBinge = row("PAW.Patrol.S05E12.1080p")
        val pick = EpisodeMatch.autoplayPick(
            streams = listOf(englishMatch, silentBinge),
            season = 5,
            episode = 12,
            preferBinge = { stream -> stream === silentBinge }
        )
        assertEquals("the English row is the pick, not the binge row", englishMatch, pick)
    }

    @Test
    fun `a binge row still wins inside the best cell`() {
        val firstEnglish = row("PAW.Patrol.S05E12.1080p.ENG.WEB-DL")
        val bingeEnglish = row("PAW.Patrol.S05E12.1080p.ENG.CACHED")
        val pick = EpisodeMatch.autoplayPick(
            streams = listOf(firstEnglish, bingeEnglish),
            season = 5,
            episode = 12,
            preferBinge = { stream -> stream === bingeEnglish }
        )
        assertEquals("same tier, so continuity decides", bingeEnglish, pick)
    }

    @Test
    fun `an all-foreign hand still plays its best row`() {
        // No dead press: when every row is foreign, the first one still starts.
        val foreign = row("[Dubbin…] PAW.Patrol.S05E12.1080p")
        val pick = EpisodeMatch.autoplayPick(
            streams = listOf(foreign),
            season = 5,
            episode = 12
        )
        assertEquals(foreign, pick)
    }
}
