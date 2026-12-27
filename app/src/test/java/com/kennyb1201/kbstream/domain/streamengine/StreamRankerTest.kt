package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.addon.StreamBehaviorHints
import com.kennyb1201.kbstream.data.addon.StreamDrm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The ordering behind the source picker and behind auto-play, which takes the
 * head of this list.
 *
 * Reported bug: the ranker "always has a problematic stream as number one" -
 * the stream that then started by itself and stalled, buffered, or played a CAM
 * capture with an impressive resolution label. Each test below pins one of the
 * ways that used to happen.
 */
class StreamRankerTest {

    private fun stream(
        title: String?,
        url: String? = null,
        name: String? = null,
        infoHash: String? = null,
        videoSize: Long? = null
    ) = Stream(
        name = name,
        title = title,
        url = url,
        infoHash = infoHash,
        behaviorHints = videoSize?.let { StreamBehaviorHints(videoSize = it) }
    )

    /** Order of the whole list, so a tie is caught as well as a head. */
    private fun order(vararg streams: Stream): List<Stream> = StreamRanker.rank(streams.toList(), preferredLanguage = "en")

    /** Order for a series request that named this episode. */
    private fun orderFor(
        season: Int,
        episode: Int,
        vararg streams: Stream
    ): List<Stream> = StreamRanker.rank(streams.toList(), season to episode, preferredLanguage = "en")

    /**
     * The score the diagnostics line reports, so a scoring test reads the number
     * the order was actually built from instead of a second copy of the
     * arithmetic. The parameters mirror [StreamRanker.rank]'s.
     */
    private fun scoreOf(
        stream: Stream,
        dolbyVisionUseful: Boolean = true,
        runtimeMinutes: Int? = null
    ): Int {
        val line = StreamRanker.explain(
            stream,
            dolbyVisionUseful = dolbyVisionUseful,
            runtimeMinutes = runtimeMinutes,
            preferredLanguage = "en"
        )
        val match = Regex("""score=(-?\d+)""").find(line)
        assertTrue("no score in: $line", match != null)
        return match!!.groupValues[1].toInt()
    }

    // ── The episode asked for ──
    //
    // Reported bug: "Paw Patrol is still playing the wrong episodes", with a
    // diagnostics report whose session lines all agreed with the id the stream
    // was resolved for. TMDB splits that show's seasons into single 12-minute
    // segments while its releases are named for broadcast half-hours, so the
    // add-on can match no release for the episode asked for and returns
    // something else - which auto-play then started, because the head of this
    // list is what it takes.

    @Test
    fun `the episode asked for heads the list over another episode`() {
        val stranger = stream(
            "Paw Patrol S03E15 2160p REMUX DV HDR 18 GB",
            url = "https://store-9.torbox.app/download/a.mkv"
        )
        val asked = stream("Paw Patrol S03E30 480p WEB-DL", url = "https://host/a.mkv")

        // A debrid-served 4K of the wrong episode still sits under an honest
        // 480p of the right one: content before labels, the same argument the
        // known-bad tier makes.
        assertEquals(listOf(asked, stranger), orderFor(3, 30, stranger, asked))
    }

    @Test
    fun `a source that names no episode outranks one that names another`() {
        val other = stream("Paw Patrol S03E15 1080p WEB-DL 8 GB", url = "https://host/a.mkv")
        val unlabeled = stream("Paw Patrol 1080p WEB-DL", url = "https://host/b.mkv")

        assertEquals(listOf(unlabeled, other), orderFor(3, 30, other, unlabeled))
    }

    @Test
    fun `a movie request is ordered exactly as before`() {
        // No episode in the request, so every source is in the same episode
        // tier and the labels decide - which is the whole ranker as it was.
        val small = stream("Some Film 2024 480p", url = "https://host/a.mkv")
        val big = stream("Some Film 2024 2160p REMUX", url = "https://host/b.mkv")

        assertEquals(listOf(big, small), order(small, big))
        assertEquals(listOf(big, small), StreamRanker.rank(listOf(small, big), null, preferredLanguage = "en"))
    }

    @Test
    fun `explain names the episode the file declares`() {
        val line = StreamRanker.explain(
            stream("Paw Patrol S03E15 1080p WEB-DL", url = "https://host/a.mkv"),
            3 to 30,
            preferredLanguage = "en"
        )

        assertTrue(line, line.contains("other-episode"))
        assertTrue(line, line.contains("[S03E15 != S03E30]"))
    }

    @Test
    fun `explain reports a source that declares the episode asked for`() {
        val line = StreamRanker.explain(
            stream("Paw Patrol S03E30 1080p WEB-DL", url = "https://host/a.mkv"),
            3 to 30,
            preferredLanguage = "en"
        )

        assertTrue(line, line.contains("[S03E30]"))
        assertTrue(line, !line.contains("other-episode"))
    }

    @Test
    fun `explain falls back to the description when the add-on sends no title`() {
        // AIOStreams and friends put the release name in `description` and
        // leave `title` empty, so every reported source line read "(no title)"
        // - the one field that answers "which file did it play?".
        val line = StreamRanker.explain(
            Stream(
                name = "AIOStreams",
                description = "Paw.Patrol.S03E15.1080p.WEB-DL.mkv",
                url = "https://host/a.mkv"
            ),
            preferredLanguage = "en"
        )

        assertTrue(line, line.contains("Paw.Patrol.S03E15"))
        assertTrue(line, !line.contains("(no title)"))
    }

    @Test
    fun `a high-resolution CAM never heads the list`() {
        val cam = stream("Some Film 2024 2160p CAM x264", url = "https://host/cam.mkv")
        val web = stream("Some Film 2024 1080p WEB-DL", url = "https://host/web.mkv")

        // The 2160p label used to be worth 200 points against the CAM penalty
        // of 300, so a "4K CAM" could outrank a real 1080p web release.
        assertEquals(listOf(web, cam), order(cam, web))
    }

    @Test
    fun `a webrip is an ordinary source, not a cam`() {
        val webrip = stream("Some Film 2024 1080p WEBRip x265", url = "https://host/webrip.mkv")
        val cam = stream("Some Film 2024 1080p CAM", url = "https://host/cam.mkv")

        // WEBRip was penalized by the same rule as CAM, which pushed good web
        // releases below unlabeled ones.
        assertEquals(listOf(webrip, cam), order(cam, webrip))
    }

    @Test
    fun `a 3D pair sits under a plain release`() {
        val sbs = stream("Some Film 2024 1080p HSBS 3D", url = "https://host/3d.mkv")
        val plain = stream("Some Film 2024 1080p", url = "https://host/plain.mkv")

        // A doubled, squashed picture on a TV without a 3D mode.
        assertEquals(listOf(plain, sbs), order(sbs, plain))
    }

    @Test
    fun `a sample or a trailer clip sits under an honest release`() {
        for (trap in listOf("1080p SAMPLE", "Official Trailer", "1080p Teaser")) {
            val clip = stream("Some Film 2024 $trap", url = "https://host/clip.mkv")
            val real = stream("Some Film 2024 720p", url = "https://host/real.mkv")

            assertEquals(
                "expected the $trap clip to rank below the release",
                listOf(real, clip),
                order(clip, real)
            )
        }
    }

    @Test
    fun `quality that lives only in the link still counts`() {
        // A direct-link addon: short title, and the release name only in the
        // path - exactly where the badge packs look, and where the ranker used
        // to look nowhere.
        val linked = stream(
            "Some Film (2024)",
            url = "https://host/Movies/Some%20Film%20(2024)%201080p%20BluRay.mkv"
        )
        val declared = stream("Some Film 2024 720p", url = "https://host/720.mkv")

        assertEquals(listOf(linked, declared), order(declared, linked))
    }

    @Test
    fun `a dvdrip does not read as Dolby Vision`() {
        // "dv" was matched as a substring, so DVDRip collected the Dolby Vision
        // bonus (+30) over a release that declared nothing.
        val plain = stream("Some Film 1999", url = "https://host/a.mkv")
        val dvdrip = stream("Some Film 1999 DVDRip XviD", url = "https://host/b.mkv")

        // Equal scores, so the stable sort must leave the addon's order alone.
        assertEquals(listOf(plain, dvdrip), order(plain, dvdrip))
    }

    @Test
    fun `a real Dolby Vision label does count`() {
        val dv = stream("Some Film 2024 1080p WEB-DL DV", url = "https://host/dv.mkv")
        val sdr = stream("Some Film 2024 1080p WEB-DL", url = "https://host/sdr.mkv")

        assertEquals(listOf(dv, sdr), order(sdr, dv))
    }

    @Test
    fun `an unplayable torrent can never outrank a playable link`() {
        // This app has no torrent engine, so an infoHash-only entry cannot play
        // at all. Playability is a tier of its own, not a score bonus.
        val torrent = stream(
            "Some Film 2024 2160p REMUX DV HDR",
            infoHash = "8f3c1d2e4b5a69788796a5b4c3d2e1f0"
        )
        val playable = stream("Some Film 2024 720p", url = "https://host/720.mkv")

        assertEquals(listOf(playable, torrent), order(torrent, playable))
    }

    @Test
    fun `even a CAM outranks an unplayable torrent`() {
        // The strongest form of the rule: "can this app open it" beats every
        // quality question, including the CAM penalty.
        val cam = stream("Some Film 2024 2160p CAM", url = "https://host/cam.mkv")
        val torrent = stream(
            "Some Film 2024 2160p REMUX",
            infoHash = "8f3c1d2e4b5a69788796a5b4c3d2e1f0"
        )

        assertEquals(listOf(cam, torrent), order(torrent, cam))
    }

    @Test
    fun `the bigger release wins inside one quality tier`() {
        val big = stream("Some Film 2024 1080p WEB-DL 15.4 GB", url = "https://host/big.mkv")
        val small = stream("Some Film 2024 1080p WEB-DL 1.4 GB", url = "https://host/small.mkv")

        assertEquals(listOf(big, small), order(small, big))
    }

    @Test
    fun `the server's own size hint beats a size written in the name`() {
        val hinted = stream(
            "Some Film 2024 1080p WEB-DL",
            url = "https://host/hinted.mkv",
            videoSize = 12L * 1024 * 1024 * 1024
        )
        val smallish = stream("Some Film 2024 1080p WEB-DL 1 GB", url = "https://host/name.mkv")

        assertEquals(listOf(hinted, smallish), order(smallish, hinted))
    }

    @Test
    fun `a megabyte or terabyte release is measured, not ignored`() {
        // Only "N gb" used to match, so anything listed in MB or TB scored as
        // if it declared no size at all.
        val megabyte = stream("Some Film 2024 480p 700 MB", url = "https://host/sd.mkv")
        val unlabeled = stream("Some Film 2024 480p", url = "https://host/plain.mkv")

        assertEquals(listOf(megabyte, unlabeled), order(unlabeled, megabyte))

        val terabyte = stream("Some Film 2024 2160p REMUX 1.2 TB", url = "https://host/huge.mkv")
        val gigabytes = stream("Some Film 2024 2160p REMUX 8 GB", url = "https://host/big.mkv")

        assertEquals(listOf(terabyte, gigabytes), order(gigabytes, terabyte))
    }

    @Test
    fun `an instant source wins the tie`() {
        val cached = stream("Some Film 2024 1080p WEB-DL \u26a1 cached", url = "https://host/c.mkv")
        val uncached = stream("Some Film 2024 1080p WEB-DL", url = "https://host/u.mkv")

        assertEquals(listOf(cached, uncached), order(uncached, cached))
    }

    // ── Availability: the criterion the sorted addons sort on first ──
    //
    // Reported bug: with AIOStreams (regex + SEL) configured, its own ordering
    // was better than this ranker's. The divergence was availability - a
    // debrid add-on puts the copy it already holds on top, and a re-sort by
    // resolution alone walks a 4K that has to find its swarm back over it.

    @Test
    fun `an uncached line does not collect the cached bonus`() {
        // "Uncached" contains "cached", so a stream that spelled out that it
        // was NOT ready collected the instant bonus for saying so - the claim
        // read backwards, in the branch that decides the head of the list.
        val spelledOut = stream("Some Film 2024 1080p WEB-DL Uncached", url = "https://host/a.mkv")
        val silent = stream("Some Film 2024 1080p WEB-DL", url = "https://host/b.mkv")

        assertEquals(listOf(spelledOut, silent), order(spelledOut, silent))

        // The cached twin still wins, so the word boundary did not disarm the
        // signal it was meant to protect.
        val cached = stream("Some Film 2024 1080p WEB-DL Cached", url = "https://host/c.mkv")
        assertEquals(listOf(cached, silent), order(silent, cached))
    }

    @Test
    fun `a cached copy outranks a higher-resolution uncached one`() {
        val cached = stream("Some Film 2024 1080p WEB-DL cached", url = "https://host/c.mkv")
        val uncached4k = stream("Some Film 2024 2160p REMUX DV HDR", url = "https://host/u4k.mkv")

        // A 4K that has to find peers stalls; the 1080p the debrid service
        // already holds starts now. This is the order AIOStreams returns.
        assertEquals(listOf(cached, uncached4k), order(uncached4k, cached))
    }

    @Test
    fun `the debrid completion marker counts as cached`() {
        val marked = stream("Some Film 2024 1080p WEB-DL [RD+]", url = "https://host/rd.mkv")
        val plain4k = stream("Some Film 2024 2160p REMUX DV HDR", url = "https://host/4k.mkv")

        assertEquals(listOf(marked, plain4k), order(plain4k, marked))
    }

    @Test
    fun `availability cannot lift a cam over an honest release`() {
        // The reason availability is a tier under the known-bad one instead of
        // a bigger bonus: a *cached* CAM would otherwise be handed the top spot
        // it was originally kept out of.
        val cachedCam = stream("Some Film 2024 1080p CAM cached", url = "https://host/cam.mkv")
        val honest = stream("Some Film 2024 480p", url = "https://host/sd.mkv")

        assertEquals(listOf(honest, cachedCam), order(cachedCam, honest))
    }

    // ── Debrid-served: whose link is it, not what does it claim ──
    //
    // Reported rule: a link the viewer's own debrid service serves has to head
    // the list. The picker kept putting a scraper addon's direct hoster links
    // (PenguPlay) above the TorBox copies AIOStreams sent, because who serves
    // the bytes is written nowhere the score looks - and the label comparison
    // then handed the top spot to the bigger resolution label.

    @Test
    fun `a debrid-served link heads a plain hoster link`() {
        val debrid = stream(
            "Some Film 2024 1080p WEB-DL 6 GB",
            url = "https://store-9.torbox.app/download/abc/Some.Film.2024.1080p.mkv"
        )
        val hoster = stream(
            "Some Film 2024 2160p REMUX DV HDR 18 GB",
            url = "https://cdn.pengu.example/Some.Film.2024.2160p.mkv"
        )

        // The hoster link is the bigger, better-labeled file and it still sits
        // second: the debrid link is a completed file on a CDN, the other is one
        // hoster's copy of the same film.
        assertEquals(listOf(debrid, hoster), order(hoster, debrid))
    }

    @Test
    fun `every debrid service's own host counts, not only TorBox`() {
        // One rule covers the account rather than naming the one service this
        // was reported with.
        for (link in listOf(
            "https://real-debrid.com/d/ABC123",
            "https://www.premiumize.me/download/abc123",
            "https://alldebrid.com/f/abc123",
            "https://debrid-link.com/dl/abc123",
            "https://offcloud.com/cloud/download/abc123",
            "https://put.io/v2/files/1/download"
        )) {
            val debrid = stream("Some Film 2024 1080p WEB-DL", url = link)
            val hoster = stream(
                "Some Film 2024 2160p REMUX DV HDR 18 GB",
                url = "https://cdn.pengu.example/4k.mkv"
            )

            assertEquals(
                "expected $link to head the list",
                listOf(debrid, hoster),
                order(hoster, debrid)
            )
        }
    }

    @Test
    fun `the debrid completion tag counts on the addon's own host too`() {
        // Some addons proxy the debrid stream and never expose the service's
        // domain; the tag they print is then the only evidence that the viewer's
        // own account is serving it.
        val tagged = stream(
            "Some Film 2024 1080p WEB-DL [TB+]",
            url = "https://aiostreams.example/proxy/abc.mkv"
        )
        val hoster = stream(
            "Some Film 2024 2160p REMUX DV HDR 18 GB",
            url = "https://cdn.pengu.example/4k.mkv"
        )

        assertEquals(listOf(tagged, hoster), order(hoster, tagged))
    }

    @Test
    fun `a plain hoster link is not debrid-served`() {
        // Same labels, same kind of host: nothing here for the ranker to
        // separate, so the addon's own order survives.
        val first = stream("Some Film 2024 1080p WEB-DL", url = "https://cdn.pengu.example/a.mkv")
        val second = stream("Some Film 2024 1080p WEB-DL", url = "https://cdn.othercdn.example/b.mkv")

        assertEquals(listOf(first, second), order(first, second))
    }

    @Test
    fun `a debrid-served cam still sits under an honest release`() {
        // The debrid tier sits under the known-bad one for a reason: being
        // served by a service the viewer pays for is not a license to hand a CAM
        // the top spot it was kept out of.
        val debridCam = stream(
            "Some Film 2024 1080p CAM",
            url = "https://store-9.torbox.app/download/cam.mkv"
        )
        val honest = stream("Some Film 2024 480p", url = "https://cdn.pengu.example/sd.mkv")

        assertEquals(listOf(honest, debridCam), order(debridCam, honest))
    }

    @Test
    fun `explain names the debrid tier`() {
        val line = StreamRanker.explain(
            stream(
                "Some Film 2024 1080p WEB-DL",
                url = "https://store-9.torbox.app/download/abc/a.mkv"
            ),
            preferredLanguage = "en"
        )

        assertTrue(line, line.contains("debrid-served"))
    }

    // ── Which add-on sent it ──
    //
    // Reported bug: a debrid-first add-on's links lost to finicky hoster links
    // (AIOStreams 193 under Flix-Streams 195). AIOStreams resolves through the
    // viewer's account, so its entries are debrid-served - but at rank time the
    // link names no debrid host and carries no completion tag, so both URL-based
    // signals stayed silent and the entry was scored on its labels alone. The
    // addon it came from is a fact the caller already holds, and that is what the
    // ranker now reads.

    /** Order with the debrid-addon facts the resolve path passes in. */
    private fun orderWithAddons(
        addonOf: (Stream) -> String?,
        debridAddons: Set<String>,
        vararg streams: Stream
    ): List<Stream> = StreamRanker.rank(
        streams.toList(),
        addonOf = addonOf,
        debridAddons = debridAddons,
        preferredLanguage = "en"
    )

    @Test
    fun `a debrid-backed addon's entry heads a higher-scoring hoster link`() {
        val aiostreams = stream(
            "Some Film 2024 1080p WEB-DL",
            url = "https://aiostreams.example/resolve/abc123",
            infoHash = "0f1e2d3c4b5a69788796a5b4c3d2e1f00112233a"
        )
        val hoster = stream(
            "Some Film 2024 2160p REMUX DV HDR 18 GB",
            url = "https://cdn.pengu.example/4k.mkv"
        )

        assertEquals(
            listOf(aiostreams, hoster),
            orderWithAddons(
                addonOf = { s -> if (s === aiostreams) "AIOStreams" else "Flix-Streams" },
                debridAddons = setOf("aiostreams"),
                hoster,
                aiostreams
            )
        )
    }

    @Test
    fun `with no debrid add-on set the bigger label still wins`() {
        // The default path, and the behaviour every other caller keeps: nothing
        // is treated as debrid, so the 4K hoster link heads the list on points.
        val aiostreams = stream(
            "Some Film 2024 1080p WEB-DL",
            url = "https://aiostreams.example/resolve/abc123",
            infoHash = "0f1e2d3c4b5a69788796a5b4c3d2e1f00112233a"
        )
        val hoster = stream(
            "Some Film 2024 2160p REMUX DV HDR 18 GB",
            url = "https://cdn.pengu.example/4k.mkv"
        )

        assertEquals(listOf(hoster, aiostreams), order(hoster, aiostreams))
        assertEquals(
            listOf(hoster, aiostreams),
            orderWithAddons(
                addonOf = { s -> if (s === aiostreams) "AIOStreams" else "Flix-Streams" },
                debridAddons = emptySet(),
                hoster,
                aiostreams
            )
        )
    }

    @Test
    fun `an add-on nothing is known about is not lifted`() {
        // The set is the whole signal: naming some other add-on must change
        // nothing, or the tier would promote every scraper that passes through.
        val scraper = stream(
            "Some Film 2024 1080p WEB-DL",
            url = "https://somehoster.example/f/abc.mkv"
        )
        val hoster = stream(
            "Some Film 2024 2160p REMUX DV HDR 18 GB",
            url = "https://cdn.pengu.example/4k.mkv"
        )

        assertEquals(
            listOf(hoster, scraper),
            orderWithAddons(
                addonOf = { s -> if (s === scraper) "Some Hoster" else "Flix-Streams" },
                debridAddons = setOf("aiostreams"),
                hoster,
                scraper
            )
        )
    }

    @Test
    fun `the addon name is matched however it is spelled`() {
        // The picker carries an addon's display name and the resolve carries the
        // manifest name, so the key is normalized on both sides (the same
        // spelling the memory tier uses).
        val entry = stream(
            "Some Film 2024 1080p WEB-DL",
            url = "https://aiostreams.example/resolve/abc123"
        )
        val hoster = stream(
            "Some Film 2024 2160p REMUX DV HDR 18 GB",
            url = "https://cdn.pengu.example/4k.mkv"
        )

        for (spelling in listOf("AIOStreams", "aiostreams", "AIO-Streams", "AIOSTREAMS")) {
            assertEquals(
                "expected $spelling to be recognized as the debrid add-on",
                listOf(entry, hoster),
                orderWithAddons(
                    addonOf = { s -> if (s === entry) spelling else "Flix-Streams" },
                    debridAddons = setOf("aiostreams"),
                    hoster,
                    entry
                )
            )
        }
    }

    @Test
    fun `an entry this app cannot open still sits under a playable link`() {
        // Playability outranks every other tier, the debrid one included: a
        // hash-only AIOStreams entry has no engine here at all (it is resolved
        // by nothing), so being debrid-backed may not lift it over a link that
        // opens right now. This is the same rule that keeps a hash-only 4K under
        // a playable 480p, and the addon-aware debrid tier does not change it.
        val hashOnly = stream(
            "Some Film 2024 1080p WEB-DL",
            infoHash = "0f1e2d3c4b5a69788796a5b4c3d2e1f00112233a"
        )
        val playable = stream(
            "Some Film 2024 1080p WEB-DL",
            url = "https://cdn.pengu.example/a.mkv"
        )

        assertEquals(
            listOf(playable, hashOnly),
            orderWithAddons(
                addonOf = { _ -> "AIOStreams" },
                debridAddons = setOf("aiostreams"),
                playable,
                hashOnly
            )
        )
    }

    @Test
    fun `explain names the debrid tier for an addon-backed entry too`() {
        val entry = stream(
            "Some Film 2024 1080p WEB-DL",
            url = "https://aiostreams.example/resolve/abc123"
        )

        val line = StreamRanker.explain(
            entry,
            addonOf = { _ -> "AIOStreams" },
            debridAddons = setOf("aiostreams"),
            preferredLanguage = "en"
        )

        assertTrue(line, line.contains("debrid-served"))
        // And with no set it is not claimed: the report has to explain the order
        // that was actually built.
        val without = StreamRanker.explain(entry, addonOf = { _ -> "AIOStreams" }, preferredLanguage = "en")
        assertTrue(without, !without.contains("debrid-served"))
    }

    @Test
    fun `a direct debrid link needs no addon information`() {
        // The URL rule is untouched: any source whose own link is served by a
        // debrid service is still debrid-served, whoever sent it.
        val debrid = stream(
            "Some Film 2024 1080p WEB-DL",
            url = "https://store-9.torbox.app/download/abc/a.mkv"
        )
        val hoster = stream(
            "Some Film 2024 2160p REMUX DV HDR 18 GB",
            url = "https://cdn.pengu.example/4k.mkv"
        )

        assertEquals(listOf(debrid, hoster), order(hoster, debrid))
        assertEquals(
            listOf(debrid, hoster),
            orderWithAddons(
                addonOf = { _ -> "Some Scraper" },
                debridAddons = emptySet(),
                hoster,
                debrid
            )
        )
    }

    // ── Peers ──

    @Test
    fun `the swarm decides between two otherwise equal uncached copies`() {
        val busy = stream("Some Film 2024 1080p WEB-DL \uD83D\uDC65 240 seeders", url = "https://host/busy.mkv")
        val quiet = stream("Some Film 2024 1080p WEB-DL \uD83D\uDC65 4 seeders", url = "https://host/quiet.mkv")

        assertEquals(listOf(busy, quiet), order(quiet, busy))
    }

    @Test
    fun `the plain seeders wording is read too`() {
        val busy = stream("Some Film 2024 1080p WEB-DL 52 seeders", url = "https://host/busy.mkv")
        val quiet = stream("Some Film 2024 1080p WEB-DL 2 seeders", url = "https://host/quiet.mkv")

        assertEquals(listOf(busy, quiet), order(quiet, busy))

        val labeled = stream("Some Film 2024 720p Seeders: 30", url = "https://host/labeled.mkv")
        val bare = stream("Some Film 2024 720p", url = "https://host/bare.mkv")

        assertEquals(listOf(labeled, bare), order(bare, labeled))
    }

    @Test
    fun `copies the ranker cannot separate keep the addon's order`() {
        // The other half of the contract, and the whole reason the toggle
        // exists: where this ranker has no opinion, a list an addon already
        // sorted (AIOStreams + SEL) is handed back exactly as it arrived.
        val first = stream("Some Film 2024 1080p WEB-DL", url = "https://host/1.mkv")
        val second = stream("Some Film 2024 1080p WEB-DL", url = "https://host/2.mkv")

        assertEquals(listOf(first, second), order(first, second))
    }

    @Test
    fun `a link with no playable scheme and no hash is dropped`() {
        // Nothing here can open a magnet link, so it is not an option at all -
        // not a low-ranked one.
        val magnet = stream("Some Film 2024 2160p REMUX", url = "magnet:?xt=urn:btih:abcdef")

        assertTrue(StreamRanker.rank(listOf(magnet), preferredLanguage = "en").isEmpty())
    }

    @Test
    fun `a foreign-dubbed release sits under an English one`() {
        val dubbed = stream(
            "Some Film 2024 1080p WEB-DL Hindi Dubbed 10 GB",
            url = "https://host/dub.mkv"
        )
        val english = stream("Some Film 2024 1080p WEB-DL 3 GB", url = "https://host/en.mkv")

        // Every quality label is present on the dub, so it used to head the
        // list and then play in the wrong language.
        assertEquals(listOf(english, dubbed), order(dubbed, english))
    }

    @Test
    fun `a hardcoded-subtitle copy sits under a clean one`() {
        val hc = stream("Some Film 2024 1080p HC HDRip", url = "https://host/hc.mkv")
        val clean = stream("Some Film 2024 1080p WEB-DL", url = "https://host/clean.mkv")

        // "HC" is subtitles burned into the picture; the release is otherwise a
        // normal 1080p, so nothing used to keep it off the head.
        assertEquals(listOf(clean, hc), order(hc, clean))
    }

    @Test
    fun `a screener or cam variant sits under an honest release`() {
        for (trap in listOf("1080p PreDVD", "1080p DVDScr", "2160p NEWCAM")) {
            val fake = stream("Some Film 2024 $trap", url = "https://host/fake.mkv")
            val real = stream("Some Film 2024 720p", url = "https://host/real.mkv")

            assertEquals(
                "expected the $trap copy to rank below the release",
                listOf(real, fake),
                order(fake, real)
            )
        }
    }

    @Test
    fun `a resolution the file's size cannot support does not head the list`() {
        val fake4k = stream("Some Film 2024 2160p WEB-DL 700 MB", url = "https://host/fake.mkv")
        val real1080p = stream("Some Film 2024 1080p WEB-DL 8 GB", url = "https://host/real.mkv")

        // "4K" on a sub-2GB file is an upscale or a mislabel, not a 4K release.
        assertEquals(listOf(real1080p, fake4k), order(fake4k, real1080p))
    }

    @Test
    fun `an unlabeled size is not treated as a fake`() {
        // Nothing to contradict the label, so the real 4K release keeps its win.
        val uhd = stream("Some Film 2024 2160p REMUX DV", url = "https://host/uhd.mkv")
        val hd = stream("Some Film 2024 1080p WEB-DL", url = "https://host/hd.mkv")

        assertEquals(listOf(uhd, hd), order(hd, uhd))
    }

    @Test
    fun `a cached copy marked for any debrid service outranks a plain 4K link`() {
        // The bracketed tag is spelled with whatever service the viewer
        // configured. Only `[RD+]` and `[TB+]` used to count, so a Premiumize or
        // AllDebrid account got no availability signal at all and its cached
        // copies were ranked on labels alone - which is how a direct 4K link the
        // box cannot buffer kept heading the list over the cached copy the
        // viewer's own add-on had deliberately put first.
        val cached = stream(
            "Some Film 2024 1080p WEB-DL [PM+]",
            url = "https://debrid.example/download/abc"
        )
        val plain4k = stream("Some Film 2024 2160p REMUX DV HDR", url = "https://host/plain.mkv")

        assertEquals(listOf(cached, plain4k), order(plain4k, cached))
    }

    @Test
    fun `an unbracketed tag other than rd or tb is not a cache claim`() {
        // Only the two well-known bare spellings count: inside a release name a
        // bare "xx+" says nothing about availability, and treating every one of
        // them as a cache claim would hand the top spot to whichever file
        // happened to carry the noisiest name. Equal tiers and equal scores, so
        // the add-on's own order survives - which is the ranker's contract.
        val noisy = stream("Some Film 2024 1080p WEB-DL XV+", url = "https://host/a.mkv")
        val quiet = stream("Some Film 2024 1080p WEB-DL", url = "https://host/b.mkv")

        assertEquals(listOf(noisy, quiet), order(noisy, quiet))
    }

    @Test
    fun `explain names the tiers and the score`() {
        val cached = stream(
            "Some Film 2024 1080p WEB-DL [AD+] cached",
            url = "https://debrid.example/download/xyz"
        )
        val line = StreamRanker.explain(cached, preferredLanguage = "en")

        assertTrue(line, line.startsWith("playable"))
        assertTrue(line, line.contains("instant"))
        assertTrue(line, line.contains("score="))
        assertTrue(line, line.contains("Some Film 2024 1080p WEB-DL"))
    }

    @Test
    fun `explain reports an entry this app cannot open at all`() {
        val hashOnly = stream("Some Film 2024 2160p REMUX", infoHash = "0f1e2d3c4b5a")
        val line = StreamRanker.explain(hashOnly, preferredLanguage = "en")

        assertTrue(line, line.startsWith("hash-only"))
    }

    @Test
    fun `the head of the list is the stream auto-play starts`() {
        // The picker and auto-play both take the head, which is why the tests
        // above are written as whole-list assertions.
        val streams = listOf(
            stream("Some Film 2024 1080p CAM", url = "https://host/cam.mkv"),
            stream("Some Film 2024 1080p WEB-DL 8 GB", url = "https://host/web.mkv"),
            stream("Some Film 2024 720p HDTV", url = "https://host/hdtv.mkv")
        )

        assertEquals("https://host/web.mkv", StreamRanker.rank(streams, preferredLanguage = "en").first().url)
    }

    // ── Resolution is not a device question ──
    //
    // The ranker used to demote 4K below 1080p on a box reporting under 2.5 GB
    // of RAM, reading RAM as a proxy for "can this decode 4K". Field,
    // 2026-10-11: 4K plays on all of Kenny's devices, 50 GB files included - the
    // 2 GB TV stick among them. The proxy was wrong, and demoting on it
    // overrode the viewer; the way to prefer a smaller stream is Settings ->
    // auto-play quality cap (`max_auto_play_quality`, see [AutoPlayQuality]), a
    // pick rule that never touches this list. So the 4K copy heads its own
    // title's 1080p on every box, whatever its size.

    @Test
    fun `the 4K copy outranks the same title's 1080p on every box`() {
        val uhd = stream("Some Film 2024 2160p REMUX DV 40 GB", url = "https://host/4k.mkv")
        val hd = stream("Some Film 2024 1080p WEB-DL 6 GB", url = "https://host/1080.mkv")

        assertEquals(listOf(uhd, hd), order(uhd, hd))
        // The add-on's own order does not save the 1080p either: resolution is
        // the stronger fact on hardware of any size.
        assertEquals(listOf(uhd, hd), order(hd, uhd))
    }

    @Test
    fun `4K still outranks 720p`() {
        val uhd = stream("Some Film 2024 2160p WEB-DL 8 GB", url = "https://host/4k.mkv")
        val hd = stream("Some Film 2024 720p HDTV 1 GB", url = "https://host/720.mkv")

        assertEquals(listOf(uhd, hd), order(uhd, hd))
    }

    // ── Dolby Vision, where it can be shown ──
    //
    // Reported: a DV copy was promoted on the label alone. On a box with no DV
    // decoder - and for a viewer who told Settings their display has no DV - it
    // is not the better release: it is the one the player has to strip, or a
    // pink/green screen on exactly this hardware.

    private fun orderForDv(
        dolbyVisionUseful: Boolean,
        vararg streams: Stream
    ): List<Stream> = StreamRanker.rank(streams.toList(), dolbyVisionUseful = dolbyVisionUseful, preferredLanguage = "en")

    @Test
    fun `a Dolby Vision copy is not promoted where it cannot be shown`() {
        val dv = stream("Some Film 2024 1080p WEB-DL DV", url = "https://host/dv.mkv")
        val hdr10 = stream("Some Film 2024 1080p WEB-DL HDR10", url = "https://host/hdr.mkv")

        // Where DV can be shown, its label is worth exactly what HDR10's is:
        // the two releases are level, so the addon's own order survives.
        assertEquals(scoreOf(hdr10), scoreOf(dv))
        assertEquals(listOf(hdr10, dv), order(hdr10, dv))

        // No DV decoder (or the viewer's "my display has no DV" override): the
        // label no longer carries the copy over its HDR10 fallback, whatever
        // order the addon sent them in.
        assertEquals(
            "the DV part of the HDR bonus is the only thing that changed",
            scoreOf(dv) - 30,
            scoreOf(dv, dolbyVisionUseful = false)
        )
        assertEquals(listOf(hdr10, dv), orderForDv(false, dv, hdr10))
    }

    @Test
    fun `HDR10 keeps its bonus on a box with no Dolby Vision`() {
        val hdr10 = stream("Some Film 2024 1080p WEB-DL HDR10", url = "https://host/hdr.mkv")
        val plain = stream("Some Film 2024 1080p WEB-DL", url = "https://host/plain.mkv")

        assertEquals(
            "a static grade every HDR panel can render is not gated on a DV probe",
            scoreOf(hdr10),
            scoreOf(hdr10, dolbyVisionUseful = false)
        )
        assertEquals(30, scoreOf(hdr10, dolbyVisionUseful = false) - scoreOf(plain))
    }

    @Test
    fun `a dvdrip is neither a DV label nor touched by the DV gate`() {
        val dvdrip = stream("Some Film 1999 DVDRip XviD", url = "https://host/a.mkv")

        assertEquals(
            "\"dv\" stays word-bounded, so the gate cannot read a DVD rip as" +
                " Dolby Vision either",
            scoreOf(dvdrip),
            scoreOf(dvdrip, dolbyVisionUseful = false)
        )
    }

    // ── Density, not bulk ──
    //
    // Reported: the size nudge was raw GB, so it rewarded long runtimes. 4 GB
    // is a healthy 45-minute episode (5.3 GB/h) and a thin two-hour film
    // (2 GB/h), and the score could not tell the two apart.

    @Test
    fun `the same file is worth more per hour at 45 minutes than at two hours`() {
        val file = stream("Some Show S01E01 1080p WEB-DL 4 GB", url = "https://host/a.mkv")

        assertTrue(
            "45 minutes makes the same 4 GB a denser encode: 5.3 GB/h against" +
                " 2 GB/h",
            scoreOf(file, runtimeMinutes = 45) > scoreOf(file, runtimeMinutes = 120)
        )
    }

    @Test
    fun `an unknown runtime still scores the raw size`() {
        val big = stream("Some Film 2024 1080p WEB-DL 15 GB", url = "https://host/big.mkv")
        val small = stream("Some Film 2024 1080p WEB-DL 2 GB", url = "https://host/small.mkv")

        // No runtime in the request: the bulk nudge decides, exactly as it did
        // before the density reading existed.
        assertEquals(listOf(big, small), order(small, big))
        assertTrue(scoreOf(big) > scoreOf(small))
        assertEquals(
            "a runtime of 0 is no runtime: it must not take the density path",
            scoreOf(big, runtimeMinutes = null),
            scoreOf(big, runtimeMinutes = 0)
        )
    }

    @Test
    fun `a remux-tier density caps at the size nudge's ceiling`() {
        val thirty = stream("Some Show S01E01 2160p REMUX 30 GB", url = "https://host/a.mkv")
        val hundred = stream("Some Show S01E01 2160p REMUX 100 GB", url = "https://host/b.mkv")

        // ~40 GB/h and ~133 GB/h: both past the 10 GB/h cap, so they tie at the
        // same +30 the 20 GB size cap awards - where an uncapped density nudge
        // would have dragged the 100 GB file to the head on bytes alone.
        assertEquals(scoreOf(thirty, runtimeMinutes = 45), scoreOf(hundred, runtimeMinutes = 45))
        assertEquals(
            listOf(thirty, hundred),
            StreamRanker.rank(listOf(thirty, hundred), runtimeMinutes = 45, preferredLanguage = "en")
        )
    }

    // ── A bad copy, and the copy that fixes it ──
    //
    // Reported: the head of the list went to a release the scene had already
    // flagged as bad, while the PROPER that corrected it sat two rows down.
    // "NUKED" and "PROPER" are the scene's own verdicts on a copy, and the
    // ranker read neither: the nuked original carried every quality label and a
    // big size, so it scored like a real release.

    @Test
    fun `a release the scene nuked sinks as a class`() {
        val nuked = stream(
            "Some Show S01E01 1080p NUKED WEB-DL 8 GB",
            url = "https://host/a.mkv"
        )
        val honest = stream("Some Show S01E01 480p WEB-DL", url = "https://host/b.mkv")

        // Sunk like a CAM, not penalized: on labels alone the nuked copy wins
        // every comparison, and no bonus can promise "under every honest source".
        assertEquals(listOf(honest, nuked), order(nuked, honest))
        assertTrue(StreamRanker.explain(nuked, preferredLanguage = "en").contains("known-bad"))
    }

    @Test
    fun `the proper that fixes a nuked release is not sunk with it`() {
        // A PROPER describes itself by naming what it replaces: "nuked for bad
        // audio". That entry IS the fix, and sinking it would leave the bad copy
        // it corrects as the best of the two.
        val proper = stream(
            "Some Show S01E01 1080p PROPER WEB-DL",
            url = "https://host/a.mkv",
            name = "Some Show S01E01 1080p PROPER WEB-DL nuked for bad audio"
        )
        // Both entries carry a name and a title, so the only difference between
        // them is the fix itself.
        val original = stream(
            "Some Show S01E01 1080p WEB-DL",
            url = "https://host/b.mkv",
            name = "Some Show S01E01 1080p WEB-DL"
        )

        val line = StreamRanker.explain(proper, preferredLanguage = "en")
        assertTrue(line, !line.contains("known-bad"))
        assertEquals(
            "the fix beats the identical original by the fix bonus and no more",
            15,
            scoreOf(proper) - scoreOf(original)
        )
        assertEquals(listOf(proper, original), order(original, proper))
    }

    @Test
    fun `a film whose title carries the word proper gets no fix bonus`() {
        val titled = stream("A Proper Introduction 2024", url = "https://host/a.mkv")
        val same = stream("A Proper Introduction 2024", url = "https://host/b.mkv")
        val without = stream("A Introduction 2024", url = "https://host/a.mkv")

        // The tag only means anything next to the encode it describes: with no
        // release name in the text, the word is part of a title and pays nothing.
        assertEquals(scoreOf(without), scoreOf(titled))
        assertEquals(scoreOf(same), scoreOf(titled))
        assertTrue(!StreamRanker.explain(titled, preferredLanguage = "en").contains("known-bad"))
    }

    @Test
    fun `the fix tag is read whole, not out of the middle of a word`() {
        val wordy = stream("Some Film 2024 1080p WEB-DL Improperly Named", url = "https://host/a.mkv")
        val plain = stream("Some Film 2024 1080p WEB-DL Named", url = "https://host/b.mkv")

        assertEquals(scoreOf(plain), scoreOf(wordy))
    }

    @Test
    fun `a nuked copy of a lower quality still sinks under an honest one`() {
        // The tier is not the score's business: a nuked 1080p WEB-DL does not
        // outrank an honest 480p because it carries better labels.
        val nuked = stream("Some Film 2024 1080p BluRay NUKED 12 GB", url = "https://host/a.mkv")
        val honest = stream("Some Film 2024 720p WEBRip", url = "https://host/b.mkv")

        assertEquals(listOf(honest, nuked), order(nuked, honest))
    }

    // ── The audio the copy declares ──
    //
    // Reported: two otherwise identical copies - one tagged EN, one silent about
    // its audio - scored the same, so the tie fell to whichever the addon listed
    // first. In an English-first app the tagged one is the safer pick.

    @Test
    fun `a copy that declares english audio is lifted over one that says nothing`() {
        val tagged = stream("Some Film 2024 1080p WEB-DL EN", url = "https://host/a.mkv")
        val silent = stream("Some Film 2024 1080p WEB-DL", url = "https://host/b.mkv")

        assertEquals(10, scoreOf(tagged) - scoreOf(silent))
        assertEquals(listOf(tagged, silent), order(silent, tagged))
        // The silent copy is not punished for saying nothing - only lifted one is.
        assertEquals(
            "the untagged copy keeps the score it always had",
            scoreOf(silent),
            scoreOf(stream("Some Film 2024 1080p WEB-DL", url = "https://host/c.mkv"))
        )
    }

    @Test
    fun `the audio nudge never outvotes a resolution`() {
        val small = stream("Some Film 2024 720p WEB-DL english", url = "https://host/a.mkv")
        val big = stream("Some Film 2024 1080p WEB-DL", url = "https://host/b.mkv")

        assertTrue(
            "the SCORE still puts resolution first: a 720p EN cannot leapfrog a" +
                " 1080p with no language tag by its label alone",
            scoreOf(big) > scoreOf(small)
        )
        // The list order changed with 6918 F3: language is a tier above the
        // score, so the English row heads it even at 720p. The score keeps the
        // old promise; the tier is the deliberate override.
        assertEquals(listOf(small, big), order(small, big))
    }

    @Test
    fun `a title that carries the word english collects the nudge like a tag`() {
        val titled = stream("The English Patient 1996 1080p WEB-DL", url = "https://host/a.mkv")
        val without = stream("The Patient 1996 1080p WEB-DL", url = "https://host/b.mkv")

        // Accepted rather than guarded: "english" standing alone is still an
        // English-language film, and two copies of one film share the word, so
        // they collect it together or not at all.
        assertEquals(10, scoreOf(titled) - scoreOf(without))
    }

    @Test
    fun `the language tag is read whole, not out of the middle of a word`() {
        val extended = stream("Some Film 2024 1080p WEB-DL Extended", url = "https://host/a.mkv")
        val plain = stream("Some Film 2024 1080p WEB-DL", url = "https://host/b.mkv")

        // "Extended" holds "en", but not as a word: no boundary between the t and
        // the e, so it pays nothing.
        assertEquals(scoreOf(plain), scoreOf(extended))
    }

    // ── Foreign dubs across languages, not just the Indic set ──
    //
    // Reported: PAW Patrol autoplay kept starting Russian-dubbed copies. The
    // player's track menu showed Russian labels and Russian was the only audio
    // in the file, so no in-player fix exists - the bug was which row
    // auto-play took. The ranker knew no Russian marker at all, so the dub
    // scored like an honest release (1080p WEB-DL, big size, debrid-cached).
    // The whole tag set is audited here so the next language does not arrive
    // the same way.

    /** Every audited AUDIO tag, in the spelling real releases use. */
    private val foreignDubTags = listOf(
        "RUS", "RuDub", "UKR", "POL", "CZE", "SLO", "SVK", "GER", "DEU",
        "FRE", "FRA", "ITA", "SPA", "ESP", "DUT", "NLD", "TUR", "JPN",
        "KOR", "BUL", "SRP", "HRV", "HEB", "FAS", "Farsi"
    )

    @Test
    fun `every audited foreign-dub tag sinks an otherwise identical copy`() {
        // Same title, resolution and size, no debrid state on either row: the
        // only difference is the tag, so the tag is what moves the row - the
        // tier's promise, not a score comparison.
        for (tag in foreignDubTags) {
            val dubbed = stream(
                "Paw Patrol S03E15 1080p WEB-DL $tag 3 GB",
                url = "https://host/dub.mkv"
            )
            val honest = stream("Paw Patrol S03E15 1080p WEB-DL 3 GB", url = "https://host/en.mkv")

            assertEquals("expected $tag to sink its copy", listOf(honest, dubbed), order(dubbed, honest))
            assertTrue(
                "expected $tag to read as known-bad",
                StreamRanker.explain(dubbed, preferredLanguage = "en").contains("known-bad")
            )
        }
    }

    @Test
    fun `a russian dub with better labels still sits under an honest 480p`() {
        // The reported row shape: a debrid-served 4K remux of the right episode
        // with a Russian dub, which is exactly what every label-based rule
        // preferred before there was a marker for it.
        val dub = stream(
            "Paw Patrol S03E15 2160p REMUX RUS 18 GB",
            url = "https://store-9.torbox.app/download/a.mkv"
        )
        val honest = stream("Paw Patrol S03E15 480p WEB-DL", url = "https://host/b.mkv")

        assertEquals(listOf(honest, dub), order(dub, honest))
    }

    @Test
    fun `english subtitles are not an english audio declaration`() {
        // Reversed by spec 2026-12-17: a subtitle clause names the subtitle
        // language only, so a RUS-tagged row with English subtitles is still a
        // foreign-audio dub. The explain line records the subtitle-only signal.
        val dub = stream(
            "Paw Patrol S03E15 1080p WEB-DL RUS english subtitles 4 GB",
            url = "https://host/a.mkv"
        )
        val honest = stream("Paw Patrol S03E15 480p WEB-DL", url = "https://host/b.mkv")

        val line = StreamRanker.explain(dub, preferredLanguage = "en")
        assertTrue("subtitle English does not exempt a RUS dub: $line", line.contains("known-bad"))
        assertTrue("the subtitle-only signal is named: $line", line.contains("evidence=eng-subs-only"))
        assertEquals(listOf(honest, dub), order(dub, honest))
    }

    @Test
    fun `titles that merely name a language still order by quality`() {
        // The other half of the admission rule: a marker may only sink when it
        // is a tag, never when it is the title. Each of these titles' own rows
        // carry the same words, so they must stay honest and separate on
        // quality alone.
        val titles = listOf(
            "The Italian Job 2003",
            "Russian Doll S01E01",
            "My Big Fat Greek Wedding 2002",
            "The Danish Girl 2015",
            "Norwegian Wood 2010",
            "Chinese Zodiac 2012",
            "The Rum Diary 2011",
            "Tai Chi Zero 2012",
            "Dan in Real Life 2007"
        )

        for (title in titles) {
            val hd = stream("$title 1080p WEB-DL 4 GB", url = "https://host/hd.mkv")
            val sd = stream("$title 720p WEB-DL 4 GB", url = "https://host/sd.mkv")

            assertFalse(
                "$title: a release of the title must not sink for its own name",
                StreamRanker.explain(hd, preferredLanguage = "en").contains("known-bad")
            )
            assertEquals(
                "$title must order by quality among its own releases",
                listOf(hd, sd),
                order(sd, hd)
            )
        }
    }

    @Test
    fun `bare dual and multi audio are an assumption, not proof of English`() {
        // Spec 2026-12-17 F3: dual/multi with no named languages assumes
        // English-bearing (tier 2, above silent) but never matches an explicit
        // ENG row (tier 3), and is never known-bad on the assumption alone.
        val plain = stream("Some Film 2024 1080p WEB-DL 4 GB", url = "https://host/a.mkv")
        val explicit = stream("Some Film 2024 1080p WEB-DL ENG 4 GB", url = "https://host/c.mkv")

        for (marker in listOf("Dual Audio", "Dual-Audio", "Multi Audio", "MULTi")) {
            val multi = stream("Some Film 2024 1080p WEB-DL $marker 4 GB", url = "https://host/b.mkv")
            val line = StreamRanker.explain(multi, preferredLanguage = "en")

            assertFalse(
                "$marker must not sink on the assumption alone: $line",
                line.contains("known-bad")
            )
            assertTrue("$marker records the assumption: $line", line.contains("evidence=dual-assumed"))
            assertEquals(
                "$marker sits below explicit ENG and above silent",
                listOf(explicit, multi, plain),
                order(plain, multi, explicit)
            )
        }
    }

    @Test
    fun `an english-tagged copy still heads an untagged one`() {
        // The other half of the foreign-dub rule is untouched by this audit.
        val tagged = stream("Some Film 2024 1080p WEB-DL ENG 4 GB", url = "https://host/a.mkv")
        val untagged = stream("Some Film 2024 1080p WEB-DL 4 GB", url = "https://host/b.mkv")

        assertEquals(10, scoreOf(tagged) - scoreOf(untagged))
        assertEquals(listOf(tagged, untagged), order(untagged, tagged))
    }

    @Test
    fun `a hardsub stays sunk even when its text also says english`() {
        // The exemption is the foreign-DUB sink's, never the hardsub sink's: burned
        // subtitles cannot be removed, so English audio does not save the copy
        // (spec 2026-12-08).
        val burn = stream(
            "Some Film 2024 1080p WEB-DL KORSUB english 10 GB",
            url = "https://host/a.mkv"
        )
        val honest = stream("Some Film 2024 480p WEB-DL", url = "https://host/b.mkv")

        assertTrue(StreamRanker.explain(burn, preferredLanguage = "en").contains("known-bad"))
        assertEquals(listOf(honest, burn), order(burn, honest))
    }

    // ── A DRM label is a tiebreak, not a tier ──
    //
    // Reported: the DRM bonus was 60, larger than the 25 points between 2160p
    // and 1440p, so a DRM 1080p (150 + 60 = 210) outranked an open 4K (200) and
    // could head the list - the exact promotion its own comment promised could
    // not happen.

    private fun drmStream(title: String, url: String) = Stream(
        name = "Some Service",
        title = title,
        url = url,
        drm = StreamDrm(type = "widevine", licenseUrl = "https://cdn.example/license")
    )

    @Test
    fun `a DRM copy does not outrank a better-labeled open one`() {
        val drm1080 = drmStream("Some Film 2024 1080p WEB-DL", "https://cdn.example/drm.mkv")
        val open4k = Stream(
            name = "Some Service",
            title = "Some Film 2024 2160p WEB-DL",
            url = "https://host/4k.mkv"
        )

        assertEquals(listOf(open4k, drm1080), order(drm1080, open4k))
    }

    @Test
    fun `a DRM copy still separates two otherwise identical rows`() {
        val drm = drmStream("Some Film 2024 1080p WEB-DL", "https://cdn.example/drm.mkv")
        val open = Stream(
            name = "Some Service",
            title = "Some Film 2024 1080p WEB-DL",
            url = "https://host/open.mkv"
        )

        assertEquals(10, scoreOf(drm) - scoreOf(open))
        assertEquals(listOf(drm, open), order(open, drm))
    }

    // ── The link contributes its filename, and nothing else ──
    //
    // Reported: searchableText fed the whole URL path into every rule, so a
    // host or a directory could score or sink a row, and a `.ts` container read
    // as a telesync tag.

    @Test
    fun `an mpeg-ts link is not a telesync`() {
        val ts = stream(
            "Some Film 2024 1080p WEB-DL 5 GB",
            url = "https://host/Some.Film.2024.1080p.WEB-DL.ts"
        )
        val mkv = stream(
            "Some Film 2024 1080p WEB-DL 5 GB",
            url = "https://host/Some.Film.2024.1080p.WEB-DL.mkv"
        )

        assertFalse(
            "a container extension is not a release tag: ${StreamRanker.explain(ts, preferredLanguage = "en")}",
            StreamRanker.explain(ts, preferredLanguage = "en").contains("known-bad")
        )
        assertEquals(listOf(ts, mkv), order(ts, mkv))

        // The tag itself still sinks: an HDTS capture names it before its
        // extension ever enters the text.
        val hdts = stream("Some Film 2024 1080p HDTS", url = "https://host/cam.mkv")
        assertTrue(StreamRanker.explain(hdts, preferredLanguage = "en").contains("known-bad"))
    }

    @Test
    fun `a host or a directory token does not score the row`() {
        // "en." at the front of a host used to pay the English-audio bonus.
        val englishHost = stream(
            "Some Film 2024 1080p WEB-DL 4 GB",
            url = "https://en.example/f.mkv"
        )
        val plainHost = stream(
            "Some Film 2024 1080p WEB-DL 4 GB",
            url = "https://example/f.mkv"
        )
        assertEquals(scoreOf(plainHost), scoreOf(englishHost))

        // A cached/instant directory used to pay the availability tier ...
        val cachedPath = stream(
            "Some Film 2024 1080p WEB-DL 4 GB",
            url = "https://host/cached/instant/f.mkv"
        )
        assertFalse(
            "the path is not the addon's availability claim: ${StreamRanker.explain(cachedPath, preferredLanguage = "en")}",
            StreamRanker.explain(cachedPath, preferredLanguage = "en").contains("instant")
        )

        // ... and an sbs directory used to sink the row as a 3D pair.
        val sbsPath = stream("Some Film 2024 1080p WEB-DL 4 GB", url = "https://host/sbs/f.mkv")
        assertFalse(
            "a directory is not a release tag: ${StreamRanker.explain(sbsPath, preferredLanguage = "en")}",
            StreamRanker.explain(sbsPath, preferredLanguage = "en").contains("known-bad")
        )
    }

    // ── Multi-word tags take any separator ──
    //
    // Reported: scene names are dot-separated, and `web-?dl` / `blu-?ray` /
    // `dolby\s?vision` only accepted a hyphen, a space or nothing, so WEB.DL,
    // Blu.Ray and Dolby.Vision scored as unlabeled releases.

    @Test
    fun `dot-separated release tags still collect their tier`() {
        val plain = stream("Some Film 2024 1080p 4 GB", url = "https://host/a.mkv")
        val webDl = stream("Some Film 2024 1080p WEB.DL 4 GB", url = "https://host/b.mkv")
        val bluRay = stream("Some Film 2024 1080p Blu.Ray 4 GB", url = "https://host/c.mkv")

        assertEquals(15, scoreOf(webDl) - scoreOf(plain))
        assertEquals(20, scoreOf(bluRay) - scoreOf(plain))
    }

    @Test
    fun `a dot-separated Dolby Vision label is still an HDR label`() {
        val dv = stream("Some Film 2024 1080p WEB-DL Dolby.Vision 4 GB", url = "https://host/dv.mkv")
        val hdr10 = stream("Some Film 2024 1080p WEB-DL HDR10 4 GB", url = "https://host/hdr.mkv")

        assertEquals(scoreOf(hdr10), scoreOf(dv))
        // ... and it is the DV half, so a box that cannot show DV drops it too.
        assertEquals(scoreOf(dv) - 30, scoreOf(dv, dolbyVisionUseful = false))
    }

    // ── An SBS broadcaster is not a 3D pair ──
    //
    // Reported: the 3D rule read a bare `sbs`, which is also the Australian and
    // Korean broadcaster's tag on a normal 720p/1080p release. `ou` is the
    // French word for "or". Neither is a 3D signal on its own.

    @Test
    fun `an SBS broadcaster tag is not a 3D pair`() {
        val broadcaster = stream(
            "Some Show S01E01 1080p WEB-DL SBS 4 GB",
            url = "https://host/a.mkv"
        )
        val plain = stream("Some Show S01E01 720p", url = "https://host/b.mkv")

        assertFalse(
            "a broadcaster tag must not sink the row: ${StreamRanker.explain(broadcaster, preferredLanguage = "en")}",
            StreamRanker.explain(broadcaster, preferredLanguage = "en").contains("known-bad")
        )
        assertEquals(listOf(broadcaster, plain), order(plain, broadcaster))

        // A genuine 3D pair still sinks, spelled the way releases spell it.
        for (tag in listOf("HSBS", "3D", "Half-SBS", "HOU")) {
            val threeD = stream("Some Film 2024 1080p $tag", url = "https://host/3d.mkv")
            assertTrue(
                "expected $tag to read as a 3D pair",
                StreamRanker.explain(threeD, preferredLanguage = "en").contains("known-bad")
            )
        }
    }

    // ── A contradicted resolution label, measured against the runtime ──
    //
    // Reported: the fake-resolution penalty only knew 4K and 1080p, so a 1440p
    // tag on a 100 MB file kept its full +175; and its floors were absolute, so
    // a five-minute 4K short at 1 GB - a dense, healthy encode - lost 300.

    @Test
    fun `a 1440p tag on a tiny file is penalized like the other tiers`() {
        val fake1440 = stream("Some Film 2024 1440p WEB-DL 100 MB", url = "https://host/fake.mkv")
        val real1080 = stream("Some Film 2024 1080p WEB-DL 8 GB", url = "https://host/real.mkv")

        assertEquals(listOf(real1080, fake1440), order(fake1440, real1080))
        assertTrue(
            "the 1440p label must not keep its +175 on a 100 MB file",
            scoreOf(fake1440) < scoreOf(real1080)
        )
    }

    @Test
    fun `a short 4K film is measured against its own runtime`() {
        val short4k = stream("Some Short 2024 2160p WEB-DL 1 GB", url = "https://host/short.mkv")
        val short1080 = stream("Some Short 2024 1080p WEB-DL 1 GB", url = "https://host/hd.mkv")

        // 1 GB over five minutes is ~27 Mbps - a healthy 4K encode, not a fake.
        assertTrue(
            "a five-minute 4K short keeps its resolution bonus",
            scoreOf(short4k, runtimeMinutes = 5) > scoreOf(short1080, runtimeMinutes = 5)
        )

        // The same file against a feature's length IS a fake, so the floor has
        // not been disarmed - only measured against the title it belongs to.
        val film4k = stream("Some Film 2024 2160p WEB-DL 1 GB", url = "https://host/film4k.mkv")
        val film1080 = stream("Some Film 2024 1080p WEB-DL 1 GB", url = "https://host/film1080.mkv")
        assertTrue(
            "1 GB over two hours is not a 4K release",
            scoreOf(film4k, runtimeMinutes = 120) < scoreOf(film1080, runtimeMinutes = 120)
        )
    }

    // ── Peers: the largest count in the row ──
    //
    // Reported: seeders used first-match while sizes used max, so a title
    // saying 100 over a description saying 500 scored 100 - enough to flip a
    // seeder TIER, not just a point or two.

    @Test
    fun `the largest seeder count in the row is the one that counts`() {
        val conflicting = Stream(
            title = "Some Film 2024 1080p WEB-DL 100 seeders",
            description = "500 seeders",
            url = "https://host/a.mkv"
        )
        val busy = Stream(
            title = "Some Film 2024 1080p WEB-DL 240 seeders",
            url = "https://host/b.mkv"
        )

        assertEquals(scoreOf(busy), scoreOf(conflicting))
    }
}
