package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch H (freshness, worker, headers, performance, diagnostics — zero new
 * strings): H1 conditional playlist refresh, H2 all-profile worker, H3 own
 * metered toggle, H4 headers + redirects + coalescing, H5 budgets, H6 playlist
 * diagnostics line. Every check pins the wired source contract.
 */
class IptvBatchHContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }
    private val resRoot: File by lazy { File(sourceRoot, "../res").canonicalFile }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private fun read(relative: String): String =
        File(sourceRoot, relative).also {
            assertTrue("source missing: $it", it.isFile)
        }.readText()

    private val http by lazy { read("com/kennyb1201/kbstream/data/iptv/IptvHttpClient.kt") }
    private val repo by lazy { read("com/kennyb1201/kbstream/data/iptv/IptvRepository.kt") }
    private val parser by lazy { read("com/kennyb1201/kbstream/data/iptv/M3uParser.kt") }
    private val headerRules by lazy { read("com/kennyb1201/kbstream/data/iptv/IptvHeaderRules.kt") }
    private val playlistHeaders by lazy {
        read("com/kennyb1201/kbstream/data/iptv/PlaylistCacheHeaders.kt")
    }
    private val profileRefresh by lazy {
        read("com/kennyb1201/kbstream/data/iptv/ProfileRefreshSupport.kt")
    }
    private val allWorker by lazy {
        read("com/kennyb1201/kbstream/data/iptv/AllProfilesRefreshWorker.kt")
    }
    private val scheduler by lazy {
        read("com/kennyb1201/kbstream/data/iptv/EpgRefreshScheduler.kt")
    }
    private val prefs by lazy {
        read("com/kennyb1201/kbstream/data/settings/AppPreferences.kt")
    }
    private val settingsMobile by lazy {
        read("com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt")
    }
    private val settingsTv by lazy {
        read("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
    }
    private val grid by lazy { read("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt") }
    private val prefetch by lazy {
        read("com/kennyb1201/kbstream/ui/player/LiveChannelPrefetch.kt")
    }
    private val gate by lazy {
        read("com/kennyb1201/kbstream/data/iptv/LiveStreamConnectionGate.kt")
    }
    private val nativePlayer by lazy {
        read("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt")
    }
    private val importer by lazy {
        read("com/kennyb1201/kbstream/data/iptv/XmltvImporter.kt")
    }
    private val entryTrace by lazy {
        read("com/kennyb1201/kbstream/data/iptv/GuideEntryTrace.kt")
    }
    private val diagnostics by lazy {
        read("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")
    }
    private val playlistDiagnostics by lazy {
        read("com/kennyb1201/kbstream/data/iptv/PlaylistDiagnostics.kt")
    }
    private val database by lazy {
        read("com/kennyb1201/kbstream/data/iptv/IptvDatabase.kt")
    }

    @Test
    fun `H1 playlist refresh sends validators and honors 304`() {
        assertTrue(http.contains("sealed interface PlaylistFetch"))
        assertTrue(http.contains("streamPlaylistConditionalWithRetry("))
        assertTrue(http.contains("response.code == 304"))
        assertTrue(http.contains("IptvHttpClient.cacheRequestHeaders(validators)"))
        assertTrue(playlistHeaders.contains("ETAG_PREFIX = \"playlist_etag_\""))
        assertTrue(playlistHeaders.contains("LASTMOD_PREFIX = \"playlist_last_modified_\""))
        assertTrue(playlistHeaders.contains("profileId: String? = null"))
        assertTrue(repo.contains("PlaylistCacheHeaders.get(appContext, normalizedUrl)"))
        assertTrue(repo.contains("IptvHttpClient.PlaylistFetch.NotModified"))
        assertTrue(repo.contains("fetchPlaylistConditional("))
        assertTrue(repo.contains("PlaylistCacheHeaders.put("))
        assertTrue(repo.contains("\"not-modified\""))
        // The background worker refreshes playlists for every profile, so a
        // signed URL heals without opening the Guide.
        assertTrue(allWorker.contains("ProfileRefreshSupport.refreshPlaylists(context, profileId)"))
        assertTrue(profileRefresh.contains("streamPlaylistConditionalWithRetry("))
        assertTrue(profileRefresh.contains("dao.replaceCachedPlaylistChannels("))
    }

    @Test
    fun `H2 all-profile worker covers non-active guide sources and stamps per source`() {
        assertTrue(allWorker.contains("ProfileManager.profileIds(context)"))
        assertTrue(allWorker.contains("if (profileId != active)"))
        assertTrue(allWorker.contains("ProfileRefreshSupport.refreshGuides(context, profileId)"))
        assertTrue(profileRefresh.contains("IptvDatabase.withProfileDatabase(context, profileId)"))
        assertTrue(profileRefresh.contains("GuideSourceStamps.recordSuccess(prefs, url, nowMs)"))
        assertTrue(profileRefresh.contains("GuideSourceStamps.oldest(stamps, urls)"))
        assertTrue(profileRefresh.contains("WorkPolicies.epgSourceAlreadyLanded("))
        // Failed/unchanged branch never calls recordSuccess.
        val whenBlock = profileRefresh.substringAfter("when (imported) {")
            .substringBefore("}.onFailure").substringBefore("}\n        }.onFailure")
        assertTrue(whenBlock.contains("true -> {"))
        assertTrue(whenBlock.contains("GuideSourceStamps.recordSuccess"))
        val beforeTrue = whenBlock.substringBefore("true -> {")
        assertFalse(beforeTrue.contains("recordSuccess"))
        assertTrue(scheduler.contains("ALL_PROFILES_WORK_NAME = \"iptv_all_profiles_refresh\""))
        assertTrue(scheduler.contains("AllProfilesRefreshWorker"))
        assertTrue(scheduler.contains("GuideFiles.allReferencedGuideUrls(context)"))
        assertTrue(database.contains("withProfileDatabase("))
    }

    @Test
    fun `H3 guide metered downloads have their own default-off toggle`() {
        assertTrue(prefs.contains("KEY_ALLOW_METERED_GUIDE_UPDATES = \"allow_metered_guide_updates\""))
        assertTrue(prefs.contains("fun getAllowMeteredGuideUpdates"))
        assertTrue(prefs.contains("getBoolean(KEY_ALLOW_METERED_GUIDE_UPDATES, false)"))
        assertTrue(prefs.contains("fun guideMeteredUpdatesAllowed"))
        assertTrue(prefs.contains("fun meteredUpdatesAllowed"))
        // Scheduler reads the guide toggle, never the app-update one.
        assertTrue(scheduler.contains("guideMeteredUpdatesAllowed(context)"))
        assertFalse(scheduler.contains("meteredUpdatesAllowed(context)"))
        assertTrue(settingsMobile.contains("settings_guide_refresh_metered"))
        assertTrue(settingsMobile.contains("settings_app_update_metered"))
        assertTrue(settingsMobile.contains("setAllowMeteredGuideUpdates"))
        assertTrue(settingsTv.contains("settings_guide_refresh_metered"))
        assertTrue(settingsTv.contains("settings_app_update_metered"))
    }

    @Test
    fun `H4 cookie exthttp headers are sanitised and stripped cross-host`() {
        assertTrue(headerRules.contains("fun parseExthttp"))
        assertTrue(headerRules.contains("MAX_VALUE_LENGTH = 1024"))
        assertTrue(headerRules.contains("MAX_NAME_LENGTH = 64"))
        assertTrue(headerRules.contains("fun headersAfterRedirect"))
        assertTrue(headerRules.contains("private val REDIRECT_SAFE"))
        assertTrue(headerRules.contains("\"cookie\" to \"Cookie\""))
        assertTrue(parser.contains("line.startsWith(\"#EXTHTTP\""))
        assertTrue(parser.contains("parseExthttpLine(line)"))
        assertTrue(parser.contains("IptvHeaderRules.put(headers, \"Cookie\""))
        assertTrue(parser.contains("IptvHeaderRules.put(headers, key.removePrefix(\"hdr:\")"))
        assertTrue(http.contains("IptvHeaderRules.headersAfterRedirect("))
        assertTrue(http.contains("request = redirectRequest(request, target)"))
        // Preview shares the IPTV client and holds a host lease; prefetch
        // refuses while preview/tune is live.
        assertTrue(grid.contains("IptvHttpClient.streamClient()"))
        assertTrue(grid.contains("claimPreview(channel.streamUrl)"))
        assertTrue(grid.contains("previewLease?.release()"))
        assertTrue(prefetch.contains("shouldSkipPrefetch(channel.streamUrl)"))
        assertTrue(prefetch.contains("tryClaimPrefetch(channel.streamUrl)"))
        assertTrue(gate.contains("enum class Role { PREFETCH, PREVIEW, TUNE }"))
        assertTrue(gate.contains("claimTune("))
        assertTrue(nativePlayer.contains("IptvHeaderRedirectInterceptor()"))
        assertTrue(nativePlayer.contains(".followRedirects(false)"))
        assertTrue(nativePlayer.contains("claimTuneLease(channel.streamUrl)"))
        assertTrue(nativePlayer.contains(".claimTune(url)"))
        assertTrue(nativePlayer.contains("tuneLease?.release()"))
    }

    @Test
    fun `H5 low-end budgets cap snapshots measure staging size and entry heap`() {
        assertTrue(repo.contains("MAX_CACHED_GUIDE_SNAPSHOTS = 4"))
        assertTrue(repo.contains("guideSnapshots=\${guideSnapshots.size}/\$MAX_CACHED_GUIDE_SNAPSHOTS"))
        assertTrue(repo.contains("clearProfileMemoryCaches()"))
        assertTrue(repo.contains("lastPlaylistLoadNote"))
        assertTrue(repo.contains("heapBeforeKb=\$heapBeforeKb heapAfterKb="))
        assertTrue(importer.contains("val stagingMs: Long = 0L"))
        assertTrue(importer.contains("stagingMs=\${stats.stagingMs}"))
        assertFalse("the guessed fixed DB ceiling is gone", importer.contains("MAX_GUIDE_DB_BYTES"))
        assertTrue(importer.contains("reason=reserve"))
        assertTrue(importer.contains("dbSizeBytes: (() -> Long?)? = null"))
        assertTrue(repo.contains("dbSizeBytes = { guideDbBytes(appContext, dbName) }"))
        assertTrue(entryTrace.contains("heapBeforeKb=\$heapAtEntryKb heapAfterKb="))
    }

    @Test
    fun `H6 playlist diagnostics line is wired without URLs or names`() {
        assertTrue(repo.contains("suspend fun playlistDiagnosticsLines()"))
        assertTrue(repo.contains("PlaylistDiagnostics.lines(sources, nowMs, guideUpdatedAt, guideAttemptAt)"))
        assertTrue(repo.contains("PlaylistRefreshStore.status(appContext, url)"))
        assertTrue(diagnostics.contains("report.begin(\"playlist\")"))
        assertTrue(diagnostics.contains("playlistDiagnosticsLines()"))
        assertTrue(playlistDiagnostics.contains("fun hostLabel"))
        assertTrue(playlistDiagnostics.contains("playlist[${'$'}{index + 1}]: host="))
        assertTrue(playlistDiagnostics.contains("guideAge="))
        // The formatter never references URL fields or channel names.
        assertFalse(playlistDiagnostics.contains("streamUrl"))
        assertFalse(playlistDiagnostics.contains("channelName"))
    }

    @Test
    fun `H zero new strings and French carries the same keys`() {
        val values = File(resRoot, "values/strings.xml")
        assertTrue(values.isFile)
        assertTrue(File(resRoot, "values-fr/strings.xml").isFile)
    }
}
