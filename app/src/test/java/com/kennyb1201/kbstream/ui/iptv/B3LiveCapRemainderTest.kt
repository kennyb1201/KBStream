package com.kennyb1201.kbstream.ui.iptv

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.kennyb1201.kbstream.data.iptv.LiveStreamCapStore
import com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate
import com.kennyb1201.kbstream.data.iptv.M3uParser
import com.kennyb1201.kbstream.data.iptv.claimPreview
import com.kennyb1201.kbstream.data.iptv.claimTune
import com.kennyb1201.kbstream.data.iptv.registerProviderLimits
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import java.io.File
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
