package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.addon.StreamBehaviorHints
import com.kennyb1201.kbstream.data.player.EpisodeScheme
import com.kennyb1201.kbstream.data.player.SchemeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Whether a source is the episode that was asked for.
 *
 * Reported bug: "Paw Patrol is still playing the wrong episodes", with a
 * diagnostics report in which every session line agreed with the id its stream
 * was resolved for. The identity plumbing was fine; the *file* the add-on
 * handed back for that id was another episode, and auto-play started the head
 * of the list anyway. These tests pin the reading that stops that — and, just
 * as importantly, the cases it must stay silent about, because demoting the
 * everyday unlabeled release would break auto-play everywhere else.
 */
class EpisodeMatchTest {

    private fun stream(
        title: String? = null,
        description: String? = null,
        name: String? = null,
        url: String? = null,
        filename: String? = null
    ) = Stream(
        name = name,
        title = title,
        description = description,
        url = url,
        behaviorHints = filename?.let { StreamBehaviorHints(filename = it) }
    )

    // ── reading the source's own text ────────────────────────────────────────

    @Test
    fun `an SxxExx in the release name is read`() {
        assertEquals(
            EpisodeMatch.Declared(3, 15),
            EpisodeMatch.declared(stream(title = "Paw Patrol S03E15 1080p WEB-DL"))
        )
    }

    @Test
    fun `the spellings add-ons actually emit are all read`() {
        val declared = EpisodeMatch.Declared(3, 15)
        for (name in listOf(
            "Paw Patrol S03E15 1080p",
            "Paw.Patrol.S03.E15.1080p.WEB-DL",
            "Paw Patrol s03e15",
            "Paw Patrol S03 - E15 1080p",
            "Paw Patrol 3x15 1080p",
            "Paw Patrol Season 3 Episode 15",
            "Paw Patrol Season 3 Ep. 15 1080p"
        )) {
            assertEquals("expected $name to name S03E15", declared, EpisodeMatch.declared(stream(title = name)))
        }
    }

    @Test
    fun `a resolution is not a season and an episode`() {
        // "4K x265 1920x1080 DD5.1" is where a careless pattern reads a season
        // and an episode out of a codec line.
        for (name in listOf(
            "Some Film 2024 2160p REMUX x265 DD5.1",
            "Some Film 2024 1080p 1920x1080",
            "Some Film 2024 1080p HEVC 10bit",
            "Some Film 2024"
        )) {
            assertNull(name, EpisodeMatch.declared(stream(title = name)))
        }
    }

    @Test
    fun `a season with no episode names no episode`() {
        // The ordinary season-pack file: it says which season it is, not which
        // episode, and that is unknown rather than wrong.
        val pack = stream(title = "Paw Patrol S03 1080p WEB-DL")
        assertNull(EpisodeMatch.declared(pack))
        assertEquals(EpisodeMatch.Verdict.UNKNOWN, EpisodeMatch.verdict(pack, 3, 30))
    }

    @Test
    fun `the filename in the link is read when nothing else names the episode`() {
        // A direct-link add-on: a badge for a name, and the release name only
        // in the path - percent-encoded, as these links are.
        val linked = stream(
            title = "AIOStreams",
            url = "https://cdn.example/Paw%20Patrol%20S03E15%201080p%20WEB-DL.mkv?token=abc"
        )

        assertEquals(EpisodeMatch.Declared(3, 15), EpisodeMatch.declared(linked))
    }

    @Test
    fun `an absolutely numbered episode is not read as one`() {
        // Releases number a long-running show's episodes absolutely ("S01E1100"
        // for what the metadata calls S22E17). Reading a truncated 110 out of
        // that would invent a mismatch, so nothing is read at all.
        val absolute = stream(title = "One Piece S01E1100 1080p")
        assertNull(EpisodeMatch.declared(absolute))
        assertEquals(EpisodeMatch.Verdict.UNKNOWN, EpisodeMatch.verdict(absolute, 22, 17))
    }

    @Test
    fun `a bare episode number names no season`() {
        val bare = stream(title = "Paw Patrol E15 1080p")
        assertEquals(EpisodeMatch.Declared(null, 15), EpisodeMatch.declared(bare))

        // It can confirm the episode it names and it can say nothing; it can
        // never contradict a request, because it never says which season it is.
        assertEquals(EpisodeMatch.Verdict.MATCHES, EpisodeMatch.verdict(bare, 3, 15))
        assertEquals(EpisodeMatch.Verdict.DIFFERENT, EpisodeMatch.verdict(bare, 3, 16))
    }

    @Test
    fun `the first field that names an episode is the one that counts`() {
        // The picker shows the title above the description, and the two
        // disagreeing is itself the interesting case: the file's own name wins.
        val file = stream(
            title = "Paw Patrol S03E15 1080p",
            description = "Paw Patrol S03E16 720p"
        )
        assertEquals(EpisodeMatch.Declared(3, 15), EpisodeMatch.declared(file))
    }

    // ── the verdict ─────────────────────────────────────────────────────────

    @Test
    fun `the episode asked for matches`() {
        val right = stream(title = "Paw Patrol S03E30 1080p WEB-DL 0.9 GB")
        assertEquals(EpisodeMatch.Verdict.MATCHES, EpisodeMatch.verdict(right, 3, 30))
    }

    @Test
    fun `another episode of the same season is a contradiction`() {
        // The Paw Patrol case: releases of season 3 are named for broadcast
        // half-hours, so the file holding segment 30 is named episode 15.
        val other = stream(title = "Paw Patrol S03E15 1080p WEB-DL")
        assertEquals(EpisodeMatch.Verdict.DIFFERENT, EpisodeMatch.verdict(other, 3, 30))
    }

    @Test
    fun `another season is a contradiction for autoplay`() {
        val otherSeason = stream(title = "Some Show S01E15 1080p")
        assertEquals(EpisodeMatch.Verdict.DIFFERENT, EpisodeMatch.verdict(otherSeason, 3, 15))
        assertEquals(EpisodeMatch.Verdict.DIFFERENT, EpisodeMatch.verdict(otherSeason, 3, 30))
    }

    @Test
    fun `a source that names nothing is not a contradiction`() {
        val unlabeled = stream(title = "Paw Patrol 1080p WEB-DL 8 GB")
        assertEquals(EpisodeMatch.Verdict.UNKNOWN, EpisodeMatch.verdict(unlabeled, 3, 30))
    }

    // ── what auto-play starts ───────────────────────────────────────────────

    @Test
    fun `C1 ranges and multi-episode sets declare every named episode`() {
        val range = EpisodeMatch.declaredIn("Show.S01E02-E05.1080p.mkv")
        assertEquals(1, range?.season)
        assertEquals(setOf(2, 3, 4, 5), range?.episodes)
        assertEquals(EpisodeMatch.Verdict.MATCHES, EpisodeMatch.verdict(stream(title = "Show.S01E02-E05.1080p.mkv"), 1, 3))
        assertEquals(EpisodeMatch.Verdict.DIFFERENT, EpisodeMatch.verdict(stream(title = "Show.S01E02-E05.1080p.mkv"), 1, 6))
        assertTrue(EpisodeMatch.isSeasonPack(stream(title = "Show.S01E02-E05.1080p.mkv"), 44))

        val multi = EpisodeMatch.declaredIn("Show.S01E02E05.1080p.mkv")
        assertEquals(setOf(2, 5), multi?.episodes)
        assertTrue(EpisodeMatch.isSeasonPack(stream(title = "Show.S01E02E05.1080p.mkv"), 44))
    }

    @Test
    fun `C2 bare and other-season rows are different tier`() {
        assertEquals(
            EpisodeMatch.Verdict.DIFFERENT,
            EpisodeMatch.verdict(stream(title = "Show E05 1080p"), 1, 2)
        )
        assertEquals(
            EpisodeMatch.Verdict.DIFFERENT,
            EpisodeMatch.verdict(stream(title = "Show S02E05 1080p"), 1, 2)
        )
    }

    @Test
    fun `C3 bare E02 needs no conflicting season and filename wins over stamped`() {
        assertEquals(EpisodeMatch.Verdict.MATCHES, EpisodeMatch.verdict(stream(title = "Show E02 1080p"), 1, 2))
        assertEquals(
            EpisodeMatch.Verdict.DIFFERENT,
            EpisodeMatch.verdict(stream(title = "Show S02 E02 1080p"), 1, 2)
        )
        val masked = stream(
            title = "Show S01E02 1080p",
            filename = "Show.S01E05.1080p.mkv"
        )
        assertEquals(EpisodeMatch.Declared(1, 5), EpisodeMatch.declared(masked))
        assertEquals(EpisodeMatch.Verdict.DIFFERENT, EpisodeMatch.verdict(masked, 1, 2))
    }

    @Test
    fun `the episode asked for is played over a better-labeled stranger`() {
        // The whole point of the tier: auto-play takes the 480p file that says
        // it is S03E30 over the 4K one that says it is S03E15.
        val stranger = stream(
            title = "Paw Patrol S03E15 2160p REMUX DV HDR 18 GB cached",
            url = "https://store-9.torbox.app/download/a.mkv"
        )
        val asked = stream(
            title = "Paw Patrol S03E30 480p WEB-DL",
            url = "https://host/a.mkv"
        )

        val picked = EpisodeMatch.autoplayPick(listOf(stranger, asked), 3, 30)
        assertEquals(asked, picked)
    }

    @Test
    fun `a source that names nothing still plays when nothing names the episode`() {
        // An unlabeled release may well be the episode; refusing it would stop
        // auto-play for every show whose releases carry no episode numbers.
        val stranger = stream(title = "Paw Patrol S03E15 1080p", url = "https://host/a.mkv")
        val quiet = stream(title = "Paw Patrol 1080p WEB-DL", url = "https://host/b.mkv")

        val picked = EpisodeMatch.autoplayPick(listOf(stranger, quiet), 3, 30)
        assertEquals(quiet, picked)
    }

    @Test
    fun `nothing plays when every source is another episode`() {
        val sources = listOf(
            stream(title = "Paw Patrol S03E15 1080p", url = "https://host/a.mkv"),
            stream(title = "Paw Patrol S03E16 1080p", url = "https://host/b.mkv")
        )

        assertNull(EpisodeMatch.autoplayPick(sources, 3, 30))
        assertTrue(EpisodeMatch.onlyOtherEpisodes(sources, 3, 30))
    }

    @Test
    fun `a movie request keeps the first playable source`() {
        val first = stream(title = "Some Film 2024 1080p", url = "https://host/a.mkv")
        val second = stream(title = "Some Film 2024 720p", url = "https://host/b.mkv")

        assertEquals(first, EpisodeMatch.autoplayPick(listOf(first, second), null, null))
        assertFalse(EpisodeMatch.onlyOtherEpisodes(listOf(first, second), null, null))
    }

    @Test
    fun `a source this app cannot open is never the pick`() {
        val torrent = stream(title = "Paw Patrol S03E30 2160p REMUX")
        val playable = stream(title = "Paw Patrol S03E30 480p", url = "https://host/a.mkv")

        assertEquals(playable, EpisodeMatch.autoplayPick(listOf(torrent, playable), 3, 30))
    }

    // ── season packs ────────────────────────────────────────────────────────

    @Test
    fun `a season pack does not play in place of the episode that was asked for`() {
        // The reported capture, to scale: sources for S03E35 whose head is a
        // 13.48 GB usenet file at 0% availability, the only source naming an
        // episode naming S03E34, and the episode itself 12 minutes long. The
        // pack declares no episode at all, so it read as "says nothing" - the
        // tier auto-play falls back to - and a season plays from its own first
        // episode.
        val pack = stream(
            title = "Paw Patrol S03 COMPLETE 1080p WEB-DL",
            description = "13.48 GB | 3 Mbps | usenet | NZBGeek",
            url = "https://host/pack.nzb"
        )
        val previous = stream(
            title = "Paw Patrol S03E34 1080p WEB-DL",
            description = "716.38 MB | 8 Mbps | EN | debrid",
            url = "https://store-9.torbox.app/download/e34.mkv"
        )

        assertNull(EpisodeMatch.autoplayPick(listOf(pack, previous), 3, 35, 12))
    }

    @Test
    fun `a pack whose size cannot fit the episode is refused on its own`() {
        val pack = stream(
            title = "Paw Patrol S03 COMPLETE 1080p",
            description = "13.48 GB",
            url = "https://host/pack.nzb"
        )

        assertTrue(EpisodeMatch.isSeasonPack(pack, runtimeMinutes = 12))
        assertNull(EpisodeMatch.autoplayPick(listOf(pack), 3, 35, 12))
    }

    @Test
    fun `a season-named pack stays a pack regardless of density`() {
        // C4: a release named for a season (or complete) is a pack even when its
        // size would fit one episode.
        val quiet = stream(
            title = "Paw Patrol S03 1080p WEB-DL",
            description = "716 MB",
            url = "https://host/a.mkv"
        )

        assertTrue(EpisodeMatch.isSeasonPack(quiet, runtimeMinutes = 12))
        assertNull(EpisodeMatch.autoplayPick(listOf(quiet), 3, 35, 12))
    }

    @Test
    fun `with no length to read a size against, the name decides`() {
        val pack = stream(
            title = "Paw Patrol S03 Complete 1080p WEB-DL",
            url = "https://host/pack.nzb"
        )
        val quiet = stream(title = "Paw Patrol 1080p WEB-DL", url = "https://host/a.mkv")

        assertTrue(EpisodeMatch.isSeasonPack(pack, runtimeMinutes = null))
        assertNull(EpisodeMatch.autoplayPick(listOf(pack), 3, 35))
        assertEquals(quiet, EpisodeMatch.autoplayPick(listOf(quiet), 3, 35))
    }

    @Test
    fun `a source that names the episode is played however large it is`() {
        // It says it is the episode, so the size cannot outvote it: the pack
        // rule only ever judges the files that name nothing.
        val remux = stream(
            title = "Paw Patrol S03E35 2160p REMUX",
            description = "13.48 GB",
            url = "https://host/e35.mkv"
        )

        assertEquals(remux, EpisodeMatch.autoplayPick(listOf(remux), 3, 35, 12))
    }

    @Test
    fun `the pack rule does not touch a movie request`() {
        val film = stream(
            title = "Some Film 2024 2160p REMUX",
            description = "60 GB",
            url = "https://host/a.mkv"
        )

        assertFalse(EpisodeMatch.isSeasonPack(film, runtimeMinutes = null))
        assertEquals(film, EpisodeMatch.autoplayPick(listOf(film), null, null, 180))
    }

    // ── the id's own pair ───────────────────────────────────────────────────

    @Test
    fun `the episode a request id names is read from its tail`() {
        assertEquals(3 to 30, EpisodeMatch.requestedFrom("tt3121722:3:30"))
        assertEquals(12 to 5, EpisodeMatch.requestedFrom("kitsu:12:5"))

        assertNull(EpisodeMatch.requestedFrom("tt3121722"))
        assertNull(EpisodeMatch.requestedFrom("tt3121722:3"))
        assertNull(EpisodeMatch.requestedFrom("tt3121722:3:special"))
        assertNull(EpisodeMatch.requestedFrom(null))
    }

    // ── the show an id was written under ────────────────────────────────────

    @Test
    fun `the show a series id was written under is everything before its tail`() {
        assertEquals("tt3121722", EpisodeMatch.seriesRootFrom("tt3121722:7:3"))
        assertEquals("tt4873036", EpisodeMatch.seriesRootFrom(" tt4873036:7:3 "))
        // A show reachable only as "tmdb:<n>" keeps its own colon: the tail is
        // read from the END, so the show part is the rest of the id.
        assertEquals("tmdb:57532", EpisodeMatch.seriesRootFrom("tmdb:57532:7:3"))
    }

    @Test
    fun `an id that names no episode has no show to read`() {
        // The same ids [requestedFrom] refuses: there is no show part to take
        // from an id that does not say which episode it points at, and the
        // caller has to fall back rather than keep a root it guessed.
        assertNull(EpisodeMatch.seriesRootFrom("tt3121722"))
        assertNull(EpisodeMatch.seriesRootFrom("tt3121722:7"))
        assertNull(EpisodeMatch.seriesRootFrom("tt3121722:7:special"))
        assertNull(EpisodeMatch.seriesRootFrom("tt3121722:special:3"))
        assertNull(EpisodeMatch.seriesRootFrom(null))
    }

    // ── the ranker's known-bad tier still comes first ──
    //
    // Reported: "first MATCHES row" ignored the tier the ranker had already
    // applied, so a CAM - or a foreign-dubbed copy, the PAW Patrol report - of
    // the right episode started by itself whenever it was the only row naming
    // the episode. The ranker's promise is that a known-bad copy sits under
    // every honest source; the automatic pick has to keep that promise too.

    @Test
    fun `an honest copy of the episode is played over a sunk one`() {
        val cam = stream(title = "Paw Patrol S03E30 1080p CAM", url = "https://host/cam.mkv")
        val honest = stream(title = "Paw Patrol S03E30 480p WEB-DL", url = "https://host/a.mkv")

        assertEquals(honest, EpisodeMatch.autoplayPick(listOf(cam, honest), 3, 30))
    }

    @Test
    fun `a foreign-dubbed copy does not start over an honest one`() {
        val dubbed = stream(title = "Paw Patrol S03E30 1080p WEB-DL RUS", url = "https://host/ru.mkv")
        val honest = stream(title = "Paw Patrol S03E30 480p WEB-DL", url = "https://host/a.mkv")

        assertEquals(honest, EpisodeMatch.autoplayPick(listOf(dubbed, honest), 3, 30))
    }

    @Test
    fun `a sunk copy is still played when nothing honest is left`() {
        // The tier is a preference, not a filter: a title whose only row is a
        // CAM still has one playable row, exactly as the ranker's list does.
        val cam = stream(title = "Paw Patrol S03E30 1080p CAM", url = "https://host/cam.mkv")

        assertEquals(cam, EpisodeMatch.autoplayPick(listOf(cam), 3, 30))
    }

    // ── a file that says nothing outranks one from another season ──
    //
    // Another season's declaration is UNKNOWN rather than a contradiction, so
    // absolute numbering keeps working - but it is still a declaration, and a
    // file that says nothing at all is the better guess. The two used to share
    // one fallback bucket, so a known other-season row could start ahead of a
    // silent one.

    @Test
    fun `another season is never played in place of the requested episode`() {
        val otherSeason = stream(title = "Paw Patrol S01E30 1080p", url = "https://host/s1.mkv")
        val quiet = stream(title = "Paw Patrol 1080p WEB-DL", url = "https://host/quiet.mkv")

        assertEquals(quiet, EpisodeMatch.autoplayPick(listOf(otherSeason, quiet), 3, 30))
        assertNull(EpisodeMatch.autoplayPick(listOf(otherSeason), 3, 30))
    }

    @Test
    fun `a hash row of this episode counts when the picker asks about other episodes`() {
        // The notice and the pick have to read one candidate set: a list whose
        // URL rows are all another episode but whose hash rows include this one
        // is not "only other episodes".
        val urlOther = stream(title = "Paw Patrol S03E31 1080p", url = "https://host/a.mkv")
        val hashAsked = Stream(title = "Paw Patrol S03E30 1080p", infoHash = "abc123")

        assertFalse(EpisodeMatch.onlyOtherEpisodes(listOf(urlOther, hashAsked), 3, 30))
        assertEquals(hashAsked, EpisodeMatch.autoplayPick(listOf(urlOther, hashAsked), 3, 30))
    }

    // ── continuing the same provider (audit S-F4) ────────────────────────────

    private fun grouped(title: String, group: String, url: String) = Stream(
        title = title,
        url = url,
        behaviorHints = StreamBehaviorHints(bingeGroup = group)
    )

    private val preferGroup: (Stream) -> Boolean = { it.bingeGroup == "torrentio|4k" }

    @Test
    fun `the binge identity decides between two copies of the same episode`() {
        val other = grouped("Paw Patrol S03E30 1080p", "aio|1080p", "https://host/a.mkv")
        val same = grouped("Paw Patrol S03E30 1080p", "torrentio|4k", "https://host/b.mkv")

        // The reorder alone would leave this to list order; the pick reads the
        // identity, so the provider this session has been continuing with wins
        // wherever it sits in the list.
        assertEquals(
            same,
            EpisodeMatch.autoplayPick(listOf(other, same), 3, 30, preferBinge = preferGroup)
        )
        assertEquals(
            other,
            EpisodeMatch.autoplayPick(listOf(other, same), 3, 30)
        )
    }

    @Test
    fun `a declared episode still beats a silent file from the same provider`() {
        // The decided limit (S-F4): continuity is a tie-break INSIDE a tier. A
        // same-provider file that names no episode is still an unknown file, and
        // a file that names this very episode is not - so the declared row wins
        // even though it belongs to the provider the session was leaving.
        val declared = grouped("Paw Patrol S03E30 1080p", "aio|1080p", "https://host/a.mkv")
        val silent = grouped("Paw Patrol 1080p WEB-DL", "torrentio|4k", "https://host/b.mkv")

        assertEquals(
            declared,
            EpisodeMatch.autoplayPick(listOf(declared, silent), 3, 30, preferBinge = preferGroup)
        )
    }

    @Test
    fun `between two silent rows the identity still decides`() {
        // Neither names an episode, so the tier is the same and the tie-break is
        // all that is left: the provider being continued wins.
        val silentOther = grouped("Paw Patrol 1080p WEB-DL", "aio|1080p", "https://host/a.mkv")
        val silentSame = grouped("Paw Patrol 2160p WEB-DL", "torrentio|4k", "https://host/b.mkv")

        assertEquals(
            silentSame,
            EpisodeMatch.autoplayPick(
                listOf(silentOther, silentSame),
                3,
                30,
                preferBinge = preferGroup
            )
        )
    }

    // ── segment-numbering equivalence (F1/F2/F3/F6) ─────────────────────────

    private fun ctx(
        runtime: Int? = null,
        scheme: EpisodeScheme? = null,
        seasonCount: Int? = null,
        orderActive: Boolean = false,
        declarations: List<Int> = emptyList()
    ) = EpisodeMatch.Context(
        runtimeMinutes = runtime,
        scheme = scheme,
        seasonCount = seasonCount,
        orderActive = orderActive,
        seasonDeclarations = declarations
    )

    private fun sp(factor: Int) = EpisodeScheme(SchemeKind.SEGMENTS_PER_FILE, factor)
    private fun fe(factor: Int) = EpisodeScheme(SchemeKind.FILES_PER_EPISODE, factor)

    @Test
    fun `a short segment request matches the declared broadcast bundle`() {
        val file = stream(
            title = "Paw Patrol S03E15 1080p WEB-DL",
            url = "https://host/a.mkv"
        )
        val context = ctx(runtime = 12, seasonCount = 50)

        assertEquals(EpisodeMatch.Verdict.MATCHES, EpisodeMatch.verdict(file, 3, 30, context))
        assertEquals(EpisodeMatch.Verdict.MATCHES, EpisodeMatch.verdict(file, 3, 29, context))
        val equivalence = EpisodeMatch.equivalence(file, 3, 30, context)
        assertEquals(SchemeKind.SEGMENTS_PER_FILE, equivalence?.kind)
        assertEquals(2, equivalence?.factor)
        assertEquals(listOf(29, 30), equivalence?.coveredEpisodes)
        assertEquals("Covers S03E29\u2013S03E30", EpisodeMatch.coversLabel(equivalence!!, 3))
        assertEquals(file, EpisodeMatch.autoplayPick(listOf(file), 3, 30, 12, context = context))
        assertFalse(EpisodeMatch.onlyOtherEpisodes(listOf(file), 3, 30, context))
    }

    @Test
    fun `E02 requested with E01 declared is the same bundle`() {
        val file = stream(
            title = "Paw Patrol S03E01 1080p",
            url = "https://host/a.mkv"
        )
        assertEquals(
            EpisodeMatch.Verdict.MATCHES,
            EpisodeMatch.verdict(file, 3, 2, ctx(runtime = 12))
        )
    }

    @Test
    fun `segment equivalence keeps its strict guards`() {
        val file = stream(title = "Paw Patrol S03E15 1080p", url = "https://host/a.mkv")
        val nextFile = stream(title = "Paw Patrol S03E16 1080p", url = "https://host/b.mkv")

        // Exact arithmetic only: D16 holds 31/32, not 30.
        assertEquals(
            EpisodeMatch.Verdict.DIFFERENT,
            EpisodeMatch.verdict(nextFile, 3, 30, ctx(runtime = 12))
        )
        // Vendor guard: a normal 42-minute show never reaches equivalence.
        assertEquals(
            EpisodeMatch.Verdict.DIFFERENT,
            EpisodeMatch.verdict(file, 3, 30, ctx(runtime = 42))
        )
        // Unknown runtime with no stored scheme stays strict.
        assertEquals(
            EpisodeMatch.Verdict.DIFFERENT,
            EpisodeMatch.verdict(file, 3, 30, ctx())
        )
        // Season count, when known, rejects a bundle beyond the season shape.
        assertEquals(
            EpisodeMatch.Verdict.DIFFERENT,
            EpisodeMatch.verdict(file, 3, 30, ctx(runtime = 12, seasonCount = 28))
        )
        // The original guard list: with segment runtime the equivalent row now
        // picks; a truly different list still notices.
        val segment = ctx(runtime = 12)
        assertEquals(
            file,
            EpisodeMatch.autoplayPick(listOf(file, nextFile), 3, 30, 12, context = segment)
        )
        assertFalse(EpisodeMatch.onlyOtherEpisodes(listOf(file, nextFile), 3, 30, segment))
        assertTrue(EpisodeMatch.onlyOtherEpisodes(listOf(nextFile), 3, 30, segment))
        assertNull(EpisodeMatch.autoplayPick(listOf(nextFile), 3, 30, 12, context = segment))
    }

    @Test
    fun `a persisted scheme uses its factor with no runtime inference or corroboration`() {
        val file = stream(title = "Paw Patrol S03E15 1080p", url = "https://host/a.mkv")
        assertEquals(
            EpisodeMatch.Verdict.MATCHES,
            EpisodeMatch.verdict(file, 3, 30, ctx(scheme = sp(2)))
        )
        assertEquals(
            EpisodeMatch.Verdict.DIFFERENT,
            EpisodeMatch.verdict(file, 3, 31, ctx(scheme = sp(2)))
        )

        val sp3File = stream(title = "Paw Patrol S03E11 1080p", url = "https://host/c.mkv")
        assertEquals(
            EpisodeMatch.Verdict.MATCHES,
            EpisodeMatch.verdict(sp3File, 3, 31, ctx(scheme = sp(3)))
        )
        // No factor-2 guess on top of a learned factor 3.
        val sp3Other = stream(title = "Paw Patrol S03E16 1080p", url = "https://host/d.mkv")
        assertEquals(
            EpisodeMatch.Verdict.DIFFERENT,
            EpisodeMatch.verdict(sp3Other, 3, 31, ctx(scheme = sp(3)))
        )
    }

    @Test
    fun `specials and bare episode declarations never become equivalents`() {
        val special = stream(title = "Paw Patrol S00E01 1080p", url = "https://host/a.mkv")
        assertNull(EpisodeMatch.equivalence(special, 0, 2, ctx(runtime = 12)))
        assertEquals(
            EpisodeMatch.Verdict.DIFFERENT,
            EpisodeMatch.verdict(special, 0, 2, ctx(runtime = 12))
        )

        val bare = stream(title = "Paw Patrol E15 1080p", url = "https://host/b.mkv")
        assertNull(EpisodeMatch.equivalence(bare, 3, 30, ctx(runtime = 12)))
        assertEquals(
            EpisodeMatch.Verdict.DIFFERENT,
            EpisodeMatch.verdict(bare, 3, 30, ctx(runtime = 12))
        )

        val otherSeason = stream(title = "Paw Patrol S02E15 1080p", url = "https://host/c.mkv")
        assertNull(EpisodeMatch.equivalence(otherSeason, 3, 30, ctx(runtime = 12)))
        assertEquals(
            EpisodeMatch.Verdict.DIFFERENT,
            EpisodeMatch.verdict(otherSeason, 3, 30, ctx(runtime = 12))
        )

        val pack = stream(
            title = "Paw Patrol S03 COMPLETE 1080p",
            description = "13.48 GB",
            url = "https://host/pack.nzb"
        )
        assertEquals(
            EpisodeMatch.Verdict.UNKNOWN,
            EpisodeMatch.verdict(pack, 3, 30, ctx(runtime = 12))
        )
    }

    @Test
    fun `a pack-sized file is not a bundle equivalent`() {
        val packLike = stream(
            title = "Paw Patrol S03E15 COMPLETE 1080p",
            description = "13.48 GB",
            url = "https://host/a.mkv"
        )
        assertNull(EpisodeMatch.equivalence(packLike, 3, 30, ctx(runtime = 12)))
        assertEquals(
            EpisodeMatch.Verdict.DIFFERENT,
            EpisodeMatch.verdict(packLike, 3, 30, ctx(runtime = 12))
        )
    }

    @Test
    fun `the odd finale bundle clamps to its single real segment`() {
        val file = stream(title = "Paw Patrol S03E24 1080p", url = "https://host/a.mkv")
        val context = ctx(runtime = 12, seasonCount = 47)
        assertEquals(EpisodeMatch.Verdict.MATCHES, EpisodeMatch.verdict(file, 3, 47, context))
        val equivalence = EpisodeMatch.equivalence(file, 3, 47, context)
        assertEquals(listOf(47), equivalence?.coveredEpisodes)
        assertEquals("Covers S03E47", EpisodeMatch.coversLabel(equivalence!!, 3))
        // Past the end of the season is never equivalent.
        assertEquals(EpisodeMatch.Verdict.DIFFERENT, EpisodeMatch.verdict(file, 3, 48, context))
    }

    @Test
    fun `a persisted files-per-episode scheme covers both split files`() {
        val context = ctx(scheme = fe(2), runtime = 22)
        val first = stream(title = "CatDog S01E29 1080p", url = "https://host/a.mkv")
        val second = stream(title = "CatDog S01E30 1080p", url = "https://host/b.mkv")
        val next = stream(title = "CatDog S01E31 1080p", url = "https://host/c.mkv")
        assertEquals(EpisodeMatch.Verdict.MATCHES, EpisodeMatch.verdict(first, 1, 15, context))
        assertEquals(EpisodeMatch.Verdict.MATCHES, EpisodeMatch.verdict(second, 1, 15, context))
        assertEquals(EpisodeMatch.Verdict.DIFFERENT, EpisodeMatch.verdict(next, 1, 15, context))
        assertEquals(listOf(15), EpisodeMatch.equivalence(second, 1, 15, context)?.coveredEpisodes)
    }

    @Test
    fun `unlearned reverse equivalence requires list corroboration`() {
        val file = stream(title = "CatDog S01E30 1080p", url = "https://host/a.mkv")
        // Bare arithmetic (42-minute show, E15 vs E30) stays DIFFERENT.
        assertEquals(
            EpisodeMatch.Verdict.DIFFERENT,
            EpisodeMatch.verdict(file, 1, 15, ctx(runtime = 42))
        )
        // The chosen signal: another source in the same doubled range.
        val corroborated = ctx(runtime = 22, declarations = listOf(29, 30))
        assertEquals(EpisodeMatch.Verdict.MATCHES, EpisodeMatch.verdict(file, 1, 15, corroborated))
        assertEquals(SchemeKind.FILES_PER_EPISODE, EpisodeMatch.equivalence(file, 1, 15, corroborated)?.kind)
        assertEquals(
            EpisodeMatch.Verdict.MATCHES,
            EpisodeMatch.verdict(file, 1, 15, ctx(runtime = 22, declarations = listOf(30, 30)))
        )
        assertEquals(
            EpisodeMatch.Verdict.DIFFERENT,
            EpisodeMatch.verdict(file, 1, 15, ctx(runtime = 22, declarations = listOf(30)))
        )
    }

    @Test
    fun `an active alternate order disables segment equivalence`() {
        val file = stream(title = "Paw Patrol S03E15 1080p", url = "https://host/a.mkv")
        val context = ctx(runtime = 12, scheme = sp(2), orderActive = true, seasonCount = 50)
        assertNull(EpisodeMatch.equivalence(file, 3, 30, context))
        assertEquals(EpisodeMatch.Verdict.DIFFERENT, EpisodeMatch.verdict(file, 3, 30, context))
        // A plain translated match still works.
        val translated = stream(title = "Paw Patrol S03E30 1080p", url = "https://host/b.mkv")
        assertEquals(EpisodeMatch.Verdict.MATCHES, EpisodeMatch.verdict(translated, 3, 30, context))
    }

    @Test
    fun `rank explain prints the equivalence range and trace names the reason`() {
        val file = stream(title = "Paw Patrol S03E15 1080p", url = "https://host/a.mkv")
        val context = ctx(runtime = 12, seasonCount = 50)
        val line = StreamRanker.explain(
            file,
            episode = 3 to 30,
            runtimeMinutes = 12,
            context = context,
            preferredLanguage = "en"
        )
        assertTrue(line, line.contains("[S03E15 = S03E29+E30]"))

        val wrong = stream(title = "Paw Patrol S03E16 1080p", url = "https://host/b.mkv")
        val wrongLine = StreamRanker.explain(
            wrong,
            episode = 3 to 30,
            runtimeMinutes = 12,
            context = context,
            preferredLanguage = "en"
        )
        assertTrue(wrongLine, wrongLine.contains("[S03E16 != S03E30]"))

        val asked = stream(title = "Paw Patrol S03E30 1080p", url = "https://host/c.mkv")
        val trace = AutoplayTrace.line(
            picked = asked,
            candidates = listOf(file, asked),
            season = 3,
            episode = 30,
            cap = AutoPlayQuality.CAP_AUTO,
            context = context
        )
        assertTrue(trace, trace.contains("segment-equivalent"))
    }
}
