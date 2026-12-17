package com.kennyb1201.kbstream.data.tmdb

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Source-level pins for the 2026-12-16 Where to Watch spec. */
class WatchProvidersContractTest {

    @Test
    fun `detail append payloads stay free of watch providers`() {
        assertFalse(TmdbAppend.MOVIE_FULL.contains("watch/providers"))
        assertFalse(TmdbAppend.TV_FULL.contains("watch/providers"))
    }

    @Test
    fun `provider endpoints are dedicated per-title calls`() {
        val api = source("data/tmdb/TmdbApiService.kt")
        assertTrue(api.contains("@GET(\"movie/{id}/watch/providers\")"))
        assertTrue(api.contains("@GET(\"tv/{id}/watch/providers\")"))
        assertTrue(api.contains("suspend fun getMovieWatchProviders("))
        assertTrue(api.contains("suspend fun getTvWatchProviders("))
    }

    @Test
    fun `repository trims caches and checks the existing park`() {
        val repo = source("data/tmdb/TmdbRepository.kt")
        assertTrue(repo.contains("suspend fun watchProviders("))
        assertTrue(repo.contains("trimWatchProviders(response, requested)"))
        assertTrue(repo.contains("tmdbReadParked(now)"))
        assertTrue(repo.contains("providers:\$key"))
        val rules = source("data/tmdb/WatchProvidersRules.kt")
        assertTrue(rules.contains("WATCH_PROVIDERS_TTL_MS = 7L * 24L"))
        assertTrue(rules.contains("WATCH_PROVIDERS_EMPTY_TTL_MS = 24L"))
        assertTrue(rules.contains("Streaming data provided by JustWatch ·"))
    }

    @Test
    fun `toggle defaults on syncs per profile and gates the fetch`() {
        val prefs = source("data/settings/AppPreferences.kt")
        assertTrue(
            prefs.contains(
                "fun getWatchProvidersEnabled(context: Context): Boolean =\n" +
                    "        prefs(context).getBoolean(KEY_DETAIL_WATCH_PROVIDERS, true)"
            )
        )
        assertTrue(prefs.contains("fun setWatchProvidersEnabled(context: Context, enabled: Boolean)"))
        val setter = prefs
            .substringAfter("fun setWatchProvidersEnabled(context: Context, enabled: Boolean)")
            .substringBefore("\n    }", missingDelimiterValue = "")
        assertTrue(setter.contains("syncDisplayPrefsBlob(context)"))
        val payload = source("data/sync/SyncPrefsPayload.kt")
        assertTrue(payload.contains("\"detail_watch_providers\""))
        val vm = source("ui/detail/DetailViewModel.kt")
        assertTrue(vm.contains("AppPreferences.getWatchProvidersEnabled(app)"))
        assertTrue(vm.contains("tmdbRepository.watchProviders(mediaType, tmdbId)"))
        val tvSettings = source("ui/settings/SettingsScreen.kt")
        val mobileSettings = source("ui/mobile/SettingsScreenMobile.kt")
        listOf(tvSettings, mobileSettings).forEach { settings ->
            assertTrue(settings.contains("label = \"Where to Watch\""))
            assertTrue(
                settings.contains("Show streaming, rent and buy services on Detail")
            )
            assertTrue(settings.contains("AppPreferences.setWatchProvidersEnabled(context, it)"))
        }
    }

    @Test
    fun `both detail surfaces carry the row attribution and focus rules`() {
        val tv = source("ui/detail/DetailScreen.kt")
        val mobile = source("ui/mobile/DetailScreenMobile.kt")
        listOf(tv, mobile).forEach { screen ->
            assertTrue(screen.contains("Where to Watch"))
            assertTrue(screen.contains("Streaming data provided by JustWatch · "))
            assertTrue(screen.contains("watchProviderLogoGroup"))
            assertTrue(screen.contains("No browser available"))
        }
        assertTrue(tv.contains("DetailRow.PROVIDERS"))
        assertTrue(tv.contains("hasProvidersRow = showWatchProviders"))
        assertTrue(tv.contains("PROVIDERS_ROW_KEY"))
        assertTrue(mobile.contains("if (kidsCeiling != null) it.forKids() else it"))
        val rules = source("data/tmdb/WatchProvidersRules.kt")
        assertTrue(rules.contains("fun WatchProviders.forKids()"))
        val diagnostics = source("data/reporting/Diagnostics.kt")
        assertTrue(diagnostics.contains("WatchProvidersTelemetry.line()"))
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "app/src/main/java/com/kennyb1201/kbstream/$relative")
            if (candidate.isFile) return candidate.readText()
            val appCandidate = File(dir, "src/main/java/com/kennyb1201/kbstream/$relative")
            if (appCandidate.isFile) return appCandidate.readText()
            dir = dir.parentFile
        }
        error("source missing: $relative")
    }
}
