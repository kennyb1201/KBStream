package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * KBStream — Guide entry speed + zap warm (2027-01-01, Batches A-C).
 *
 * The Fire Stick paste read `guide entry interactive 12881ms query5220ms
 * grid6273ms sidebarCompose9744ms heap94->200MB, zap warm0/15`. These pinned
 * source contracts cover the three repairs:
 *
 *  - A: entry preparation/persisted paint runs off the main thread before the
 *    bounded head query, the zap lineup publication is off-main, sidebar timing
 *    does not wait for rows, critical trim keeps a hot window survivor, phone
 *    and TV stamp entry in the body, and interactive heap delta is named.
 *  - B: guide row focus reaches `LiveChannelPrefetch.onChannelFocused`, the
 *    connection gate enforces the provider connection cap and one prefetch at a
 *    time, and diagnostics carry per-reason warm outcome counts.
 *  - C: the live entry/zap spans remain recorded on the live path.
 */
class GuideEntrySpeedZapWarmContractTest {

    private fun read(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/$path")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $path")
    }

    private val viewModel by lazy { read("com/kennyb1201/kbstream/ui/iptv/IptvViewModel.kt") }
    private val repository by lazy { read("com/kennyb1201/kbstream/data/iptv/IptvRepository.kt") }
    private val guideScreen by lazy { read("com/kennyb1201/kbstream/ui/iptv/GuideScreen.kt") }
    private val guideGrid by lazy { read("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt") }
    private val guideMobile by lazy { read("com/kennyb1201/kbstream/ui/mobile/GuideScreenMobile.kt") }
    private val trace by lazy { read("com/kennyb1201/kbstream/data/iptv/GuideEntryTrace.kt") }
    private val prefetch by lazy { read("com/kennyb1201/kbstream/ui/player/LiveChannelPrefetch.kt") }
    private val gate by lazy { read("com/kennyb1201/kbstream/data/iptv/LiveStreamConnectionGate.kt") }
    private val player by lazy { read("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt") }
    private val diagnostics by lazy { read("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt") }

    @Test
    fun `A1 entry prep and persisted paint run off main before the query`() {
        val intent = viewModel.substringAfter("fun onGuideEntryIntent(")
            .substringBefore("private var guideEntryIntentStarted")
        assertTrue(
            "entry preparation is on a background dispatcher",
            intent.contains("withContext(Dispatchers.Default) {")
        )
        assertTrue(
            "the persisted paint still runs before the head read",
            viewModel.indexOf("paintPersistedGridForEntry(") in
                0 until viewModel.indexOf("requestGuideGridWindow(", viewModel.indexOf("private fun requestGuideEntryWindowFor("))
        )
        assertTrue(
            "a grid request that races intent prep waits for cached paint",
            viewModel.contains("guideEntryPrepPending") &&
                viewModel.contains("prepGate.await()")
        )
        val gridRead = repository.substringAfter("suspend fun loadGuideGridWindow(")
            .substringBefore("private fun warmMissReason(")
        assertTrue(
            "the window query stays off the main thread",
            gridRead.contains("): Map<String, List<EpgProgramRow>> = withContext(Dispatchers.IO) {")
        )
        assertTrue(
            "lineup fingerprints are memoized instead of built per entry",
            viewModel.contains("private fun playlistMatchFingerprintFor(playlist: IptvPlaylist): String") &&
                viewModel.contains("private fun playlistIdFingerprintFor(playlist: IptvPlaylist): String") &&
                viewModel.contains("val playlistIdentity = withContext(Dispatchers.Default) {") &&
                viewModel.contains("playlistMatchFingerprintFor(playlist)") &&
                !viewModel.contains("val playlistIdentity = GuideMatchKey.playlistMatchFingerprint(playlist.channels)")
        )
        assertTrue(
            "zap lineup publication is off the main thread and guarded against cancellation",
            guideScreen.contains("withContext(Dispatchers.Default) {\n            val zapByChannelId") &&
                guideScreen.contains("if (!isActive) return@withContext")
        )
        assertTrue(
            "the sidebar is a lazy windowed column",
            guideGrid.contains("private fun GroupsSidebar(") &&
                guideGrid.substringAfter("private fun GroupsSidebar(").contains("LazyColumn(")
        )
        assertTrue(
            "sidebar compose is marked without waiting for program rows",
            guideGrid.contains("LaunchedEffect(sidebarVisible, overlayMode) {") &&
                guideGrid.contains("GuideEntryTrace.markElapsed(\"sidebarCompose\")")
        )
    }

    @Test
    fun `A2 critical trim keeps a hot window survivor and entry focus path stays intact`() {
        assertTrue(
            "critical trim captures one survivor before clearing the LRU",
            repository.contains("criticalGuideWindowSurvivor") &&
                repository.substringAfter("ReleaseTier.CRITICAL -> {")
                    .substringBefore("ReleaseTier.LOW_MEMORY -> {")
                    .contains("guideGridWindowCache.clear()") &&
                repository.contains("window=critical-survivor")
        )
        assertTrue(
            "low memory still clears the survivor",
            repository.substringAfter("ReleaseTier.LOW_MEMORY -> {")
                .substringBefore("fun guideSnapshotDropped()")
                .contains("criticalGuideWindowSurvivor = null")
        )
        assertTrue(
            "phone stamps entry in the body like TV",
            guideMobile.contains(
                "remember {\n            com.kennyb1201.kbstream.data.iptv.GuideEntryTrace.markEntry()"
            )
        )
        assertTrue(
            "overlay entry still lands on the playing channel row",
            guideGrid.contains("rows.indexOfFirst { it.channelKey == overlayLandingChannelKey }")
        )
        assertTrue(
            "interactive line names the heap delta explicitly",
            trace.contains("heapDeltaKb=\$heapDeltaKb") &&
                trace.contains("guide.entry.heap_delta_kb")
        )
    }

    @Test
    fun `B1 focus calls prefetch and the provider gate keeps one-connection discipline`() {
        assertTrue(
            "the guide exposes a focus callback",
            guideScreen.contains("onChannelFocused: ((IptvChannelWithEpg) -> Unit)? = null") &&
                guideGrid.contains("onChannelFocused: ((IptvChannelWithEpg) -> Unit)? = null") &&
                guideScreen.contains("onChannelFocused = onChannelFocused")
        )
        assertTrue(
            "row and cell focus invoke the callback",
            guideGrid.contains("onRowFocusState") &&
                guideGrid.contains("rows.getOrNull(rowIndex)?.item?.let(notify)") &&
                guideGrid.contains("onCellFocusState")
        )
        assertTrue(
            "the player host wires focus to the prefetcher",
            player.contains("notifyGuideChannelFocused") &&
                player.contains("liveChannelPrefetch.onChannelFocused(") &&
                player.contains("onChannelFocused = { item -> notifyGuideChannelFocused(item) }")
        )
        assertTrue(
            "the gate enforces max_connections per host and keeps exclusive preview/tune leases",
            gate.contains("maxConnectionsPerHost") &&
                gate.contains("fun maxConnectionsFor(url: String)") &&
                gate.contains("current.size >= limit") &&
                gate.contains("current.any { it.role == Role.PREVIEW }") &&
                gate.contains("shouldSkipPrefetch(")
        )
        assertTrue(
            "the prefetcher runs at most one request at a time and never overlaps preview/tune",
            prefetch.contains("inFlight.compareAndSet(false, true)") &&
                prefetch.contains("gate.shouldSkipPrefetch(channel.streamUrl)") &&
                prefetch.contains("gate.tryClaimPrefetch(channel.streamUrl)")
        )
        assertFalse(
            "a failed connect never calls the warm stamp",
            prefetch.substringAfter("if (body == null) {")
                .substringBefore("return@get")
                .contains("recordWarm(")
        )
    }

    @Test
    fun `B2 warm outcomes name every skip miss and success reason in diagnostics`() {
        assertTrue(
            "reason counters exist for the warm decisions",
            prefetch.contains("LiveChannelPrefetchDiagnostics") &&
                prefetch.contains("\"skip-lease\"") &&
                prefetch.contains("\"skip-gate\"") &&
                prefetch.contains("\"skip-warm\"") &&
                prefetch.contains("\"skip-playing\"") &&
                prefetch.contains("\"miss\"") &&
                prefetch.contains("\"warm\"") &&
                prefetch.contains("fun outcomeCounts()")
        )
        assertTrue(
            "copy diagnostics prints the reason counts",
            diagnostics.contains("LiveChannelPrefetchDiagnostics.line()") &&
                diagnostics.contains("prefetch-warm[") &&
                diagnostics.contains("prefetchHasData")
        )
    }

    @Test
    fun `C1 live entry and zap spans stay pinned on the live path`() {
        assertTrue(
            "zap ready and source ready are still recorded",
            player.contains("\"playback.zap_ready\"") &&
                player.contains("\"playback.source_ready\"")
        )
        assertTrue(
            "first frame and never-ready zap spans are still recorded",
            player.contains("\"playback.first_frame\"") &&
                player.contains("\"playback.zap_never_ready\"")
        )
        assertTrue(
            "zap warm hit is still recorded at tune time",
            player.contains("\"live.prefetch_warm\"") &&
                player.contains("liveChannelPrefetch.recentlyWarmed(channel.channelId)")
        )
        val liveProfile = player.substringAfter("val bufferDurations =")
            .substringBefore("// Media3 buffers")
        assertTrue(
            "the restored live profile stays 10/30/4/4 while VOD stays 15/60/6/5",
            liveProfile.contains("intArrayOf(10_000, 30_000, 4_000, 4_000)") &&
                liveProfile.contains("intArrayOf(15_000, 60_000, 6_000, 5_000)")
        )
    }
}
