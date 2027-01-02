package com.kennyb1201.kbstream.ui.iptv

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.kennyb1201.kbstream.data.iptv.IptvDatabase
import com.kennyb1201.kbstream.data.iptv.IptvRepository
import com.kennyb1201.kbstream.data.iptv.LiveStreamCapStore
import com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate
import com.kennyb1201.kbstream.data.iptv.M3uParser
import com.kennyb1201.kbstream.data.iptv.claimPreview
import com.kennyb1201.kbstream.data.iptv.claimTune
import com.kennyb1201.kbstream.data.iptv.db.CachedPlaylistChannelEntity
import com.kennyb1201.kbstream.data.iptv.registerProviderLimits
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** B3 remainder: minimum per-host cap, persistence across 304/cold, stale eviction, MPV lease parity. */
@RunWith(RobolectricTestRunner::class)
class B3LiveCapRemainderTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun read(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "$prefix" + "src/main/java/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    @Before
    fun setUp() {
        LiveStreamCapStore.clearForTest(context)
        LiveStreamCapStore.attach(context)
    }

    @After
    fun tearDown() {
        LiveStreamCapStore.clearForTest(context)
    }

    @Test
    fun `host registration keeps the minimum cap whichever order channels arrive`() {
        val gate = LiveStreamConnectionGate()
        val url = "https://shared-cap.test/live/a.m3u8"
        gate.registerProviderMaxConnections(url, 3)
        assertEquals(3, gate.maxConnectionsFor(url))
        gate.registerProviderMaxConnections(url, 1)
        assertEquals("looser first, stricter after", 1, gate.maxConnectionsFor(url))
        val other = LiveStreamConnectionGate()
        other.registerProviderMaxConnections(url, 1)
        other.registerProviderMaxConnections(url, 4)
        assertEquals("stricter first, looser after", 1, other.maxConnectionsFor(url))
        // Different host stays independent.
        other.registerProviderMaxConnections("https://open-cap.test/live/a.m3u8", 4)
        assertEquals(4, other.maxConnectionsFor("https://open-cap.test/live/a.m3u8"))
    }

    @Test
    fun `playlist registration persists and restores after a 304 with no body`() {
        val playlist = M3uParser().parse(
            content = """
                #EXTM3U max_connections="2"
                #EXTINF:-1 group-title="News",One
                https://persist-cap.test/live/one.m3u8
                #EXTINF:-1 group-title="News",Two
                https://persist-cap.test/live/two.m3u8
            """.trimIndent(),
            sourceUrl = "https://persist-cap.test/list.m3u"
        )
        val gate = LiveStreamConnectionGate(
            persistedProviderMax = LiveStreamCapStore::read,
            persistProviderMax = LiveStreamCapStore::save
        )
        playlist.registerProviderLimits(context, gate)
        assertEquals(2, gate.maxConnectionsFor("https://persist-cap.test/live/one.m3u8"))
        assertEquals(2, LiveStreamCapStore.read("persist-cap.test"))

        // Cold gate, as after a process restart / 304 refresh.
        val cold = LiveStreamConnectionGate(
            persistedProviderMax = LiveStreamCapStore::read,
            persistProviderMax = LiveStreamCapStore::save
        )
        assertEquals(2, cold.maxConnectionsFor("https://persist-cap.test/live/one.m3u8"))
        LiveStreamCapStore.restoreInto(cold)
        assertEquals(2, cold.maxConnectionsFor("https://persist-cap.test/live/two.m3u8"))
    }

    @Test
    fun `restore keeps the stricter sibling cap and seeds cold hosts`() {
        val url = "https://sibling-cap.test/live/a.m3u8"
        val shared = LiveStreamConnectionGate()
        shared.registerProviderMaxConnections(url, 1)
        shared.restoreProviderMaxConnections(mapOf("sibling-cap.test" to 4))
        assertEquals("restore cannot widen an already declared tighter cap", 1, shared.maxConnectionsFor(url))
        val cold = LiveStreamConnectionGate()
        cold.restoreProviderMaxConnections(mapOf("sibling-cap.test" to 4))
        assertEquals("cold gate still receives the persisted cap", 4, cold.maxConnectionsFor(url))
    }

    @Test
    fun `cached playlist read reconstructs persisted per-host caps`() = runBlocking {
        val sourceUrl = "https://cached-recon-src.test/list.m3u"
        val streamUrl = "https://cached-recon-stream.test/live/one.m3u8"
        val body = """
            #EXTM3U max_connections="3"
            #EXTINF:-1 group-title="News",One
            $streamUrl
        """.trimIndent()
        val repo = IptvRepository(context, clientServing(body))
        repo.loadPlaylist(sourceUrl, forceFresh = true)
        val cached = repo.loadCachedPlaylist(sourceUrl)
        assertNotNull("cached playlist survives a cold read", cached)
        assertEquals(3, cached!!.channels.first().maxConnections)
        val cold = LiveStreamConnectionGate()
        cached.registerProviderLimits(cold)
        assertEquals(3, cold.maxConnectionsFor(streamUrl))
    }

    @Test
    fun `shrink guarded body with unreadable cache does not fall through to caps or cache`() =
        runBlocking {
            val sourceUrl = "https://shrink-fallthrough-src.test/list.m3u"
            val parsedStream = "https://shrink-fallthrough-new.test/live/one.m3u8"
            val body = """
                #EXTM3U max_connections="5"
                #EXTINF:-1 group-title="News",Suspicious
                $parsedStream
            """.trimIndent()
            val rows = (0 until 10).map { i ->
                CachedPlaylistChannelEntity(
                    playlistUrl = sourceUrl,
                    position = i,
                    id = "cached-$i",
                    name = "Cached $i",
                    displayName = "Cached $i",
                    streamUrl = "file:///disallowed/$i",
                    groupTitle = null,
                    logoUrl = null,
                    tvgId = null,
                    tvgName = null,
                    tvgChno = null,
                    catchup = null,
                    catchupDays = null,
                    catchupSource = null,
                    providerChannelId = null,
                    headersText = "{}"
                )
            }
            withContext(Dispatchers.IO) {
                IptvDatabase.getInstance(context).iptvDao()
                    .replaceCachedPlaylistChannels(sourceUrl, rows)
            }
            val repo = IptvRepository(context, clientServing(body))
            val result = repo.loadPlaylist(sourceUrl, forceFresh = true)
            assertTrue("guarded response is flagged kept-live", result.shrinkGuardKeptLive)
            assertEquals(
                "suspicious parsed caps must not be persisted when the cache is unreadable",
                null,
                LiveStreamCapStore.read("shrink-fallthrough-new.test")
            )
            val stillCached = withContext(Dispatchers.IO) {
                IptvDatabase.getInstance(context).iptvDao()
                    .getCachedPlaylistChannelPage(sourceUrl, 100, 0)
            }
            assertEquals("the cache is not overwritten by a guarded body", 10, stillCached.size)
            assertTrue(stillCached.all { it.streamUrl.startsWith("file:///disallowed/") })
        }

    private fun clientServing(body: String): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("audio/x-mpegurl".toMediaType()))
                    .build()
            }
            .build()

    @Test
    fun `stale persisted caps are evicted and never revive a host`() {
        val prefs = Prefs.file(context, "live_stream_caps")
        val old = System.currentTimeMillis() - 30L * 24L * 60L * 60L * 1000L
        prefs.edit().putString("cap_stale-host.test", "4|$old").commit()
        assertNull(LiveStreamCapStore.read("stale-host.test"))
        val gate = LiveStreamConnectionGate(
            persistedProviderMax = LiveStreamCapStore::read,
            persistProviderMax = LiveStreamCapStore::save
        )
        assertEquals(1, gate.maxConnectionsFor("https://stale-host.test/live/a.m3u8"))
        assertNull(
            prefs.getString("cap_stale-host.test", null)
        )
    }

    @Test
    fun `superseding claim is nondestructive and old release cannot clear the new lease`() {
        val gate = LiveStreamConnectionGate()
        val url = "https://nondestructive.test/live/a.m3u8"
        val first = gate.claimTune(url)
        assertNotNull(first)
        val second = gate.claimTune(url)
        assertNotNull(second)
        assertEquals(1, gate.activeConnectionCount(url))
        assertEquals(LiveStreamConnectionGate.Role.TUNE, gate.activeRole(url))
        first?.release()
        assertEquals("releasing the superseded tune keeps the new one", 1, gate.activeConnectionCount(url))
        assertEquals(LiveStreamConnectionGate.Role.TUNE, gate.activeRole(url))
        second?.release()
        assertEquals(0, gate.activeConnectionCount(url))
        assertNull(gate.activeRole(url))
    }

    @Test
    fun `cap one tune supersedes preview with cancel callback and one socket`() {
        val gate = LiveStreamConnectionGate(maxConnectionsPerHost = 1)
        val url = "https://cap-one.test/live/a.m3u8"
        var previewCancelled = 0
        var firstTuneCancelled = 0
        val preview = gate.claimPreview(url) { previewCancelled += 1 }
        assertNotNull(preview)
        assertEquals(1, gate.activeConnectionCount(url))
        assertEquals(LiveStreamConnectionGate.Role.PREVIEW, gate.activeRole(url))
        val tune = gate.claimTune(url) { firstTuneCancelled += 1 }
        assertNotNull(tune)
        assertEquals("tune cancels the preview socket", 1, previewCancelled)
        assertEquals("only the tune socket remains", 1, gate.activeConnectionCount(url))
        assertEquals(LiveStreamConnectionGate.Role.TUNE, gate.activeRole(url))
        preview?.release()
        assertEquals("late preview release cannot drop tune", 1, gate.activeConnectionCount(url))
        val nextTune = gate.claimTune(url) { }
        assertNotNull(nextTune)
        assertEquals("a newer tune cancels the old tune socket", 1, firstTuneCancelled)
        assertEquals(1, gate.activeConnectionCount(url))
        tune?.release()
        assertEquals(1, gate.activeConnectionCount(url))
        nextTune?.release()
        assertEquals(0, gate.activeConnectionCount(url))
    }

    @Test
    fun `fresh registration evicts in-memory cap so a raised cap sticks`() {
        val gate = LiveStreamConnectionGate()
        val url = "https://rise-cap.test/live/a.m3u8"
        gate.registerProviderMaxConnections(url, 2)
        assertEquals(2, gate.maxConnectionsFor(url))
        gate.registerProviderMaxConnections(url, 1)
        assertEquals("same gate keeps stricter cap", 1, gate.maxConnectionsFor(url))
        gate.evictProviderMaxConnections(url)
        gate.registerProviderMaxConnections(url, 4)
        assertEquals("fresh registration can raise the cap", 4, gate.maxConnectionsFor(url))
    }

    @Test
    fun `304 and fresh load paths register persisted server caps`() {
        val repo = read("com/kennyb1201/kbstream/data/iptv/IptvRepository.kt")
        val refresh = read("com/kennyb1201/kbstream/data/iptv/ProfileRefreshSupport.kt")
        val gate = read("com/kennyb1201/kbstream/data/iptv/LiveStreamConnectionGate.kt")
        assertTrue(repo.contains("LiveStreamCapStore.attach(appContext)"))
        assertTrue(repo.contains("LiveStreamCapStore.restoreInto(LiveStreamConnectionGate.shared)"))
        assertTrue(repo.contains("cached.registerProviderLimits()"))
        assertTrue(repo.contains("playlist.registerProviderLimits(appContext)"))
        assertTrue(refresh.contains("LiveStreamCapStore.attach(context)"))
        assertTrue(refresh.contains("LiveStreamCapStore.restoreInto(LiveStreamConnectionGate.shared)"))
        assertTrue(refresh.contains("playlist.registerProviderLimits(context)"))
        assertTrue(
            "refresh registers caps only after the shrink guard",
            refresh.indexOf("PlaylistShrinkGuard.shouldKeepCached(") <
                refresh.indexOf("playlist.registerProviderLimits(context)")
        )
        assertTrue(gate.contains("private const val STALE_AFTER_MS"))
        assertTrue(gate.contains("private const val MAX_HOSTS = 128"))
        assertTrue(gate.contains("minOf(existing, cap)"))
        assertTrue(gate.contains("minOf(existing, restored)"))
        assertTrue(repo.contains("liveStreamHostKey(channel.streamUrl)?.let(LiveStreamCapStore::read)"))
        assertTrue(repo.contains("maxConnections = cap"))
        assertTrue(
            "cached shrink guard does not fall through when reconstruction fails",
            repo.contains("PLAYLIST SHRINK GUARD no cached body") &&
                repo.contains("return@withContext playlist.copy(shrinkGuardKeptLive = true)")
        )
    }

    @Test
    fun `B5 Exo and MPV tune leases arm on the built player and MPV clears pending load`() {
        val exo = read("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt")
        val claim = exo.substringAfter("private fun claimTuneLease(url: String) {")
            .substringBefore("private fun armTuneLeaseFor")
        assertTrue("claim no longer captures the stale pre-build player", !claim.contains("val activePlayer = exoPlayer"))
        assertTrue(exo.contains("gate.armSupersede(lease)"))
        assertTrue(exo.contains("private fun armTuneLeaseFor(player: ExoPlayer)"))
        assertTrue(exo.contains("private fun prepareBuiltPlayer(player: ExoPlayer)"))
        assertEquals("both createPlayer prepare branches use the built-player helper", 2, Regex("prepareBuiltPlayer\\(player\\)").findAll(exo.substringAfter("private fun createPlayer()").substringBefore("private fun recreatePlayer")).count())
        val light = exo.substringAfter("private fun lightSwitchLiveChannel() {")
            .substringBefore("player.prepare()")
        assertTrue("light zap re-arms the built player lease before prepare", light.contains("armTuneLeaseFor(player)"))
        val mpv = read("com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt")
        assertTrue(mpv.contains("private fun armTuneLeaseFor("))
        assertTrue(mpv.contains("tuneLease?.let { armTuneLeaseFor(it, view) }"))
        val view = read("com/kennyb1201/kbstream/ui/player/MpvPlayerView.kt")
        val stop = view.substringAfter("fun stopPlayback() {").substringBefore("fun release() {")
        assertTrue("stopPlayback clears a pending load", stop.contains("pendingLoad = null"))
        val release = view.substringAfter("fun release() {").substringBefore("// --- Playback control")
        assertTrue("release clears a pending load", release.contains("pendingLoad = null"))
    }

    @Test
    fun `MPV tune lease is claimed on every live entry and released on stop and destroy`() {
        val mpv = read("com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt")
        val claim = mpv.substringAfter("private fun claimTuneLease(url: String) {")
            .substringBefore("private fun releaseTuneLease()")
        assertTrue(claim.contains("tuneLease?.release()"))
        assertTrue(claim.contains("claimTune(url)"))
        assertTrue(claim.contains("onStop") || mpv.substringAfter("override fun onStart()").contains("claimTuneLease(currentUrl)"))
        val onStart = mpv.substringAfter("override fun onStart()").substringBefore("override fun onResume()")
        assertTrue(onStart.contains("if (isLiveContent && currentUrl.isNotBlank()) claimTuneLease(currentUrl)"))
        val onStop = mpv.substringAfter("override fun onStop()").substringBefore("com.kennyb1201.kbstream.data.update.PlaybackPresence.exit()")
        assertTrue(onStop.contains("releaseTuneLease()"))
        val onDestroy = mpv.substringAfter("override fun onDestroy()")
        assertTrue(onDestroy.contains("releaseTuneLease()"))
        val adopt = mpv.substringAfter("private fun adoptInitialSource(stream: Stream) {")
            .substringBefore("private fun switchToSource(")
        assertTrue(adopt.contains("claimTuneLease(url)"))
        val switch = mpv.substringAfter("private fun switchToSource(stream: Stream, isAutoRecovery: Boolean = false) {")
            .substringBefore("if (newUrl == currentUrl) return")
        assertTrue(switch.contains("claimTuneLease(newUrl)"))
    }
}
