package com.kennyb1201.kbstream.data.tvdb

import android.content.Context
import com.kennyb1201.kbstream.BuildConfig
import com.kennyb1201.kbstream.data.settings.AppPreferences

/**
 * Where TheTVDB is, and what identifies this app to it (spec 2026-11-13, F1).
 *
 * The key is the APP's, one value for every user, profile and device - the same
 * wiring TMDB's, fanart's and MAL's use: `local.properties` first, then the
 * environment, then blank. It is public by construction (it is the `apikey` in
 * every `/v4/login` call, so it is in every published APK) and is deliberately
 * NOT named as a secret: SimklClientConfigTest fails the build on any
 * `*SECRET*` BuildConfig field, and TVDB has no client secret to have. The
 * subscriber PIN, which IS per user, never enters the APK (see
 * [TvdbTokenStore] and AppPreferences.getTvdbPin).
 *
 * A viewer may also bring their OWN key (audit 2026-12-15): it is saved in the
 * encrypted key store and wins over the project key above, so a build that
 * shipped without one still reaches TVDB, and a viewer who registered a key
 * uses theirs. [apiKey] stays the build's value; [apiKey] with a Context is the
 * one every request uses.
 *
 * A blank key is a BUILD fact, not a user setting: the episode-order row is
 * then not offered at all, and every surface behaves exactly as it did before
 * this feature existed (F4).
 */
object TvdbConfig {

    /**
     * v4's base, verified against `thetvdb.github.io/v4-api` (4.7.10) on
     * 2026-11-13. The trailing slash is absent on purpose: paths are appended
     * as `/series/...` and a double slash is a different resource to some
     * proxies.
     */
    const val API_BASE = "https://api4.thetvdb.com/v4"

    /** The public API host only, for diagnostics (never a URL or query). */
    val API_HOST: String get() = API_BASE.substringAfter("://").substringBefore('/')

    /** What every request calls itself, so a report pins the release. */
    const val USER_AGENT = "KBStream/" + BuildConfig.VERSION_NAME

    /**
     * Attribution is a licensing condition, not a courtesy: "Unless approved by
     * TheTVDB, attribution with a direct link to TheTVDB.com must be displayed
     * to end users viewing metadata from our API" (api-information page, read
     * 2026-11-13). The order picker is the one surface that shows TVDB-sourced
     * metadata, so it carries this line and the link.
     */
    const val ATTRIBUTION = "Metadata provided by TheTVDB"
    const val ATTRIBUTION_URL = "https://thetvdb.com"

    /** The project key; blank in a build that was never given one. */
    val apiKey: String get() = BuildConfig.TVDB_API_KEY

    /**
     * The key a request actually uses (audit 2026-12-15): the viewer's own when
     * one is saved, else the project key above.
     *
     * The viewer's key wins because it is the more specific answer - someone who
     * registered a TVDB key did it to use it - and because a build that shipped
     * without a project key has no other way to reach TVDB at all.
     */
    /**
     * The credential pair a login should carry right now (spec 2026-12-14, F1).
     *
     * - a saved user key: that key, with the saved PIN if any;
     * - no saved key but a PIN: the app's key, with that PIN (a PIN is a
     *   subscriber's credential for whichever key is in use);
     * - neither: the app's key alone, no PIN field in the login body.
     *
     * Every one of these reads the profile's own encrypted store, so two
     * profiles on one device can use different keys.
     */
    fun credentials(context: Context): TvdbCredentials {
        val userKey = tvdbRequestCredential(AppPreferences.getTvdbApiKey(context)).orEmpty()
        val pin = tvdbRequestCredential(AppPreferences.getTvdbPin(context)).orEmpty()
        return when {
            userKey.isNotBlank() -> TvdbCredentials(userKey, pin, TvdbKeyLeg.USER)
            pin.isNotBlank() -> TvdbCredentials(apiKey, pin, TvdbKeyLeg.USER)
            else -> TvdbCredentials(apiKey, "", TvdbKeyLeg.BUILTIN)
        }
    }

    fun apiKey(context: Context): String = credentials(context).apiKey

    /** Whether this build can talk to TVDB at all. */
    val isConfigured: Boolean get() = apiKey.isNotBlank()

    /**
     * Whether this DEVICE can talk to TVDB: a saved key, or the build's own.
     *
     * Every read path asks this one rather than [isConfigured], so a viewer who
     * pastes their own key gets the episode-order row on a build that shipped
     * without a project key - and a build WITH one keeps working untouched.
     */
    fun isConfigured(context: Context): Boolean = apiKey(context).isNotBlank()

    /**
     * The language an order's translated episode list is read in. TVDB's
     * episode records carry a name per language; `eng` is what the app's other
     * English-first sources use, and a missing translation falls back to the
     * record's base name on TVDB's side.
     */
    const val DEFAULT_LANGUAGE = "eng"

    /**
     * The season-type values that mean "the aired/default order", i.e. the
     * zero-state where nothing is renumbered.
     *
     * `default` is the series' own base order (the docs' default for the path
     * parameter) and `official` is the aired order; both are what TMDB's
     * numbering already follows, so either one stored is treated as "no
     * choice".
     */
    val OFFICIAL_TYPES = setOf("default", "official")
}
