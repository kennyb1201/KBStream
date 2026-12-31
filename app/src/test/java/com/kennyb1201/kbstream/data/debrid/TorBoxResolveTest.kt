package com.kennyb1201.kbstream.data.debrid

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.addon.StreamBehaviorHints
import com.kennyb1201.kbstream.data.player.EpisodeScheme
import com.kennyb1201.kbstream.data.player.SchemeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules behind "press a cached hash row and it plays", tested without a
 * network.
 *
 * The three things that can go wrong here are all decidable before any request
 * is made, so they are pinned in isolation: which rows are worth resolving at
 * all, which file of a torrent a play should ask for, and how TorBox's answers
 * are read. A wrong answer to any of them either plays the wrong episode or
 * turns a working row into a dead one.
 */
class TorBoxResolveTest {

    private val hash = "a1b2c3d4e5f60718293a4b5c6d7e8f9012345678"

    private fun file(id: Int, name: String, size: Long) =
        TorBoxResolve.TorrentFile(id = id, name = name, size = size)

    @Test
    fun `only a hash row with no url of its own needs resolving`() {
        assertTrue(
            TorBoxResolve.isUnresolved(Stream(title = "1080p", infoHash = hash))
        )
        assertFalse(
            "a source that already has a URL is playable as it is; routing it" +
                " through debrid would spend an account write to replace it",
            TorBoxResolve.isUnresolved(
                Stream(title = "1080p", url = "https://cdn/example.mkv", infoHash = hash)
            )
        )
        assertFalse(
            "a blank placeholder row has nothing to resolve",
            TorBoxResolve.isUnresolved(Stream(title = "Direct"))
        )
    }

    @Test
    fun `the hash is normalized and a short one is refused`() {
        assertEquals(hash, TorBoxResolve.normalizedHash("  ${hash.uppercase()} "))
        assertNull(TorBoxResolve.normalizedHash("abc123"))
        assertNull(TorBoxResolve.normalizedHash(null))
    }

    private val episodeOne = TorBoxResolve.TorBoxRequest(season = 1, episode = 1)

    @Test
    fun `incident fixture - filename match beats the add-on index and the largest file`() {
        val files = listOf(
            file(1, "Show.S01E05.mkv", 9_000),
            file(4, "Show.S01E01.mkv", 3_000),
            file(2, "Show.S01E02.mkv", 4_000)
        )
        val pick = TorBoxResolve.pickFileResult(
            files,
            fileIdx = 1,
            filename = null,
            request = episodeOne
        )
        assertEquals("E01 wins even though the index named E05 and E05 is largest", 4, pick?.file?.id)
        assertEquals("match", pick?.verdict)
        assertEquals(1, pick?.declared?.season)
        assertEquals(1, pick?.declared?.episode)
    }

    @Test
    fun `file index naming another episode is refused when the pack lacks the request`() {
        val files = listOf(
            file(1, "Show.S01E05.mkv", 9_000),
            file(2, "Show.S01E02.mkv", 4_000)
        )
        assertNull(
            "no largest-video fallback for an episode request",
            TorBoxResolve.pickFile(files, fileIdx = 1, filename = null, request = episodeOne)
        )
    }

    @Test
    fun `opaque indexed file is trusted when its name declares nothing`() {
        val files = listOf(
            file(0, "1.mkv", 1_000),
            file(1, "Show.S01E02.mkv", 2_000),
            file(2, "Show.S01E03.mkv", 2_000),
            file(3, "Show.S01E04.mkv", 2_000)
        )
        val pick = TorBoxResolve.pickFileResult(
            files,
            fileIdx = 0,
            filename = null,
            request = episodeOne
        )
        assertEquals(0, pick?.file?.id)
        assertEquals("index", pick?.verdict)
        assertNull(pick?.declared)
    }

    @Test
    fun `samples and extras are demoted behind the real episode file`() {
        val files = listOf(
            file(0, "Show.S01E01.sample.mkv", 9_000),
            file(1, "Show.S01E01.mkv", 1_000),
            file(2, "Show.S01E01.featurette.mkv", 8_000)
        )
        val pick = TorBoxResolve.pickFileResult(
            files,
            fileIdx = 0,
            filename = null,
            request = episodeOne
        )
        assertEquals(1, pick?.file?.id)
        assertEquals("match", pick?.verdict)
    }

    @Test
    fun `multi-episode and segment bundles cover the requested episode only under guards`() {
        val multi = listOf(
            file(0, "Show.S01E01E02.mkv", 2_000),
            file(1, "Show.S01E05.mkv", 5_000)
        )
        val covered = TorBoxResolve.pickFileResult(
            multi,
            fileIdx = 1,
            filename = null,
            request = TorBoxResolve.TorBoxRequest(season = 1, episode = 2)
        )
        assertEquals(0, covered?.file?.id)
        assertEquals("equivalent", covered?.verdict)

        val segment = listOf(
            file(0, "Show.S03E15.mkv", 2_000),
            file(1, "Show.S03E16.mkv", 3_000)
        )
        val request30 = TorBoxResolve.TorBoxRequest(
            season = 3,
            episode = 30,
            runtimeMinutes = 12
        )
        assertEquals(
            "factor-2 fallback applies with runtime <= 15",
            0,
            TorBoxResolve.pickFile(segment, fileIdx = 1, filename = null, request = request30)?.id
        )
        assertNull(
            "a 42-minute show refuses the same bundle without a persisted scheme",
            TorBoxResolve.pickFile(
                segment,
                fileIdx = 1,
                filename = null,
                request = TorBoxResolve.TorBoxRequest(
                    season = 3,
                    episode = 30,
                    runtimeMinutes = 42
                )
            )
        )
        assertEquals(
            "a persisted segment scheme applies even at 42 minutes",
            0,
            TorBoxResolve.pickFile(
                segment,
                fileIdx = 1,
                filename = null,
                request = TorBoxResolve.TorBoxRequest(
                    season = 3,
                    episode = 30,
                    runtimeMinutes = 42
                ),
                scheme = EpisodeScheme(SchemeKind.SEGMENTS_PER_FILE, 2)
            )?.id
        )
    }

    @Test
    fun `reverse segment equivalent maps a split episode's file to its TMDB number`() {
        val files = listOf(
            file(0, "Show.S01E29.mkv", 2_000),
            file(1, "Show.S01E28.mkv", 3_000)
        )
        val pick = TorBoxResolve.pickFileResult(
            files,
            fileIdx = 1,
            filename = null,
            request = TorBoxResolve.TorBoxRequest(season = 1, episode = 15),
            scheme = EpisodeScheme(SchemeKind.FILES_PER_EPISODE, 2)
        )
        assertEquals(0, pick?.file?.id)
        assertEquals("equivalent", pick?.verdict)
    }

    @Test
    fun `filename declaration forms all match the requested episode`() {
        val names = listOf(
            "Show.1x01.mkv",
            "Show Season 1 Episode 1.mkv",
            "Show - E01.mkv"
        )
        for (name in names) {
            val files = listOf(
                file(0, name, 1_000),
                file(1, "Show.S01E05.mkv", 9_000)
            )
            val pick = TorBoxResolve.pickFileResult(
                files,
                fileIdx = 1,
                filename = null,
                request = episodeOne
            )
            assertEquals(name, 0, pick?.file?.id)
            assertEquals(name, "match", pick?.verdict)
        }
    }

    @Test
    fun `hinted filename matches full and basename but never overrides a contradiction`() {
        val files = listOf(
            file(0, "Show.S01E05.mkv", 5_000),
            file(1, "Show.S01E02.mkv", 1_000)
        )
        val request = TorBoxResolve.TorBoxRequest(season = 1, episode = 2)
        assertEquals(
            1,
            TorBoxResolve.pickFile(
                files,
                fileIdx = null,
                filename = "Show.S01E02.mkv",
                request = request
            )?.id
        )
        assertEquals(
            "the hint can name a path inside the torrent",
            0,
            TorBoxResolve.pickFile(
                files,
                fileIdx = null,
                filename = "Season 1/Show.S01E05.mkv",
                request = TorBoxResolve.TorBoxRequest(season = 1, episode = 5)
            )?.id
        )
        assertNull(
            "a hint naming E05 cannot satisfy an E01 request",
            TorBoxResolve.pickFile(
                listOf(
                    file(0, "Show.S01E05.mkv", 5_000),
                    file(1, "Show.S01E02.mkv", 1_000)
                ),
                fileIdx = null,
                filename = "Show.S01E05.mkv",
                request = episodeOne
            )
        )
    }

    @Test
    fun `movie request keeps the old largest-video order`() {
        val files = listOf(
            file(0, "small.mkv", 100),
            file(1, "big.mkv", 5_000),
            file(2, "readme.nfo", 9_000)
        )
        val movie = TorBoxResolve.pickFileResult(
            files,
            fileIdx = null,
            filename = null,
            request = TorBoxResolve.TorBoxRequest()
        )
        assertEquals(1, movie?.file?.id)
        assertEquals("movie", movie?.verdict)
        assertEquals(
            "context-less requests behave as movies too",
            1,
            TorBoxResolve.pickFile(files, fileIdx = null, filename = null)?.id
        )
        assertEquals(
            "fileIdx still wins for a movie",
            0,
            TorBoxResolve.pickFile(
                files,
                fileIdx = 0,
                filename = null,
                request = TorBoxResolve.TorBoxRequest()
            )?.id
        )
        assertNull(TorBoxResolve.pickFile(emptyList(), fileIdx = 0, filename = "x.mkv"))
    }

    @Test
    fun `single video file tolerance plays unlabeled but fails a declared different episode`() {
        val unlabeled = listOf(file(0, "1.mkv", 1_000))
        val single = TorBoxResolve.pickFileResult(
            unlabeled,
            fileIdx = 0,
            filename = null,
            request = episodeOne
        )
        assertEquals(0, single?.file?.id)
        assertEquals("single", single?.verdict)

        val mislabeled = listOf(file(0, "Show.S01E05.mkv", 1_000))
        assertNull(
            "a single file declaring a different episode of the same season fails",
            TorBoxResolve.pickFile(mislabeled, fileIdx = 0, filename = null, request = episodeOne)
        )
    }

    @Test
    fun `bare and other-season declarations are refused and exact E2 still wins`() {
        val targetE2 = TorBoxResolve.TorBoxRequest(season = 1, episode = 2)
        val bareWrong = listOf(file(0, "Show E05 1080p.mkv", 1_000))
        assertNull(
            "bare E05 contradicts E02 even as a single file",
            TorBoxResolve.pickFile(bareWrong, fileIdx = 0, filename = null, request = targetE2)
        )
        val otherSeason = listOf(file(0, "Show S02E05 1080p.mkv", 1_000))
        assertNull(
            "another season contradicts E02 even as a single file",
            TorBoxResolve.pickFile(otherSeason, fileIdx = 0, filename = null, request = targetE2)
        )
        val pack = listOf(
            file(0, "Show E05.mkv", 1_000),
            file(1, "Show S02E05.mkv", 1_000)
        )
        assertNull(
            "a pack made only of contradicting files fails",
            TorBoxResolve.pickFile(pack, fileIdx = 0, filename = null, request = targetE2)
        )
        val withExact = listOf(
            file(0, "Show E05.mkv", 1_000),
            file(1, "Show S01E02.mkv", 1_000)
        )
        val picked = TorBoxResolve.pickFile(withExact, fileIdx = 0, filename = null, request = targetE2)
        assertEquals(
            "the exact E02 file is still chosen over a bare E05 row",
            1,
            picked?.id
        )
    }

    @Test
    fun `cloud prepare refuses a request that contradicts the matched file`() {
        val match = CloudMatch(
            torrentId = 7L,
            fileId = 0,
            torrentName = "Show S01",
            fileName = "Show.S01E05.1080p.mkv",
            size = 1_000L
        )
        val e2 = TorBoxResolve.TorBoxRequest(season = 1, episode = 2)
        assertTrue(TorBoxResolve.cloudFileContradicts(match, Stream(), e2))
        val exact = match.copy(fileName = "Show.S01E02.1080p.mkv")
        assertFalse(TorBoxResolve.cloudFileContradicts(exact, Stream(), e2))
    }

    @Test
    fun `link memo keys separate requested episodes of the same pack`() {
        val e1 = TorBoxResolve.linkKey(hash, episodeOne)
        val e5 = TorBoxResolve.linkKey(
            hash,
            TorBoxResolve.TorBoxRequest(season = 1, episode = 5)
        )
        assertNotEquals("a remembered S01E01 link cannot replay for S01E05", e1, e5)
        assertEquals("movie/context-less keys stay the plain hash", hash, TorBoxResolve.linkKey(hash, null))
    }

    @Test
    fun `the created torrent id is read from the documented envelope`() {
        assertEquals(
            4242L,
            TorBoxResolve.parseCreatedTorrentId("""{"success":true,"data":{"torrent_id":4242}}""")
        )
        assertEquals(
            "a string id is accepted: TorBox's SDKs spell ids both ways",
            7L,
            TorBoxResolve.parseCreatedTorrentId("""{"data":{"torrent_id":"7"}}""")
        )
        assertNull(TorBoxResolve.parseCreatedTorrentId("""{"success":false,"error":"DUPLICATE_ITEM"}"""))
        assertNull(TorBoxResolve.parseCreatedTorrentId("not json"))
    }

    @Test
    fun `a torrent list is read from both the array and object shapes`() {
        val array = """
            {"data":[
              {"id":11,"hash":"${hash.uppercase()}","files":[
                {"id":0,"name":"E01.mkv","size":100},
                {"id_":1,"name":"E02.mkv","size":200}
              ]}
            ]}
        """.trimIndent()
        val listed = TorBoxResolve.parseTorrentList(array)
        assertEquals(1, listed.size)
        assertEquals(hash.uppercase(), listed[0].first)
        assertEquals(11L, listed[0].second)
        assertEquals(
            "the `id_` spelling the generated SDK uses is read too",
            listOf(0, 1),
            listed[0].third.map { it.id }
        )

        val single = TorBoxResolve.parseTorrent(
            """{"data":{"id":12,"hash":"$hash","files":[{"id":0,"name":"E01.mkv","size":1}]}}"""
        )
        assertEquals(12L, single?.id)
        assertEquals(1, single?.files?.size)

        assertTrue(TorBoxResolve.parseTorrentList("""{"success":false}""").isEmpty())
        assertNull(TorBoxResolve.parseTorrent("not json"))
    }

    @Test
    fun `the download link is read out of the envelope`() {
        assertEquals(
            "https://cdn.torbox.app/file.mkv",
            TorBoxResolve.parseDownloadUrl(
                """{"success":true,"data":"https://cdn.torbox.app/file.mkv"}"""
            )
        )
        assertEquals(
            "the object spelling is tolerated rather than read as nothing",
            "https://cdn.torbox.app/file.mkv",
            TorBoxResolve.parseDownloadUrl("""{"data":{"url":"https://cdn.torbox.app/file.mkv"}}""")
        )
        assertNull(TorBoxResolve.parseDownloadUrl("""{"success":false,"error":"ITEM_NOT_FOUND"}"""))
        assertNull(TorBoxResolve.parseDownloadUrl("""{"data":"not-a-link"}"""))
    }

    @Test
    fun `the resolved row is playable and stops advertising its hash`() {
        val stream = Stream(
            title = "1080p",
            infoHash = hash,
            fileIdx = 2,
            behaviorHints = StreamBehaviorHints(filename = "E03.mkv")
        )
        val playable = TorBoxResolve.playable(stream, "https://cdn.torbox.app/file.mkv")
        assertEquals("https://cdn.torbox.app/file.mkv", playable.url)
        assertEquals("nothing else about the row changes", stream.title, playable.title)
        assertNull(
            "the hash has done its job and must not read as an address again",
            playable.infoHash
        )
        assertNull(playable.fileIdx)
        // Moved by spec 2026-12-14 (F3). This used to be assertNull, on the
        // grounds that the hint pointed at the torrent and not at the CDN file.
        // It is no longer read as an address by anything: what it IS is the
        // release name, and after the link is replaced it is the only text on a
        // TorBox Instant row that names the file. The player overlay's badge
        // catch-up matches the pack against that text, so clearing it here left
        // the overlay with a lone Cached chip.
        assertEquals(
            "the release name stays on the row: it is the overlay's badge evidence",
            "E03.mkv",
            playable.behaviorHints?.filename
        )
        assertFalse(
            "the row is no longer a hash row, so pressing it again plays it",
            TorBoxResolve.isUnresolved(playable)
        )
    }
}
