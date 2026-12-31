package com.kennyb1201.kbstream.data.player

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.addon.StreamBehaviorHints
import com.kennyb1201.kbstream.data.addon.StreamDrm
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * The played-link cache: replaying a title within a few hours must reuse the
 * exact debrid link that played last time instead of resolving again.
 *
 * What must not be gotten wrong, and is pinned here:
 *  - the round-trip keeps what the player needs to start the SAME link — the
 *    URL, the per-link request headers a gated host demands, and the DRM
 *    license the engine check reads;
 *  - a miss is a miss (unknown key, blank key/url, expired entry), so the
 *    caller falls through to the normal resolve;
 *  - the store stays bounded (sources capped, oldest entry evicted), and an
 *    expired entry is not silently kept alive.
 */
@RunWith(AndroidJUnit4::class)
class PlayedLinkCacheTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun clearStore() {
        prefs().edit().clear().commit()
    }

    /** The store's own prefs file, resolved the way the cache resolves it. */
    private fun prefs() =
        Prefs.file(context, ProfileStorage.prefsName(context, "kbstream_played_links"))

    private fun stream(url: String) = Stream(
        name = "Provider",
        title = "Some Movie 1080p",
        url = url
    )

    @Test
    fun `a remembered link round-trips with its fallbacks, headers and drm`() {
        val played = Stream(
            name = "Provider",
            title = "Some Movie 1080p",
            url = "https://cdn.example/movie.mp4",
            headers = mapOf("Referer" to "https://host.example/"),
            drm = StreamDrm(
                licenseUrl = "https://drm.example/license",
                headers = mapOf("X-License" to "1")
            )
        )
        val sources = listOf(played, stream("https://cdn.example/fallback.mp4"))

        PlayedLinkCache.remember(context, "tt1", played, sources)

        val cached = PlayedLinkCache.get(context, "tt1")
        assertNotNull("the entry must be a hit", cached)
        assertEquals("https://cdn.example/movie.mp4", cached!!.played.url)
        assertEquals(
            "gated hosts need the same headers on a replay",
            "https://host.example/",
            cached.played.requestHeaders["Referer"]
        )
        assertEquals("https://drm.example/license", cached.played.drm?.licenseUrl)
        assertEquals("1", cached.played.drm?.headers?.get("X-License"))
        assertEquals("the ordered fallbacks must survive", 2, cached.sources.size)
        assertEquals("https://cdn.example/fallback.mp4", cached.sources[1].url)
    }

    @Test
    fun `a cached stream carries no binge group, so continuity is never inferred from it`() {
        val played = Stream(
            url = "https://cdn.example/x.mp4",
            behaviorHints = StreamBehaviorHints(bingeGroup = "provider|1080p")
        )

        PlayedLinkCache.remember(context, "tt2", played, listOf(played))

        val cached = PlayedLinkCache.get(context, "tt2")
        assertNotNull(cached)
        assertNull(cached!!.played.bingeGroup)
    }

    @Test
    fun `a remembered link keeps the release name, and still no binge group`() {
        // Spec 2026-12-14, F3, the audit's second door: the replay rebuilt every
        // row with `behaviorHints = null`, so a replayed Instant row lost the
        // release name the overlay's badge catch-up matches the pack against. The
        // continuity rule is unchanged - the group stays out.
        val played = Stream(
            url = "https://cdn.example/x.mp4",
            behaviorHints = StreamBehaviorHints(
                bingeGroup = "provider|2160p",
                filename = "Some.Show.S01E01.2160p.HDR.mkv"
            )
        )

        PlayedLinkCache.remember(context, "tt-filename", played, listOf(played))

        val cached = PlayedLinkCache.get(context, "tt-filename")
        assertNotNull("the entry must be a hit", cached)
        assertEquals(
            "the release name is the badge evidence and must survive the replay",
            "Some.Show.S01E01.2160p.HDR.mkv",
            cached!!.played.behaviorHints?.filename
        )
        assertNull("continuity is still never inferred from the cache", cached.played.bingeGroup)
        assertEquals(
            "and the fallbacks carry it too",
            "Some.Show.S01E01.2160p.HDR.mkv",
            cached.sources.single().behaviorHints?.filename
        )
    }

    @Test
    fun `a remembered link keeps its add-on names for the replay`() {
        val played = stream("https://cdn.example/head.mp4")
        val fallback = stream("https://cdn.example/fallback.mp4")

        PlayedLinkCache.remember(
            context,
            "tt-addons",
            played,
            listOf(played, fallback),
            listOf("Torrentio", null)
        )

        val cached = PlayedLinkCache.get(context, "tt-addons")
        assertNotNull("the entry must be a hit", cached)
        // The replay used to hand the player an empty array, so every row was
        // an unknown add-on where the resolve had known - and a row it did not
        // know stays null rather than taking a neighbour's name.
        assertEquals(listOf("Torrentio", null), cached!!.addons)
        assertEquals("and the rows still line up with the names", 2, cached.sources.size)
    }

    @Test
    fun `a remembered link keeps the badge chips it played with`() {
        val badge = com.kennyb1201.kbstream.data.badges.StreamBadge(
            name = "4K",
            imageURL = "https://packs/4k.png",
            tagColor = "#111111"
        )
        val played = stream("https://cdn.example/head.mp4").copy(badges = listOf(badge))

        PlayedLinkCache.remember(context, "tt-badges", played, listOf(played))

        val cached = PlayedLinkCache.get(context, "tt-badges")
        assertNotNull("the entry must be a hit", cached)
        // A replay used to rebuild every row with `badges = emptyList()`, so a
        // launch served from here could not draw a single chip.
        assertEquals(listOf(badge), cached!!.played.badges)
    }

    @Test
    fun `an unknown key is a miss`() {
        assertNull(PlayedLinkCache.get(context, "never-stored"))
    }

    @Test
    fun `a blank key or a url-less stream is never stored`() {
        PlayedLinkCache.remember(context, "", stream("https://cdn.example/a.mp4"), emptyList())
        PlayedLinkCache.remember(context, "k", Stream(url = null), emptyList())
        PlayedLinkCache.remember(context, "k", Stream(url = "   "), emptyList())

        assertNull(PlayedLinkCache.get(context, "k"))
        assertNull(PlayedLinkCache.get(context, ""))
    }

    @Test
    fun `only the head of the source list is kept`() {
        val sources = (0..25).map { stream("https://cdn.example/$it.mp4") }

        PlayedLinkCache.remember(context, "cap", sources.first(), sources)

        val cached = PlayedLinkCache.get(context, "cap")
        assertNotNull(cached)
        assertEquals(10, cached!!.sources.size)
        assertEquals("https://cdn.example/0.mp4", cached.sources.first().url)
        assertEquals("https://cdn.example/9.mp4", cached.sources.last().url)
    }

    @Test
    fun `entries past the cap evict the oldest first`() {
        for (i in 0 until 31) {
            PlayedLinkCache.remember(context, "k$i", stream("https://cdn.example/$i.mp4"), emptyList())
        }

        assertNull("the oldest entry must be evicted", PlayedLinkCache.get(context, "k0"))
        assertNotNull("the newest entry must survive", PlayedLinkCache.get(context, "k30"))
    }

    @Test
    fun `an entry older than the ttl is a miss`() {
        seed(
            key = "stale",
            url = "https://cdn.example/stale.mp4",
            atMs = System.currentTimeMillis() - PlayedLinkCache.TTL_MS - 1_000L
        )

        assertNull(PlayedLinkCache.get(context, "stale"))
    }

    @Test
    fun `an entry inside the ttl is a hit`() {
        seed(
            key = "fresh",
            url = "https://cdn.example/fresh.mp4",
            atMs = System.currentTimeMillis() - 1_000L
        )

        assertEquals(
            "https://cdn.example/fresh.mp4",
            PlayedLinkCache.get(context, "fresh")?.played?.url
        )
    }

    @Test
    fun `forget removes only the named entry`() {
        PlayedLinkCache.remember(context, "a", stream("https://cdn.example/a.mp4"), emptyList())
        PlayedLinkCache.remember(context, "b", stream("https://cdn.example/b.mp4"), emptyList())

        PlayedLinkCache.forget(context, "a")

        assertNull(PlayedLinkCache.get(context, "a"))
        assertNotNull(PlayedLinkCache.get(context, "b"))
    }

    @Test
    fun `poisoned episode link is evicted instead of replayed`() {
        val poisoned = Stream(
            name = "Provider",
            title = "Best.Medicine.S01E05.2160p.WEB-DL-BlackTV.mkv",
            url = "https://cdn.example/e5.mkv"
        )
        PlayedLinkCache.remember(context, "tt36885662:1:2", poisoned, listOf(poisoned))

        assertNull(
            "the E5 link must not replay under the requested E2",
            PlayedLinkCache.get(
                context = context,
                key = "tt36885662:1:2",
                season = 1,
                episode = 2,
                runtimeMinutes = 44
            )
        )
        assertNull("the refused entry must be evicted", PlayedLinkCache.get(context, "tt36885662:1:2"))
    }

    @Test
    fun `season pack entry is evicted instead of replayed`() {
        val pack = Stream(
            name = "Provider",
            title = "Best Medicine S01 COMPLETE 1080p",
            description = "20 GB",
            url = "https://cdn.example/pack.zip"
        )
        PlayedLinkCache.remember(context, "tt-pack", pack, listOf(pack))
        assertNull(
            PlayedLinkCache.get(context, "tt-pack", season = 1, episode = 2, runtimeMinutes = 44)
        )
        assertNull("the pack entry must be evicted", PlayedLinkCache.get(context, "tt-pack"))
    }

    /**
     * Writes an entry straight into the store so its timestamp can be forged —
     * the one thing the public API cannot express, because `remember` always
     * stamps "now". The blob uses the store's own field names; every field but
     * the url and the timestamp has a default.
     */
    private fun seed(key: String, url: String, atMs: Long) {
        val blob = """{"entries":{"$key":{"played":{"url":"$url"},"atMs":$atMs}}}"""
        prefs().edit().putString("played_links_v1", blob).commit()
    }
}
