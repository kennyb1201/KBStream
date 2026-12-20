package com.kennyb1201.kbstream.data.tmdb

import com.kennyb1201.kbstream.ui.detail.DetailRow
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
            assertTrue(
                settings.contains("label = \"Where to Watch\"") ||
                    settings.contains("R.string.settings_where_to_watch")
            )
            assertTrue(
                settings.contains("Show where this title is available on Detail") ||
                    settings.contains("R.string.settings_show_where_this_title_is_available_on")
            )
            assertFalse(
                settings.contains("Show streaming, rent and buy services on Detail")
            )
            assertTrue(settings.contains("AppPreferences.setWatchProvidersEnabled(context, it)"))
        }
    }

    @Test
    fun `top-right cluster is shared display-only and the old body stop is gone`() {
        val tv = source("ui/detail/DetailScreen.kt")
        val mobile = source("ui/mobile/DetailScreenMobile.kt")
        val cluster = source("ui/detail/WatchProvidersCluster.kt")
        val chain = source("ui/detail/DetailFocusChain.kt")
        val tabs = source("ui/detail/DetailTabs.kt")

        assertTrue(tv.contains("WatchProvidersCluster("))
        assertTrue(tv.contains("maxLogos = WATCH_PROVIDERS_TV_MAX_LOGOS"))
        assertTrue(tv.contains("logoSize = 36.dp"))
        assertTrue(tv.contains("visibleWatchProviders?.let { providers ->"))
        assertTrue(tv.contains("modifier = Modifier.weight(1f)"))
        assertTrue(tv.contains("verticalAlignment = Alignment.Top"))
        assertTrue(mobile.contains("WatchProvidersCluster("))
        assertTrue(mobile.contains("maxLogos = WATCH_PROVIDERS_PHONE_MAX_LOGOS"))
        assertTrue(mobile.contains("logoSize = 32.dp"))
        assertTrue(mobile.contains("widthIn(max = WatchProvidersPhoneClusterMaxWidth)"))
        assertTrue(
            mobile.contains("padding(end = WatchProvidersPhoneClusterMaxWidth + 8.dp)")
        )
        assertTrue(tv.contains("padding(horizontal = 24.dp)"))
        assertTrue(mobile.contains(".padding(horizontal = 16.dp, vertical = 12.dp)"))
        listOf(tv, mobile).forEach { screen ->
            assertFalse(screen.contains("WatchProvidersSection"))
            assertFalse(screen.contains("Where to Watch"))
            assertFalse(screen.contains("No browser available"))
            assertTrue(screen.contains("if (kidsCeiling != null) it.forKids() else it"))
        }
        assertFalse(tv.contains("DetailRow.PROVIDERS"))
        assertFalse(tv.contains("hasProvidersRow"))
        assertFalse(tv.contains("PROVIDERS_ROW_KEY"))
        assertFalse(chain.contains("PROVIDERS"))
        assertFalse(tabs.contains("PROVIDERS"))
        assertTrue(DetailRow.entries.none { it.name == "PROVIDERS" })

        // Attribution + logos are in the shared cluster, never interactive.
        assertTrue(
            cluster.contains("R.string.watch_providers_attribution") &&
                strings.contains(
                    "<string name=\"watch_providers_attribution\">" +
                        "Streaming data provided by JustWatch · %1\$s</string>"
                )
        )
        assertTrue(cluster.contains("watchProviderClusterGroup(providers, maxLogos)"))
        assertTrue(
            cluster.contains("R.string.watch_providers_more") &&
                strings.contains(
                    "<string name=\"watch_providers_more\">+%1\$d</string>"
                )
        )
        assertTrue(cluster.contains("contentDescription = name"))
        assertTrue(
            "no attribution when the merged logo list is empty",
            cluster.indexOf("if (merged.isEmpty()) return") in 0 until
                cluster.indexOf("R.string.watch_providers_attribution")
        )
        listOf(tv, mobile, cluster).forEach { surface ->
            assertFalse("the country link is no longer read by Detail UI", surface.contains(".link"))
        }
        listOf(
            "focusable",
            "clickable",
            "Surface(onClick",
            "FocusRequester",
            "focusRequester",
            ".semantics { onClick"
        ).forEach { forbidden ->
            assertFalse(
                "the display-only watch-provider cluster must not contain $forbidden",
                cluster.contains(forbidden)
            )
        }

        val rules = source("data/tmdb/WatchProvidersRules.kt")
        assertTrue(rules.contains("fun WatchProviders.forKids()"))
        assertTrue(rules.contains("WATCH_PROVIDERS_TV_MAX_LOGOS = 6"))
        assertTrue(rules.contains("WATCH_PROVIDERS_PHONE_MAX_LOGOS = 4"))
        val diagnostics = source("data/reporting/Diagnostics.kt")
        assertTrue(diagnostics.contains("WatchProvidersTelemetry.line("))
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

    private val strings: String by lazy { readStrings() }

    private fun readStrings(): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/res/values/strings.xml")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        error("strings.xml missing")
    }
}
