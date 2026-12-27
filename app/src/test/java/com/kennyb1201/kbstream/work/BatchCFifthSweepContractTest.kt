package com.kennyb1201.kbstream.work

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch C (fifth sweep): periodic work diff-skip and constraints. */
class BatchCFifthSweepContractTest {

    private fun read(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                val candidate = File(dir, "${prefix}src/main/java/$path")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $path")
    }

    @Test
    fun `tv preview skips unchanged payloads`() {
        val pub = read("com/kennyb1201/kbstream/data/tv/TvPreviewChannelPublisher.kt")
        assertTrue(pub.contains("KEY_FINGERPRINT"))
        assertTrue(pub.contains("prefs.getInt(KEY_FINGERPRINT, 0) == fingerprint"))
        assertTrue(pub.contains(".putInt(KEY_FINGERPRINT, fingerprint)"))
    }

    @Test
    fun `watch next skips unchanged resolver updates`() {
        val launcher = read("com/kennyb1201/kbstream/data/tv/TvLauncherPublisher.kt")
        assertTrue(launcher.contains("KEY_FINGERPRINTS"))
        assertTrue(launcher.contains("if (oldFingerprints[entry.id] == fingerprint) return@forEach"))
        assertTrue(launcher.contains(".putString(KEY_FINGERPRINTS, nextFingerprints.toString())"))
    }

    @Test
    fun `unconfigured periodic work is cancelled instead of armed`() {
        val epg = read("com/kennyb1201/kbstream/data/iptv/EpgRefreshScheduler.kt")
        val iptvVm = read("com/kennyb1201/kbstream/ui/iptv/IptvViewModel.kt")
        val simkl = read("com/kennyb1201/kbstream/work/SimklSyncWorker.kt")
        val simklRepo = read("com/kennyb1201/kbstream/data/simkl/SimklRepository.kt")
        val addon = read("com/kennyb1201/kbstream/work/AddonManifestRefreshWorker.kt")
        val addonManager = read("com/kennyb1201/kbstream/data/addon/AddonManager.kt")
        val tvdb = read("com/kennyb1201/kbstream/work/TvdbUpdatesWorker.kt")
        val cache = read("com/kennyb1201/kbstream/work/CacheMaintenanceWorker.kt")
        val torbox = read("com/kennyb1201/kbstream/work/TorBoxLibraryWorker.kt")
        val mainApp = read("com/kennyb1201/kbstream/MainApplication.kt")
        val tvSettings = read("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
        val mobileSettings = read("com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt")

        assertTrue(epg.contains("if (GuideFiles.guideUrls(context).isEmpty()) {"))
        assertTrue(epg.contains("workManager.cancelUniqueWork(WORK_NAME)"))
        assertTrue(iptvVm.contains("refreshEpgSchedule()"))
        assertTrue(iptvVm.contains("EpgRefreshScheduler.schedule(app)"))

        assertTrue(simkl.contains("if (!repository.isConfigured() || !repository.hasToken()) {"))
        assertTrue(simkl.contains("workManager.cancelUniqueWork(WORK_NAME)"))
        assertTrue(simklRepo.contains("SimklSyncWorker.syncSchedule(ctx)"))
        assertTrue(mainApp.contains("if (!simkl.isConfigured() || !simkl.hasToken()) {"))
        assertTrue(mainApp.contains("workManager.cancelUniqueWork(SIMKL_SYNC_WORK_NAME)"))

        assertTrue(addon.contains("AddonManager.getInstance(context).getInstalledAddons().isEmpty()"))
        assertTrue(addon.contains("workManager.cancelUniqueWork(WORK_NAME)"))
        assertTrue(addonManager.contains("AddonManifestRefreshWorker.syncSchedule(context)"))
        assertTrue(mainApp.contains("if (addonManager.getInstalledAddons().isEmpty()) {"))
        assertTrue(mainApp.contains("workManager.cancelUniqueWork(ADDON_REFRESH_WORK_NAME)"))

        assertTrue(tvdb.contains("TvdbOrderStore.trackedShows(context).isNotEmpty()"))
        assertTrue(tvdb.contains("workManager.cancelUniqueWork(PERIODIC_WORK_NAME)"))
        assertTrue(tvSettings.contains("TvdbUpdatesWorker.schedule(context)"))
        assertTrue(mobileSettings.contains("TvdbUpdatesWorker.schedule(context)"))

        assertTrue(cache.contains("if (!hasMaintenanceTargets(context)) {"))
        assertTrue(cache.contains("workManager.cancelUniqueWork(WORK_NAME_ONCE)"))
        assertTrue(torbox.contains("fun syncOnLaunch(context: Context)"))
        assertTrue(torbox.contains("System.currentTimeMillis() - last >= TimeUnit.HOURS.toMillis(INTERVAL_HOURS)"))
        assertTrue(mainApp.contains("TorBoxLibraryWorker.syncOnLaunch(this)"))
    }

    @Test
    fun `long rounds defer on low battery and metered override is phone-only`() {
        val epg = read("com/kennyb1201/kbstream/data/iptv/EpgRefreshScheduler.kt")
        val addon = read("com/kennyb1201/kbstream/work/AddonManifestRefreshWorker.kt")
        val simkl = read("com/kennyb1201/kbstream/work/SimklSyncWorker.kt")
        val tvdb = read("com/kennyb1201/kbstream/work/TvdbUpdatesWorker.kt")
        val torbox = read("com/kennyb1201/kbstream/work/TorBoxLibraryWorker.kt")
        val mainApp = read("com/kennyb1201/kbstream/MainApplication.kt")
        val tvSettings = read("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
        val mobileSettings = read("com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt")
        val battery = ".setRequiresBatteryNotLow(!com.kennyb1201.kbstream.FormFactor.isTv)"
        assertTrue(epg.contains(battery))
        assertTrue(addon.contains(battery))
        assertTrue(simkl.contains(battery))
        assertTrue(tvdb.contains(battery))
        assertTrue(torbox.contains(battery))
        assertEquals(2, Regex(Regex.escape(battery)).findAll(mainApp).count())
        assertFalse(tvSettings.contains("label = \"Updates on mobile data\""))
        assertTrue(
            "H3: guide metered toggle has its own row on phone",
            mobileSettings.contains("R.string.settings_guide_refresh_metered") &&
                mobileSettings.contains("setAllowMeteredGuideUpdates")
        )
        assertTrue(
            "H3: app-update metered toggle remains on phone",
            mobileSettings.contains("R.string.settings_app_update_metered") &&
                mobileSettings.contains("AppPreferences.setAllowMeteredUpdates(context, enabled)")
        )
        assertTrue(
            "H3: TV carries its own guide metered toggle",
            tvSettings.contains("R.string.settings_guide_refresh_metered") &&
                tvSettings.contains("setAllowMeteredGuideUpdates")
        )
    }

    @Test
    fun `epg and update downloads prefer unmetered with a user override`() {
        val prefs = read("com/kennyb1201/kbstream/data/settings/AppPreferences.kt")
        val epg = read("com/kennyb1201/kbstream/data/iptv/EpgRefreshScheduler.kt")
        val update = read("com/kennyb1201/kbstream/work/UpdateDownloadWorker.kt")
        assertTrue(prefs.contains("getAllowMeteredUpdates"))
        assertTrue(prefs.contains("KEY_ALLOW_METERED_UPDATES"))
        assertTrue(
            prefs.contains("fun meteredUpdatesAllowed(context: Context): Boolean =") &&
                prefs.contains("FormFactor.isTv || getAllowMeteredUpdates(context)")
        )
        assertTrue(epg.contains(".guideMeteredUpdatesAllowed(context)"))
        assertTrue(update.contains(".meteredUpdatesAllowed(context)"))
        assertTrue(epg.contains("NetworkType.UNMETERED"))
        assertTrue(epg.contains("setRequiresBatteryNotLow(!com.kennyb1201.kbstream.FormFactor.isTv)"))
        assertTrue(update.contains("NetworkType.UNMETERED"))
    }

    @Test
    fun `mobile metered updates stay searchable on phone and hidden on TV`() {
        val search = read("com/kennyb1201/kbstream/ui/settings/SettingsSearch.kt")
        val mobileOnly = search.substringAfter(
            "internal val MOBILE_ONLY_SEARCH_KEYS: Set<String> = setOf("
        ).substringBefore(")")
        assertTrue(mobileOnly.contains("\"about.allow-metered-updates\""))
        assertEquals(
            "the search entry stays for phone search",
            2,
            Regex(Regex.escape("\"about.allow-metered-updates\"")).findAll(search).count()
        )
        assertTrue(
            "the phone label still resolves through the index",
            search.contains("\"Updates on mobile data\"")
        )
    }

    @Test
    fun `tv is exempt from both updater cellular saver refusals`() {
        val updater = read("com/kennyb1201/kbstream/data/update/AppUpdater.kt")
        val guard = "if (!FormFactor.isTv &&\n" +
            "            AppPreferences.getCellularDataSaver(context) &&\n" +
            "            NetworkMetering.isMetered(context)\n" +
            "        )"
        assertEquals(
            "both the manual download and the background download exempt TV",
            2,
            Regex(Regex.escape(guard)).findAll(updater).count()
        )
        assertEquals(
            "there are exactly two cellular-saver checks",
            2,
            Regex(Regex.escape("AppPreferences.getCellularDataSaver(context)")).findAll(updater).count()
        )
    }
}
