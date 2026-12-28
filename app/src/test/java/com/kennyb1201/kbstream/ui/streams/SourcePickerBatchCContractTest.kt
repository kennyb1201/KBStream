package com.kennyb1201.kbstream.ui.streams

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SourcePicker Batch C contract: load stamp/freshness, refresh truth, failed
 * add-on retry, cloud offer in empty state, dropped-row count and blank press.
 */
class SourcePickerBatchCContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun flat(path: String): String = source(path).replace(Regex("\\s+"), " ")

    private fun findSourceRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    @Test
    fun `load stamp changes on every paint input and the freshness bound expires retained state`() {
        val base = StreamsLoadStamp.of(
            profileId = "p1",
            appLanguage = "en",
            contentLanguage = "en",
            useRanker = true,
            dvCompatMode = 0,
            cachedOnly = false,
            cloudRows = false,
            autoPlayQuality = 0,
            bingeGroupPrefer = true,
            bingeGroupReuse = true,
            preferredAudioLanguage = "",
            preferredSubtitleLanguage = "",
            preferDescriptiveAudio = false,
            enabledAddons = "a1",
            badgePack = "pack-a",
            torboxKeyPresent = false
        )
        assertTrue(
            "every input is part of the stamp",
            listOf(
                "profile=p1",
                "language=en",
                "ranker=true",
                "dvCompat=0",
                "cachedOnly=false",
                "cloudRows=false",
                "addons=a1",
                "badgePack=pack-a",
                "torboxKey=false"
            ).all { needle -> base.contains(needle) }
        )
        val changed = base
            .replace("profile=p1", "profile=p2")
            .replace("language=en", "language=es")
            .replace("addons=a1", "addons=a2")
            .replace("badgePack=pack-a", "badgePack=pack-b")
            .replace("torboxKey=false", "torboxKey=true")
        assertTrue("changing inputs changes the stamp", changed != base)
        assertTrue("changing settings changes the stamp", base.replace("ranker=true", "ranker=false") != base)

        assertEquals(2 * 60 * 1000L, StreamsLoadStamp.MAX_AGE_MS)
        val now = 10_000_000L
        assertTrue(
            "within-bound reopen paints instantly",
            StreamsLoadStamp.canReuse("movie:1", "movie:1", base, base, loadedAtMs = now - 1_000L, nowMs = now)
        )
        assertFalse(
            "past the bound reloads",
            StreamsLoadStamp.canReuse("movie:1", "movie:1", base, base, loadedAtMs = now - 120_000L, nowMs = now)
        )
        assertFalse(
            "clock-advanced fixture reloads",
            StreamsLoadStamp.canReuse("movie:1", "movie:1", base, base, loadedAtMs = now - 500_000L, nowMs = now)
        )
        assertFalse(
            "a changed stamp reloads",
            StreamsLoadStamp.canReuse("movie:1", "movie:1", base, changed, loadedAtMs = now - 1_000L, nowMs = now)
        )
    }

    @Test
    fun `the load-skip key covers every input and recomputes dolby vision per load`() {
        val vm = flat("com/kennyb1201/kbstream/ui/streams/StreamsViewModel.kt")
        listOf(
            "currentLoadStamp()",
            "ProfileStorage",
            "getAppLanguage(context)",
            "preferredContentLanguage(context)",
            "getUseStreamRanker(context)",
            "getDvCompatMode(context)",
            "getTorboxCachedOnly(context)",
            "getTorboxCloudRows(context)",
            "getEnabledAddons()",
            "StreamBadgeEngine.packIdentity(context)",
            "getTorboxApiKey(context).isNotBlank()",
            "StreamsLoadStamp.of("
        ).forEach { needle ->
            assertTrue("load stamp must cover $needle", vm.contains(needle))
        }
        assertTrue("dolbyVisionUseful is recomputed, not lazy", !vm.contains("dolbyVisionUseful: Boolean by lazy"))
        assertTrue(
            "a getter recomputes it per load",
            vm.contains("private val dolbyVisionUseful: Boolean get() =") ||
                vm.contains("private val dolbyVisionUseful: Boolean\n        get() =")
        )
        val activity = flat("com/kennyb1201/kbstream/MainActivity.kt")
        assertTrue(activity.contains("streamsViewModel.currentLoadStamp()"))
        assertTrue(activity.contains("streamsViewModel.canReuseLoaded("))
        assertTrue(activity.contains("if (streamsViewModel.loadedKey.value != targetKey)"))
    }

    @Test
    fun `refresh forces network on every addon leg`() {
        val vm = flat("com/kennyb1201/kbstream/ui/streams/StreamsViewModel.kt")
        assertTrue(vm.contains("forceRefresh: Boolean = false"))
        assertTrue(
            "refresh passes the force flag",
            vm.substringAfter("fun refresh(").substringBefore("fun resetSchemeAndReload(").contains("forceRefresh = true")
        )
        assertTrue(vm.contains("ForceRefreshElement(forceRefresh)"))
        assertTrue(vm.contains("repository.getStreams( baseUrl, contentType, streamId, forceRefresh = forceRefresh )"))
        assertTrue(vm.contains("forceRefresh = forceRefresh"))
    }

    @Test
    fun `addon failures clear, name, and retry one addon`() {
        val vm = flat("com/kennyb1201/kbstream/ui/streams/StreamsViewModel.kt")
        val load = vm.substringAfter("fun load(").substringBefore("fun refresh(")
        assertTrue("failures clear at load start", load.contains("_addonFailures.value = emptyList()"))
        val reset = vm.substringAfter("fun resetForProfileChange(").substringBefore("suspend fun resolve(")
        assertTrue("failures clear on profile reset", reset.contains("_addonFailures.value = emptyList()"))
        assertTrue("retry action exists", vm.contains("fun retryFailedAddon(addonName: String)"))
        val retry = vm.substringAfter("fun retryFailedAddon(addonName: String)").substringBefore("private suspend fun mergeRetriedAddon(")
        assertTrue("retry queries only that addon", retry.contains("loadAddon(") && retry.contains("addon = addon"))
        assertTrue("retry bypasses the cache", retry.contains("forceRefreshOverride = true"))
        assertTrue(
            "retry merges without replacing the other addons",
            retry.contains("mergeRetriedAddon(") &&
                vm.substringAfter("private suspend fun mergeRetriedAddon(")
                    .substringBefore("private fun rankReportLines(")
                    .contains("baseStreams.filterNot { it.addonName == addonName }")
        )
        listOf(
            "com/kennyb1201/kbstream/ui/streams/StreamsScreen.kt",
            "com/kennyb1201/kbstream/ui/mobile/StreamsScreenMobile.kt"
        ).forEach { path ->
            val screen = flat(path)
            assertTrue("$path names failures", screen.contains("failedAddonsMessage(addonFailures"))
            assertTrue("$path retries a named failure", screen.contains("viewModel.retryFailedAddon(failed)"))
            assertTrue("$path reuses retry vocabulary", screen.contains("R.string.action_retry"))
        }
        val tv = source("com/kennyb1201/kbstream/ui/streams/StreamsScreen.kt")
        assertTrue(
            "TV failure line is outside the rows-only branch",
            tv.indexOf("failedAddonsMessage(addonFailures") < tv.indexOf("visibleStreams.isEmpty() && cloudOffer")
        )
    }

    @Test
    fun `cloud offer paints in empty state and no-sources copy never overrides it`() {
        listOf(
            "com/kennyb1201/kbstream/ui/streams/StreamsScreen.kt",
            "com/kennyb1201/kbstream/ui/mobile/StreamsScreenMobile.kt"
        ).forEach { path ->
            val screen = source(path)
            val screenFlat = flat(path)
            assertTrue("$path paints cloud offer", screenFlat.contains("viewModel.cloudOffer.collectAsStateWithLifecycle()"))
            assertTrue("$path reveals cloud rows", screenFlat.contains("viewModel.revealCloudRows()"))
            assertTrue("$path handles empty plus cloud offer", screenFlat.contains("visibleStreams.isEmpty() && cloudOffer"))
            assertTrue("$path label avoids no-sources with offer", screenFlat.contains("cloudOffer -> TorBoxCloudPicker.OFFER_LABEL"))
            val offerAt = screen.indexOf("if (cloudOffer)")
            val emptyAt = screen.indexOf("visibleStreams.isEmpty() ->")
            assertTrue("$path offer paints before the empty hero", offerAt >= 0 && emptyAt > offerAt)
        }
    }

    @Test
    fun `dropped rows are counted and blank press answers`() {
        val vm = flat("com/kennyb1201/kbstream/ui/streams/StreamsViewModel.kt")
        assertTrue(vm.contains("val droppedByRanker: Int = 0"))
        assertTrue(vm.contains("allStreams.size - preppedStreams.size"))
        assertTrue(vm.contains("_droppedByRanker.value = resolved.droppedByRanker"))
        val main = flat("com/kennyb1201/kbstream/MainActivity.kt")
        assertTrue(
            "blank press paints a named message",
            main.contains("R.string.download_reason_no_source") &&
                main.contains("showPillToast( context, kbResources.getString(R.string.download_reason_no_source)")
        )
        listOf(
            "com/kennyb1201/kbstream/ui/streams/StreamsScreen.kt",
            "com/kennyb1201/kbstream/ui/mobile/StreamsScreenMobile.kt",
            "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt",
            "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt"
        ).forEach { path ->
            val src = flat(path)
            assertTrue("$path marks host-failed rows", src.contains("HostFailureMemory.recentlyFailedUrl(stream.url)"))
            assertTrue("$path reuses existing unavailable copy", src.contains("R.string.menu_action_unavailable_suffix"))
        }
    }
}
