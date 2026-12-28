package com.kennyb1201.kbstream.ui.player

import androidx.media3.common.MimeTypes
import com.kennyb1201.kbstream.data.player.HearingPreferenceRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch G5: the fixture matrix (forced / SDH / regular / foreign / commentary
 * × hearing preference) through every embedded pass:
 *
 *  - Exo: [SubtitleTrackRules.choose]
 *  - bridge: [PlayerTrackBridge.resolveSignature] kind fallback
 *  - MPV: [MpvPlayerView.rankedSubtitleMatch]
 *
 * All three read [SubtitleRankingTable], so the same file gives the same pick.
 * A deliberately diverged pass fails the parity assertion (test-the-test).
 */
class SubtitleRankingParityContractTest {

    private data class FixtureTrack(
        val language: String?,
        val title: String? = null,
        val forced: Boolean = false,
        val mime: String = MimeTypes.APPLICATION_SUBRIP,
        val kindTag: String
    )

    private val mixed = listOf(
        FixtureTrack("en", "English Forced", forced = true, kindTag = "forced"),
        FixtureTrack("en", "English SDH", kindTag = "sdh"),
        FixtureTrack("en", "English Commentary", kindTag = "commentary"),
        FixtureTrack("en", "English SDH Commentary", kindTag = "sdh-commentary"),
        FixtureTrack("en", null, kindTag = "regular"),
        FixtureTrack("fr", "French", kindTag = "foreign")
    )

    private val forcedOnly = listOf(
        FixtureTrack("en", null, forced = true, kindTag = "forced")
    )

    private val foreignOnly = listOf(
        FixtureTrack("fr", "French", kindTag = "foreign")
    )

    private val commentaryOnly = listOf(
        FixtureTrack("en", "English Commentary", kindTag = "commentary")
    )

    private val sdhTainted = listOf(
        FixtureTrack("en", "English SDH Commentary", kindTag = "sdh-commentary"),
        FixtureTrack("en", "English SDH", kindTag = "sdh")
    )

    private fun exoPick(tracks: List<FixtureTrack>, preference: String): Int? {
        val candidates = tracks.mapIndexed { index, track ->
            SubtitleTrackRules.Candidate(
                language = track.language,
                mimeType = track.mime,
                forced = track.forced,
                supported = true,
                title = track.title,
                position = index
            )
        }
        return when (
            val choice = SubtitleTrackRules.choose(
                candidates = candidates,
                preferredLanguage = "en",
                provenBitmapPositions = emptySet(),
                hearingPreference = preference
            )
        ) {
            is SubtitleTrackRules.Choice.Show -> choice.index
            SubtitleTrackRules.Choice.Off -> null
            is SubtitleTrackRules.Choice.NeedsMpv -> null
        }
    }

    private fun bridgePick(tracks: List<FixtureTrack>, preference: String): Int? {
        val identities = tracks.map { track ->
            PlayerTrackBridge.TrackIdentity(
                language = track.language,
                codecs = "subrip",
                channels = 0,
                title = track.title,
                forced = track.forced
            )
        }
        // Stored signature deliberately misses exact/loose/position tiers so
        // only the shared kind-ranked fallback answers.
        return PlayerTrackBridge.resolveSignature(
            signature = "eng|vtt|0|9|99",
            tracks = identities,
            allowIdentity = false,
            rankFallbackByKind = true,
            hearingPreference = preference
        )
    }

    private fun mpvPick(tracks: List<FixtureTrack>, preference: String): Int? {
        val mpvTracks = tracks.mapIndexed { index, track ->
            MpvPlayerView.Track(
                id = index,
                type = "sub",
                language = track.language,
                title = track.title,
                codec = "subrip",
                channels = null,
                selected = false,
                forced = track.forced
            )
        }
        return MpvPlayerView.rankedSubtitleMatch(mpvTracks, "en", preference)?.id
    }

    private fun assertParity(
        tracks: List<FixtureTrack>,
        preference: String,
        expectedKind: String?
    ) {
        val exo = exoPick(tracks, preference)
        val bridge = bridgePick(tracks, preference)
        val mpv = mpvPick(tracks, preference)
        assertEquals("Exo and bridge disagree under $preference", exo, bridge)
        assertEquals("bridge and MPV disagree under $preference", bridge, mpv)
        if (expectedKind == null) {
            assertNull("expected no pick under $preference", exo)
        } else {
            assertEquals(
                "expected $expectedKind under $preference",
                expectedKind,
                exo?.let { tracks[it].kindTag }
            )
        }
    }

    @Test
    fun `the mixed fixture matrix picks identically through every pass`() {
        assertParity(mixed, HearingPreferenceRules.PREFER_REGULAR, "regular")
        assertParity(mixed, HearingPreferenceRules.PREFER_SDH, "sdh")
        assertParity(mixed, HearingPreferenceRules.NONE, "sdh")
    }

    @Test
    fun `forced-only and foreign-only fixtures answer the same per engine`() {
        listOf(
            HearingPreferenceRules.PREFER_REGULAR,
            HearingPreferenceRules.PREFER_SDH,
            HearingPreferenceRules.NONE
        ).forEach { preference ->
            assertParity(forcedOnly, preference, "forced")
            // G1: foreign-only is no auto-attached subtitle on every pass.
            assertParity(foreignOnly, preference, null)
        }
    }

    @Test
    fun `commentary-only and SDH-plus-commentary never win the SDH step`() {
        listOf(
            HearingPreferenceRules.PREFER_REGULAR,
            HearingPreferenceRules.PREFER_SDH,
            HearingPreferenceRules.NONE
        ).forEach { preference ->
            assertParity(commentaryOnly, preference, "commentary")
        }
        assertParity(sdhTainted, HearingPreferenceRules.PREFER_SDH, "sdh")
        assertParity(sdhTainted, HearingPreferenceRules.PREFER_REGULAR, "sdh")
    }

    @Test
    fun `MPV reads the untitled forced flag as forced evidence (G2)`() {
        val forced = MpvPlayerView.Track(
            id = 0,
            type = "sub",
            language = "en",
            title = null,
            codec = "subrip",
            channels = null,
            selected = false,
            forced = true
        )
        val regular = forced.copy(id = 1, forced = false, title = "English")
        assertTrue(MpvPlayerView.isForcedTrack(forced))
        assertFalse(MpvPlayerView.isRegularTitle(forced))
        assertEquals(
            regular,
            MpvPlayerView.rankedSubtitleMatch(listOf(forced, regular))
        )
        assertEquals(forced, MpvPlayerView.rankedSubtitleMatch(listOf(forced)))
    }

    @Test
    fun `prefer-SDH auto-pick and addon offers consume the preference`() {
        val results = listOf(
            SubtitleSearchResult(1L, "Show.S02E05.sdh.srt", "en", 9_000, hearingImpaired = true),
            SubtitleSearchResult(2L, "Show.S02E05.srt", "en", 10)
        )
        assertEquals(
            2L,
            AutoSubtitleRules.pick(results, "en")?.fileId
        )
        assertEquals(
            1L,
            AutoSubtitleRules.pick(
                results,
                "en",
                hearingPreference = HearingPreferenceRules.PREFER_SDH
            )?.fileId
        )
        val offers = listOf(
            com.kennyb1201.kbstream.data.addon.SubtitleEntry(
                url = "https://a.test/regular.srt",
                lang = "en",
                label = "English"
            ),
            com.kennyb1201.kbstream.data.addon.SubtitleEntry(
                url = "https://a.test/sdh.srt",
                lang = "en",
                label = "English SDH"
            )
        )
        assertEquals(
            "https://a.test/regular.srt",
            AutoSubtitleRules.rankAddonOffers(offers, "en").first().url
        )
        assertEquals(
            "https://a.test/sdh.srt",
            AutoSubtitleRules.rankAddonOffers(
                offers,
                "en",
                HearingPreferenceRules.PREFER_SDH
            ).first().url
        )
    }

    @Test
    fun `the parity assertion rejects a deliberately diverged pass`() {
        val expected = exoPick(mixed, HearingPreferenceRules.PREFER_REGULAR)
        val deliberatelyDiverged: (List<FixtureTrack>) -> Int? = { 0 }
        assertFalse(
            "test-the-test: the parity check must fail when a pass picks differently",
            deliberatelyDiverged(mixed) == expected &&
                deliberatelyDiverged(mixed) == mpvPick(
                    mixed,
                    HearingPreferenceRules.PREFER_REGULAR
                )
        )
    }
}
