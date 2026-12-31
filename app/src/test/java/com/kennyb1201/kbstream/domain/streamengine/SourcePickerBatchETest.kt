package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** SourcePicker Batch E: derivation truth, remembered revalidation, explain parity. */
class SourcePickerBatchETest {

    private fun row(title: String?, description: String? = null, url: String? = "https://host/f.mkv") =
        Stream(name = "Addon", title = title, description = description, url = url)

    @Test
    fun `E1 resolution, size and seeders parse per field`() {
        val described4k = row(
            "Show S01E01 1080p WEB-DL",
            description = "also available in 2160p"
        )
        assertEquals(
            "description's 2160p does not relabel a 1080p title",
            3,
            StreamRanker.resolutionRank(described4k)
        )
        val real4k = row("Show S01E01 2160p WEB-DL")
        assertEquals(real4k, StreamRanker.rank(listOf(described4k, real4k), preferredLanguage = "en").first())

        val episode = row(
            "Show S01E01 1080p 800 MB",
            description = "Season pack total 24.5 GB"
        )
        assertEquals(800.0 / 1024.0, StreamRanker.sizeGb(episode)!!, 0.0001)

        val perEpisode = row("Show S01E01 1080p 24.5 GB | 800 MB per episode")
        assertEquals(800.0 / 1024.0, StreamRanker.sizeGb(perEpisode)!!, 0.0001)
        assertFalse(
            EpisodeMatch.isSeasonPack(perEpisode, runtimeMinutes = 45)
        )

        val commaDecimal = row("Some Film 2024 1080p 1,5 GB")
        assertEquals(1.5, StreamRanker.sizeGb(commaDecimal)!!, 0.0001)
        val binary = row("Some Film 2024 1080p 1 GiB")
        assertEquals(1.0, StreamRanker.sizeGb(binary)!!, 0.0001)

        val commaPeers = row("Some Film 2024 1080p 1,234 seeders")
        val manyPeers = row("Some Film 2024 1080p 52 seeders")
        val line = StreamRanker.explain(commaPeers, preferredLanguage = "en")
        assertTrue(line, line.contains("peers=1234"))
        assertTrue(
            "1,234 peers outranks 52 peers",
            StreamRanker.rank(listOf(manyPeers, commaPeers), preferredLanguage = "en").first() === commaPeers
        )
    }

    @Test
    fun `E2 title-word clips need release shape and audio bonus stays a tiebreak`() {
        val show = row("Trailer Park Boys S01E01 1080p WEB-DL")
        assertFalse(
            "a show title containing Trailer is not a trailer clip",
            StreamRanker.explain(show, preferredLanguage = "en").contains("known-bad")
        )
        val honest480 = row("Trailer Park Boys S01E01 480p WEB-DL", url = "https://host/sd.mkv")
        assertEquals(show, StreamRanker.rank(listOf(honest480, show), preferredLanguage = "en").first())

        val noTitleCam = Stream(
            name = "Some Film 2024 1080p WEB-DL CAM",
            title = null,
            url = "https://host/cam.mkv"
        )
        assertTrue(
            "a row omitting the title still carries the CAM class",
            StreamRanker.explain(noTitleCam, preferredLanguage = "en").contains("known-bad")
        )
        val noTitleSample = Stream(
            name = "Addon",
            description = "Some Film 2024 1080p WEB-DL SAMPLE",
            url = "https://host/sample.mkv"
        )
        assertTrue(
            "a description-only sample still sinks",
            StreamRanker.explain(noTitleSample, preferredLanguage = "en").contains("known-bad")
        )

        val withAudio = Stream(
            name = "Addon",
            title = "Some Film 2024 1440p WEB-DL",
            url = "https://host/1440.mkv",
            audioUrl = "https://host/audio.m4a"
        )
        val plain4k = Stream(
            name = "Addon",
            title = "Some Film 2024 2160p WEB-DL",
            url = "https://host/2160.mkv"
        )
        assertEquals(
            "the audioUrl bonus never lifts 1440p over 2160p",
            plain4k,
            StreamRanker.rank(listOf(withAudio, plain4k), preferredLanguage = "en").first()
        )
    }

    @Test
    fun `E3 audio claims ignore subtitles and filename title tokens, generic dub is preferred`() {
        val spanishSubs = row("Some Film 2024 1080p WEB-DL Spanish subtitles")
        assertFalse(
            "Spanish subtitles are not Spanish audio",
            StreamRanker.explain(spanishSubs, preferredLanguage = "en").contains("known-bad")
        )
        assertEquals(StreamRanker.LANG_SILENT, StreamRanker.languageClass(spanishSubs, "en"))

        val localizedSubs = row("Some Film 2024 1080p WEB-DL Deutsch untertitel")
        assertFalse(
            "German subtitle vocabulary is masked too",
            StreamRanker.explain(localizedSubs, preferredLanguage = "en").contains("known-bad")
        )

        val itTitle = row(
            "Some Film 2024 1080p English audio",
            url = "https://host/It.2017.1080p.mkv"
        )
        assertEquals(
            "It.2017 in the filename is a title token, not Italian audio",
            StreamRanker.LANG_ENGLISH,
            StreamRanker.languageClass(itTitle, "en")
        )
        assertFalse(StreamRanker.isKnownBadStream(itTitle, "en"))

        val frenchTitle = row(
            "The French Connection 1971 1080p Spanish audio",
            url = "https://host/The.French.Connection.1971.1080p.mkv"
        )
        assertEquals(
            "The.French filename token does not override the listing's Spanish claim",
            StreamRanker.LANG_FOREIGN,
            StreamRanker.languageClass(frenchTitle, "en")
        )
        assertTrue(
            "genuinely foreign audio still demotes",
            StreamRanker.isKnownBadStream(frenchTitle, "en")
        )

        val genericDub = row("Some Film 2024 1080p WEB-DL DUBBED")
        assertEquals(StreamRanker.LANG_ENGLISH, StreamRanker.languageClass(genericDub, "en"))
        assertFalse(StreamRanker.isKnownBadStream(genericDub, "en"))
        val namedDub = row("Some Film 2024 1080p WEB-DL DUBBED PL")
        assertEquals(StreamRanker.LANG_FOREIGN, StreamRanker.languageClass(namedDub, "en"))
        assertTrue(StreamRanker.isKnownBadStream(namedDub, "en"))
    }

    @Test
    fun `E4 remembered picks pass episode, season-pack and known-bad revalidation`() {
        val context = EpisodeMatch.Context(runtimeMinutes = 45)
        val good = row("Show S03E12 1080p WEB-DL")
        assertTrue(
            AutoplayPick.rememberedPickValid(good, 3, 12, 45, context, "en")
        )
        val wrongEpisode = row("Show S03E11 1080p WEB-DL")
        assertFalse(
            AutoplayPick.rememberedPickValid(wrongEpisode, 3, 12, 45, context, "en")
        )
        val cam = row("Show S03E12 1080p CAM")
        assertFalse(
            AutoplayPick.rememberedPickValid(cam, 3, 12, 45, context, "en")
        )
        val pack = row("Show S03 1080p WEB-DL 60 GB")
        assertFalse(
            AutoplayPick.rememberedPickValid(pack, 3, 12, 45, context, "en")
        )
    }

    @Test
    fun `B2 a silent remembered pick cannot replace a matched row`() {
        val context = EpisodeMatch.Context(runtimeMinutes = 45)
        val silent = row("Show 1080p WEB-DL")
        val matched = row("Show S03E12 1080p WEB-DL")
        assertTrue(
            "a silent remembered pick is still valid when no better row exists",
            AutoplayPick.rememberedPickValid(silent, 3, 12, 45, context, "en", candidates = listOf(silent))
        )
        assertFalse(
            "a MATCHES row in the list outranks the remembered silent pick",
            AutoplayPick.rememberedPickValid(
                silent, 3, 12, 45, context, "en", candidates = listOf(silent, matched)
            )
        )
    }

    @Test
    fun `B2 bare and other-season rows are not matched`() {
        val context = EpisodeMatch.Context(runtimeMinutes = 45)
        val bareWrong = row("Show E05 1080p WEB-DL")
        val otherSeason = row("Show S02E02 1080p WEB-DL")
        val silent = row("Show 1080p WEB-DL")
        assertFalse(
            AutoplayPick.rememberedPickValid(
                bareWrong, 1, 2, 45, context, "en", candidates = listOf(silent, bareWrong)
            )
        )
        assertFalse(
            AutoplayPick.rememberedPickValid(
                otherSeason, 1, 2, 45, context, "en", candidates = listOf(silent, otherSeason)
            )
        )
    }

    @Test
    fun `E5 explain carries host failure and language demotion, and fence order is stable`() {
        val line = StreamRanker.explain(
            row("Some Film 2024 1080p WEB-DL"),
            preferredLanguage = "en",
            failedRecently = true,
            languageDemoted = true
        )
        assertTrue(line, line.contains("failed-recently"))
        assertTrue(line, line.contains("lang-demoted"))

        val silentDebrid = row(
            "Some Film 2024 1080p WEB-DL",
            url = "https://store-9.torbox.app/download/a.mkv"
        )
        val englishHttp = row(
            "Some Film 2024 1080p WEB-DL ENG",
            url = "https://cdn.example/b.mkv"
        )
        val fenced = SourceAddonPreference.fenceByDebridClass(
            streams = listOf(silentDebrid, englishHttp),
            addonOf = { null },
            debridAddons = emptySet(),
            preferredLanguage = "en"
        )
        assertEquals("the fence keeps English above a silent debrid row", englishHttp, fenced.first())
    }
}
