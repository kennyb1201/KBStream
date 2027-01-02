package com.kennyb1201.kbstream.data.sync

import android.content.Context
import android.content.SharedPreferences
import com.kennyb1201.kbstream.data.iptv.ChannelOverrides
import com.kennyb1201.kbstream.data.anime.AniListToken
import com.kennyb1201.kbstream.data.anime.AniListTokenStore
import com.kennyb1201.kbstream.data.simkl.SimklAuthV2Rules
import com.kennyb1201.kbstream.data.badges.BadgePackSyncRules
import com.kennyb1201.kbstream.data.badges.StreamBadgeEngine
import com.kennyb1201.kbstream.data.bingecat.BingeCatRefreshRecovery
import com.kennyb1201.kbstream.data.bingecat.BingeCatToken
import com.kennyb1201.kbstream.data.bingecat.BingeCatTokenStore
import com.kennyb1201.kbstream.data.bingecat.BingeCatTrace
import com.kennyb1201.kbstream.data.kitsu.KitsuToken
import com.kennyb1201.kbstream.data.kitsu.KitsuTokenStore
import com.kennyb1201.kbstream.data.library.LibraryTombstones
import com.kennyb1201.kbstream.data.library.LocalLibraryStore
import com.kennyb1201.kbstream.data.library.TasteRatingTracker
import com.kennyb1201.kbstream.data.library.key
import com.kennyb1201.kbstream.data.mal.MalToken
import com.kennyb1201.kbstream.data.mal.MalTokenStore
import com.kennyb1201.kbstream.data.trakt.TraktToken
import com.kennyb1201.kbstream.data.trakt.TraktTokenStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * Prefs accessor resolved against the ACTIVE profile's namespace — the sync
 * layer must read/write the same store the app reads/writes, otherwise cloud
 * pushes and pulls would cross profiles (the "kb leak"). With no profiles
 * this resolves to the legacy un-namespaced store, unchanged behavior.
 */
/**
 * The IPTV config the ACTIVE profile holds, as one comparable string.
 *
 * Everything the payload carries is in it, so a change to ANY of it (a new
 * playlist, a hidden group, a favorite) is an edit and stamps the config's
 * `iptv_config_edited_at`. Read in both directions: the builder compares it to
 * the last one it stored to detect an edit, and the applier stores what it just
 * adopted so an adoption is never mistaken for one. File-level because both
 * halves of the sync layer — the builder and the applier — need the SAME
 * normalisation, and two copies would drift. (See [IptvConfigRules].)
 */
private fun iptvSignature(context: Context, profileId: String? = null): String {
    fun normalised(raw: String?): String =
        raw.orEmpty().split('\n', ';')
            .mapNotNull { it.trim().takeIf(String::isNotBlank) }
            .joinToString(",")

    val prefs = profilePrefs(context, "iptv_prefs", profileId)
    val guidePrefs = profilePrefs(context, "iptv_guide_preferences", profileId)
    return listOf(
        normalised(prefs.getString("playlist_url", null)),
        prefs.getString("playlist_name", null).orEmpty().trim(),
        prefs.getString("epg_url", null).orEmpty().trim(),
        normalised(prefs.getString("extra_epg_urls", null)),
        normalised(prefs.getString("extra_playlist_urls", null)),
        prefs.getStringSet("hidden_channel_ids", emptySet()).orEmpty().sorted()
            .joinToString(","),
        guidePrefs.getStringSet("hidden_groups", emptySet()).orEmpty().sorted()
            .joinToString(","),
        guidePrefs.getStringSet("favorites", emptySet()).orEmpty().sorted()
            .joinToString(",")
    ).joinToString("\u0001")
}

private fun scopedPrefs(context: Context, baseName: String) =
    Prefs.file(context, com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(context, baseName))

/**
 * [scopedPrefs] for ONE NAMED profile: the store a synced row's OWN key names,
 * not the one the active profile happens to resolve to.
 *
 * This is what lets a realtime row for a profile that is not on screen be
 * applied to THAT profile's file (see [PrefsPayloadApplier.applyForProfile]) —
 * ready for the next switch, and never written into the active profile's store.
 * A null [profileId] is the legacy "no profile system" store, exactly
 * [scopedPrefs].
 */
/**
 * One prefs apply at a time (release blocker spec 2026-12-11, F5).
 *
 * A single queue rather than a mutex per key: every apply here is a handful of
 * prefs writes, and the order two events for DIFFERENT keys land in does not
 * matter - what mattered was two events for the SAME key racing, which is what
 * this serializes to arrival order. The stamp gate on top makes even that order
 * harmless.
 */
private val prefsApplyMutex = Mutex()

private fun profilePrefs(context: Context, baseName: String, profileId: String?) =
    if (profileId == null) {
        scopedPrefs(context, baseName)
    } else {
        Prefs.file(context, com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(profileId, baseName))
    }

/**
 * The Simkl session store, which holds a live access token and so lives behind
 * [SecureTokenStore] rather than in plain XML. The name is resolved through
 * ProfileStorage exactly as [scopedPrefs] does, so per-profile scoping is
 * unchanged.
 */
private fun simklAuthPrefs(context: Context, profileId: String? = null) =
    com.kennyb1201.kbstream.data.security.SecureTokenStore.prefs(
        context,
        if (profileId == null) {
            com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(
                context,
                SIMKL_AUTH_STORE
            )
        } else {
            com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(
                profileId,
                SIMKL_AUTH_STORE
            )
        },
        legacyPlaintext = true
    )

/**
 * Base name of a prefs store saved by builds before the N-U-V-I-O rename.
 * Assembled from fragments so the retired product name never appears
 * verbatim in source, while the one-time migrations below can still read
 * (and drain) the old stores on upgrading devices.
 */
private fun legacyStoreName(tail: String) = "kbstream_" + "nu" + "vio" + "_$tail"

/**
 * The Trakt session store, addressed exactly as [TraktTokenStore] resolves it
 * for the ACTIVE profile (or for [profileId] when the cloud applier is writing
 * a sibling profile's copy).
 */
private fun traktAuthStore(context: Context, profileId: String? = null) =
    TraktTokenStore(context, profileId)

/**
 * The BingeCat session store, addressed the same way: the ACTIVE profile by
 * default, or [profileId] when the applier is writing a sibling's copy.
 */
private fun bingecatAuthStore(context: Context, profileId: String? = null) =
    BingeCatTokenStore(context, profileId)

/**
 * The Kitsu session store, addressed the same way as [traktAuthStore]: the active
 * profile by default, or [profileId] when the applier writes a sibling's copy.
 */
private fun kitsuAuthStore(context: Context, profileId: String? = null) =
    KitsuTokenStore(context, profileId)

/** The MAL session store, on the same rule as [kitsuAuthStore]. */
private fun malAuthStore(context: Context, profileId: String? = null) =
    MalTokenStore(context, profileId)

/** The AniList session store, on the same rule as [kitsuAuthStore]. */
private fun anilistAuthStore(context: Context, profileId: String? = null) =
    AniListTokenStore(context, profileId)

// The mapping row's LOCAL bookkeeping, next to the mapping itself but not inside
// it: `BingeCatProfileMap`'s prefs name and keys are its own contract. These two
// keys are never published - they are how the row is built (`written_at` is the
// row's `updatedAt`) and how a blank is told from a deliberate clear.
private const val BINGECAT_MAP_SYNC_STORE = "bingecat_map_sync"
private const val BINGECAT_MAP_WRITTEN_AT = "written_at"
private const val BINGECAT_MAP_CLEARED = "cleared"

/** The mapping bookkeeping store for the active profile, or for one named row. */
private fun bingecatMapSyncPrefs(context: Context, profileId: String? = null) =
    profilePrefs(context, BINGECAT_MAP_SYNC_STORE, profileId)

// Prefs store + key holding the profile's Simkl session (owned by
// SimklRepository; spelled out here so the blob and the repository agree).
private const val SIMKL_AUTH_STORE = "simkl_auth"
private const val SIMKL_ACCESS_TOKEN_KEY = "access_token"

/**
 * AUTH V2's marker for "this device holds its own grant" (spec 2026-11-16, F3).
 *
 * Its presence means the session is DEVICE-LOCAL: it is never published, never
 * adopted from a sibling, and never cleared by a sibling's legacy tombstone. V1
 * never wrote this key, so every row that predates the migration is a legacy one.
 */
private const val SIMKL_REFRESH_TOKEN_KEY = SimklAuthV2Rules.PREFS_REFRESH_TOKEN_KEY

// Display-prefs store, plus the LOCAL bookkeeping that gives the display blob
// its per-key edit timestamps. These shadow keys are never published —
// SYNCED_PREF_KEYS is what actually leaves the device.
private const val DISPLAY_PREFS_STORE = "kbstream_player_prefs"
private const val DISPLAY_SNAPSHOT_KEY = "__sync_snapshot__"
private const val DISPLAY_TS_PREFIX = "__sync_ts__"
private const val DISPLAY_SYNCED_AT_KEY = "display_prefs_synced_at"

// IPTV config bookkeeping, all local to the profile's own "iptv_prefs" store.
// `IPTV_EDITED_AT_KEY` is when the config last CHANGED here (what the blob
// publishes, see IptvConfigRules), `IPTV_SNAPSHOT_KEY` is the config the build
// last saw (how an edit is told from a mere rebuild, and from an adoption), and
// `IPTV_SYNCED_AT_KEY` is the cloud copy's stamp this device last adopted.
private const val IPTV_EDITED_AT_KEY = "iptv_config_edited_at"
private const val IPTV_SNAPSHOT_KEY = "__iptv_config_snapshot__"
private const val IPTV_SYNCED_AT_KEY = "iptv_synced_at"

/**
 * Canonical string for a stored pref value. Matches the JSON primitive the
 * applier writes back (booleans as "true"/"false", numbers via toString), so
 * a value that round-trips through the cloud compares equal to itself.
 */
private fun prefsValueString(raw: Any?): String? =
    when (raw) {
        null -> null
        is Boolean, is Int, is Long, is Float, is String -> raw.toString()
        else -> null
    }

/** Values of the synced keys as of the last build on this device. */
private fun readDisplaySnapshot(
    prefs: android.content.SharedPreferences
): Map<String, String> {
    val raw = prefs.getString(DISPLAY_SNAPSHOT_KEY, null) ?: return emptyMap()
    return runCatching {
        val obj =
            kotlinx.serialization.json.Json.parseToJsonElement(raw) as?
                JsonObject ?: return emptyMap()
        obj.mapNotNull { (key, value) ->
            ((value as? kotlinx.serialization.json.JsonPrimitive)?.content)?.let { key to it }
        }.toMap()
    }.getOrDefault(emptyMap())
}

/** When each synced key last changed on this device. */
private fun readDisplayTimestamps(
    prefs: android.content.SharedPreferences
): Map<String, Long> {
    val out = mutableMapOf<String, Long>()
    prefs.all.forEach { (key, value) ->
        if (key.startsWith(DISPLAY_TS_PREFIX)) {
            (value as? Number)?.let { out[key.removePrefix(DISPLAY_TS_PREFIX)] = it.toLong() }
        }
    }
    return out
}

/**
 * Builds and applies the keyed JSON blobs stored in sync_prefs.
 *
 * Sync scope (user request):
 *  - SYNCED: display prefs, addon install JSON, Simkl auth token, Trakt
 *    session (access + refresh token, expiry, account), IPTV playlist/EPG
 *    config, watched-override set, and the player's
 *    subtitle appearance + preferred audio/subtitle language. The language
 *    setters already called syncDisplayPrefsBlob, but their keys were not in
 *    the synced set — so the push was a silent no-op ("language didn't
 *    sync") and the same was true for the subtitle keys.
 *  - EXCLUDED: decoder/buffer/tunneling/Dolby Vision compat/aspect
 *    ratio/PiP — genuinely per-device, and they differ between e.g. a Fire
 *    TV Stick and a projector.
 *
 * Each blob has its own stable pref_key, so devices only merge what the
 * key covers and playback keys simply never exist in the cloud table.
 */
object PrefsPayloadBuilder {

    // Display/UI prefs that DO sync (must match AppPreferences key names).
    // Internal rather than private so the set itself is unit tested — a key
    // missing here is a silent no-op push ("it didn't sync").
    internal val SYNCED_PREF_KEYS = setOf(
        "auto_play_next",                    // convenience behavior, not device-specific
        "use_stream_ranker",
        // Which add-ons AUTOPLAY may ask (spec 2026-12-14, F1). Synced: the
        // household's screens should agree about what auto-play is allowed to
        // start, and the add-on installs themselves already follow the profile.
        // The install keys travel as one newline-separated string, the same way
        // the sports sets do - the blob is primitive-only.
        "autoplay_addon_mode",
        "autoplay_addon_keys",
        "hero_trailer_autoplay",
        "hero_trailer_muted",
        "hero_trailer_delay_ms",            // hero trailer dwell: a viewing preference
        // Phone Detail trailer controls (spec 2026-12-17): phone-scoped, so
        // only a phone publishes or adopts them.
        "detail_trailer_autoplay",
        "detail_trailer_delay_ms",
        // What "continue watching" means to this account: every device should
        // agree which tracker's resume point wins (all still scrobble).
        "resume_authority",
        "use_24h_clock",
        "home_rail_show_catalog_type",
        "home_rail_show_addon_name",
        "search_rail_show_catalog_type",
        "search_rail_show_addon_name",
        // Per-profile wrong-timing skip suppressions (spec 2026-12-16, F4):
        // newline-separated parentId|season|episode|kind|source keys, primitive-only.
        "hidden_skip_segments",
        // Per-profile episode-order choices (spec 2026-12-16, F4): a JSON string
        // of per-show choices + timestamps + tombstones, primitive-only. The
        // catalogue and every other TVDB cache stay device-local.
        "episode_order_choices",
        // `max_auto_play_quality` is deliberately absent too (decision,
        // 2026-10-20): a decode ceiling is a property of the box that has to
        // decode the source, so a stick's 1080p answer must not become the
        // phone's. It is device-local exactly like the three keys below.
        //
        // Batch G1: `poster_size`, `home_landscape_cards` and
        // `landscape_posters` join the synced per-profile appearance set like
        // Edge. The phone Detail episode layout stays the one device-local
        // geometry family.
        "poster_size",
        "home_landscape_cards",
        "landscape_posters",
        "home_layout",                     // see [TV_SCOPED_SYNC_KEYS]: TV to TV,
        "home_billboard_enabled",           //   per profile, never to a phone
        "home_billboard_feeds",
        "home_billboard_cycle_ms",
        "home_billboard_trailer_mode",
        "home_billboard_trailer_delay_ms",
        "home_billboard_trailer_muted",
        "home_card_expand_ms",
        "poster_caption_title",
        "poster_caption_year",
        "poster_caption_rating",
        "home_rail_hide_upcoming",
        "home_rail_hide_watched",            // hide finished titles on Home: a viewing preference
        "picker_runtime",                    // Pick something choices: follow the profile TV/phone
        "picker_mood",
        "picker_sources",
        "collection_sort",
        "app_language",                      // whole-app language: per profile, synced TV/phone
        "app_language_defaults_seeded",      // one-time audio/subtitle seed flag: follows the profile
        "app_region",                        // watch-provider/certification region: per profile
        "browse_english_only",               // catalog language filter, not device-specific
        "poster_partial_watch_badge",
        "poster_border_strength",           // poster edge strength: same look on every device
        "poster_edge",                       // poster corner shape: same look on every device
        "badges_above_file",                // badge chip placement: same layout preference on every device
        "binge_group_prefer",                // binge continuity, not device-specific
        "binge_group_reuse",
        "binge_group_fallback",
        "still_there_prompt",                // binge watchdog, not device-specific
        "still_there_episodes",
        "next_episode_popup",                // end-of-episode panels: how a title ends is a
        "next_episode_popup_percent",        //   viewing preference, not a device capability,
        "because_you_watched_popup",         //   so both the switches and the pop-up points
        "because_you_watched_popup_percent", //   follow the profile
        "new_episode_notifications",         // new-episode alerts: behavior, not device-specific
        "live_reminder_notifications",       // live TV reminder alerts: same reasoning
        "amoled_black",                      // AMOLED theme toggle (pure display pref)
        "pure_black_surface",                // Pure black cards/panels/containers toggle
        "accent_index",                      // global theme accent (index into the palette)
        "custom_accent_color",               // ...and the viewer's own colour for that accent
        // The MDBList / OpenSubtitles / TorBox API keys are deliberately NOT
        // here: each is a live bearer credential, so it stays in the encrypted
        // SecureTokenStore rather than in this plaintext display-pref file (see
        // AppPreferences.apiKeyPrefs). They sync as their own blob instead
        // ([KEY_API_KEYS]), the way the Simkl session does — same cloud trust,
        // encrypted at rest, and with per-key edit stamps so an empty-handed
        // device cannot blank the account's keys.
        "torbox_library_sync",               // add TorBox cloud files to the Library: a library preference
        "torbox_resolve_create",             // may pressing a cached hash source add the torrent to
                                             //   the viewer's TorBox account? A statement about the
                                             //   account, not the device, so it follows them
        "torbox_cached_only",                // should the picker list only what that account already
                                             //   holds? The same account-level question, so the
                                             //   household's TVs agree instead of each hiding
                                             //   different rows
        "torbox_cloud_rows",                 // should the picker offer the account's own cloud FILES
                                             //   (a release no add-on returns)? Off by default;
                                             //   a viewing preference, so it follows the profile
        "default_subtitle_size",             // subtitle appearance: same on every device
        "default_subtitle_bg",
        "default_subtitle_color",
        "default_subtitle_edge",
        "default_subtitle_opacity",
        "default_subtitle_typeface",
        "subtitle_follow_system",
        "player_title_prefs",                // synced per-show memory, merged per title
        "clean_sdh_captions",                // ...and whether captions keep their sound descriptions
        "default_subtitle_position",
        "auto_skip_intro",                   // skipping behavior, not device-specific
        "auto_skip_credits",
        "auto_skip_recap",
        "auto_skip_outro",
        "chapter_scrub_snap",
        "preferred_audio_language",          // preferred track languages: same on every device
        "prefer_descriptive_audio",           // descriptive-audio preference: per profile
        "preferred_subtitle_language",
        "prefer_sdh_subtitles",             // hearing-impaired preference: prefer_sdh/prefer_regular/none
        // Night Mode (dynamic-range compression) is the one AUDIO TUNING key
        // that syncs: whether a mix needs its quiet passages lifted and its
        // peaks tamed is a fact about the content a viewer is watching, not
        // about this room's speakers or this box's decoders - so the living-room
        // TV and the bedroom phone should agree. Downmix, dialogue boost,
        // volume boost and Audio Output stay device-local (they answer the
        // speakers, room and decoders), so they are EXCLUDED (Batch C3).
        "audio_night_mode",
        "audio_night_strength",             // C5: Gentle/Standard/Strong, synced per profile
        "visual_night_enabled",             // C6: separate visual night toggle, default OFF
        "visual_night_dim",
        "visual_night_warmth",
        "visual_night_schedule_start",
        "visual_night_schedule_end",
        // Dimming the player chrome on HDR (spec 2026-12-08, F7 follow-up): a
        // statement about the picture and the panel, not about this box's
        // decoders, so the household's screens agree. Off unless the viewer
        // turns it on; a device that never touched it publishes nothing, which
        // is how an existing install comes up undimmed after the update.
        "hdr_chrome_dim",
        "hdr_chrome_dim_level",             // B4: Light/Standard/Deep, synced with the toggle
        "subtitle_mode",                     // off / forced only / on: a viewing preference
        "auto_fetch_subtitles",              // subtitle auto-fetch: a viewing preference
        "spoiler_free",                      // spoiler-free browsing: how much of a show's
                                             // own episode list the viewer wants to see
        "detail_watch_providers",            // Where to Watch on Detail: per-profile, synced
        // Per-folder KB grid pins (Drilldowns G3): profile-scoped map, merged
        // per folder below so a sibling's other pins are not overwritten.
        "kb_folder_grid_pins",
                                             // (absent = on, so older blobs adopt safely)
        // The sports hub's arrangement follows the viewer's account: which
        // leagues are on, the tab order they were dragged into, and who they
        // follow are all viewing choices, not device capabilities - so the
        // other TV comes up with the same hub. Each is stored as a
        // newline-separated String (see AppPreferences.readSportsSet) precisely
        // because a StringSet has no representation in this primitive-only
        // blob and so could never sync.
        "sports_enabled_leagues",
        "sports_league_order",
        "sports_favorite_teams",
        // The hub's reminder master switch (settings reorg Q4). A per-profile
        // viewing choice like the three above - following a team IS the opt-in -
        // and not a device capability, so turning reminders off on the TV means
        // the phone stops buzzing about the same game. A device that never
        // touched it publishes nothing for it (no default is pushed on upgrade),
        // and the receiving box picks the value up at its next reminder round
        // rather than by rearming WorkManager from a sync apply.
        "sports_game_reminders",
        // The hub place (league/view/day) persists per profile and follows the
        // viewer to the other form factor. Day expiry is checked on restore.
        "sports_hub_place_league",
        "sports_hub_place_view",
        "sports_hub_place_day",
        "sports_hub_place_day_stamp",
        // The anime trackers' PUBLIC usernames (spec 2026-11-29). Identity, not
        // a credential and not a device capability: the token beside each one
        // already syncs, so without these a second device came up "connected"
        // (Settings showed the account, the session was live) while its anime
        // legs were dormant - the legs read the username, never the token's
        // viewerName. A username typed with no account at all has no other
        // source on the sibling, which is why the AnimeLists fallback could not
        // cover it. A clear travels as the empty string (see the setters): a
        // removed key would be absent from the payload, and the sibling's stale
        // name would survive the clear forever.
        "anilist_username",
        "kitsu_username"
    )

    /**
     * Decoder/playback prefs that must NEVER sync: they describe what THIS
     * device can decode — or, for `match_frame_rate`, what its panel can
     * display — so importing another device's choices would select a decoder
     * the viewer's TV may not have, or ask a panel for a mode it does not
     * report. Nothing here is consulted at runtime — [SYNCED_PREF_KEYS] is an
     * allow-list, so a key cannot leave the device without being on it — and
     * SyncScopeTest walks this list against that one, which is what gives the
     * exclusions teeth.
     */
    internal val EXCLUDED_PREF_KEYS = setOf(
        "default_buffer_mode",
        // Batch C3: the device/room audio-tuning family is per-profile on device
        // until Batch F's device store lands. None of these may leave the box or
        // land from another one; Night Mode stays in SYNCED_PREF_KEYS above.
        "audio_output_mode",
        "audio_downmix_target",
        "audio_dialogue_boost",
        "audio_volume_boost_db",
        "auto_select_stream",
        // The auto-play ceiling can only be honoured by the box that decodes
        // the source: a stick capped at 1080p must not cap the phone on the
        // same profile. Device-local, decided 2026-10-20.
        "max_auto_play_quality",
        // The LEARNED bitrate ceiling (see AutoplayBitrate) is the same kind of
        // fact one step further: it is what this box's line has proven it can
        // hold, learned from its own stalls. A phone on mobile data must not
        // cap the TV on fibre, and a TV's stall must not narrow the phone's
        // auto-play. Device-local, decided 2026-11-03.
        "learned_sustainable_mbps",
        // How long auto-play waits for more add-ons is about THIS box's
        // add-ons and connection: the TV on fibre can afford twenty seconds,
        // the phone on a data plan wants four. Device-local, beside the ceiling
        // it trades against (audit: streams C1).
        "auto_play_wait_sec",
        // The cellular data saver is a statement about THIS device's
        // connection: the phone on a data plan needs it, the television on
        // fibre does not, and a synced value would either cap the TV for no
        // reason or spend the phone's plan. Device-local, like the ceiling it
        // narrows.
        "cellular_data_saver",
        // The TV screensaver's switch and wait are this PANEL's: how long the
        // television in this room sits idle is not a fact about the account,
        // and the phone has no Home that idles. Device-local (see
        // AppPreferences), pinned here so a later "this looks synced" habit
        // cannot put them on the wire.
        "screensaver_enabled",
        "screensaver_timeout",
        // G3: source prewarming is a bandwidth/habit answer for this box and
        // is stored per profile locally; it is device-local, never synced.
        "prewarm_next_episode",
        // Dynamic color is what THIS phone's wallpaper looks like. A television
        // has no wallpaper, and a synced value would arm it from nothing -
        // device-local (spec 2026-11-16, A1).
        "dynamic_color",
        // `force_software_decoder` used to sit here with no accessor anywhere in
        // the app - a key nothing could read or write. Removed with the other
        // dead entries (settings reorg U4).
        "enable_tunneling",
        "enable_pip",
        "decoder_mode",
        "decoder_priority",
        "video_decoder",
        "audio_decoder",
        "dv_compat_mode",
        "strip_hdr10_plus",
        // The DV persistence converters are real settings rows, so their keys
        // stay: a blob from another TV must never arm a rewrite nobody there is
        // running. (Two more entries used to sit above these - `dv_diag_drop_rpu`
        // and `dv_diag_no_color_info` - claiming rows that never existed; removed
        // with settings reorg U4.)
        "dv_convert_p7_to_81",
        "dv_convert_p5_to_81",
        "dv_p5_gles_correction",
        "default_aspect_ratio",
        // The MPV video output: `vo` and its GPU settings are the field knob for
        // the 6.51 mpvlibAndroid black screens, and what a box's GPU can put a
        // frame on screen with is a property of that box - one TV's working
        // configuration must never be armed on another, which is exactly what a
        // synced value would do.
        "mpv_vo",
        // Batch E5: MPV hardware/software decode choice describes what THIS
        // box's decoders can do (per-profile-device until Batch F); never sync.
        "mpv_hwdec_enabled",
        // Batch E4/F1: the remembered libmpv-unavailable app-version stamp is
        // device state, never syncable.
        "mpv_unavailable_version",
        "match_frame_rate",                // which refresh rates this panel can do
        // Which of two equally exact rates this panel presents properly: the
        // question the match above only asks arithmetically (audit AFR S1). A
        // synced answer would have one TV asking for the rate the other one was
        // tried on, which is worse than no answer - so it stays on the box it was
        // learned on.
        "prefer_whole_frame_rate",
        // Batch F1: learned device DV capability lives in the device store with
        // the DV mode family; never sync it to another box.
        "dv_passthrough_failed_at",
        // Whether the trailer pipeline can mint YouTube PO tokens at all is a
        // property of this box (some Fire OS images ship no usable WebView), so
        // a TV's answer must never switch the phone's minter off.
        "youtube_po_token_enabled",
        // Whether a launch opens on Who's Watching. How a device is shared is a
        // property of that device: a living-room TV wants the picker every
        // time, a phone that only ever uses one profile does not - so picking
        // one answer on the TV must not remove the picker from the phone.
        "show_profile_picker",
    )

    /**
     * The six keys that sync TV to TV, and only TV to TV (spec 2026-11-12).
     *
     * The Home layout selection, the card dwell that goes with it, and the
     * billboard settings that go with it (the on/off switch, the catalog
     * selection, the hold, the trailer mode). One television's arrangement is
     * the other television's - and NOT a phone's, in either direction:
     *
     *  - only a TV PUBLISHES them ([buildDisplayPrefs] keeps them on a TV and
     *    omits them everywhere else), so a phone's billboard settings can never
     *    travel up and rearrange a TV;
     *  - only a TV ADOPTS them ([applyDisplayPrefs] drops them on a phone), so
     *    a TV's arrangement never lands on a phone at all;
     *  - and per-PROFILE, like every other display pref (spec 2026-11-15):
     *    profile 1's Modern on one TV reaches profile 1 on the other, profile 2's
     *    Spotlight reaches profile 2, and neither lands on a profile that did
     *    not ask for it. Only the TV gate below is theirs.
     *
     * Batch G1 made the screen-geometry family (`poster_size`,
     * `home_landscape_cards`, `landscape_posters`) per-profile and synced on
     * every form factor; it is not TV-scoped.
     */
    internal val TV_SCOPED_SYNC_KEYS = setOf(
        "home_layout",
        "home_billboard_enabled",
        "home_billboard_feeds",
        "home_billboard_cycle_ms",
        "home_billboard_trailer_mode",
        "home_billboard_trailer_delay_ms",
        "home_billboard_trailer_muted",
        "home_card_expand_ms",
        // Spec 2026-12-17: the hero pair is TV-only now; phone Detail reads
        // its own pair and the billboard reads its own delay/mute.
        "hero_trailer_autoplay",
        "hero_trailer_delay_ms"
    )

    /**
     * The exact inverse of [TV_SCOPED_SYNC_KEYS] for the phone Detail trailer
     * controls (spec 2026-12-17): only a phone publishes or adopts them.
     */
    internal val PHONE_SCOPED_SYNC_KEYS = setOf(
        "detail_trailer_autoplay",
        "detail_trailer_delay_ms"
    )

    const val KEY_DISPLAY_PREFS = "display_prefs"

    /**
     * The Library lists pinned to Home (see
     * com.kennyb1201.kbstream.data.library.LibraryHomeRails).
     *
     * A Home row the viewer built, so it travels like the browse chips and the
     * rail arrangement do - with the same "nothing pinned here publishes
     * nothing" rule, plus one half those two do not need: removing the last pin
     * is a deliberate answer that DOES publish, or the sibling's next push would
     * put the rail back.
     */
    const val KEY_LIBRARY_HOME_RAILS = "library_home_rails"
    const val KEY_ADDONS = "addons"
    const val KEY_SIMKL_AUTH = "simkl_auth"

    /**
     * The Simkl V2 LINK STATE (spec 2026-11-16): which account this profile is
     * linked to, and that it is linked through V2 - the display name plus a
     * marker, and NO token material.
     *
     * Its own row rather than fields inside [KEY_SIMKL_AUTH], because the two
     * halves have opposite publishing rules and must not be able to affect each
     * other: the session row is device-local for a V2 grant (a shared refresh
     * token cuts both devices off), while the link state is exactly what the
     * other devices need. Keeping them apart means the auth row and all of its
     * tombstone semantics are untouched by this feature. See `SimklLinkRules`.
     */
    const val KEY_SIMKL_LINK = "simkl_link"

    /**
     * The Trakt session, the same shape (and the same "never publish a blank"
     * rule) as [KEY_SIMKL_AUTH] - see [TraktAuthRules]. It carries the refresh
     * token and expiry as well, because Trakt's access tokens expire.
     */
    const val KEY_TRAKT_AUTH = "trakt_auth"

    /**
     * The BingeCat session, on exactly the Trakt rule (see
     * [BingeCatAuthRules]): a profile that never connected publishes nothing,
     * only a deliberate disconnect publishes a tombstone, and the whole pair
     * travels because the refresh token can rotate.
     */
    const val KEY_BINGECAT_AUTH = "bingecat_auth"

    /**
     * The Kitsu session (spec 2026-11-13, tracker auth sessions
     * device-to-device), on the Trakt rule (see [KitsuAuthRules]): a profile
     * that never connected publishes nothing, only a deliberate disconnect
     * publishes a tombstone, and the whole pair travels because a refresh
     * rotates it. No Kitsu password is anywhere in it - that was used once and
     * dropped.
     */
    const val KEY_KITSU_AUTH = "kitsu_auth"

    /**
     * The MyAnimeList session, on the Kitsu rule (see [MalAuthRules]). The
     * in-flight PKCE values (`pending_verifier` / `pending_state`) are
     * per-device flow state and NEVER travel: the builder does not read them.
     */
    const val KEY_MAL_AUTH = "mal_auth"

    /**
     * The AniList session, on the Kitsu rule minus the refresh half (see
     * [AniListAuthRules]): AniList issues no refresh token, so the blob carries
     * the access token and its `exp`-derived deadline, and nothing else.
     */
    const val KEY_ANILIST_AUTH = "anilist_auth"

    /**
     * WHICH BingeCat profile this KBStream profile reads, beside the session
     * above (see [BingeCatProfileMapRules]).
     *
     * It was device-local on purpose until the session started travelling; a
     * second device then came up connected but serving nothing, because
     * `isReady()` needs a mapping and nothing said the profile step was still
     * owed (the 2026-11-05 "have to re-select the profile on the second device"
     * report). Per KBStream profile like every row here, which is what keeps the
     * kids profile's (empty) mapping its own: a row keyed by ACCOUNT instead
     * would hand Profile 1's BingeCat profile to the kids profile on every
     * device, and that invariant is out.
     */
    const val KEY_BINGECAT_PROFILE_MAP = "bingecat_profile_map"
    const val KEY_IPTV = "iptv_config"

    /**
     * The addon service credentials: TorBox, OpenSubtitles, MDBList.
     *
     * A credential rather than a display pref, so it is its own row (the same
     * shape the Simkl session uses) with per-key edit times — see
     * [com.kennyb1201.kbstream.data.sync.ApiKeySyncRules] for the merge and
     * [com.kennyb1201.kbstream.data.settings.AppPreferences.SYNCED_API_KEYS] for
     * what travels. The values stay encrypted at rest on each device
     * ([com.kennyb1201.kbstream.data.security.SecureTokenStore]); the account
     * copy is the same trust level the Simkl access token already has.
     */
    const val KEY_API_KEYS = "api_keys"
    const val KEY_WATCHED_OVERRIDES = "watched_overrides"
    const val KEY_HOME_ORDER = "kb_home_order"
    const val KEY_BROWSE_SHORTCUTS = "kb_browse_shortcuts"
    const val KEY_CUSTOM_CATALOGS = "kb_custom_catalogs"
    const val KEY_COLLECTIONS = "kb_collections"
    const val KEY_BADGE_PACK = "badge_pack"
    const val KEY_LIBRARY = "library"

    /**
     * The profile's OWN personal lists (create, rename, add, remove, delete).
     *
     * Its own row rather than a field of [KEY_LIBRARY]: the library blob is
     * whole-blob last-write-wins against a stamp every My List write also moves,
     * so a list made on one device was dropped by a sibling whose My List edit
     * was newer - and that sibling's next push republished its older copy over
     * the account's. A list is its own unit of edit, so the row carries the
     * lists and their removal record and merges per list (see
     * [com.kennyb1201.kbstream.data.sync.LocalListSyncRules]).
     */
    const val KEY_LIBRARY_LISTS = "library_lists"
    const val KEY_DISMISSALS = "dismissals"
    /** Batch B1: per-key hold/drop suppression with tombstones. */
    const val KEY_STATUS_SUPPRESSION = "status_suppression"
    /**
     * The profile's own thumbs and 1-10 ratings (see [TasteSignals]). Its own
     * payload key rather than a row in the display-prefs blob: those are
     * per-KEY last-write-wins scalars, while this is a per-TITLE merge (see
     * [TasteSignals.mergeFromSync]), and a blob whose whole point is "the
     * newer verdict wins per title" cannot be stored as one string with one
     * timestamp.
     */
    const val KEY_TASTE_SIGNALS = "taste_signals"

    /**
     * The profile's hidden titles and their removal records (see
     * `HiddenTitles`). Its own key for the taste reason - it is a per-TITLE
     * merge, not a last-write-wins scalar blob - plus one thing taste has no
     * half for: `removed`, the unhides, without which a sibling's older hide
     * would put a title back on the device that just unhid it.
     */
    const val KEY_HIDDEN_TITLES = "hidden_titles"

    /**
     * The Search picker's "Not tonight" list (spec 2026-12-08, picker).
     *
     * Per profile like every other dismissal: a title the television turned down
     * is not offered by the phone's picker for the same profile either. Skipped
     * by the push when it holds nothing live (see [buildPickerNotTonight]).
     */
    const val KEY_PICKER_NOT_TONIGHT = "picker_not_tonight"

    /**
     * The profile's air-reminder flags and removal tombstones (Batch F).
     * Per-title timestamps mean arm/disarm merges instead of replacing, so a
     * disarm stays disarmed on the sibling and an older arm cannot revive it.
     */
    const val KEY_AIR_REMINDERS = "air_reminders"
    const val KEY_PROFILES = "profiles"

    fun buildAll(context: Context): List<Pair<String, JsonObject>> = listOf(
        KEY_DISPLAY_PREFS to buildDisplayPrefs(context),
        KEY_ADDONS to buildAddons(context),
        // Skipped by the push when this profile never pinned a list (see
        // hasLibraryHomeRailsToPublish): an untouched device must not publish
        // its empty row over the account's rails.
        KEY_LIBRARY_HOME_RAILS to
            com.kennyb1201.kbstream.data.library.LibraryHomeRails.buildBlob(context),
        // The bulk push skips this blob when it carries nothing (see
        // SupabaseSync.pushPrefsBlobs) — an empty Simkl blob published by a
        // device that never connected erases the account's session elsewhere.
        KEY_SIMKL_AUTH to buildSimklAuth(context),
        // The V2 link state, on its own row and its own rule: name + marker, no
        // tokens, skipped by the push when this device has none (see
        // hasSimklLinkToPublish and SimklLinkRules).
        KEY_SIMKL_LINK to buildSimklLink(context),
        // The Trakt session, on exactly the Simkl rule: a profile that never
        // connected Trakt publishes nothing, and only a deliberate disconnect
        // publishes a tombstone (see [TraktAuthRules]).
        KEY_TRAKT_AUTH to buildTraktAuth(context),
        // And the BingeCat session, which used to be device-local by spec: the
        // same never-publish-a-blank rule applies (see [BingeCatAuthRules]).
        KEY_BINGECAT_AUTH to buildBingeCatAuth(context),
        // The three later trackers, each on the same rule and each skipped by
        // the push when this profile has nothing to say (see SupabaseSync's
        // guards and KitsuAuthRules / MalAuthRules / AniListAuthRules).
        KEY_KITSU_AUTH to buildKitsuAuth(context),
        KEY_MAL_AUTH to buildMalAuth(context),
        KEY_ANILIST_AUTH to buildAnilistAuth(context),
        // And the profile that session reads. Skipped by the push when this
        // profile never mapped anything and never deliberately unmapped (see
        // hasBingeCatProfileMapToPublish): an unmapped device publishing its
        // blank is exactly what would erase the account's mapping.
        KEY_BINGECAT_PROFILE_MAP to buildBingeCatProfileMap(context),
        // Same rule as the Simkl blob: a device with no key of its own must not
        // publish its blanks (see SupabaseSync.pushPrefsBlobs).
        KEY_API_KEYS to buildApiKeys(context),
        KEY_IPTV to buildIptv(context),
        KEY_WATCHED_OVERRIDES to buildWatchedOverrides(context),
        KEY_HOME_ORDER to buildHomeOrder(context),
        KEY_BROWSE_SHORTCUTS to buildBrowseShortcuts(context),
        KEY_CUSTOM_CATALOGS to buildCustomCatalogs(context),
        KEY_COLLECTIONS to buildCollections(context),
        KEY_BADGE_PACK to buildBadgePack(context),
        KEY_LIBRARY to buildLibrary(context),
        // Skipped when this profile has neither a list nor a delete to publish
        // (see hasLibraryListsToPublish): an untouched device's empty row would
        // erase the account's lists for every sibling.
        KEY_LIBRARY_LISTS to buildLibraryLists(context),
        KEY_DISMISSALS to buildDismissals(context),
        KEY_STATUS_SUPPRESSION to buildStatusSuppression(context),
        // Skipped when this profile has no signals at all (see
        // SupabaseSync.pushPrefsBlobs): a device that never thumbed anything
        // must not publish an empty set over an account that has some.
        KEY_TASTE_SIGNALS to buildTasteSignals(context),
        // Skipped by the push unless this profile has hides OR removals (see
        // SupabaseSync.pushPrefsBlobs): a fresh device publishing its empty set
        // would erase the account's hidden titles on every sibling.
        KEY_HIDDEN_TITLES to buildHiddenTitles(context),
        KEY_PICKER_NOT_TONIGHT to buildPickerNotTonight(context),
        KEY_AIR_REMINDERS to buildAirReminders(context),
        KEY_PROFILES to com.kennyb1201.kbstream.data.sync.ProfileManager.profilesSyncBlob(context)
    )

    /**
     * The tracker sessions this device holds for a profile that is NOT active,
     * as `(prefKey, blob)` pairs ready to enqueue under that profile's scope.
     *
     * Field 2026-12-13 (Dad's keys missing on the Fire Stick, again): a bulk
     * push builds [buildAll] from the ACTIVE profile's stores, so the sessions
     * a device holds for its OTHER profiles were never published at all. The
     * phone had Dad's tracker logins saved; no row for them ever went up, so
     * the Stick's Dad profile had nothing to pull, and no pull-side fix could
     * have helped. Each pair is gated by the same `has…ToPublish` rules as the
     * active profile's rows, so an untouched sibling still says nothing and a
     * blank cannot erase a live session.
     */
    fun buildSiblingTrackerSessions(
        context: Context,
        profileId: String
    ): List<Pair<String, JsonObject>> {
        val pairs = mutableListOf<Pair<String, JsonObject>>()
        if (hasSimklAuthToPublish(context, profileId)) {
            pairs += KEY_SIMKL_AUTH to buildSimklAuth(context, profileId)
        }
        if (hasTraktAuthToPublish(context, profileId)) {
            pairs += KEY_TRAKT_AUTH to buildTraktAuth(context, profileId)
        }
        if (hasBingeCatAuthToPublish(context, profileId)) {
            pairs += KEY_BINGECAT_AUTH to buildBingeCatAuth(context, profileId)
        }
        if (hasKitsuAuthToPublish(context, profileId)) {
            pairs += KEY_KITSU_AUTH to buildKitsuAuth(context, profileId)
        }
        if (hasMalAuthToPublish(context, profileId)) {
            pairs += KEY_MAL_AUTH to buildMalAuth(context, profileId)
        }
        if (hasAnilistAuthToPublish(context, profileId)) {
            pairs += KEY_ANILIST_AUTH to buildAnilistAuth(context, profileId)
        }
        return pairs
    }

    /**
     * True when this device has something to say about the Simkl session: a
     * token to share, or a deliberate disconnect to propagate. Everything else
     * (the common "never connected Simkl here" case) must stay out of the
     * cloud — see [SimklAuthRules].
     */
    fun hasSimklAuthToPublish(context: Context, profileId: String? = null): Boolean {
        val prefs = simklAuthPrefs(context, profileId)
        val token = prefs.getString(SIMKL_ACCESS_TOKEN_KEY, null)
        val refresh = prefs.getString(SIMKL_REFRESH_TOKEN_KEY, null)
        val signedOut = token.isNullOrBlank() &&
            prefs.getBoolean(SimklAuthRules.SIGNED_OUT_FIELD, false)
        return SimklAuthRules.shouldPublish(token, signedOut, refresh)
    }

    /**
     * True when this profile has something to say about its Trakt session: a
     * token to share, or a deliberate disconnect to propagate. A profile that
     * never connected Trakt publishes nothing - see [TraktAuthRules].
     */
    fun hasTraktAuthToPublish(context: Context, profileId: String? = null): Boolean {
        val store = traktAuthStore(context, profileId)
        val session = store.read()
        val signedOut = session == null && store.isSignedOut()
        val usable = TraktAuthRules.shouldPublish(
            accessToken = session?.accessToken,
            signedOut = signedOut,
            needsReconnect = store.needsReconnect(),
            expiresAtEpochMillis = session?.expiresAtEpochMillis ?: 0L,
            nowMs = System.currentTimeMillis()
        )
        return TrackerRefreshRules.shouldPublish(
            hasUsablePair = usable,
            adopted = false,
            generation = session?.generation ?: 0L
        )
    }

    /**
     * The profile's BingeCat session, as one blob.
     *
     * All of it travels - access token, refresh token, expiry, scope - because
     * a refresh can rotate the pair and an access token alone would be a
     * session that works until it expires and then strands the sibling. The
     * GENERATION travels with it (spec 2026-11-27, F3): it is the row's ordering,
     * so a sibling can tell a rotation from a stale echo without inferring it
     * from two expiry stamps.
     *
     * Whether this device has any business publishing at all is
     * [BingeCatAuthRules.shouldPublish]'s question, asked by every caller before
     * this runs (see [hasBingeCatAuthToPublish] and the repository's immediate
     * publish): a refused or expired pair must never reach the cloud row, and an
     * `updatedAt` is exactly what makes one look newest.
     */
    fun buildBingeCatAuth(context: Context, profileId: String? = null): JsonObject {
        val store = bingecatAuthStore(context, profileId)
        val session = store.read()
        // Tombstone only for a DELIBERATE disconnect: an empty store with no
        // marker is "this profile never connected BingeCat", which must not
        // erase a live session anywhere (see [BingeCatAuthRules]).
        val signedOut = session == null && store.isSignedOut()
        return buildJsonObject {
            put("updatedAt", System.currentTimeMillis())
            put(BingeCatTokenStore.KEY_ACCESS_TOKEN, session?.accessToken.orEmpty())
            put(BingeCatTokenStore.KEY_REFRESH_TOKEN, session?.refreshToken.orEmpty())
            put(BingeCatTokenStore.KEY_EXPIRES_AT, session?.expiresAtEpochMillis ?: 0L)
            put(BingeCatTokenStore.KEY_SCOPE, session?.scope.orEmpty())
            put(BingeCatTokenStore.KEY_GENERATION, session?.generation ?: 0L)
            put(BingeCatAuthRules.SIGNED_OUT_FIELD, signedOut)
        }
    }

    /**
     * True when this profile has something to say about the Library lists on
     * Home: it has edited the row at least once, including "removed them all".
     * A device that never pinned anything publishes nothing - see
     * [com.kennyb1201.kbstream.data.library.LibraryHomeRails.shouldPublish].
     */
    fun hasLibraryHomeRailsToPublish(context: Context): Boolean =
        com.kennyb1201.kbstream.data.library.LibraryHomeRails.shouldPublish(context)

    /**
     * True when this profile has something to say about its BingeCat session: a
     * LIVE pair to share, or a deliberate disconnect to propagate.
     *
     * A profile that never connected publishes nothing, and neither does one
     * whose pair the server refused or whose pair has expired without this
     * device refreshing it - see [BingeCatAuthRules.shouldPublish] for why those
     * two shapes must stay out of the account's row (spec 2026-11-27, F1).
     */
    fun hasBingeCatAuthToPublish(context: Context, profileId: String? = null): Boolean {
        val store = bingecatAuthStore(context, profileId)
        val session = store.read()
        return BingeCatAuthRules.shouldPublish(
            accessToken = session?.accessToken,
            signedOut = session == null && store.isSignedOut(),
            needsReconnect = store.needsReconnect(),
            expiresAtEpochMillis = session?.expiresAtEpochMillis ?: 0L,
            nowMs = System.currentTimeMillis()
        )
    }

    /**
     * True when this profile has something to say about its Kitsu session: a
     * token to share, or a deliberate disconnect to propagate. A profile that
     * never connected Kitsu publishes nothing - see [KitsuAuthRules].
     */
    fun hasKitsuAuthToPublish(context: Context, profileId: String? = null): Boolean {
        val store = kitsuAuthStore(context, profileId)
        val session = store.read()
        val signedOut = session == null && store.signedOut()
        val usable = KitsuAuthRules.shouldPublish(
            accessToken = session?.accessToken,
            signedOut = signedOut,
            needsReconnect = store.needsReconnect(),
            expiresAtEpochMillis = session?.expiresAtMs ?: 0L,
            nowMs = System.currentTimeMillis()
        )
        return TrackerRefreshRules.shouldPublish(
            hasUsablePair = usable,
            adopted = false,
            generation = session?.generation ?: store.generation()
        )
    }

    /** The MAL session's half of the same gate - see [MalAuthRules]. */
    fun hasMalAuthToPublish(context: Context, profileId: String? = null): Boolean {
        val store = malAuthStore(context, profileId)
        val session = store.read()
        val signedOut = session == null && store.isSignedOut()
        val usable = MalAuthRules.shouldPublish(
            accessToken = session?.accessToken,
            signedOut = signedOut,
            needsReconnect = store.needsReconnect(),
            expiresAtEpochMillis = session?.expiresAtMs ?: 0L,
            nowMs = System.currentTimeMillis()
        )
        return TrackerRefreshRules.shouldPublish(
            hasUsablePair = usable,
            adopted = false,
            generation = session?.generation ?: store.generation()
        )
    }

    /** The AniList session's half of the same gate - see [AniListAuthRules]. */
    fun hasAnilistAuthToPublish(context: Context, profileId: String? = null): Boolean {
        val store = anilistAuthStore(context, profileId)
        val session = store.read()
        val signedOut = session == null && store.signedOut()
        val usable = AniListAuthRules.shouldPublish(
            accessToken = session?.accessToken,
            signedOut = signedOut,
            needsReconnect = store.needsReconnect(),
            expiresAtEpochMillis = session?.expiresAtMs ?: 0L,
            nowMs = System.currentTimeMillis()
        )
        return TrackerRefreshRules.shouldPublish(
            hasUsablePair = usable,
            adopted = false,
            generation = 0L
        )
    }

    /**
     * The profile's Kitsu session, as one blob.
     *
     * Everything the session needs travels - access token, refresh token,
     * expiry, viewer id and name - because a refresh rotates the pair and an
     * access token alone would strand the sibling at its next expiry. The
     * password is not here and never was: the grant used it once, in memory.
     */
    fun buildKitsuAuth(context: Context, profileId: String? = null): JsonObject {
        val store = kitsuAuthStore(context, profileId)
        val session = store.read()
        // Tombstone only for a DELIBERATE disconnect: an empty store with no
        // marker is "this profile never connected Kitsu", which must not erase
        // a live session anywhere (see [KitsuAuthRules]).
        val signedOut = session == null && store.signedOut()
        return buildJsonObject {
            put("updatedAt", System.currentTimeMillis())
            put(KitsuTokenStore.KEY_ACCESS_TOKEN, session?.accessToken.orEmpty())
            put(KitsuTokenStore.KEY_REFRESH_TOKEN, session?.refreshToken.orEmpty())
            put(KitsuTokenStore.KEY_EXPIRES_AT, session?.expiresAtMs ?: 0L)
            // F6 (spec 2026-12-11): the pair's generation, so a refresh race
            // is resolved by age rather than by whichever wrote last.
            put(KitsuTokenStore.KEY_GENERATION, session?.generation ?: 0L)
            put(KitsuTokenStore.KEY_VIEWER_ID, session?.viewerId.orEmpty())
            put(KitsuTokenStore.KEY_VIEWER_NAME, session?.viewerName.orEmpty())
            put(KitsuAuthRules.SIGNED_OUT_FIELD, signedOut)
        }
    }

    /**
     * The profile's MAL session, on exactly the Kitsu shape ([buildKitsuAuth]).
     *
     * `pending_verifier` and `pending_state` are deliberately absent: they are
     * this device's in-flight browser flow, not the session, and the store's own
     * `markSignedOut()` already removes them.
     */
    fun buildMalAuth(context: Context, profileId: String? = null): JsonObject {
        val store = malAuthStore(context, profileId)
        val session = store.read()
        val signedOut = session == null && store.isSignedOut()
        return buildJsonObject {
            put("updatedAt", System.currentTimeMillis())
            put(MalTokenStore.KEY_ACCESS_TOKEN, session?.accessToken.orEmpty())
            put(MalTokenStore.KEY_REFRESH_TOKEN, session?.refreshToken.orEmpty())
            put(MalTokenStore.KEY_EXPIRES_AT, session?.expiresAtMs ?: 0L)
            // F6 (spec 2026-12-11): same generation rule as Kitsu and Trakt.
            put(MalTokenStore.KEY_GENERATION, session?.generation ?: 0L)
            put(MalAuthRules.SIGNED_OUT_FIELD, signedOut)
        }
    }

    /**
     * The profile's AniList session, with NO refresh field because AniList
     * issues no refresh token (see [AniListAuthRules]).
     */
    fun buildAnilistAuth(context: Context, profileId: String? = null): JsonObject {
        val store = anilistAuthStore(context, profileId)
        val session = store.read()
        val signedOut = session == null && store.signedOut()
        return buildJsonObject {
            put("updatedAt", System.currentTimeMillis())
            put(AniListTokenStore.KEY_ACCESS_TOKEN, session?.accessToken.orEmpty())
            put(AniListTokenStore.KEY_EXPIRES_AT, session?.expiresAtMs ?: 0L)
            put(AniListTokenStore.KEY_VIEWER_ID, session?.viewerId ?: 0)
            put(AniListTokenStore.KEY_VIEWER_NAME, session?.viewerName.orEmpty())
            put(AniListAuthRules.SIGNED_OUT_FIELD, signedOut)
        }
    }

    /**
     * The profile's BingeCat mapping, as one blob: the id, its display-only name,
     * and the moment the mapping last CHANGED here.
     *
     * `updatedAt` is that change, not this build's clock (the collections bug: a
     * device that had merely opened the app re-stamped its older copy and
     * reverted a sibling's newer one). It is what decides a conflict against a
     * different local mapping - see [BingeCatProfileMapRules.shouldApply].
     * A profile that never mapped and never deliberately unmapped still builds a
     * row; the push gate is what keeps it out of the cloud.
     */
    fun buildBingeCatProfileMap(context: Context): JsonObject {
        val mapping = com.kennyb1201.kbstream.data.bingecat.BingeCatProfileMap(context)
        val mappedId = mapping.mappedProfileId()
        val sync = bingecatMapSyncPrefs(context)
        // Tombstone only for a DELIBERATE clear: an empty store with no marker is
        // "this profile never mapped", which must not erase a sibling's mapping.
        val cleared = BingeCatProfileMapRules.clearsMapping(
            mappedId,
            sync.getBoolean(BINGECAT_MAP_CLEARED, false)
        )
        return buildJsonObject {
            put(
                BingeCatProfileMapRules.UPDATED_AT_FIELD,
                sync.getLong(BINGECAT_MAP_WRITTEN_AT, 0L)
            )
            put(BingeCatProfileMapRules.PROFILE_ID_FIELD, mappedId ?: 0L)
            put(BingeCatProfileMapRules.PROFILE_NAME_FIELD, mapping.mappedProfileName().orEmpty())
            put(BingeCatProfileMapRules.CLEARED_FIELD, cleared)
        }
    }

    /**
     * True when this profile has something to say about the mapping: a profile it
     * reads, or a deliberate unmap to propagate. A profile that was never mapped
     * publishes nothing - see [BingeCatProfileMapRules].
     */
    fun hasBingeCatProfileMapToPublish(context: Context): Boolean {
        val mapping = com.kennyb1201.kbstream.data.bingecat.BingeCatProfileMap(context)
        val cleared = mapping.mappedProfileId() == null &&
            bingecatMapSyncPrefs(context).getBoolean(BINGECAT_MAP_CLEARED, false)
        return BingeCatProfileMapRules.shouldPublish(mapping.mappedProfileId(), cleared)
    }

    /**
     * Notes that this profile's BingeCat mapping just CHANGED on this device -
     * selected, cleared, or (with [cleared]) deliberately unmapped.
     *
     * Called by `BingeCatRepository` at the two places a mapping can change, so
     * the row it publishes carries the moment of the change and the marker that
     * makes a blank row a deliberate clear. Kept here rather than in
     * `BingeCatProfileMap` because the local store's name and keys are its own
     * contract and sync bookkeeping is not part of it.
     */
    fun recordBingeCatMappingChanged(context: Context?, cleared: Boolean) {
        val appContext = context?.applicationContext ?: return
        runCatching {
            bingecatMapSyncPrefs(appContext).edit()
                .putLong(BINGECAT_MAP_WRITTEN_AT, System.currentTimeMillis())
                .putBoolean(BINGECAT_MAP_CLEARED, cleared)
                .apply()
        }
    }

    fun buildBadgePack(context: Context): JsonObject {
        val prefs = scopedPrefs(context, StreamBadgeEngine.PREFS_NAME)
        return buildJsonObject {
            // The last LOCAL edit, never build time (release blocker spec
            // 2026-12-11, F2): a device that only adopted the account's pack
            // must not look like the newest writer, and the applier's LWW gate
            // reads this same number.
            put("updatedAt", SyncEditStamps.publishStamp(context, SyncEditStamps.BADGE_PACK))
            put(
                StreamBadgeEngine.KEY_PACK_URL,
                prefs.getString(StreamBadgeEngine.KEY_PACK_URL, null).orEmpty()
            )
            put(
                StreamBadgeEngine.KEY_PACK_JSON,
                prefs.getString(StreamBadgeEngine.KEY_PACK_JSON, null).orEmpty()
            )
            // The removal stamp, so a sibling can tell a deliberate removal from
            // a device that never configured a pack (see BadgePackSyncRules).
            put(
                StreamBadgeEngine.KEY_CLEARED_AT,
                prefs.getLong(StreamBadgeEngine.KEY_CLEARED_AT, 0L)
            )
        }
    }

    fun buildHomeOrder(context: Context): JsonObject {
        val prefs = scopedPrefs(context, "kbstream_kb_home_order")
        // One-time legacy migration: orders saved under the pre-rename
        // store name carry into the new key so a user's home arrangement
        // survives the rename.
        val legacy = scopedPrefs(context, legacyStoreName("home_order"))
        if (prefs.all.isEmpty() && legacy.all.isNotEmpty()) {
            legacy.all.forEach { (k, v) ->
                when (v) {
                    is Boolean -> prefs.edit().putBoolean(k, v).apply()
                    is Float -> prefs.edit().putFloat(k, v).apply()
                    is Int -> prefs.edit().putInt(k, v).apply()
                    is Long -> prefs.edit().putLong(k, v).apply()
                    is String -> prefs.edit().putString(k, v).apply()
                    is Set<*> -> @Suppress("UNCHECKED_CAST")
                    prefs.edit().putStringSet(k, v as Set<String>).apply()
                }
            }
            legacy.edit().clear().apply()
        }
        return buildJsonObject {
            // Publish the arrangement's OWN last-change time, not the push's.
            // buildAll runs on every bulk push, so stamping `now` here let any
            // device that had merely opened the app win the last-write-wins
            // race against a sibling's fresh rail arrangement and revert it -
            // the exact "my home order didn't sync" failure. A device that has
            // not changed its order republishes its old stamp, and a device
            // that never arranged one publishes 0, which every arranged
            // sibling's guard rejects (see KBHomeOrderPrefs.SYNCED_AT_KEY).
            put(
                "updatedAt",
                HomeListBlobRules.publishStamp(
                    prefs.getLong(
                        com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                            .SYNCED_AT_KEY,
                        0L
                    ),
                    System.currentTimeMillis()
                )
            )
            put(
                "home_order_json",
                com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                    .migrateBlobForPublish(prefs.getString("home_order_json", null).orEmpty())
            )
        }
    }

    /**
     * This device's durable home-order edit stamp for [profileId], for the
     * `sync home-order:` diagnostics line (spec 2026-11-27).
     *
     * The pull guard reads this same key; this is the read accessor the
     * diagnostics use, so a paste taken after a force-stop still reports the
     * stamp the guard compared against.
     */
    fun homeOrderSyncedAt(context: Context, profileId: String?): Long =
        profilePrefs(context, "kbstream_kb_home_order", profileId)
            .getLong("home_order_synced_at", 0L)

    /**
     * Browse chips mirrored to Home, as the store's own raw JSON blob plus the
     * local edit stamp. Opaque, exactly like the home order: the writer owns
     * the encoding, so the applier hands the string straight back and this
     * layer never has to know what a chip is.
     *
     * Without this blob the rails added from Search's Browse browser were the
     * one piece of Home's arrangement that stayed on the TV it was made on.
     */
    fun buildBrowseShortcuts(context: Context): JsonObject {
        val prefs =
            scopedPrefs(
                context,
                com.kennyb1201.kbstream.data.kb.BrowseHomeShortcuts.SYNC_STORE
            )
        return buildJsonObject {
            // Same rule as the home order: publish the chips' own last-change
            // time, so an unchanged device's bulk push can never beat a
            // sibling's freshly added or removed chip (see
            // BrowseHomeShortcuts.SYNCED_AT_KEY).
            put(
                "updatedAt",
                HomeListBlobRules.publishStamp(
                    prefs.getLong(
                        com.kennyb1201.kbstream.data.kb.BrowseHomeShortcuts
                            .SYNCED_AT_KEY,
                        0L
                    ),
                    System.currentTimeMillis()
                )
            )
            put(
                "shortcuts_json",
                prefs.getString(
                    com.kennyb1201.kbstream.data.kb.BrowseHomeShortcuts.SYNC_BLOB_KEY,
                    null
                ).orEmpty()
            )
        }
    }

    /**
     * The user's built catalogs, as the store's own raw JSON blob plus the local
     * edit stamp — opaque, exactly like the browse chips: the writer owns the
     * encoding, so the applier hands the string straight back and this layer
     * never has to know what a rule set is.
     *
     * Publishing the content's OWN change time (not the push's) is what keeps a
     * device that merely opened the app from re-stamping its unchanged list and
     * beating a sibling's freshly built catalog. See
     * [CustomCatalogStore.SYNCED_AT_KEY].
     */
    fun buildCustomCatalogs(context: Context): JsonObject {
        val prefs =
            scopedPrefs(
                context,
                com.kennyb1201.kbstream.data.catalogs.CustomCatalogStore.SYNC_STORE
            )
        return buildJsonObject {
            put(
                "updatedAt",
                HomeListBlobRules.publishStamp(
                    prefs.getLong(
                        com.kennyb1201.kbstream.data.catalogs.CustomCatalogStore
                            .SYNCED_AT_KEY,
                        0L
                    ),
                    System.currentTimeMillis()
                )
            )
            put(
                "catalogs_json",
                prefs.getString(
                    com.kennyb1201.kbstream.data.catalogs.CustomCatalogStore
                        .SYNC_BLOB_KEY,
                    null
                ).orEmpty()
            )
        }
    }

    fun buildCollections(context: Context): JsonObject {
        val prefs = scopedPrefs(context, "kbstream_kb_collections")
        // One-time legacy migration from the pre-rename collections
        // store (same shape, old name).
        val legacy = scopedPrefs(context, legacyStoreName("collections"))
        if (prefs.all.isEmpty() && legacy.all.isNotEmpty()) {
            legacy.all.forEach { (k, v) ->
                when (v) {
                    is Boolean -> prefs.edit().putBoolean(k, v).apply()
                    is Float -> prefs.edit().putFloat(k, v).apply()
                    is Int -> prefs.edit().putInt(k, v).apply()
                    is Long -> prefs.edit().putLong(k, v).apply()
                    is String -> prefs.edit().putString(k, v).apply()
                    is Set<*> -> @Suppress("UNCHECKED_CAST")
                    prefs.edit().putStringSet(k, v as Set<String>).apply()
                }
            }
            legacy.edit().clear().apply()
        }
        return buildJsonObject {
            // The store's own last-known stamp, NOT the push's `now`. buildAll
            // runs on every bulk push, so re-stamping here let any device that
            // had merely opened the app win the last-write-wins race against a
            // sibling's genuinely newer import and revert it - the same defect
            // the home order and the chips already had fixed, which is why
            // collections were the last blob still re-stamping (see
            // [applyCollections], whose guard compares these stamps).
            put("updatedAt", prefs.getLong("collections_synced_at", 0L))
            putJsonArray("profile_urls") {
                prefs.getString("profile_urls", null).orEmpty()
                    .split('\n')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .forEach { add(it) }
            }
        }
    }

    /**
     * The sports keys whose stored value may still be a legacy StringSet: the
     * pre-sync format, written by an older build and never re-saved since the
     * String change. Everything else here is already a JSON primitive.
     */
    private val SPORTS_SET_KEYS = setOf(
        "sports_enabled_leagues",
        "sports_league_order",
        "sports_favorite_teams"
    )

    /**
     * The string the blob carries for [key], or null when it carries nothing.
     *
     * The sports sets are normalized out of the legacy StringSet form first
     * (see [com.kennyb1201.kbstream.data.settings.AppPreferences.sportsSetForSync]):
     * a StringSet has no representation in this primitive-only payload, so
     * without it the key would silently drop out of the blob and the other TV
     * would come up with a default hub.
     *
     * Both the change snapshot and the payload go through this, so a legacy
     * value that has not changed locally does not read as a fresh edit on every
     * build — and a value that moves here moves once, together.
     */
    private fun blobValue(key: String, raw: Any?): String? =
        if (key in SPORTS_SET_KEYS) {
            com.kennyb1201.kbstream.data.settings.AppPreferences.sportsSetForSync(raw)
        } else {
            prefsValueString(raw)
        }

    /**
     * The display blob carries the time every key last CHANGED on this device
     * (not the time it was pushed — see [DisplayPrefsRules]), so a push that
     * happens to be newer than another device's edit can no longer revert
     * that edit for every key at once.
     */
    fun buildDisplayPrefs(context: Context): JsonObject {
        val prefs = scopedPrefs(context, DISPLAY_PREFS_STORE)
        val all = prefs.all

        // The six TV-scoped keys are read from the PROFILE's file like every
        // other display pref (spec 2026-11-15, F3): this blob belongs to one
        // profile, and that profile's layout and billboard are what it carries.
        // The only thing they still need of their own is the FORM-FACTOR gate -
        // a phone never publishes them (spec 2026-11-12), so on a phone they are
        // simply absent from the blob, which is what makes its billboard
        // settings unable to travel.
        fun stored(key: String): Any? =
            if (key == "episode_order_choices") {
                // Built from the profile's episode-order store so pre-sync local
                // picks are adopted into the payload on the first build (F4).
                com.kennyb1201.kbstream.data.tvdb.TvdbOrderStore
                    .syncedChoicesJson(context)
            } else if (key == "player_title_prefs") {
                com.kennyb1201.kbstream.data.settings.AppPreferences
                    .getPlayerTitlePrefsJson(context)
            } else if (key in TV_SCOPED_SYNC_KEYS &&
                !com.kennyb1201.kbstream.FormFactor.isTv
            ) {
                null
            } else if (key in PHONE_SCOPED_SYNC_KEYS &&
                com.kennyb1201.kbstream.FormFactor.isTv
            ) {
                null
            } else {
                all[key]
            }

        val current =
            LinkedHashMap<String, String>()
        SYNCED_PREF_KEYS.forEach { key ->
            blobValue(key, stored(key))?.let { current[key] = it }
        }

        val now =
            System.currentTimeMillis()
        val timestamps =
            DisplayPrefsRules.stampChanged(
                previous = readDisplaySnapshot(prefs),
                current = current,
                timestamps = readDisplayTimestamps(prefs),
                now = now,
                hadSnapshot = prefs.contains(DISPLAY_SNAPSHOT_KEY)
            ).toMutableMap()
        // The accent index and custom colour are ONE atomic pair (Batch C2):
        // whichever half moved stamps BOTH keys at the same instant, so a
        // sibling adopts index + colour together and never a palette pick
        // beside a stale custom colour.
        val accentPairStamp =
            maxOf(timestamps["accent_index"] ?: 0L, timestamps["custom_accent_color"] ?: 0L)
        if (accentPairStamp > 0L) {
            timestamps["accent_index"] = accentPairStamp
            timestamps["custom_accent_color"] = accentPairStamp
        }
        // Pre-sync episode-order choices are adopted on the first build even when
        // there is no snapshot yet (F4): without a stamp the receiving device
        // would skip the key as one this pusher has no opinion on.
        if (current.containsKey("episode_order_choices") &&
            timestamps["episode_order_choices"] == null
        ) {
            timestamps["episode_order_choices"] = now
        }
        // Batch G1: geometry that predates syncing is seeded from this device's
        // current values on the first build, so an upgrade never resets a
        // profile to the defaults on its siblings.
        listOf("poster_size", "home_landscape_cards", "landscape_posters").forEach { key ->
            if (current.containsKey(key) && timestamps[key] == null) {
                timestamps[key] = now
            }
        }

        // Remember what was just observed: the next build diffs against this,
        // so a key only counts as a local edit when its VALUE moved.
        val editor =
            prefs.edit()
                .putString(
                    DISPLAY_SNAPSHOT_KEY,
                    buildJsonObject {
                        current.forEach { (key, value) -> put(key, value) }
                    }.toString()
                )
        timestamps.forEach { (key, ts) -> editor.putLong(DISPLAY_TS_PREFIX + key, ts) }
        editor.apply()

        return buildJsonObject {
            put(
                DisplayPrefsRules.UPDATED_AT_FIELD,
                DisplayPrefsRules.blobUpdatedAt(timestamps, now)
            )
            SYNCED_PREF_KEYS.forEach { key ->
                val value = stored(key) ?: return@forEach
                // The sports sets may still be stored as legacy StringSets
                // (written by an older build, never re-saved since). The blob
                // carries JSON primitives only, so normalize to the
                // newline-separated String form here — the same form the
                // setters write — rather than dropping the key.
                if (key in SPORTS_SET_KEYS) {
                    blobValue(key, value)?.let { put(key, it) }
                    return@forEach
                }
                when (value) {
                    is Boolean -> put(key, value)
                    is Int -> put(key, value)
                    is Long -> put(key, value)
                    is Float -> put(key, value.toDouble())
                    is String -> {
                        if (key == "autoplay_addon_keys") {
                            val mode = stored("autoplay_addon_mode") as? String
                            val selection = com.kennyb1201.kbstream.data.addon.AutoplayAddonPool
                                .read(mode, value)
                            put(
                                key,
                                com.kennyb1201.kbstream.data.addon.AutoplayAddonPool
                                    .encode(selection)
                            )
                        } else {
                            put(key, value)
                        }
                    }
                }
            }
            putJsonObject(DisplayPrefsRules.TIMESTAMPS_FIELD) {
                current.keys.forEach { key ->
                    timestamps[key]?.let { put(key, it) }
                }
            }
        }
    }

    fun buildAddons(context: Context): JsonObject {
        val json =
            scopedPrefs(context, "kbstream_addons")
                .getString("installed_addons_json", null).orEmpty()
        // The edit stamp (not the push time) decides which device's catalog
        // order/names/visibility win; see [AddonsConfigRules].
        val editedAt =
            runCatching {
                com.kennyb1201.kbstream.data.addon.AddonManager.getInstance(context)
                    .addonsConfigEditedAt()
            }.getOrDefault(0L)
        return buildAddons(json, editedAt)
    }

    /**
     * Payload for an addon set that has ALREADY been written, so the blob
     * carries exactly the JSON that went to disk for that profile plus the
     * configuration's edit time. Re-reading the active profile's store here
     * instead would publish whichever profile happened to be active at
     * enqueue time.
     */
    fun buildAddons(addonsJson: String, configEditedAt: Long = 0L): JsonObject =
        buildJsonObject {
            // Keep updatedAt meaningful for older builds: when this
            // configuration last changed, falling back to the push time only
            // for a device that holds nothing deliberate.
            put(
                "updatedAt",
                configEditedAt.takeIf { it > 0L } ?: System.currentTimeMillis()
            )
            put(AddonsConfigRules.CONFIG_EDITED_AT_FIELD, configEditedAt)
            put("installed_addons_json", addonsJson)
        }

    fun buildSimklAuth(context: Context, profileId: String? = null): JsonObject {
        val prefs = simklAuthPrefs(context, profileId)
        val token = prefs.getString(SIMKL_ACCESS_TOKEN_KEY, null)
        val refresh = prefs.getString(SIMKL_REFRESH_TOKEN_KEY, null)
        // AUTH V2 (spec 2026-11-16, F3): a V2 session is per DEVICE - two devices
        // sharing one refresh token cut each other off - so the row carries
        // nothing at all for it. Not even a "connected" marker: a marker would
        // claim a connection on a device whose own grant was revoked. The name
        // and the marker that ARE safe live on their own row - see
        // [KEY_SIMKL_LINK] and [buildSimklLink].
        val deviceLocal = SimklAuthV2Rules.isV2Session(refresh)
        if (deviceLocal) {
            return buildJsonObject {
                put("updatedAt", System.currentTimeMillis())
                put(SIMKL_ACCESS_TOKEN_KEY, "")
                put(SimklAuthRules.SIGNED_OUT_FIELD, false)
            }
        }
        // Tombstone: a blank token is a real sign-out ONLY when this profile
        // deliberately disconnected. It also has to be blank — a stale marker
        // left over from an earlier disconnect must not tag a live token.
        val signedOut = token.isNullOrBlank() &&
            prefs.getBoolean(SimklAuthRules.SIGNED_OUT_FIELD, false)
        return buildJsonObject {
            put("updatedAt", System.currentTimeMillis())
            put(SIMKL_ACCESS_TOKEN_KEY, token.orEmpty())
            put(SimklAuthRules.SIGNED_OUT_FIELD, signedOut)
        }
    }

    /**
     * The V2 link state this device can share, or a row with nothing in it.
     *
     * NAME + MARKER ONLY. The tokens are per device and never enter this blob:
     * two devices sharing one V2 refresh token cut each other off, so a row that
     * carried the pair would be the bug this feature is defined against. A device
     * that has no link state to share (no V2 session, or a name not resolved yet)
     * publishes nothing - the push skips it, see [hasSimklLinkToPublish].
     */
    fun buildSimklLink(context: Context): JsonObject {
        val prefs = simklAuthPrefs(context)
        val name = prefs.getString(
            com.kennyb1201.kbstream.data.simkl.SimklAuthV2Rules.PREFS_ACCOUNT_NAME_KEY,
            null
        )
        val isV2 = com.kennyb1201.kbstream.data.simkl.SimklAuthV2Rules.isV2Session(
            prefs.getString(SIMKL_REFRESH_TOKEN_KEY, null)
        )
        return buildJsonObject {
            if (!com.kennyb1201.kbstream.data.simkl.SimklLinkRules.shouldPublish(name, isV2)) {
                put(
                    com.kennyb1201.kbstream.data.simkl.SimklLinkRules.UPDATED_FIELD,
                    System.currentTimeMillis()
                )
                return@buildJsonObject
            }
            com.kennyb1201.kbstream.data.simkl.SimklLinkRules
                .payloadFields(System.currentTimeMillis(), name)
                .forEach { (field, value) ->
                    when (value) {
                        is Boolean -> put(field, value)
                        is Long -> put(field, value)
                        else -> put(field, value.toString())
                    }
                }
        }
    }

    /** Whether this device has a link state to share (F1) - the push's own gate. */
    fun hasSimklLinkToPublish(context: Context): Boolean {
        val prefs = simklAuthPrefs(context)
        return com.kennyb1201.kbstream.data.simkl.SimklLinkRules.shouldPublish(
            prefs.getString(
                com.kennyb1201.kbstream.data.simkl.SimklAuthV2Rules.PREFS_ACCOUNT_NAME_KEY,
                null
            ),
            com.kennyb1201.kbstream.data.simkl.SimklAuthV2Rules.isV2Session(
                prefs.getString(SIMKL_REFRESH_TOKEN_KEY, null)
            )
        )
    }

    /**
     * The profile's Trakt session, as one blob.
     *
     * All four fields travel: the access token alone would be a session that
     * works until it expires and then strands the sibling, because Trakt's
     * refresh tokens are single-use and rotate on every refresh. [updatedAt]
     * stays for older builds; the session fields are the contract.
     */
    fun buildTraktAuth(context: Context, profileId: String? = null): JsonObject {
        val store = traktAuthStore(context, profileId)
        val session = store.read()
        // Tombstone only for a DELIBERATE disconnect: a blank session with no
        // marker is "this profile never connected Trakt", which must not
        // erase a live session anywhere.
        val signedOut = session == null && store.isSignedOut()
        return buildJsonObject {
            put("updatedAt", System.currentTimeMillis())
            put(TraktTokenStore.KEY_ACCESS_TOKEN, session?.accessToken.orEmpty())
            put(TraktTokenStore.KEY_REFRESH_TOKEN, session?.refreshToken.orEmpty())
            put(TraktTokenStore.KEY_EXPIRES_AT, session?.expiresAtEpochMillis ?: 0L)
            // The pair's generation (spec 2026-12-11, F6): it is what lets a
            // sibling tell a rotated pair from an older copy it already
            // replaced, so a refresh race cannot undo the winner.
            put(TraktTokenStore.KEY_GENERATION, session?.generation ?: 0L)
            put(TraktTokenStore.KEY_ACCOUNT_SLUG, store.accountSlug().orEmpty())
            put(TraktAuthRules.SIGNED_OUT_FIELD, signedOut)
        }
    }

    /**
     * The service credentials this device holds an opinion about, each with the
     * time it was last edited here.
     *
     * Only keys with a local edit stamp are published. A key with a VALUE but no
     * stamp is stamped first — that is the device that pasted it before this
     * blob existed (or had it migrated out of the old plaintext pref), and it is
     * the device whose copy the others need. A key with neither is one this
     * device has never had, so it has nothing to say and is left out entirely.
     */
    fun buildApiKeys(context: Context): JsonObject {
        val now = System.currentTimeMillis()
        val stamps = mutableMapOf<String, Long>()
        val values = mutableMapOf<String, String>()
        com.kennyb1201.kbstream.data.settings.AppPreferences.SYNCED_API_KEYS.forEach { key ->
            val value = if (
                key == com.kennyb1201.kbstream.data.settings.AppPreferences.KEY_OMDB_API_KEY
            ) {
                // Never through storedApiKey/migrateApiKey: the plaintext
                // `omdb_api_key` slot is MDBList's legacy ratings key, and
                // migrating it here would race getMdbListApiKey's own migration.
                com.kennyb1201.kbstream.data.settings.AppPreferences.getOmdbApiKey(context)
            } else {
                com.kennyb1201.kbstream.data.settings.AppPreferences
                    .storedApiKey(context, key)
            }
            var stamp = com.kennyb1201.kbstream.data.settings.AppPreferences
                .apiKeyEditedAt(context, key)
            if (stamp == 0L && value.isNotBlank()) {
                com.kennyb1201.kbstream.data.settings.AppPreferences
                    .stampApiKeyEdit(context, key, now)
                stamp = now
            }
            if (stamp == 0L) return@forEach
            // A blank never travels (2026-12-12, the Dad-profile report): an
            // empty value is not an opinion about a credential. It used to be
            // published for any stamped key, and the applier wrote it over the
            // account's copy - which is how four keys read as missing while the
            // cloud held them.
            if (!ApiKeySyncRules.valueTravels(value)) return@forEach
            stamps[key] = stamp
            values[key] = value
        }
        return buildJsonObject {
            put("updatedAt", ApiKeySyncRules.latestStamp(stamps.values))
            putJsonObject(ApiKeySyncRules.KEYS_FIELD) {
                values.forEach { (key, value) -> put(key, value) }
            }
            putJsonObject(ApiKeySyncRules.TIMESTAMPS_FIELD) {
                stamps.forEach { (key, stamp) -> put(key, stamp) }
            }
        }
    }

    /**
     * The newest LOCAL key edit, or 0 when this device has never edited one.
     * The push gate compares it with the account copy this device adopted (see
     * [ApiKeySyncRules.shouldPublish]): a device with no credential of its own,
     * and a device that has just adopted the account's, both publish nothing —
     * which is what keeps an empty-handed device from erasing the account's keys
     * (the failure the Simkl session blob had) and what keeps an adoption from
     * being echoed straight back.
     */
    fun apiKeysEditedAt(context: Context): Long =
        ApiKeySyncRules.latestStamp(
            com.kennyb1201.kbstream.data.settings.AppPreferences.SYNCED_API_KEYS.map { key ->
                com.kennyb1201.kbstream.data.settings.AppPreferences.apiKeyEditedAt(context, key)
            }
        )

    fun buildIptv(context: Context): JsonObject {
        val prefs = scopedPrefs(context, "iptv_prefs")
        // Guide-level sets live in their own scoped store and must ride the
        // same payload row — hidden channels/groups that don't cross devices
        // make one TV's guide diverge from the other's.
        val guidePrefs = scopedPrefs(context, "iptv_guide_preferences")
        val playlistUrl = prefs.getString("playlist_url", null).orEmpty()
        val extraPlaylistUrls = prefs.getString("extra_playlist_urls", "").orEmpty()
            .split('\n', ';')
            .mapNotNull { it.trim().takeIf(String::isNotBlank) }
        // The published stamp is the config's OWN last change, never the push's
        // (see [IptvConfigRules]): this blob is FULL REPLACE, and stamping `now`
        // here let any device whose profile had no playlist configured re-stamp
        // its EMPTY config on every sign-in / Sync now and win the cloud race
        // against the sibling that had one — the "the guest profile's IPTV
        // didn't sync, every other profile does" report, since a guest profile
        // is exactly the one a second device has nothing set up for. The change
        // tracker below is what tells an edit from a mere rebuild.
        val signature = iptvSignature(context)
        val previous = prefs.getString(IPTV_SNAPSHOT_KEY, null)
        if (
            IptvConfigRules.shouldStampEdit(
                previous,
                signature,
                IptvConfigRules.looksConfigured(playlistUrl, extraPlaylistUrls)
            )
        ) {
            prefs.edit().putLong(IPTV_EDITED_AT_KEY, System.currentTimeMillis()).apply()
        }
        if (previous != signature) {
            prefs.edit().putString(IPTV_SNAPSHOT_KEY, signature).apply()
        }
        val selectionEditedAt = maxOf(
            IptvSelectionSync.SET_KEYS.maxOf { key ->
                val store = if (key == "hidden_channel_ids") prefs else guidePrefs
                IptvSelectionSync.newestTime(store, key)
            },
            // Batch D5: a group reorder is an edit of its own.
            IptvGroupOrderSync.readState(guidePrefs).newestAt,
            iptvOrderedEditedAt(guidePrefs)
        )
        val editedAt = maxOf(prefs.getLong(IPTV_EDITED_AT_KEY, 0L), selectionEditedAt)
        return buildJsonObject {
            put("updatedAt", IptvConfigRules.publishStamp(editedAt))
            put("playlist_url", playlistUrl)
            put("playlist_name", prefs.getString("playlist_name", null).orEmpty())
            put("epg_url", prefs.getString("epg_url", null).orEmpty())
            putJsonArray("extra_epg_urls") {
                prefs.getString("extra_epg_urls", "").orEmpty()
                    .split('\n', ';')
                    .mapNotNull { it.trim().takeIf(String::isNotBlank) }
                    .forEach { add(it) }
            }
            putJsonArray("extra_playlist_urls") {
                extraPlaylistUrls.forEach { add(it) }
            }
            putJsonArray("hidden_channel_ids") {
                prefs.getStringSet("hidden_channel_ids", emptySet()).orEmpty().forEach { add(it) }
            }
            putJsonArray("hidden_groups") {
                guidePrefs.getStringSet("hidden_groups", emptySet()).orEmpty().forEach { add(it) }
            }
            putJsonArray("favorites") {
                guidePrefs.getStringSet("favorites", emptySet()).orEmpty().forEach { add(it) }
            }
            // Batch C3: disabled sources travel as a set; order as a list.
            putJsonArray("disabled_source_urls") {
                guidePrefs.getStringSet("disabled_source_urls", emptySet()).orEmpty().forEach { add(it) }
            }
            putJsonArray("source_order") {
                guidePrefs.getString("source_order", "").orEmpty()
                    .split('\n')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .forEach { add(it) }
            }
            // Batch D5: group order travels per group (rank + stamp +
            // tombstone), never as a replaceable whole blob.
            IptvGroupOrderSync.readState(guidePrefs)
                .takeIf { it.entries.isNotEmpty() }
                ?.let { state ->
                    put(
                        IptvGroupOrderSync.STATE_KEY,
                        kotlinx.serialization.json.Json.parseToJsonElement(
                            IptvGroupOrderSync.encode(state)
                        )
                    )
                }
            // H2: per-item edit times ride beside the sets so a merge never
            // turns a stale full replace into a resurrection or a wipe.
            IptvSelectionSync.SET_KEYS.forEach { key ->
                val store = if (key == "hidden_channel_ids") prefs else guidePrefs
                put(
                    "${key}_times",
                    kotlinx.serialization.json.Json.parseToJsonElement(
                        IptvSelectionSync.encodeTimes(IptvSelectionSync.readTimes(store, key))
                    )
                )
            }
            // Batch F: manual favorite order, recents order, channel override
            // order and the override fields each travel per item (never as a
            // replaceable whole list) so a reorder or rename on one device
            // merges item-by-item with a sibling's.
            favoriteOrderState(guidePrefs).takeIf { it.entries.isNotEmpty() }?.let { state ->
                put(
                    IptvOrderedSync.FAVORITE_ORDER_STATE_KEY,
                    kotlinx.serialization.json.Json.parseToJsonElement(
                        IptvOrderedSync.encode(state)
                    )
                )
            }
            recentOrderState(guidePrefs).takeIf { it.entries.isNotEmpty() }?.let { state ->
                put(
                    IptvOrderedSync.RECENT_ORDER_STATE_KEY,
                    kotlinx.serialization.json.Json.parseToJsonElement(
                        IptvOrderedSync.encode(state)
                    )
                )
            }
            channelOrderState(guidePrefs).takeIf { it.entries.isNotEmpty() }?.let { state ->
                put(
                    IptvOrderedSync.CHANNEL_ORDER_STATE_KEY,
                    kotlinx.serialization.json.Json.parseToJsonElement(
                        IptvOrderedSync.encode(state)
                    )
                )
            }
            IptvChannelOverrideSync.decode(
                guidePrefs.getString(IptvChannelOverrideSync.STATE_KEY, null)
            )?.takeIf { it.entries.isNotEmpty() }?.let { state ->
                put(
                    IptvChannelOverrideSync.STATE_KEY,
                    kotlinx.serialization.json.Json.parseToJsonElement(
                        IptvChannelOverrideSync.encode(state)
                    )
                )
            }
            // H1: reminders sync per profile with the guide prefs they live in.
            guidePrefs.getString("programme_reminders_json", null)
                ?.takeIf { it.isNotBlank() }
                ?.let { put("programme_reminders_json", it) }
        }
    }

    private fun favoriteOrderState(guidePrefs: SharedPreferences): IptvOrderedSync.State =
        IptvOrderedSync.decode(
            guidePrefs.getString(IptvOrderedSync.FAVORITE_ORDER_STATE_KEY, null)
        ) ?: IptvOrderedSync.stateFromNewline(
            guidePrefs.getString(IptvOrderedSync.FAVORITE_ORDER_LEGACY_KEY, null)
        )

    private fun recentOrderState(guidePrefs: SharedPreferences): IptvOrderedSync.State =
        IptvOrderedSync.decode(
            guidePrefs.getString(IptvOrderedSync.RECENT_ORDER_STATE_KEY, null)
        ) ?: IptvOrderedSync.stateFromNewline(
            guidePrefs.getString(IptvOrderedSync.RECENT_ORDER_LEGACY_KEY, null)
        )

    private fun channelOrderState(guidePrefs: SharedPreferences): IptvOrderedSync.State =
        IptvOrderedSync.decode(
            guidePrefs.getString(IptvOrderedSync.CHANNEL_ORDER_STATE_KEY, null)
        ) ?: IptvOrderedSync.stateFromJsonArray(
            guidePrefs.getString(IptvOrderedSync.CHANNEL_ORDER_LEGACY_KEY, null)
        )

    /** Newest Batch F selection edit on this device. */
    private fun iptvOrderedEditedAt(guidePrefs: SharedPreferences): Long = maxOf(
        favoriteOrderState(guidePrefs).newestAt,
        recentOrderState(guidePrefs).newestAt,
        channelOrderState(guidePrefs).newestAt,
        IptvChannelOverrideSync.decode(
            guidePrefs.getString(IptvChannelOverrideSync.STATE_KEY, null)
        )?.newestAt ?: 0L
    )

    /**
     * The IPTV config's own last-change time on this device, and the cloud
     * copy's stamp this device last adopted. The push gate compares the two
     * (see [IptvConfigRules.shouldPublish]).
     */
    fun iptvEditedAt(context: Context): Long {
        val prefs = scopedPrefs(context, "iptv_prefs")
        val guidePrefs = scopedPrefs(context, "iptv_guide_preferences")
        val selectionEditedAt = maxOf(
            IptvSelectionSync.SET_KEYS.maxOf { key ->
                val store = if (key == "hidden_channel_ids") prefs else guidePrefs
                IptvSelectionSync.newestTime(store, key)
            },
            IptvGroupOrderSync.readState(guidePrefs).newestAt,
            iptvOrderedEditedAt(guidePrefs)
        )
        return maxOf(prefs.getLong(IPTV_EDITED_AT_KEY, 0L), selectionEditedAt)
    }

    fun iptvCloudAt(context: Context): Long =
        scopedPrefs(context, "iptv_prefs").getLong(IPTV_SYNCED_AT_KEY, 0L)

    /**
     * The display blob's own last-change time on this device (the newest
     * per-key edit; 0 when there is no edit history yet), and the cloud copy's
     * `updatedAt` this device last adopted. The push gate compares the two
     * (see [DisplayPrefsRules.shouldPublish]).
     */
    fun displayEditedAt(context: Context): Long =
        readDisplayTimestamps(scopedPrefs(context, DISPLAY_PREFS_STORE)).values.maxOrNull() ?: 0L

    fun displayCloudAt(context: Context): Long =
        scopedPrefs(context, DISPLAY_PREFS_STORE).getLong(DISPLAY_SYNCED_AT_KEY, 0L)

    /**
     * The manual override set, and whether an empty one is MEANT.
     *
     * Every caller of this builder is a deliberate edit (a mark, an unmark, or
     * an unmark of the last marked title) — the bulk push skips the empty case
     * entirely (see [WatchedOverridesRules.shouldPublish] and
     * [SupabaseSync.pushPrefsBlobs]) — so `cleared` is exactly "this device
     * means to have no overrides", which is what the applier requires before it
     * will erase a sibling's set.
     */
    fun buildWatchedOverrides(context: Context): JsonObject =
        buildJsonObject {
            put("updatedAt", System.currentTimeMillis())
            val prefs = scopedPrefs(context, WatchedOverridesRules.STORE)
            val overrides = prefs.getStringSet(WatchedOverridesRules.SET_KEY, emptySet()).orEmpty()
            put(WatchedOverridesRules.CLEARED_FIELD, overrides.isEmpty())
            putJsonArray("overrides") {
                overrides.forEach { add(it) }
            }
            // Per key, so the title marked here is not erased by a sibling's
            // later mark of a DIFFERENT title, and so the title unmarked here
            // cannot be put back by a sibling's older mark (see
            // [WatchedOverridesRules.merge]).
            putJsonObject(WatchedOverridesRules.TIMESTAMPS_FIELD) {
                WatchedOverridesRules.decodeStamps(
                    prefs.getString(WatchedOverridesRules.KEY_STAMPS_KEY, null)
                ).forEach { (key, at) -> put(key, at) }
            }
            putJsonObject(WatchedOverridesRules.REMOVED_FIELD) {
                WatchedOverridesRules.decodeStamps(
                    prefs.getString(WatchedOverridesRules.REMOVED_KEY, null)
                ).forEach { (key, at) -> put(key, at) }
            }
        }

    /**
     * Local library (My List + personal lists + the My List removal record) as
     * raw JSON strings — the payloads mirror LocalLibraryStore's on-disk
     * encoding exactly, so the applier can hand them straight back without
     * re-encoding. The lists full-replace on apply (the latest writer wins,
     * matching how the store itself writes); the removal record is the one part
     * that MERGES instead (see [PrefsPayloadApplier.applyLibrary]), because a
     * removal that a newer list can overwrite is not a removal. That is the
     * cross-device half of the TorBox library leak: without it, one device's
     * round re-adds whatever the other device's cleanup removed.
     */
    fun buildLibrary(context: Context): JsonObject =
        buildJsonObject {
            // The stamp is this device's last My List edit (spec 2026-12-11,
            // F2), not the build time: a fresh install's first Sync-now must
            // not outrank the account's real list.
            put("updatedAt", SyncEditStamps.publishStamp(context, SyncEditStamps.LIBRARY))
            val prefs = scopedPrefs(context, "kbstream_library")
            put("my_list", prefs.getString("my_list", null) ?: "")
            // The personal lists are NOT here any more: they travel on their
            // own per-list row (see [KEY_LIBRARY_LISTS]), because a whole-blob
            // write gated on this stamp lost them whenever the other device had
            // also touched My List.
            put(
                LibraryTombstones.PAYLOAD_KEY,
                prefs.getString(LibraryTombstones.PREFS_KEY, null) ?: ""
            )
        }

    /**
     * The profile's personal lists and their removal record, as the store's own
     * encoded text.
     *
     * Both halves are carried because neither answers alone: the lists say what
     * this device HAS, and the record says what it deliberately removed - a list
     * that is merely absent is "never here", which must not delete a sibling's
     * copy (see [com.kennyb1201.kbstream.data.sync.LocalListSyncRules]).
     */
    fun buildLibraryLists(context: Context): JsonObject {
        val prefs = scopedPrefs(context, "kbstream_library")
        return buildJsonObject {
            put(
                "updatedAt",
                SyncEditStamps.publishStamp(context, SyncEditStamps.LIBRARY_LISTS)
            )
            put("lists", prefs.getString("personal_lists", null) ?: "")
            put("deleted", prefs.getString("personal_lists_deleted", null) ?: "")
        }
    }

    /**
     * True when this profile has a list or a delete to say: the gate the bulk
     * push uses so a device that never made a list cannot erase the account's.
     */
    fun hasLibraryListsToPublish(context: Context): Boolean =
        com.kennyb1201.kbstream.data.library.LocalLibraryStore.hasListsToPublish(context)

    /**
     * Continue-watching/upcoming dismissals as one raw JSON object string
     * (key -> dismissedAtMillis). Built/reparsed opaquely — the writer owns
     * the encoding.
     */
    fun buildDismissals(context: Context): JsonObject =
        buildJsonObject {
            // Last local dismissal (spec 2026-12-11, F2), not build time: an
            // offline dismissal must keep its own, older-than-build stamp so a
            // sibling's Sync-now cannot resurrect it. Batch C1/C2: every key also
            // carries its own edit stamp in `dismissal_records`; the legacy JSON
            // fields stay for older clients but no longer decide the merge.
            put("updatedAt", SyncEditStamps.publishStamp(context, SyncEditStamps.DISMISSALS))
            val prefs = scopedPrefs(context, "continue_watching_dismissals")
            val activeRaw = prefs.getString("continue_watching_dismissals", null) ?: ""
            val removedRaw = prefs.getString("continue_watching_dismissals_removed", null) ?: ""
            put("dismissals_json", activeRaw)
            put("removed_json", removedRaw)
            val active = PrefsPayloadApplier.parseEpochJson(activeRaw)
            val removed = TombstoneHorizon.prune(
                PrefsPayloadApplier.parseEpochJson(removedRaw),
                stampOf = { it },
                nowMs = System.currentTimeMillis()
            )
            putJsonObject("dismissal_records") {
                active.forEach { (key, at) ->
                    putJsonObject(key) {
                        put("dismissedAt", at)
                        put("removedAt", 0L)
                    }
                }
                removed.forEach { (key, at) ->
                    putJsonObject(key) {
                        put("dismissedAt", 0L)
                        put("removedAt", at)
                    }
                }
            }
        }

    /** Batch B1: hold/drop suppression records for this profile. */
    fun buildStatusSuppression(
        context: Context,
        profileId: String? = null,
        updatedAt: Long = System.currentTimeMillis()
    ): JsonObject =
        buildJsonObject {
            put("updatedAt", updatedAt)
            putJsonObject("records") {
                com.kennyb1201.kbstream.data.simkl.SimklStatusSuppression
                    .loadRecords(context, profileId)
                    .forEach { (key, record) ->
                        putJsonObject(key) {
                            put("status", record.status.orEmpty())
                            put("stamp", record.stamp)
                            put("removed", record.removed)
                        }
                    }
            }
        }

    fun hasStatusSuppressionToPublish(
        context: Context,
        profileId: String? = null
    ): Boolean =
        com.kennyb1201.kbstream.data.simkl.SimklStatusSuppression
            .loadRecords(context, profileId).isNotEmpty()

    /**
     * True when this profile has any signal at all: the guard the push path
     * uses so a device that never thumbed anything does not publish an empty
     * set over the account's real one.
     */
    fun hasTasteSignalsToPublish(context: Context): Boolean =
        com.kennyb1201.kbstream.data.library.TasteSignals
            .hasTasteSignalsToPublish(context)

    /**
     * The profile's taste signals, as the store's own encoded text (see
     * [TasteSignals.encodedForSync]) plus the moment this blob was built.
     *
     * The `updatedAt` is the blob's own age, NOT a conflict winner: the merge
     * resolves per title from each entry's timestamp (see
     * [TasteSignals.mergeFromSync]), so a device that has been offline for a
     * week still contributes the titles nobody else rated. Blank `entries` means
     * this profile has no signals, which the push path skips entirely rather
     * than publishing as "nothing is rated".
     */
    fun buildTasteSignals(context: Context): JsonObject =
        buildJsonObject {
            put("updatedAt", System.currentTimeMillis())
            put(
                "entries",
                com.kennyb1201.kbstream.data.library.TasteSignals
                    .encodedForSync(context)
                    .orEmpty()
            )
            put(
                "removed",
                com.kennyb1201.kbstream.data.library.TasteSignals
                    .removedEncodedForSync(context)
                    .orEmpty()
            )
        }

    /**
     * True when this profile has something to say about its hidden titles: a
     * hide, or a removal record from an unhide (see
     * [com.kennyb1201.kbstream.data.library.HiddenTitles.hasHiddenTitlesToPublish]).
     */
    fun hasHiddenTitlesToPublish(context: Context): Boolean =
        com.kennyb1201.kbstream.data.library.HiddenTitles.hasHiddenTitlesToPublish(context)

    /**
     * The profile's hidden titles, as the store's own encoded text (see
     * `HiddenTitles.encodedForSync`) plus its removal records - and the moment
     * this blob was built.
     *
     * `updatedAt` is the blob's age, NOT a conflict winner: the merge resolves
     * per title from each entry's or record's `at`, the way the taste blob's
     * `updatedAt` is not its winner either. Blank `entries` and blank `removed`
     * mean this profile has nothing hidden and has not unhidden anything, which
     * the push path skips entirely.
     */
    fun buildHiddenTitles(context: Context): JsonObject =
        buildJsonObject {
            put("updatedAt", System.currentTimeMillis())
            put(
                "entries",
                com.kennyb1201.kbstream.data.library.HiddenTitles
                    .encodedForSync(context)
                    .orEmpty()
            )
            put(
                "removed",
                com.kennyb1201.kbstream.data.library.HiddenTitles
                    .removedEncodedForSync(context)
                    .orEmpty()
            )
        }

    /**
     * The cloud pref keys this device can PROVE [profileId] holds local state
     * for - everything a signed-out delete can retire.
     *
     * Signed out there is no session to enumerate the account's rows with, so
     * the deleted profile's own stores are the only record of what was
     * published (the same reasoning as SupabaseSync's signed-out history/watched
     * staging). The probes below are the builders' own reads, addressed to
     * [profileId] instead of the active profile:
     *
     *  - the six sessions go through the same "has something to say" rules the
     *    push uses, so a profile that never connected a tracker retires nothing;
     *  - taste signals and hidden titles expose a profile-addressed read of their
     *    stored blob;
     *  - every other key is one prefs file per profile ([STORE_KEYS]), and a file
     *    with any content is the row's local copy.
     *
     * Deliberately NOT enumerated: the API-keys row. Its store is behind
     * [com.kennyb1201.kbstream.data.security.SecureTokenStore], which has no
     * profile-addressed accessor outside AppPreferences, and reading it as a
     * plain prefs file would silently prove nothing rather than the truth. An
     * auth key pasted for a deleted profile is therefore left to the signed-in
     * purge, which enumerates the cloud rows and needs no local probe.
     */
    fun localPrefKeysForProfile(context: Context, profileId: String): List<String> {
        if (profileId.isBlank()) return emptyList()
        val keys = mutableListOf<String>()

        val simkl = simklAuthPrefs(context, profileId)
        val simklToken = simkl.getString(SIMKL_ACCESS_TOKEN_KEY, null)
        val simklSignedOut = simklToken.isNullOrBlank() &&
            simkl.getBoolean(SimklAuthRules.SIGNED_OUT_FIELD, false)
        if (SimklAuthRules.shouldPublish(simklToken, simklSignedOut)) keys += KEY_SIMKL_AUTH
        if (com.kennyb1201.kbstream.data.simkl.SimklLinkRules.shouldPublish(
                simkl.getString(
                    com.kennyb1201.kbstream.data.simkl.SimklAuthV2Rules.PREFS_ACCOUNT_NAME_KEY,
                    null
                ),
                com.kennyb1201.kbstream.data.simkl.SimklAuthV2Rules.isV2Session(
                    simkl.getString(SIMKL_REFRESH_TOKEN_KEY, null)
                )
            )
        ) {
            keys += KEY_SIMKL_LINK
        }

        val trakt = traktAuthStore(context, profileId)
        if (TraktAuthRules.shouldPublish(trakt.accessToken(), trakt.isSignedOut())) {
            keys += KEY_TRAKT_AUTH
        }

        val bingecat = bingecatAuthStore(context, profileId)
        val bingecatSession = bingecat.read()
        // Deliberately NOT [BingeCatAuthRules.shouldPublish]: this is the
        // DELETED-profile purge's question (which rows does this profile own and
        // leave behind?), not the publisher's (may this pair be shared?). A
        // refused pair is the row a deleted profile is most likely to be holding,
        // and it is precisely the one the publish rule refuses - retiring it must
        // still happen, or a dead session outlives the profile that held it.
        if (
            !bingecatSession?.accessToken.isNullOrBlank() ||
            (bingecatSession == null && bingecat.isSignedOut())
        ) {
            keys += KEY_BINGECAT_AUTH
        }

        // The three later trackers, behind the same "has something to say"
        // gates the push uses: a profile that never connected one retires
        // nothing. A key missing here would leave a deleted profile's session in
        // the cloud.
        val kitsu = kitsuAuthStore(context, profileId)
        if (KitsuAuthRules.shouldPublish(kitsu.read()?.accessToken, kitsu.signedOut())) {
            keys += KEY_KITSU_AUTH
        }

        val mal = malAuthStore(context, profileId)
        if (MalAuthRules.shouldPublish(mal.accessToken(), mal.isSignedOut())) {
            keys += KEY_MAL_AUTH
        }

        val anilist = anilistAuthStore(context, profileId)
        if (AniListAuthRules.shouldPublish(anilist.read()?.accessToken, anilist.signedOut())) {
            keys += KEY_ANILIST_AUTH
        }

        if (com.kennyb1201.kbstream.data.library.TasteSignals
                .hasTasteSignalsToPublish(context, profileId)
        ) {
            keys += KEY_TASTE_SIGNALS
        }
        if (com.kennyb1201.kbstream.data.library.HiddenTitles
                .encodedForSync(context, profileId) != null
        ) {
            keys += KEY_HIDDEN_TITLES
        }
        if (com.kennyb1201.kbstream.data.simkl.SimklStatusSuppression
                .loadRecords(context, profileId).isNotEmpty()
        ) {
            keys += KEY_STATUS_SUPPRESSION
        }
        // Same rule for the picker's dismissals: a profile that never said
        // "not tonight" must not publish an empty blob over a sibling's week.
        if (com.kennyb1201.kbstream.data.library.PickerNotTonight
                .encodedForSync(context, profileId) != null
        ) {
            keys += KEY_PICKER_NOT_TONIGHT
        }
        // Batch F: an armed set or a disarm tombstone is something to retire
        // when the profile is deleted; an untouched profile has neither.
        if (com.kennyb1201.kbstream.data.notifications.AirReminderStore
                .encodedForSync(context, profileId) != null
        ) {
            keys += KEY_AIR_REMINDERS
        }

        STORE_KEYS.forEach { (key, stores) ->
            if (stores.any { store -> hasLocalPrefs(context, profileId, store) }) keys += key
        }
        return keys.distinct()
    }

    /** True when this profile's prefs file for [baseName] holds anything. */
    private fun hasLocalPrefs(context: Context, profileId: String, baseName: String): Boolean =
        Prefs.file(context, com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(profileId, baseName)).all.isNotEmpty()

    /**
     * One cloud pref key per set of prefs files it is built from.
     *
     * Read from the builders above, not guessed: each entry is the exact store
     * [scopedPrefs] hands its [buildAll] builder. Only the SIGNED-OUT delete purge
     * reads this (see [localPrefKeysForProfile]).
     */
    internal val STORE_KEYS: List<Pair<String, List<String>>> = listOf(
        KEY_DISPLAY_PREFS to listOf(DISPLAY_PREFS_STORE),
        KEY_ADDONS to listOf("kbstream_addons"),
        KEY_LIBRARY_HOME_RAILS to
            listOf(com.kennyb1201.kbstream.data.library.LibraryHomeRails.SYNC_STORE),
        KEY_IPTV to listOf("iptv_prefs", "iptv_guide_preferences"),
        KEY_WATCHED_OVERRIDES to listOf(WatchedOverridesRules.STORE),
        KEY_HOME_ORDER to listOf("kbstream_kb_home_order"),
        KEY_BROWSE_SHORTCUTS to
            listOf(com.kennyb1201.kbstream.data.kb.BrowseHomeShortcuts.SYNC_STORE),
        KEY_CUSTOM_CATALOGS to
            listOf(com.kennyb1201.kbstream.data.catalogs.CustomCatalogStore.SYNC_STORE),
        KEY_COLLECTIONS to listOf("kbstream_kb_collections"),
        KEY_BADGE_PACK to listOf(StreamBadgeEngine.PREFS_NAME),
        KEY_LIBRARY to listOf("kbstream_library"),
        KEY_LIBRARY_LISTS to listOf("kbstream_library"),
        KEY_DISMISSALS to listOf("continue_watching_dismissals"),
        KEY_STATUS_SUPPRESSION to listOf(
            com.kennyb1201.kbstream.data.simkl.SimklStatusSuppression.PREFS_BASE
        ),
        KEY_BINGECAT_PROFILE_MAP to listOf(BINGECAT_MAP_SYNC_STORE)
    )

    /**
     * The picker's "Not tonight" blob: the store's own encoded map, plus the
     * moment this copy was built. Blank entries mean this profile has nothing to
     * say, which the push path skips.
     */
    fun buildPickerNotTonight(context: Context): JsonObject =
        buildJsonObject {
            put("updatedAt", System.currentTimeMillis())
            put(
                "entries",
                com.kennyb1201.kbstream.data.library.PickerNotTonight
                    .encodedForSync(context)
                    .orEmpty()
            )
        }

    /** True when this profile has an armed air reminder or a disarm to share. */
    fun hasAirRemindersToPublish(context: Context): Boolean =
        com.kennyb1201.kbstream.data.notifications.AirReminderStore
            .encodedForSync(context) != null

    /**
     * The profile's air reminders (Batch F): the store's encoded armed set and
     * removal tombstones, plus the moment this copy was built. Blank entries
     * mean this profile has nothing to say, which the push path skips.
     */
    fun buildAirReminders(context: Context, profileId: String? = null): JsonObject =
        buildJsonObject {
            put("updatedAt", System.currentTimeMillis())
            put(
                "entries",
                com.kennyb1201.kbstream.data.notifications.AirReminderStore
                    .encodedForSync(context, profileId)
                    .orEmpty()
            )
        }
}

/**
 * The payload that RETIRES one deleted profile's cloud pref row.
 *
 * m25's unfinished half: deleting a profile purged its history and watched rows
 * but left every `p:<profileId>:*` row in `sync_prefs` behind - including the
 * live Simkl, Trakt, BingeCat, Kitsu, MAL and AniList sessions, which are the
 * credentials the finding names. A delete is a newer WRITE here, like every
 * other delete in this file
 * (see [HistoryTombstoneRules]): the row is replaced, never cloud-deleted, so a
 * sibling that still holds its copy pulls the replacement and drops it too.
 *
 * Two shapes, both the tree's own:
 *
 *  - the six auth rows take their builder's deliberate-disconnect blob (blank
 *    tokens plus the signed-out marker), so [PrefsPayloadApplier]'s existing
 *    handlers clear the tokens on every device rather than storing a blank
 *    session that looks connected;
 *  - every other row takes [RETIRED_FIELD], which means "this profile is gone".
 *    Its local copy IS the deleted profile's stores, and those are wiped by the
 *    profiles blob's delete path (see
 *    [com.kennyb1201.kbstream.data.sync.ProfileManager.applyProfilesPayload]), so
 *    the marker only has to stop the row coming back.
 *
 * The account-wide profiles blob never gets one: it is not profile-scoped, and
 * removing the deleted id from it is the delete flow's own job.
 */
internal object PrefsRowTombstones {

    /** Top-level marker on a retired row: "do not read this as a value". */
    const val RETIRED_FIELD = "retired"

    fun isRetired(payload: JsonObject): Boolean =
        (payload[RETIRED_FIELD] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() == true

    /** What replaces [prefKeyName]'s row for a deleted profile, stamped [now]. */
    fun payloadFor(prefKeyName: String, now: Long): JsonObject = when (prefKeyName) {
        PrefsPayloadBuilder.KEY_SIMKL_AUTH -> buildJsonObject {
            put("updatedAt", now)
            put(SIMKL_ACCESS_TOKEN_KEY, "")
            put(SimklAuthRules.SIGNED_OUT_FIELD, true)
        }
        PrefsPayloadBuilder.KEY_TRAKT_AUTH -> buildJsonObject {
            put("updatedAt", now)
            put(TraktTokenStore.KEY_ACCESS_TOKEN, "")
            put(TraktTokenStore.KEY_REFRESH_TOKEN, "")
            put(TraktTokenStore.KEY_EXPIRES_AT, 0L)
            put(TraktTokenStore.KEY_ACCOUNT_SLUG, "")
            put(TraktAuthRules.SIGNED_OUT_FIELD, true)
        }
        PrefsPayloadBuilder.KEY_BINGECAT_AUTH -> buildJsonObject {
            put("updatedAt", now)
            put(BingeCatTokenStore.KEY_ACCESS_TOKEN, "")
            put(BingeCatTokenStore.KEY_REFRESH_TOKEN, "")
            put(BingeCatTokenStore.KEY_EXPIRES_AT, 0L)
            put(BingeCatTokenStore.KEY_SCOPE, "")
            put(BingeCatAuthRules.SIGNED_OUT_FIELD, true)
        }
        PrefsPayloadBuilder.KEY_KITSU_AUTH -> buildJsonObject {
            put("updatedAt", now)
            put(KitsuTokenStore.KEY_ACCESS_TOKEN, "")
            put(KitsuTokenStore.KEY_REFRESH_TOKEN, "")
            put(KitsuTokenStore.KEY_EXPIRES_AT, 0L)
            put(KitsuTokenStore.KEY_VIEWER_ID, "")
            put(KitsuTokenStore.KEY_VIEWER_NAME, "")
            put(KitsuAuthRules.SIGNED_OUT_FIELD, true)
        }
        PrefsPayloadBuilder.KEY_MAL_AUTH -> buildJsonObject {
            put("updatedAt", now)
            put(MalTokenStore.KEY_ACCESS_TOKEN, "")
            put(MalTokenStore.KEY_REFRESH_TOKEN, "")
            put(MalTokenStore.KEY_EXPIRES_AT, 0L)
            put(MalAuthRules.SIGNED_OUT_FIELD, true)
        }
        PrefsPayloadBuilder.KEY_ANILIST_AUTH -> buildJsonObject {
            put("updatedAt", now)
            put(AniListTokenStore.KEY_ACCESS_TOKEN, "")
            put(AniListTokenStore.KEY_EXPIRES_AT, 0L)
            put(AniListTokenStore.KEY_VIEWER_ID, 0)
            put(AniListTokenStore.KEY_VIEWER_NAME, "")
            put(AniListAuthRules.SIGNED_OUT_FIELD, true)
        }
        else -> buildJsonObject {
            put("updatedAt", now)
            put(RETIRED_FIELD, true)
        }
    }
}

/**
 * Applies a pulled prefs blob locally. Everything is defensive: a malformed
 * payload logs and returns instead of corrupting local state.
 */
object PrefsPayloadApplier {

    private const val TAG = "SUPABASE_SYNC"

    /**
     * The last payload applied for each "<profileScope>|<prefKey>".
     *
     * Per-profile, because the same key carries a different blob for each
     * profile: keying by prefKey alone would read a profile switch as a change
     * of every blob on the device. Bounded by the handful of pref keys the
     * cloud stores, and process-lifetime only - a restart simply re-fingerprints
     * on the first pull.
     */
    private val appliedFingerprints = mutableMapOf<String, String>()

    private val _revision = MutableStateFlow(0L)

    /**
     * Increments when a pulled blob actually DIFFERS from the last one applied
     * for the active profile.
     *
     * Why this exists: a blob pulled from a sibling device (a browse rail added
     * on the phone, a collection removed in the browser) only reached the
     * screen on the next Home entry. Reloading an open screen on every pull is
     * not the answer - [com.kennyb1201.kbstream.data.sync.SupabaseSync.lastPullAtMs]
     * ticks even when nothing changed, and a periodic/realtime pull would then
     * repaint Home for no reason. This fires only on a real difference.
     *
     * Deliberately a COUNTER, not a set of changed keys: a screen that renders
     * the arrangement, its browse chips and its collections together cannot do
     * anything useful with "which blob", only with "something landed".
     */
    val revision: StateFlow<Long> = _revision.asStateFlow()

    /**
     * Ticks the revision for a LOCAL edit of a synced pref.
     *
     * The revision used to move only when a pulled blob differed from the last
     * one applied, which made every `remember(syncedRevision) { read the pref }`
     * read a value only a sibling device could change. A viewer flipping a
     * switch in Settings got nothing: the switch itself moved (it is local
     * state), but every tile drawn from that pref kept the value it read at
     * first composition - the "changing it does nothing" report on the phone's
     * poster size and poster-title/year/rating toggles, where Settings sits one
     * screen away from the grid it changes.
     *
     * A local write is the same "something landed" the remote path reports, so
     * it lands on the same counter (see [AppPreferences.syncDisplayPrefsBlob],
     * which every display-pref setter calls). Readers cannot tell the two
     * apart, and do not need to.
     */
    fun notifyLocalPrefChange() {
        _revision.update { it + 1 }
    }

    // Suspend: the addon applier serializes through AddonManager's apply
    // mutex (shared with auto-update), which can suspend. Every caller is
    // already inside SupabaseSync's coroutine scope.
    //
    // The ACTIVE profile's stores. This is the pull path's entry point (a pulled
    // row was already filtered against the active profile); the realtime path
    // uses [applyForProfile], because a row that arrives live can belong to a
    // profile that is not the one on screen.
    suspend fun apply(context: Context, prefKey: String, payload: JsonObject) =
        applyForProfile(context, ProfileStorage.activeProfileId(context), prefKey, payload)

    /**
     * The owning-profile apply: [profileId] is the profile the ROW names (its
     * key's "p:<profileId>:" scope), and every store this touches is resolved
     * from it rather than from the active profile.
     *
     * Why it exists: a sibling TV's change to a profile that is not active here
     * used to be dropped outright (`storedKeyApplies`), so "the guest profile's
     * landscape posters" only appeared on the other TV after a restart — the
     * cold-start pull is what finally applied the row. Applying it to the
     * OWNING profile's store instead leaves the change already in place when
     * that profile is next switched to, and the store is still derived from the
     * key alone, so the cross-profile leak the old pin guarded against stays
     * impossible.
     *
     * Live side effects — the theme mirrors, the addon manager's in-memory list,
     * the Simkl caches, an EPG re-schedule — belong to the profile on screen, so
     * they run only when [profileId] IS the active one. The store writes run
     * either way: they are what the next switch reads.
     */
    suspend fun applyForProfile(
        context: Context,
        profileId: String?,
        prefKey: String,
        payload: JsonObject
    ): String {
        // Field 2026-12-13: every exit below now names its verdict for a SECRET
        // key, because "the keys did not arrive" was four silent causes in one
        // line of diagnostics: no row in the cloud, an envelope this device
        // cannot open, a retired/deleted row, or a row the stamp gate refused.
        // [SyncSecretTrace.verdictLines] puts them in the paste.
        val isSecretKey = com.kennyb1201.kbstream.data.sync.secret.SyncSecretRegistry
            .isSecret(prefKey)

        fun verdict(word: String): String {
            if (isSecretKey) {
                com.kennyb1201.kbstream.data.sync.secret.SyncSecretTrace
                    .recordVerdict(prefKey, word)
            }
            return word
        }
        // F1 (release blocker spec 2026-12-11): a SECRET blob arrives as a
        // ciphertext envelope and is opened here, before anything reads it -
        // the tombstone test, the stamp and the handler all expect plaintext.
        // Null means "this row is not usable on this device" (no key yet, or an
        // envelope that will not open), and the row is skipped rather than
        // applied as if it were data. Plain keys pass through unchanged, and a
        // legacy plaintext SECRET row still applies for one release train.
        val opened = com.kennyb1201.kbstream.data.sync.secret.SyncSecretBlobs
            .openForApply(prefKey, payload) ?: return verdict("unopened")
        // Fingerprint BEFORE the apply, but never to SKIP the apply: sync is
        // last-write-wins, so a local edit that diverged from an unchanged
        // server blob still has to be overwritten by the next pull. The apply
        // therefore runs exactly as it did; the fingerprint only answers "did
        // this pull change anything", which is what the revision above reports.
        // Keyed per profile, because the same key carries a different blob for
        // each one.
        // Profiles are one account-wide document: the cold pull, realtime row
        // and restore must all stamp/fingerprint it under the same global scope,
        // never under whichever profile happens to be active.
        val ownerId = if (prefKey == PrefsPayloadBuilder.KEY_PROFILES) null else profileId
        val scope = ownerId ?: "global"
        val fingerprintKey = "$scope|$prefKey"
        val encoded = opened.toString()
        val changed = synchronized(appliedFingerprints) {
            appliedFingerprints[fingerprintKey] != encoded
        }

        // A retired row is a deleted profile's tombstone, not a value (see
        // [PrefsRowTombstones]): applying it as data would write blanks into
        // stores that are already being wiped with the profile. The six auth
        // keys are the exception and they are NOT retired - they carry their
        // builders' disconnect blobs, which the handlers below already clear
        // with, so a sibling's tokens go with them. (Six, not three, since
        // Kitsu, MAL and AniList were enrolled - the reason is unchanged.)
        if (PrefsRowTombstones.isRetired(opened)) return verdict("retired")

        // F5 (release blocker spec 2026-12-11): ONE apply per key at a time, and
        // a stamp gate on every one. The realtime collector launches each event
        // on the shared scope, so two events for the same key used to land in
        // whichever order the scheduler chose - an older blob could overwrite a
        // newer one. The mutex makes the order the arrival order; the stamps
        // make a replay or a genuinely stale payload a no-op instead of a win.
        val incomingStamp = payloadUpdatedAt(opened)
        val stampScope = PrefsApplyStamps.scopeOf(ownerId)
        prefsApplyMutex.withLock {
            if (RealtimePrefRules.isDeletedBy(
                    incomingStamp,
                    PrefsApplyStamps.deleted(context, stampScope, prefKey)
                )
            ) {
                return verdict("deleted")
            }
            val appliedStamp = PrefsApplyStamps.applied(context, stampScope, prefKey)
            if (RealtimePrefRules.isStale(
                    incomingStamp,
                    appliedStamp
                ) && !confirmsHeldPinRemoval(context, ownerId, prefKey)
            ) {
                // Field 2026-12-13: every SECRET row this device had already
                // applied read `=stale` on the next pull, because `<=` covers
                // both "older than ours" and "exactly ours". `held` says the
                // second thing, which is the normal answer for this device's own
                // rows - and leaves `stale` to mean a genuinely older sibling.
                return verdict(
                    if (RealtimePrefRules.sameStamp(incomingStamp, appliedStamp)) {
                        "held"
                    } else {
                        "stale"
                    }
                )
            }
            // Recompute live INSIDE the mutex: a profile switch can complete
            // while this apply waits on the lock, and the mirror must repaint
            // the profile that is on screen NOW, not the one from before entry.
            val live = prefKey == PrefsPayloadBuilder.KEY_PROFILES ||
                ownerId == ProfileStorage.activeProfileId(context)
            val checkLocale = live && prefKey == PrefsPayloadBuilder.KEY_DISPLAY_PREFS
            val languageBefore = if (checkLocale) {
                com.kennyb1201.kbstream.data.settings.AppPreferences.getAppLanguage(context)
            } else {
                null
            }
            val regionBefore = if (checkLocale) {
                com.kennyb1201.kbstream.data.settings.AppPreferences.getAppRegion(context)
            } else {
                null
            }
            val applyResult = applyForKey(context, ownerId, prefKey, opened, live)
            if (!applyResult.startsWith("applied")) {
                // Any refused handler result (unloaded vault, last-profile guard,
                // failed save, or a future refusal) is not stamped, fingerprinted
                // or announced: the same row must apply once on the delayed retry.
                return verdict(applyResult)
            }
            if (prefKey == PrefsPayloadBuilder.KEY_DISPLAY_PREFS) {
                // Re-mirror applied data whenever this row is the active
                // profile's row, using the recomputed live flag inside the
                // mutex (Batch C2).
                if (live) com.kennyb1201.kbstream.ui.theme.refreshThemeMirrors(context)
            }
            if (checkLocale) {
                val languageAfter = com.kennyb1201.kbstream.data.settings.AppPreferences
                    .getAppLanguage(context)
                val regionAfter = com.kennyb1201.kbstream.data.settings.AppPreferences
                    .getAppRegion(context)
                if (com.kennyb1201.kbstream.data.settings.AppLanguage
                        .languageChangesLocale(languageBefore, languageAfter) ||
                    regionBefore != regionAfter
                ) {
                    com.kennyb1201.kbstream.data.settings.AppLanguage.noteSyncedLocaleChange()
                }
            }
            PrefsApplyStamps.recordApplied(context, stampScope, prefKey, incomingStamp)
            synchronized(appliedFingerprints) {
                appliedFingerprints[fingerprintKey] = encoded
            }

            // A tracker session this device just ADOPTED is a new grant that
            // never went through a connect screen (spec 2026-11-18, taste drain
            // F2): the ratings queue could sit behind it forever, because
            // `isLegClosed` re-opens a leg whose grant changed only when a drain
            // runs. Draining here - only for a ratings leg's auth key, only for
            // the active profile, and only when the pulled blob actually
            // differed - is what makes an adopted session land the pending
            // queue, per tracker, where the tracker is known.
            if (changed && live) {
                adoptedRatingsTracker(prefKey)?.let { tracker ->
                    com.kennyb1201.kbstream.data.library.TasteRatingSubmission
                        .onTrackerConnected(context, tracker)
                }
                _revision.value += 1
            }
        }
        return verdict("applied")
    }

    /**
     * Applies a restored backup's sections to this device (release blocker spec
     * 2026-12-11, F3).
     *
     * Reuses the cloud path's own [applyForKey] handlers rather than a second
     * serializer, so a section that round-trips through sync also round-trips
     * through a backup. The stamp gate is deliberately bypassed: a backup is an
     * explicit replacement, not an arriving row, and "stale compared with what
     * this device already applied" is exactly what a restore is. The applied
     * stamp is still recorded so a realtime row older than the restore cannot
     * overwrite it afterwards.
     *
     * The tracker grants are NOT here: a backup never carries them.
     *
     * 2026-12-12: a backup DOES carry the profiles blob and the API keys now, so
     * the profiles are applied FIRST and the active profile is read after them.
     * On a fresh device the list does not exist when the restore starts, and
     * every profile-scoped section would otherwise land in the legacy store -
     * restored profiles that read blank keys, which is the stranding the change
     * exists to stop.
     */
    internal suspend fun applyRestore(
        context: Context,
        sections: List<Pair<String, JsonObject>>,
        recordStamps: Boolean = true,
        skipProfiles: Boolean = false,
        deferredProfileDeletions: MutableList<ProfileManager.DeferredDeletions>? = null,
        /** A8: backup restore defers add-ons until the DB transaction commits. */
        skipAddons: Boolean = false
    ) {
        val effective = sections.filterNot { (key, _) ->
            (skipProfiles && key == PrefsPayloadBuilder.KEY_PROFILES) ||
                (skipAddons && key == PrefsPayloadBuilder.KEY_ADDONS)
        }
        if (effective.isEmpty()) return
        val ordered = effective.sortedBy {
            if (it.first == PrefsPayloadBuilder.KEY_PROFILES) 0 else 1
        }
        prefsApplyMutex.withLock {
            // The profiles land before anything profile-scoped, and the active id
            // is read after them, so a section that belongs to the restored
            // profile is written into that profile's store.
            val profilesSection = ordered.firstOrNull {
                it.first == PrefsPayloadBuilder.KEY_PROFILES
            }
            val globalStampScope = PrefsApplyStamps.scopeOf(null)
            if (profilesSection != null) {
                val profilesResult = applyForKey(
                    context = context,
                    profileId = ProfileStorage.activeProfileId(context),
                    prefKey = PrefsPayloadBuilder.KEY_PROFILES,
                    payload = profilesSection.second,
                    live = true,
                    deferredProfileDeletions = deferredProfileDeletions
                )
                if (!profilesResult.startsWith("applied")) {
                    // Abort the whole restore so BackupManager rolls its
                    // pre-restore snapshot back: no later section may land and
                    // no stamp may claim the refused profile list was applied.
                    android.util.Log.w(TAG, "restore refused profiles section: $profilesResult")
                    throw IllegalStateException("restore refused profiles section: $profilesResult")
                }
                // Profiles are account-wide: their stamp is global regardless
                // of which restored profile became active.
                if (recordStamps) {
                    PrefsApplyStamps.recordApplied(
                        context,
                        globalStampScope,
                        PrefsPayloadBuilder.KEY_PROFILES,
                        payloadUpdatedAt(profilesSection.second)
                    )
                }
            }
            val profileId = ProfileStorage.activeProfileId(context)
            val stampScope = PrefsApplyStamps.scopeOf(profileId)
            ordered.forEach { (prefKey, payload) ->
                if (prefKey == PrefsPayloadBuilder.KEY_PROFILES) return@forEach
                val applyResult = applyForKey(context, profileId, prefKey, payload, live = true)
                if (!applyResult.startsWith("applied")) {
                    throw IllegalStateException("restore refused $prefKey section: $applyResult")
                }
                if (recordStamps) {
                    PrefsApplyStamps.recordApplied(
                        context,
                        stampScope,
                        prefKey,
                        payloadUpdatedAt(payload)
                    )
                }
            }
            if (recordStamps) _revision.value += 1
        }
    }

    /**
     * Whether this key must be re-read at its own stamp to confirm a held pin
     * removal (spec 2026-12-10 F5, 6918 chain).
     *
     * The stamp gate treats `incoming <= applied` as a replay and drops it. That
     * is right for a realtime row, but it also swallowed the ONE pull a held rail
     * removal is waiting for: a sibling published the smaller set once, the first
     * adoption held the removal, and the next pull of that same blob was thrown
     * away as stale - so the pin could never drop, and the hold became a pin that
     * never syncs again. A pending hold on this key is the proof that the blob was
     * already read once and is waiting to be read again.
     */
    private fun confirmsHeldPinRemoval(
        context: Context,
        profileId: String?,
        prefKey: String
    ): Boolean =
        prefKey == PrefsPayloadBuilder.KEY_LIBRARY_HOME_RAILS &&
            com.kennyb1201.kbstream.data.library.PinnedRailStateStore
                .pendingSyncRemovals(context, profileId).isNotEmpty()

    /**
     * Every key's handler, run under the per-key apply gate above.
     *
     * Split out of [applyForProfile] so the gate cannot be bypassed by a new key
     * being added here with its own early returns.
     */
    // Suspend since F1 (release blocker spec 2026-12-11): the addons handler
    // serializes through AddonManager's apply mutex, and the entry point that
    // dispatches here (applyForProfile) is already a suspend function.
    private suspend fun applyForKey(
        context: Context,
        profileId: String?,
        prefKey: String,
        payload: JsonObject,
        live: Boolean,
        deferredProfileDeletions: MutableList<ProfileManager.DeferredDeletions>? = null
    ): String {
        if (prefKey == PrefsPayloadBuilder.KEY_PROFILES) {
            return if (deferredProfileDeletions != null) {
                com.kennyb1201.kbstream.data.sync.ProfileManager.applyProfilesPayloadDeferred(
                    context, payload, deferredProfileDeletions
                )
            } else {
                com.kennyb1201.kbstream.data.sync.ProfileManager.applyProfilesPayload(
                    context, payload
                )
            }
        }
        when (prefKey) {
            PrefsPayloadBuilder.KEY_DISPLAY_PREFS ->
                applyDisplayPrefs(context, payload, profileId, live)
            PrefsPayloadBuilder.KEY_LIBRARY_HOME_RAILS ->
                applyLibraryHomeRails(context, payload, profileId, live)
            PrefsPayloadBuilder.KEY_ADDONS -> applyAddons(context, payload, profileId)
            PrefsPayloadBuilder.KEY_SIMKL_AUTH ->
                applySimklAuth(context, payload, profileId, live)
            PrefsPayloadBuilder.KEY_SIMKL_LINK ->
                applySimklLink(context, payload, profileId)
            PrefsPayloadBuilder.KEY_TRAKT_AUTH ->
                applyTraktAuth(context, payload, profileId, live)
            PrefsPayloadBuilder.KEY_BINGECAT_AUTH ->
                applyBingeCatAuth(context, payload, profileId, live)
            PrefsPayloadBuilder.KEY_KITSU_AUTH ->
                applyKitsuAuth(context, payload, profileId, live)
            PrefsPayloadBuilder.KEY_MAL_AUTH ->
                applyMalAuth(context, payload, profileId, live)
            PrefsPayloadBuilder.KEY_ANILIST_AUTH ->
                applyAnilistAuth(context, payload, profileId, live)
            PrefsPayloadBuilder.KEY_BINGECAT_PROFILE_MAP ->
                applyBingeCatProfileMap(context, payload, profileId, live)
            PrefsPayloadBuilder.KEY_API_KEYS ->
                applyApiKeys(context, payload, profileId)
            PrefsPayloadBuilder.KEY_IPTV -> applyIptv(context, payload, profileId, live)
            PrefsPayloadBuilder.KEY_WATCHED_OVERRIDES ->
                applyWatchedOverrides(context, payload, profileId)
            PrefsPayloadBuilder.KEY_HOME_ORDER -> applyHomeOrder(context, payload, profileId)
            PrefsPayloadBuilder.KEY_BROWSE_SHORTCUTS ->
                applyBrowseShortcuts(context, payload, profileId)
            PrefsPayloadBuilder.KEY_CUSTOM_CATALOGS ->
                applyCustomCatalogs(context, payload, profileId)
            PrefsPayloadBuilder.KEY_COLLECTIONS ->
                applyCollections(context, payload, profileId)
            PrefsPayloadBuilder.KEY_BADGE_PACK -> applyBadgePack(context, payload, profileId)
            PrefsPayloadBuilder.KEY_LIBRARY -> applyLibrary(context, payload, profileId)
            PrefsPayloadBuilder.KEY_LIBRARY_LISTS ->
                applyLibraryLists(context, payload, profileId, live)
            PrefsPayloadBuilder.KEY_DISMISSALS -> applyDismissals(context, payload, profileId, live)
            PrefsPayloadBuilder.KEY_STATUS_SUPPRESSION ->
                applyStatusSuppression(context, payload, profileId, live)
            PrefsPayloadBuilder.KEY_TASTE_SIGNALS ->
                applyTasteSignals(context, payload, profileId)
            PrefsPayloadBuilder.KEY_HIDDEN_TITLES ->
                applyHiddenTitles(context, payload, profileId)
            PrefsPayloadBuilder.KEY_PICKER_NOT_TONIGHT ->
                applyPickerNotTonight(context, payload, profileId)
            PrefsPayloadBuilder.KEY_AIR_REMINDERS ->
                applyAirReminders(context, payload, profileId)
        }
        return "applied"
    }

    /**
     * A hard DELETE of a prefs row (release blocker spec 2026-12-11, F5).
     *
     * The row is gone from the account, so the local copy must not be resurrected
     * by a replay: the deletion is stamped, which drops every later UPSERT at or
     * below it. The stores whose SYNCED state is that key alone are cleared; a
     * store shared by two keys (the library holds My List AND the personal
     * lists) is left alone, because clearing it would wipe the other key's data
     * and a stamped deletion is what actually stops the resurrection.
     */
    fun applyDeletionForProfile(
        context: Context,
        profileId: String?,
        prefKey: String,
        deletedAtMs: Long = System.currentTimeMillis()
    ) {
        PrefsApplyStamps.recordDeleted(
            context,
            PrefsApplyStamps.scopeOf(profileId),
            prefKey,
            deletedAtMs
        )
        val storeKeys = PrefsPayloadBuilder.STORE_KEYS
        val exclusive = storeKeys.firstOrNull { it.first == prefKey }?.second.orEmpty()
            .filter { store -> storeKeys.count { pair -> store in pair.second } == 1 }
        exclusive.forEach { store ->
            runCatching {
                profilePrefs(context, store, profileId).edit().clear().apply()
            }
        }
    }

    /**
     * The ratings leg an adopted auth row belongs to, or null for any other row.
     *
     * This is the sync applier's question only: a session arriving from the
     * account is a grant the ratings drain has never seen, and each leg's queue
     * must be told - the auth key names the tracker exactly, so no blanket drain
     * is needed. BingeCat is not a ratings leg and is absent on purpose; MAL is
     * one since 2026-11-29 (the spec that wired its write leg), so an adopted MAL
     * session drains the pending MAL queue exactly as the others do.
     */
    private fun adoptedRatingsTracker(prefKey: String): TasteRatingTracker? = when (prefKey) {
        PrefsPayloadBuilder.KEY_SIMKL_AUTH -> TasteRatingTracker.SIMKL
        PrefsPayloadBuilder.KEY_TRAKT_AUTH -> TasteRatingTracker.TRAKT
        PrefsPayloadBuilder.KEY_KITSU_AUTH -> TasteRatingTracker.KITSU
        PrefsPayloadBuilder.KEY_ANILIST_AUTH -> TasteRatingTracker.ANILIST
        PrefsPayloadBuilder.KEY_MAL_AUTH -> TasteRatingTracker.MAL
        else -> null
    }

    /**
     * Pinned Library lists, behind the same last-edit guard the home order and
     * the browse chips use - an older sibling copy must not revert a pin the
     * viewer just made here - and with the adoption MERGED when the payload
     * carries no stamp (see [unionLibraryHomeRailPins]).
     *
     * The guard still decides whether the remote is adopted at all; only what is
     * WRITTEN changed. A stamped remote replaces the pins (its omission is a
     * deliberate unpin, the only signal one leaves); an unstamped one proves
     * nothing about deletions, so its pins are unioned onto the local set rather
     * than replacing it. That is what stops a stale copy taking the Trakt and
     * MDBList pins off both devices (Kenny, 2026-11-09).
     *
     * An unreadable (or absent) rails array is "nothing to apply", never "clear
     * them": the applier cannot tell an older payload's missing field from an
     * intentional empty row, and the empty row has its own valid shape
     * (`"rails": []`).
     */
    private fun applyLibraryHomeRails(
        context: Context,
        payload: JsonObject,
        profileId: String?,
        live: Boolean
    ) {
        val parsed = com.kennyb1201.kbstream.data.library.LibraryHomeRails
            .parseBlobCounted(payload) ?: return
        val railEntries = (payload["rails"] as? kotlinx.serialization.json.JsonArray)?.size ?: 0
        // A blob whose entries are all unusable is a READ failure, not an
        // account with no pins (spec 2026-12-10, F5): adopting it would unpin
        // every rail on this device on the strength of a parse.
        if (parsed.pins.isEmpty() && railEntries > 0 && parsed.dropped > 0) {
            com.kennyb1201.kbstream.data.library.PinnedRailStateStore.recordSync(
                context,
                "pinned-sync: adopted=no reason=unreadable droppedEntries=${parsed.dropped}",
                profileId
            )
            return
        }
        val rails = parsed.pins
        val prefs = profilePrefs(
            context,
            com.kennyb1201.kbstream.data.library.LibraryHomeRails.SYNC_STORE,
            profileId
        )
        val remoteUpdated = payloadUpdatedAt(payload)
        val localSyncedAt = prefs.getLong(
            com.kennyb1201.kbstream.data.library.LibraryHomeRails.SYNCED_AT_KEY,
            0L
        )
        if (!HomeListBlobRules.shouldApply(remoteUpdated, localSyncedAt)) return
        // An UNSTAMPED payload proves nothing about deletions: it comes from a
        // build that predates the stamp, which is also a build that may simply
        // not know a pin. So it is adopted by UNION - a remote pin replaces the
        // local one with the same key (its title may be newer), a local pin the
        // remote omits survives, a pin only the remote has arrives. A payload
        // with a real stamp is the sibling's state AFTER the local pins, so it
        // is adopted whole: its omissions include a deliberate unpin, which
        // leaves no other trace (tombstones record removed titles, not pin
        // events).
        val localPins = com.kennyb1201.kbstream.data.library.LibraryHomeRails
            .storedPins(
                prefs.getString(
                    com.kennyb1201.kbstream.data.library.LibraryHomeRails
                        .SYNC_BLOB_KEY,
                    null
                )
            ).orEmpty()
        // A STAMPED adoption no longer applies its removals on the first pull
        // (spec 2026-12-10, F5): one sibling that pruned its rails by mistake
        // publishes the smaller set, and adopting it whole wiped every device.
        // A removal is held once and applied on the next pull that still omits
        // it, so a deliberate unpin propagates while a single bad blob cannot
        // cascade. An UNSTAMPED payload keeps its union rule and removes
        // nothing anyway.
        val adoption = if (remoteUpdated != null) {
            com.kennyb1201.kbstream.data.library.adoptStampedPins(
                local = localPins,
                remote = rails,
                pending = com.kennyb1201.kbstream.data.library.PinnedRailStateStore
                    .pendingSyncRemovals(context, profileId)
            )
        } else {
            com.kennyb1201.kbstream.data.library.PinnedRailAdoption(
                pins = com.kennyb1201.kbstream.data.library.unionLibraryHomeRailPins(
                    localPins,
                    rails
                )
            )
        }
        val merged = adoption.pins
        // A pin whose local list this device already deleted is not adopted: the
        // sibling may not have seen the tombstone yet, and taking its copy would
        // put a rail back for a list that does not exist here.
        val adopted = com.kennyb1201.kbstream.data.library.withoutDeletedLocalPins(
            merged,
            com.kennyb1201.kbstream.data.library.LocalLibraryStore
                .deletedListIds(context, profileId)
        )
        // Never `now`, for the same reason as the home order: an adoption is not
        // an edit this device made. The stamp only moves forward, so a re-pull of
        // the same remote re-merges idempotently (`shouldApply` adopts on `>`=
        // and the applier rejects only a strictly older remote) instead of
        // stalling, and a merged copy never claims to be newer than the sibling's
        // write it came from.
        val stamp = maxOf(localSyncedAt, remoteUpdated ?: localSyncedAt)
        prefs.edit()
            .putString(
                com.kennyb1201.kbstream.data.library.LibraryHomeRails.SYNC_BLOB_KEY,
                com.kennyb1201.kbstream.data.library.LibraryHomeRails.encode(adopted)
            )
            .putLong(
                com.kennyb1201.kbstream.data.library.LibraryHomeRails.SYNCED_AT_KEY,
                stamp
            )
            .apply()
        // The removals this adoption is holding (or applied) are the only trace
        // a stamped shrink leaves; a paste after the fact has to name them.
        com.kennyb1201.kbstream.data.library.PinnedRailStateStore.putPendingSyncRemovals(
            context,
            adoption.pending,
            profileId
        )
        com.kennyb1201.kbstream.data.library.PinnedRailStateStore.recordSync(
            context,
            "pinned-sync: adopted=${if (remoteUpdated == null) "union" else "stamped"} " +
                "stamp=${remoteUpdated ?: 0} localStamp=$localSyncedAt " +
                "pinsBefore=${localPins.size} pinsAfter=${adopted.size} " +
                "removed=[${adoption.removed.joinToString(",") { it.key }}] " +
                "held=[${adoption.held.joinToString(",") { it.key }}] " +
                "droppedEntries=${parsed.dropped}",
            profileId
        )
        // F4 (release blocker spec 2026-12-11): a HELD removal is not left to
        // wait for a second pull. This device republishes the pin set it kept,
        // with a newer stamp, so the account's blob heals instead of the
        // omission landing later - the self-healing half of the one-pull hold.
        // Only for the profile on screen: the publish builder reads the ACTIVE
        // profile's store, and a sibling's pins are that sibling's to repair.
        if (
            adoption.held.isNotEmpty() &&
            (profileId == null ||
                profileId == com.kennyb1201.kbstream.data.sync.ProfileManager
                    .activeProfile.value?.id)
        ) {
            runCatching {
                // republish, not write: the held pin IS still in this set, and
                // write() would read that as a re-pin and spend the hold the
                // republish exists to keep.
                com.kennyb1201.kbstream.data.library.LibraryHomeRails
                    .republish(context, adopted)
            }.onFailure {
                android.util.Log.w(TAG, "held pin republish failed: ${it.message}")
            }
        }
        // Home reads the pins while it composes, so a rail adopted from the
        // account appears without waiting for some other state change.
        if (live) _revision.value += 1
        com.kennyb1201.kbstream.data.library.PinnedRailFeed.bump()
        // An adopted pin set is new evidence about which pins exist, so the
        // launch reconcile's clean-skip must not stand on the pins it checked
        // before this landed (spec 2026-12-11, F5).
        com.kennyb1201.kbstream.data.library.RailReconcileCache
            .noteAdoption(System.currentTimeMillis())
    }

    /**
     * The pack half of the account, including its REMOVAL.
     *
     * A removal is adopted on the same rule as the pins and the home order -
     * newer than this device's own last pack state (see [BadgePackSyncRules]) -
     * and then the open Settings field is told, so it cannot go on showing the
     * URL of a pack that is gone.
     */
    private fun applyBadgePack(context: Context, payload: JsonObject, profileId: String?) {
        fun str(key: String): String =
            (payload[key] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
        fun stamp(key: String): Long =
            (payload[key] as? kotlinx.serialization.json.JsonPrimitive)
                ?.content?.toLongOrNull() ?: 0L

        val prefs = profilePrefs(context, StreamBadgeEngine.PREFS_NAME, profileId)
        val localStamp = prefs.getLong(StreamBadgeEngine.KEY_SYNCED_AT, 0L)
        val clearedAt = stamp(StreamBadgeEngine.KEY_CLEARED_AT)

        when (
            BadgePackSyncRules.decide(
                remoteClearedAt = clearedAt,
                remotePackJson = str(StreamBadgeEngine.KEY_PACK_JSON),
                localPackJson = prefs.getString(StreamBadgeEngine.KEY_PACK_JSON, null)
                    .orEmpty(),
                localStamp = localStamp,
                // F2 (spec 2026-12-11): the payload's own stamp is the
                // sibling's last LOCAL edit, so an older pack (or a fresh
                // install that never edited one) cannot replace this device's.
                remoteUpdatedAt = stamp("updatedAt")
            )
        ) {
            BadgePackSyncRules.Decision.Ignore -> Unit

            BadgePackSyncRules.Decision.AdoptRemoval -> {
                prefs.edit()
                    .remove(StreamBadgeEngine.KEY_PACK_URL)
                    .remove(StreamBadgeEngine.KEY_PACK_JSON)
                    // The sibling's stamp, not `now`: this device did not make
                    // the removal, and claiming it did would let it beat a newer
                    // pack on the third device.
                    .putLong(StreamBadgeEngine.KEY_CLEARED_AT, clearedAt)
                    .putLong(StreamBadgeEngine.KEY_SYNCED_AT, clearedAt)
                    .apply()
                StreamBadgeEngine.notifyPackChanged()
            }

            BadgePackSyncRules.Decision.AdoptPack -> {
                prefs.edit()
                    .putString(StreamBadgeEngine.KEY_PACK_URL, str(StreamBadgeEngine.KEY_PACK_URL))
                    .putString(
                        StreamBadgeEngine.KEY_PACK_JSON,
                        str(StreamBadgeEngine.KEY_PACK_JSON)
                    )
                    // A pack exists again here too, so the local removal record
                    // is spent. The stamp only moves forward.
                    .putLong(StreamBadgeEngine.KEY_CLEARED_AT, 0L)
                    .putLong(
                        StreamBadgeEngine.KEY_SYNCED_AT,
                        maxOf(localStamp, stamp("updatedAt"))
                    )
                    .apply()
                StreamBadgeEngine.notifyPackChanged()
            }
        }
    }

    /**
     * Library apply: full replace with the remote blobs, but ONLY when the
     * remote write is newer than the last local one — My List edits from
     * either device must survive, so the loser of a timestamp race keeps
     * its state and re-pushes on its next edit.
     *
     * The one exception is the removal record, and it is what makes removals
     * converge: a tombstone is merged (newest timestamp per key, never a
     * whole-blob replacement) BEFORE the timestamp gate, so a stale device's
     * push can win the list but never resurrect a title. Whatever the gate then
     * decides, the list that ends up stored is filtered against the MERGED
     * record - the incoming one when the pull wins, the local one when it does
     * not - so the two devices converge on the same list without either needing
     * its own cleanup pass to have fired.
     */
    private fun applyLibrary(context: Context, payload: JsonObject, profileId: String?) {
        val remoteUpdated = payloadUpdatedAt(payload)
        val prefs = profilePrefs(context, "kbstream_library", profileId)
        val remoteIsStale = remoteUpdated != null &&
            remoteUpdated < prefs.getLong("library_synced_at", 0L)

        fun raw(key: String): String? {
            val v = (payload[key] as? kotlinx.serialization.json.JsonPrimitive)?.content
            return v?.takeIf { it.isNotBlank() }
        }

        val tombstones = LocalLibraryStore.mergePulledTombstones(
            context = context,
            profileId = profileId,
            incoming = LibraryTombstones.decode(raw(LibraryTombstones.PAYLOAD_KEY))
        )

        val editor = prefs.edit()
        if (!remoteIsStale) {
            // The personal lists used to be adopted here too, whole-blob. They
            // have their own per-list row now ([KEY_LIBRARY_LISTS]) - leaving
            // the field here would let an older sibling's push replace the
            // merged lists with its copy.
            editor.putLong("library_synced_at", remoteUpdated ?: System.currentTimeMillis())
        }

        // The list this profile ends up with: the pulled blob when the pull wins,
        // otherwise the one already here - filtered either way, so a removal
        // learned from the other device is applied even to a list that lost the
        // race for being written.
        val source = (if (remoteIsStale) null else raw("my_list"))
            ?: LocalLibraryStore.myListBlob(context, profileId)
        if (source != null) {
            editor.putString(
                "my_list",
                LocalLibraryStore.withoutTombstonedRows(source, tombstones)
            )
        }

        editor.apply()
    }

    /**
     * The pulled personal lists: merged per list, never adopted whole.
     *
     * The store does the merge (it owns the encoding), and this is where the
     * screen is told: a list that arrived from the account repaints the Library
     * rail and Home's pinned rails through the shared revision, because both
     * read the store while they compose.
     */
    private fun applyLibraryLists(
        context: Context,
        payload: JsonObject,
        profileId: String?,
        live: Boolean
    ) {
        fun text(key: String): String? =
            (payload[key] as? kotlinx.serialization.json.JsonPrimitive)
                ?.content
                ?.takeIf { it.isNotBlank() }
        val listsRaw = text("lists")
        val deletedRaw = text("deleted")
        val changed = runCatching {
            com.kennyb1201.kbstream.data.library.LocalLibraryStore.mergePulledLists(
                context = context,
                profileId = profileId,
                incomingListsRaw = listsRaw,
                incomingDeletedRaw = deletedRaw
            )
        }.onFailure {
            android.util.Log.w(TAG, "personal lists merge failed: ${it.message}")
        }.getOrDefault(false)
        // A list deleted on the other device takes its Home pin with it, even
        // though the sibling's pin row still names it (see
        // withoutDeletedLocalPins): the tombstone is the newer statement, and a
        // rail pointing at a list that no longer exists is a heading that
        // cannot fill.
        val pinsChanged = runCatching {
            com.kennyb1201.kbstream.data.library.LibraryHomeRails.dropLocalPinsAdopted(
                context = context,
                profileId = profileId,
                deletedListIds = com.kennyb1201.kbstream.data.library.LocalLibraryStore
                    .deletedListIdsFromRaw(deletedRaw)
            )
        }.onFailure {
            android.util.Log.w(TAG, "personal list pin drop failed: ${it.message}")
        }.getOrDefault(false)
        if ((changed || pinsChanged) && live) _revision.value += 1
    }

    /**
     * Dismissals apply: same timestamp-guarded pattern as the library —
     * a remote blob older than the newest local dismissal write is
     * rejected so offline dismissals survive.
     */
    /**
     * Taste signals: MERGED per title rather than adopted whole.
     *
     * Every other blob here is last-write-wins because it describes one
     * coherent thing (an arrangement, a library, a session). A signals set does
     * not: two devices each rate different titles, and replacing one with the
     * other would lose thumbs that were never in conflict. The merge (see
     * [TasteSignals.mergeFromSync]) keeps every title from both sides and lets
     * the newer verdict win where the same title was rated twice.
     *
     * A blank `entries` is "this account has none", never "erase yours" - the
     * same rule the home order and library blobs follow, and the reason the push
     * side skips a device with nothing to say.
     */
    private fun applyTasteSignals(context: Context, payload: JsonObject, profileId: String?) {
        val raw = (payload["entries"] as? kotlinx.serialization.json.JsonPrimitive)?.content
            ?.takeIf { it.isNotBlank() }.orEmpty()
        val removedRaw = (payload["removed"] as? kotlinx.serialization.json.JsonPrimitive)?.content
            ?.takeIf { it.isNotBlank() }.orEmpty()
        if (raw.isBlank() && removedRaw.isBlank()) return
        val changed = com.kennyb1201.kbstream.data.library.TasteSignals
            .mergeFromSync(context, raw, removedRaw, profileId)
        if (changed > 0) {
            android.util.Log.i(TAG, "taste signals: merged $changed entr(y/ies) from the account")
        }
    }

    /**
     * Hidden titles apply: a per-title merge, never a replace (see
     * `HiddenTitles.mergeFromSync`), on the taste-signals rule.
     *
     * Both halves blank is "this account has nothing", never "clear yours" -
     * the same rule the taste blob follows and the reason the push side skips a
     * profile with nothing to say. `updatedAt` is deliberately not consulted:
     * precedence is each row's own `at`, so there is no blob stamp to race.
     */
    private fun applyHiddenTitles(context: Context, payload: JsonObject, profileId: String?) {
        fun str(key: String): String =
            (payload[key] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
        val entries = str("entries")
        val removed = str("removed")
        if (entries.isBlank() && removed.isBlank()) return
        val changed = com.kennyb1201.kbstream.data.library.HiddenTitles
            .mergeFromSync(context, entries, removed, profileId)
        if (changed > 0) {
            android.util.Log.i(TAG, "hidden titles: merged $changed row(s) from the account")
        }
    }

    /**
     * A sibling's dismissals, MERGED rather than adopted: the later lapse time
     * wins per title, and a lapsed entry is not resurrected.
     */
    private fun applyPickerNotTonight(
        context: Context,
        payload: JsonObject,
        profileId: String?
    ) {
        val entries = (payload["entries"] as? kotlinx.serialization.json.JsonPrimitive)
            ?.content
            ?.takeIf { it.isNotBlank() }
            ?: return
        val changed = com.kennyb1201.kbstream.data.library.PickerNotTonight
            .mergeFromSync(context, entries, profileId)
        if (changed > 0) {
            android.util.Log.i(TAG, "picker not-tonight: merged $changed title(s) from the account")
        }
    }

    /**
     * Air reminders apply: a per-show timestamp merge, never a replace, so a
     * disarm tombstone removes the arm on every sibling and stays removed.
     * Any change re-arms the worker here, so a reminder arriving from the
     * account fires without waiting for a restart or a menu visit.
     */
    private fun applyAirReminders(
        context: Context,
        payload: JsonObject,
        profileId: String?
    ) {
        val entries = (payload["entries"] as? kotlinx.serialization.json.JsonPrimitive)
            ?.content
            ?.takeIf { it.isNotBlank() }
            ?: return
        val changed = com.kennyb1201.kbstream.data.notifications.AirReminderStore
            .mergeFromSync(context, entries, profileId)
        if (changed > 0) {
            android.util.Log.i(TAG, "air reminders: merged $changed flag(s) from the account")
            runCatching {
                com.kennyb1201.kbstream.work.NewEpisodeWorker.syncScheduleForPrefs(context)
            }
        }
    }

    internal fun parseEpochJson(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val json = org.json.JSONObject(raw)
            buildMap {
                val keys = json.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val at = json.optLong(key, 0L)
                    if (key.isNotBlank() && at > 0L) put(key, at)
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun encodeEpochJson(map: Map<String, Long>): String {
        val json = org.json.JSONObject()
        map.forEach { (key, at) -> json.put(key, at) }
        return json.toString()
    }

    private fun applyDismissals(
        context: Context,
        payload: JsonObject,
        profileId: String?,
        live: Boolean = false
    ) {
        val prefs = profilePrefs(context, "continue_watching_dismissals", profileId)
        val remoteUpdated = payloadUpdatedAt(payload)
        val localActive = parseEpochJson(prefs.getString("continue_watching_dismissals", null))
        val localRemoved = parseEpochJson(prefs.getString("continue_watching_dismissals_removed", null))
        val now = System.currentTimeMillis()
        val localRecords = LinkedHashMap<String, DismissalRecord>()
        localActive.forEach { (key, at) -> localRecords[key] = DismissalRecord(dismissedAt = at) }
        localRemoved.forEach { (key, at) ->
            val existing = localRecords[key]
            localRecords[key] = if (existing == null) {
                DismissalRecord(removedAt = at)
            } else {
                existing.copy(removedAt = at)
            }
        }

        val remoteRecords = LinkedHashMap<String, DismissalRecord>()
        (payload["dismissal_records"] as? JsonObject)?.forEach { (key, value) ->
            val obj = value as? JsonObject ?: return@forEach
            val dismissed = (obj["dismissedAt"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L
            val removed = (obj["removedAt"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L
            if (key.isNotBlank() && (dismissed > 0L || removed > 0L)) {
                remoteRecords[key] = DismissalRecord(dismissed, removed)
            }
        }
        if (remoteRecords.isEmpty()) {
            // Legacy payload from an older build: the whole blob carries one
            // payload stamp, so each key inherits that stamp on arrival.
            val fallbackStamp = remoteUpdated ?: now
            parseEpochJson(
                (payload["dismissals_json"] as? JsonPrimitive)?.content
            ).forEach { (key, at) ->
                remoteRecords[key] = DismissalRecord(dismissedAt = at.takeIf { it > 0L } ?: fallbackStamp)
            }
            parseEpochJson(
                (payload["removed_json"] as? JsonPrimitive)?.content
            ).forEach { (key, at) ->
                val existing = remoteRecords[key]
                remoteRecords[key] = existing?.copy(removedAt = at) ?: DismissalRecord(removedAt = at)
            }
        }
        if (remoteRecords.isEmpty()) return

        val merged = DismissalSyncRules.merge(localRecords, remoteRecords, nowMs = now)
        val active = DismissalSyncRules.activeMap(merged)
        val removed = DismissalSyncRules.removedMap(merged)
        val activeJson = encodeEpochJson(active)
        val removedJson = encodeEpochJson(removed)
        val changed = active != localActive || removed != localRemoved
        // Batch C2: no payload-arrival stamp is written; each key's own
        // dismissedAt/removedAt is the only edit recency.
        prefs.edit()
            .putString("continue_watching_dismissals", activeJson)
            .putString("continue_watching_dismissals_removed", removedJson)
            .apply()
        // Batch C3: a changed dismissal payload repaints CW in the same
        // session through the shared prefs revision.
        if (changed && live) _revision.value += 1
    }

    private fun applyStatusSuppression(
        context: Context,
        payload: JsonObject,
        profileId: String?,
        live: Boolean = false
    ) {
        val records = LinkedHashMap<String, com.kennyb1201.kbstream.data.simkl.SuppressionRecord>()
        (payload["records"] as? JsonObject)?.forEach { (key, value) ->
            val obj = value as? JsonObject ?: return@forEach
            val status = (obj["status"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
            val stamp = (obj["stamp"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L
            val removed = (obj["removed"] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false
            if (key.isNotBlank() && stamp > 0L) {
                records[key] = com.kennyb1201.kbstream.data.simkl.SuppressionRecord(
                    status = status,
                    stamp = stamp,
                    removed = removed
                )
            }
        }
        if (records.isEmpty()) return
        val changed = com.kennyb1201.kbstream.data.simkl.SimklStatusSuppression
            .mergeFromSync(context, records, profileId)
        if (changed > 0 && live) _revision.value += 1
    }

    private fun applyHomeOrder(context: Context, payload: JsonObject, profileId: String?) {
        val prefs = profilePrefs(context, "kbstream_kb_home_order", profileId)
        val localStamp = prefs.getLong("home_order_synced_at", 0L)
        val remoteUpdated = payloadUpdatedAt(payload)
        val rawBlob = (payload["home_order_json"] as? kotlinx.serialization.json.JsonPrimitive)?.content
        // A blank blob is "this device has no arrangement", never "erase
        // yours": adopting it would wipe a real rail order for everyone and
        // read exactly like "it doesn't sync" from the receiving end. Recorded
        // (spec 2026-11-27) because a pull that did nothing is a leg of its
        // own, not an absent one.
        if (rawBlob.isNullOrBlank()) {
            HomeOrderSyncTrace.record(
                side = HomeOrderSyncTrace.PULL,
                updatedAt = remoteUpdated ?: 0L,
                localStamp = localStamp,
                decision = HomeOrderSyncTrace.BLANK_IGNORED,
                profileId = profileId
            )
            return
        }
        val blob = rawBlob.orEmpty()
        val remoteOrder = com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
            .parseBlob(blob) ?: return
        val older = com.kennyb1201.kbstream.data.kb
            .homeOrderBlobIsOlder(remoteUpdated, localStamp)
        // A rail's NAME is one label on one row, and losing it because the
        // ORDER lost a race is the "I renamed it and the other device never saw
        // the name" report. A pull of an older blob still salvages the names
        // only this device is missing - add-only, never overwriting a local
        // name (see KBHomeOrderPrefs.mergeRenames). Only for the active
        // profile: that helper writes the store the ACTIVE profile resolves
        // to, and a sibling profile's row is applied when it is next switched
        // to. A newer blob's names win their conflicts inside the merge below.
        if (older && profileId == ProfileStorage.activeProfileId(context)) {
            com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                .mergeRenames(context, blob)
        }

        // MERGE PER RAIL, whatever the blob's own stamp says. An older blob is
        // no longer dropped whole: it can still carry the newer decision for a
        // rail this device has not touched since, which is how a phone's hide
        // and a TV's move on different rails both land (6419 report). The same
        // rule keeps every rail only this device knows, so a pulled blob that
        // never mentioned the arranged BingeCat rail cannot delete its
        // placement. See `pullHomeOrder`.
        val local = com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
            .parseBlob(prefs.getString("home_order_json", null).orEmpty())
        val pull = com.kennyb1201.kbstream.data.kb.pullHomeOrder(
            local = local,
            remote = remoteOrder,
            localStamp = localStamp,
            remoteUpdated = remoteUpdated
        )
        // The pull decision (spec 2026-11-27): an adoption of the remote's
        // arrangement, a per-key merge, or an older blob that had nothing newer
        // to say. Recorded before the no-op return: a pull that changed nothing
        // is still a pull this device answered.
        HomeOrderSyncTrace.record(
            side = HomeOrderSyncTrace.PULL,
            updatedAt = remoteUpdated ?: 0L,
            localStamp = localStamp,
            decision = when (pull.outcome) {
                com.kennyb1201.kbstream.data.kb.HomeOrderPullOutcome.ADOPTED ->
                    HomeOrderSyncTrace.ADOPTED
                com.kennyb1201.kbstream.data.kb.HomeOrderPullOutcome.MERGED ->
                    HomeOrderSyncTrace.MERGED
                com.kennyb1201.kbstream.data.kb.HomeOrderPullOutcome.REJECTED_STALE ->
                    HomeOrderSyncTrace.REJECTED_STALE
            },
            profileId = profileId
        )
        if (!pull.changed) return
        // `pull.stamp` is maxOf(local, remote), never `now`: a merge is not an
        // edit this device made. Publishing a fresh stamp here would let the
        // adoption win a race it never entered and republish the merged copy
        // over a sibling's real edit - the `remapAddonKeys` lesson. Equal
        // stamps still converge, because the same remote re-merges
        // idempotently.
        prefs.edit()
            .putString(
                "home_order_json",
                com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs.encodeBlob(pull.order)
            )
            .putLong("home_order_synced_at", pull.stamp)
            .apply()
    }

    /**
     * Browse chips apply: the store's raw blob replaced wholesale, guarded by
     * the local edit stamp so an older sibling-device copy cannot revert a
     * chip the user just added (the same rule the home order follows).
     */
    private fun applyBrowseShortcuts(context: Context, payload: JsonObject, profileId: String?) {
        val blob =
            (payload["shortcuts_json"] as? kotlinx.serialization.json.JsonPrimitive)
                ?.content
                ?: return
        // A blank blob is "no chips mirrored here", not "remove them from
        // every device": adopting it would erase the account's rails.
        if (blob.isBlank()) return

        val prefs =
            profilePrefs(
                context,
                com.kennyb1201.kbstream.data.kb.BrowseHomeShortcuts.SYNC_STORE,
                profileId
            )
        val blobKey =
            com.kennyb1201.kbstream.data.kb.BrowseHomeShortcuts.SYNC_BLOB_KEY
        val syncedAtKey =
            com.kennyb1201.kbstream.data.kb.BrowseHomeShortcuts.SYNCED_AT_KEY

        val remoteUpdated = payloadUpdatedAt(payload)
        if (!HomeListBlobRules.shouldApply(remoteUpdated, prefs.getLong(syncedAtKey, 0L))) {
            return
        }

        if (blob == prefs.getString(blobKey, null).orEmpty()) return

        prefs.edit()
            .putString(blobKey, blob)
            .putLong(syncedAtKey, remoteUpdated ?: System.currentTimeMillis())
            .apply()
    }

    /**
     * Built-catalog apply: the store's raw blob replaced wholesale, guarded by
     * the local edit stamp so an older sibling-device copy cannot revert a
     * catalog the user just built (the same rule the chips follow).
     */
    private fun applyCustomCatalogs(context: Context, payload: JsonObject, profileId: String?) {
        val blob =
            (payload["catalogs_json"] as? kotlinx.serialization.json.JsonPrimitive)
                ?.content
                ?: return
        // A blank blob is "none built here", not "delete them everywhere":
        // adopting it would erase hand-composed rule sets from every device.
        if (blob.isBlank()) return

        val prefs =
            profilePrefs(
                context,
                com.kennyb1201.kbstream.data.catalogs.CustomCatalogStore.SYNC_STORE,
                profileId
            )
        val blobKey =
            com.kennyb1201.kbstream.data.catalogs.CustomCatalogStore.SYNC_BLOB_KEY
        val syncedAtKey =
            com.kennyb1201.kbstream.data.catalogs.CustomCatalogStore.SYNCED_AT_KEY

        val remoteUpdated = payloadUpdatedAt(payload)
        if (!HomeListBlobRules.shouldApply(remoteUpdated, prefs.getLong(syncedAtKey, 0L))) {
            return
        }

        if (blob == prefs.getString(blobKey, null).orEmpty()) return

        prefs.edit()
            .putString(blobKey, blob)
            .putLong(syncedAtKey, remoteUpdated ?: System.currentTimeMillis())
            .apply()
    }

    /**
     * Collections apply: full replace with the remote URL list, but only when
     * the remote write is newer than this device's last local edit or adoption
     * (see [KBProfilePrefs]) — an imported collection must survive a sibling's
     * older blob, and the device re-pushes its own list on its next import.
     */
    private fun applyCollections(context: Context, payload: JsonObject, profileId: String?) {
        val arr = payload["profile_urls"] as? kotlinx.serialization.json.JsonArray ?: return
        val urls = arr.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
        val prefs = profilePrefs(context, "kbstream_kb_collections", profileId)

        val remoteUpdated = payloadUpdatedAt(payload)
        if (!HomeListBlobRules.shouldApply(remoteUpdated, prefs.getLong("collections_synced_at", 0L))) {
            return
        }

        val joined = urls.joinToString("\n")
        if (joined == prefs.getString("profile_urls", null).orEmpty()) return

        prefs.edit()
            .putString("profile_urls", joined)
            .putLong("collections_synced_at", remoteUpdated ?: System.currentTimeMillis())
            .apply()
    }

    private fun applyDisplayPrefs(
        context: Context,
        payload: JsonObject,
        profileId: String?,
        live: Boolean
    ) {
        val prefs = profilePrefs(context, DISPLAY_PREFS_STORE, profileId)
        val remoteUpdated = payloadUpdatedAt(payload)
        val remoteTimestamps =
            (payload[DisplayPrefsRules.TIMESTAMPS_FIELD] as? JsonObject)
                ?.mapNotNull { (key, value) ->
                    ((value as? kotlinx.serialization.json.JsonPrimitive)
                        ?.content?.toLongOrNull())?.let { key to it }
                }
                ?.toMap()
                .orEmpty()

        // Blobs from builds that predate per-key timestamps carry no map: they
        // keep the old whole-blob rule (an older blob must not revert a newer
        // local edit). Per-key blobs are merged key by key below instead.
        if (remoteTimestamps.isEmpty() && remoteUpdated != null &&
            remoteUpdated < prefs.getLong(DISPLAY_SYNCED_AT_KEY, 0L)
        ) {
            return
        }

        val localTimestamps =
            readDisplayTimestamps(prefs)
        val fallbackTs =
            remoteUpdated ?: System.currentTimeMillis()
        val snapshot =
            readDisplaySnapshot(prefs).toMutableMap()
        // Keys this pull actually ADOPTED: canonical value + the timestamp that
        // won, so both can be mirrored into the local bookkeeping below.
        val applied =
            mutableMapOf<String, String>()
        val appliedAt =
            mutableMapOf<String, Long>()
        val editor =
            prefs.edit()

        // Atomic accent pair (Batch C2): accept ONLY stamped accent keys (an
        // unstamped legacy/whole-blob accent never wins), apply index + custom
        // together (a missing custom colour resolves to 0, the unset sentinel),
        // and stamp BOTH local bookkeeping keys with the pair's one stamp.
        // The generic loop below skips these two keys so they can never be
        // applied half-way.
        val accentIndexContent =
            (payload["accent_index"] as? kotlinx.serialization.json.JsonPrimitive)?.content
        val accentCustomContent =
            (payload["custom_accent_color"] as? kotlinx.serialization.json.JsonPrimitive)?.content
        val accentPairStamp =
            listOfNotNull(
                remoteTimestamps["accent_index"],
                remoteTimestamps["custom_accent_color"]
            ).maxOrNull()
        if (accentPairStamp != null && accentIndexContent != null) {
            val localAccentStamp =
                maxOf(
                    localTimestamps["accent_index"] ?: 0L,
                    localTimestamps["custom_accent_color"] ?: 0L
                )
            if (DisplayPrefsRules.remoteWins(accentPairStamp, localAccentStamp)) {
                val appliedIndex = accentIndexContent.toLongOrNull()?.toInt()
                if (appliedIndex != null) {
                    val appliedCustom = accentCustomContent?.toLongOrNull()?.toInt() ?: 0
                    editor.putInt("accent_index", appliedIndex)
                    editor.putInt("custom_accent_color", appliedCustom)
                    snapshot["accent_index"] = appliedIndex.toString()
                    snapshot["custom_accent_color"] = appliedCustom.toString()
                    applied["accent_index"] = appliedIndex.toString()
                    applied["custom_accent_color"] = appliedCustom.toString()
                    appliedAt["accent_index"] = accentPairStamp
                    appliedAt["custom_accent_color"] = accentPairStamp
                }
            }
        }

        payload.forEach { (key, value) ->
            if (key == DisplayPrefsRules.UPDATED_AT_FIELD ||
                key == DisplayPrefsRules.TIMESTAMPS_FIELD
            ) {
                return@forEach
            }
            if (key == "accent_index" || key == "custom_accent_color") {
                // Handled as one atomic pair above.
                return@forEach
            }
            // Only keys we still SYNC may be adopted. A blob pushed by a build
            // that predates the secure-store move can still carry an API key;
            // without this filter the pull wrote it back into plaintext display
            // prefs (SI-P2-2). The builder only ever pushes SYNCED_PREF_KEYS,
            // so a key outside the set is exactly the stale-blob case.
            if (key !in PrefsPayloadBuilder.SYNCED_PREF_KEYS) return@forEach
            val primitive = value as? kotlinx.serialization.json.JsonPrimitive ?: return@forEach
            val content = primitive.content

            // Merge per key. A per-key blob carries a stamp only for the keys
            // its device actually edited, so a key with NO stamp is one the
            // pusher has no opinion on and is left alone. The old
            // `?: fallbackTs` read every unstamped key as edited at push time,
            // which is what let a fresh profile's defaults win on each sibling;
            // a legacy whole-blob (no timestamps map at all) still falls back to
            // its own updatedAt.
            val isOrderChoices = key == "episode_order_choices"
            val editsAt =
                if (isOrderChoices) {
                    // The per-show timestamps inside the payload are authoritative;
                    // the whole-key stamp is only bookkeeping, so a missing one
                    // must not drop the whole key.
                    remoteTimestamps[key] ?: fallbackTs
                } else if (remoteTimestamps.isNotEmpty()) {
                    remoteTimestamps[key]
                } else {
                    fallbackTs
                }
            if (editsAt == null) return@forEach
            val isTitlePrefs = key == "player_title_prefs"
            if (isOrderChoices) {
                // Per-show LWW inside the payload (F4): the whole-key timestamp
                // must not let one show's newer edit hide another show's choice.
                com.kennyb1201.kbstream.data.tvdb.TvdbOrderStore
                    .mergeSyncedChoices(context, profileId, content)
            }
            if (isTitlePrefs) {
                // Per-show LWW merge: each title's own entry timestamp decides,
                // so a sibling's OFF/offset reaches this device without erasing
                // other shows' memory (Batch I5, D5 canonical keys).
                val merged = com.kennyb1201.kbstream.data.player.PlayerTitlePrefs
                    .mergeSyncedJson(prefs.getString(key, null), content)
                editor.putString(key, merged)
                val localBook = readDisplaySnapshot(prefs).toMutableMap()
                localBook[key] = merged
                snapshot[key] = merged
                applied[key] = merged
                appliedAt[key] = editsAt
                // Keep the legacy profile file in step for old local readers.
                runCatching {
                    val legacy = prefs.edit().putString(key, merged)
                    legacy.apply()
                }
                return@forEach
            }
            if (!isOrderChoices &&
                !DisplayPrefsRules.remoteWins(editsAt, localTimestamps[key] ?: 0L)
            ) {
                return@forEach
            }

            // The six TV-scoped keys need one thing every other key does not
            // (spec 2026-11-12): only a TV adopts them. A phone must come out of
            // a TV's sync with its own layout and billboard exactly as they
            // were, and the gate is on the RECEIVING device, since the payload
            // carries no device class. Everything else about them is the
            // ordinary per-profile write below (spec 2026-11-15): the value
            // lands in the file of the profile this blob is for, so profile 1's
            // Modern reaches profile 1 and nobody else's Home changes.
            if (key in PrefsPayloadBuilder.TV_SCOPED_SYNC_KEYS &&
                !com.kennyb1201.kbstream.FormFactor.isTv
            ) {
                return@forEach
            }
            if (key in PrefsPayloadBuilder.PHONE_SCOPED_SYNC_KEYS &&
                com.kennyb1201.kbstream.FormFactor.isTv
            ) {
                return@forEach
            }

            var storedContent: String? = null
            val appliedIt =
                when {
                    primitive.isString -> {
                        val toStore = if (key == "kb_folder_grid_pins") {
                            com.kennyb1201.kbstream.data.settings.AppPreferences
                                .mergeKbFolderGridPinMaps(
                                    prefs.getString(key, null),
                                    content
                                )
                        } else {
                            content
                        }
                        storedContent = toStore
                        editor.putString(key, toStore)
                        true
                    }
                    content == "true" || content == "false" -> {
                        editor.putBoolean(key, content == "true")
                        true
                    }
                    else -> content.toLongOrNull()?.let {
                        // The Home arrangement bundle's trailer mode is the one
                        // Int in it (BillboardTrailerMode.storageValue); read
                        // back as a Long it would throw on the next read.
                        if (key == "home_billboard_trailer_mode") {
                            editor.putInt(key, it.toInt())
                        } else if (key == "sports_hub_place_day") {
                            // Sports Hub day is read as an Int; storing it as a Long
                            // crashes getSportsPlaceDay on open.
                            editor.putInt(key, it.toInt())
                        } else {
                            editor.putLong(key, it)
                        }
                        true
                    } ?: false
                }
            if (appliedIt) {
                val effective = storedContent ?: content
                applied[key] = effective
                appliedAt[key] = editsAt
                snapshot[key] = effective
            }
        }

        // Adopting a remote value must not look like a fresh local edit on the
        // NEXT build: mirror both the value and its timestamp.
        appliedAt.forEach { (key, ts) ->
            editor.putLong(DISPLAY_TS_PREFIX + key, ts)
        }
        editor.putString(
            DISPLAY_SNAPSHOT_KEY,
            buildJsonObject {
                snapshot.forEach { (key, value) -> put(key, value) }
            }.toString()
        )
        editor.putLong(DISPLAY_SYNCED_AT_KEY, remoteUpdated ?: System.currentTimeMillis())
        editor.apply()

        // The AMOLED / pure-black toggles back onto live theme state, not just
        // the prefs file - a remote blob applied here must mirror into it so a
        // synced device repaints immediately (setContent only seeds it at
        // launch). Re-reading through the theme's own mirror keeps the data
        // layer out of the UI state entirely: whichever values were actually
        // adopted above are now in prefs, and the rest read back unchanged.
        // Only for the profile on screen: the mirror is the LIVE theme of this
        // device, and re-reading it for a sibling profile's file would just
        // overwrite it with the active profile's own values.
        if (live) com.kennyb1201.kbstream.ui.theme.refreshThemeMirrors(context)
    }

    private suspend fun applyAddons(context: Context, payload: JsonObject, profileId: String?) {
        val addonsJson = (payload["installed_addons_json"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return
        if (addonsJson.isBlank()) return

        // The published configuration edit time is what decides whether this
        // blob may replace a newer local configuration (see
        // [AddonsConfigRules]). A blob from a build that predates the field
        // reads as edit time 0 — deliberately NOT its push time: an old
        // build stamped updatedAt at push time, so trusting it would let an
        // untouched old device's default order overwrite a configured one.
        // Edit time 0 can still be adopted by a device that has no local
        // configuration of its own.
        val remoteEditedAt =
            (payload[AddonsConfigRules.CONFIG_EDITED_AT_FIELD] as? kotlinx.serialization.json.JsonPrimitive)
                ?.content?.toLongOrNull()
                ?: 0L

        // Remember the cloud copy's edit stamp even when there is nothing to
        // adopt (identical content, or a local config that wins). This is what
        // lets the publish gate tell "already synced" from "never sent".
        com.kennyb1201.kbstream.data.addon.AddonManager.getInstance(context)
            .observeAddonsCloudEditedAt(remoteEditedAt, profileId)

        val prefs = profilePrefs(context, "kbstream_addons", profileId)
        val localAddons = prefs.getString("installed_addons_json", null).orEmpty()
        if (addonsJson == localAddons) return

        // Serialize with auto-update applies through the manager's mutex:
        // both paths replace/merge the full addon list, and unserialized
        // writers would clobber each other's updates.
        try {
            com.kennyb1201.kbstream.data.addon.AddonManager.getInstance(context)
                .applySyncedAddons(addonsJson, remoteEditedAt, profileId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w(TAG, "addon reload after sync failed: ${e.message}")
        }
    }

    private fun applySimklAuth(
        context: Context,
        payload: JsonObject,
        profileId: String?,
        live: Boolean
    ) {
        val token = (payload[SIMKL_ACCESS_TOKEN_KEY] as? kotlinx.serialization.json.JsonPrimitive)
            ?.content.orEmpty()
        val signedOut =
            (payload[SimklAuthRules.SIGNED_OUT_FIELD] as? kotlinx.serialization.json.JsonPrimitive)
                ?.content == "true"

        val prefs = simklAuthPrefs(context, profileId)

        // AUTH V2 (spec 2026-11-16, F3): a device holding its own V2 grant takes
        // nothing from this row. A sibling's legacy sign-out must not end a
        // session it never held, and a legacy token must not replace a V2 pair
        // (the refresh token is what makes the two different sessions).
        if (SimklAuthV2Rules.isV2Session(prefs.getString(SIMKL_REFRESH_TOKEN_KEY, null))) return

        // Blank token = the profile SIGNED OUT on some device. Honor it — but
        // only when the blob says so explicitly. Every device used to publish
        // this blob, so the blanks coming from devices that had never
        // connected Simkl erased a live session everywhere; a blank without
        // the tombstone is now ignored (see [SimklAuthRules]).
        if (token.isBlank()) {
            if (!SimklAuthRules.clearsSession(token, signedOut)) return
            if (!prefs.contains(SIMKL_ACCESS_TOKEN_KEY)) return
            prefs.edit().remove(SIMKL_ACCESS_TOKEN_KEY).apply()
            // The caches below are the ON-SCREEN profile's; a sibling
            // profile's sign-out must not clear them.
            if (live) resetSimklStateAfterTokenChange(context)
            return
        }

        if (prefs.getString(SIMKL_ACCESS_TOKEN_KEY, null) == token) {
            // Same account: just retire a lingering sign-out tombstone so it
            // cannot be republished over the live token on the next push.
            if (prefs.getBoolean(SimklAuthRules.SIGNED_OUT_FIELD, false)) {
                prefs.edit().putBoolean(SimklAuthRules.SIGNED_OUT_FIELD, false).apply()
            }
            return
        }

        prefs.edit()
            .putString(SIMKL_ACCESS_TOKEN_KEY, token)
            .putBoolean(SimklAuthRules.SIGNED_OUT_FIELD, false)
            .apply()
        if (live) resetSimklStateAfterTokenChange(context)
    }

    /**
     * The V2 LINK STATE a sibling published (spec 2026-11-16, F2).
     *
     * Three things it does not do, each of them a rule of the spec: it never
     * writes to the token store, it never overwrites or clears a live local
     * session (so [applySimklAuth]'s own V2 guard is not even consulted here),
     * and it never CLEARS the stored link state - a row that says "not linked"
     * is a device that had nothing to say, not an instruction.
     *
     * What it does is one write: the account's display name, in the device's own
     * preferences. That is what the screen reads to offer this device its own
     * one-time device flow.
     */
    private fun applySimklLink(context: Context, payload: JsonObject, profileId: String?) {
        val linked = (payload[com.kennyb1201.kbstream.data.simkl.SimklLinkRules.LINK_FIELD]
            as? kotlinx.serialization.json.JsonPrimitive)
            ?.content?.toBooleanStrictOrNull() == true
        val name = (payload[com.kennyb1201.kbstream.data.simkl.SimklLinkRules.NAME_FIELD]
            as? kotlinx.serialization.json.JsonPrimitive)
            ?.content
        val store = com.kennyb1201.kbstream.data.simkl.SimklLinkRules
            .linkNameToStore(linked, name) ?: return
        simklAuthPrefs(context, profileId)
            .edit()
            .putString(
                com.kennyb1201.kbstream.data.simkl.SimklLinkRules.PREFS_LINKED_NAME_FIELD,
                store
            )
            .apply()
    }

    /**
     * The Simkl session just changed (adopted a synced token, or dropped one)
     * so everything derived from the PREVIOUS account has to go: the
     * in-memory lists (keyed by profile, not by account) and the
     * watched-activity checkpoint, which otherwise tells the next poll that
     * nothing changed and serves the old account's Continue Watching. The
     * token itself needs no cache handling — SimklRepository reads it live —
     * but the ON-DISK Continue Watching blob does: it is keyed by profile
     * while its contents are per-account, so it is what the read after this
     * one falls straight back to.
     */
    private fun resetSimklStateAfterTokenChange(context: Context) {
        runCatching {
            val simkl = com.kennyb1201.kbstream.data.simkl.SimklRepository
            simkl.clearTransientCaches()
            val repository = simkl.getInstance(context)
            repository.forceClearWatchedActivitySync()
            // The feed itself, on disk. Memory above is not enough: the next
            // read answers from the 6h blob first, and the Upcoming rail is
            // built from that feed.
            repository.clearContinueWatchingDiskBlob()
        }.onFailure {
            android.util.Log.w(TAG, "simkl reset after synced token change failed: ${it.message}")
        }
    }

    /**
     * Adopts the account's Trakt session.
     *
     * Full replace, like the Simkl blob, but with two extra guards: a blank
     * only clears when it carries the sign-out tombstone (see
     * [TraktAuthRules.clearsSession]), and a stale remote session never
     * replaces a live local one (see [TraktAuthRules.shouldAdopt]). The whole
     * session is written because a refresh on the other device rotated the
     * single-use refresh token; adopting only the access token would leave this
     * device unable to refresh once it expires.
     */
    private fun applyTraktAuth(
        context: Context,
        payload: JsonObject,
        profileId: String?,
        live: Boolean
    ) {
        fun text(key: String): String =
            (payload[key] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()

        val access = text(TraktTokenStore.KEY_ACCESS_TOKEN)
        val refresh = text(TraktTokenStore.KEY_REFRESH_TOKEN)
        val expiresAt = text(TraktTokenStore.KEY_EXPIRES_AT).toLongOrNull() ?: 0L
        val slug = text(TraktTokenStore.KEY_ACCOUNT_SLUG).takeIf { it.isNotBlank() }
        val signedOut = text(TraktAuthRules.SIGNED_OUT_FIELD) == "true"

        val store = traktAuthStore(context, profileId)
        val local = store.read()

        if (access.isBlank()) {
            if (!TraktAuthRules.clearsSession(access, signedOut)) return
            if (local == null && !store.isSignedOut()) return
            store.markSignedOut()
            if (live) resetTraktStateAfterSessionChange(context)
            return
        }

        val incomingGeneration =
            text(TraktTokenStore.KEY_GENERATION).toLongOrNull() ?: 0L
        val adopt = TraktAuthRules.shouldAdopt(
            incomingAccess = access,
            incomingExpiresAt = expiresAt,
            incomingAccountSlug = slug,
            localAccess = local?.accessToken,
            localExpiresAt = local?.expiresAtEpochMillis ?: 0L,
            localAccountSlug = store.accountSlug(),
            nowMs = System.currentTimeMillis(),
            incomingGeneration = incomingGeneration,
            localGeneration = local?.generation ?: 0L
        )
        if (!adopt) return
        store.recordAccountGeneration(incomingGeneration)

        val nextRefresh = refresh.takeIf { it.isNotBlank() } ?: local?.refreshToken
        val unchanged = local?.accessToken == access &&
            local.refreshToken == nextRefresh &&
            local.expiresAtEpochMillis == expiresAt &&
            local.generation == incomingGeneration &&
            store.accountSlug() == slug
        if (unchanged) {
            // Same session: retire a lingering disconnect or refusal marker so
            // it cannot be republished over the live token on the next push.
            store.clearSignedOutMarker()
            store.setNeedsReconnect(false)
            return
        }

        // A1 (spec 2026-12-29): the adopted pair keeps the SENDER's generation,
        // never a max() floor. Flooring masked a stale same-generation echo and
        // made this copy look newer than the pair it actually holds.
        store.save(
            TraktToken(
                accessToken = access,
                refreshToken = nextRefresh,
                expiresAtEpochMillis = expiresAt,
                generation = incomingGeneration
            )
        )
        store.setAccountSlug(slug)
        if (live) resetTraktStateAfterSessionChange(context)
    }

    /**
     * One pulled BingeCat session.
     *
     * Three shapes, the same three Trakt has: a tombstoned blank signs this
     * device out, a live session is adopted when it may replace the local one
     * ([BingeCatAuthRules.shouldAdopt]), and an unchanged session only retires
     * a stale marker. What runs after an adoption is smaller than Trakt's
     * reset, because BingeCat keeps no derived watch state of its own: only the
     * repository's cached snapshot and the mapping - and the mapping's own row
     * carries it now, so a session adopted here leaves this profile's choice of
     * BingeCat profile exactly as it was (see [BingeCatProfileMapRules]).
     */
    private fun applyBingeCatAuth(
        context: Context,
        payload: JsonObject,
        profileId: String?,
        live: Boolean
    ) {
        fun text(key: String): String =
            (payload[key] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()

        val access = text(BingeCatTokenStore.KEY_ACCESS_TOKEN)
        val refresh = text(BingeCatTokenStore.KEY_REFRESH_TOKEN)
        val expiresAt = text(BingeCatTokenStore.KEY_EXPIRES_AT).toLongOrNull() ?: 0L
        val scope = text(BingeCatTokenStore.KEY_SCOPE)
        // A row written before the counter existed is generation 0, which is
        // also what this device's own old pair reads as - so two old rows fall
        // back to the liveness test, exactly as they did before.
        val generation = text(BingeCatTokenStore.KEY_GENERATION).toLongOrNull() ?: 0L
        val signedOut = text(BingeCatAuthRules.SIGNED_OUT_FIELD) == "true"

        val store = bingecatAuthStore(context, profileId)
        val local = store.read()

        if (access.isBlank()) {
            if (!BingeCatAuthRules.clearsSession(access, signedOut)) return
            // Nothing to sign out of: a profile that never connected must not
            // record a tombstone it would then republish forever.
            if (local == null) return
            runCatching { store.markSignedOut() }
            if (live) resetBingeCatStateAfterSessionChange(context)
            return
        }

        val adopt = BingeCatAuthRules.shouldAdopt(
            incomingAccess = access,
            incomingExpiresAt = expiresAt,
            incomingGeneration = generation,
            localAccess = local?.accessToken,
            localGeneration = local?.generation ?: 0L,
            nowMs = System.currentTimeMillis()
        )
        if (!adopt) return

        // A rotated pair and a stale echo can share an access token, so which
        // refresh token to keep is a decision, not a coalesce: see
        // [BingeCatAuthRules.adoptedRefreshToken] for why taking the stale one
        // would strand this device with `no-token` forever.
        val nextRefresh = BingeCatAuthRules.adoptedRefreshToken(
            incomingAccess = access,
            incomingRefresh = refresh,
            incomingExpiresAt = expiresAt,
            localAccess = local?.accessToken,
            localRefresh = local?.refreshToken,
            localExpiresAt = local?.expiresAtEpochMillis ?: 0L,
            incomingGeneration = generation,
            localGeneration = local?.generation ?: 0L
        )
        val nextScope = scope.takeIf { it.isNotBlank() } ?: local?.scope
        // A1 (spec 2026-12-29): the adopted pair keeps the SENDER's generation,
        // never a max() floor. Flooring masked a stale same-generation echo and
        // made this copy look newer than the pair it actually holds.
        val nextGeneration = generation
        val unchanged = local?.accessToken == access &&
            local.refreshToken == nextRefresh &&
            local.expiresAtEpochMillis == expiresAt &&
            local.scope == nextScope &&
            local.generation == nextGeneration
        if (unchanged) {
            // Same session: just retire a lingering disconnect marker so it
            // cannot be republished over the live token on the next push.
            store.clearSignedOutMarker()
            return
        }

        // Read BEFORE the save, which retires it: this is the state the paste
        // reports on, and it is what makes the healing visible below.
        val wasRefused = store.needsReconnect()
        val saved = runCatching {
            store.save(
                BingeCatToken(
                    accessToken = access,
                    refreshToken = nextRefresh,
                    expiresAtEpochMillis = expiresAt,
                    scope = nextScope,
                    generation = nextGeneration
                )
            )
        }.isSuccess
        if (saved && wasRefused) {
            // The rotation race heals HERE (spec 2026-11-27): a sibling's newer
            // pair replaced the one this device had flagged, with no QR and no
            // further call. Naming it means the next paste shows a recovered
            // session instead of reading like a device that never had a fault -
            // which is the same string the in-place retry records
            // ([BingeCatRefreshRecovery.RECOVERED]).
            BingeCatTrace.recordError(BingeCatRefreshRecovery.RECOVERED)
        }
        if (live) resetBingeCatStateAfterSessionChange(context)
    }

    /**
     * One pulled Kitsu session (spec 2026-11-13, F2).
     *
     * Three shapes, the same three Trakt has: a tombstoned blank signs this
     * profile out, a live session is adopted when it may replace the local one
     * ([KitsuAuthRules.shouldAdopt]), and an unchanged session only retires a
     * stale marker. The full pair is written because a refresh on the other
     * device rotated it; adopting the access token alone would strand this
     * device at its next expiry.
     */
    private fun applyKitsuAuth(
        context: Context,
        payload: JsonObject,
        profileId: String?,
        live: Boolean
    ) {
        fun text(key: String): String =
            (payload[key] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()

        val access = text(KitsuTokenStore.KEY_ACCESS_TOKEN)
        val refresh = text(KitsuTokenStore.KEY_REFRESH_TOKEN)
        val expiresAt = text(KitsuTokenStore.KEY_EXPIRES_AT).toLongOrNull() ?: 0L
        val viewerId = text(KitsuTokenStore.KEY_VIEWER_ID).takeIf { it.isNotBlank() }
        val viewerName = text(KitsuTokenStore.KEY_VIEWER_NAME).takeIf { it.isNotBlank() }
        val incomingGeneration =
            text(KitsuTokenStore.KEY_GENERATION).toLongOrNull() ?: 0L
        val signedOut = text(KitsuAuthRules.SIGNED_OUT_FIELD) == "true"

        val store = kitsuAuthStore(context, profileId)
        val local = store.read()

        if (access.isBlank()) {
            if (!KitsuAuthRules.clearsSession(access, signedOut)) return
            // Nothing to sign out of: a profile that never connected must not
            // record a tombstone it would then republish forever.
            if (local == null && !store.signedOut()) return
            store.markSignedOut()
            AuthSyncTrace.record(PrefsPayloadBuilder.KEY_KITSU_AUTH, profileId, AuthSyncTrace.TOMBSTONED)
            if (live) resetKitsuStateAfterSessionChange()
            return
        }

        val adopt = KitsuAuthRules.shouldAdopt(
            incomingAccess = access,
            incomingExpiresAt = expiresAt,
            incomingAccountId = viewerId,
            localAccess = local?.accessToken,
            localExpiresAt = local?.expiresAtMs ?: 0L,
            localAccountId = local?.viewerId,
            nowMs = System.currentTimeMillis(),
            incomingGeneration = incomingGeneration,
            localGeneration = local?.generation ?: 0L
        )
        if (!adopt) {
            AuthSyncTrace.record(
                PrefsPayloadBuilder.KEY_KITSU_AUTH,
                profileId,
                AuthSyncTrace.REFUSED_STALE
            )
            return
        }

        val nextRefresh = KitsuAuthRules.adoptedRefreshToken(
            incomingAccess = access,
            incomingRefresh = refresh,
            incomingExpiresAt = expiresAt,
            localAccess = local?.accessToken,
            localRefresh = local?.refreshToken,
            localExpiresAt = local?.expiresAtMs ?: 0L
        )
        store.recordAccountGeneration(incomingGeneration)
        val nextViewerId = viewerId ?: local?.viewerId
        val nextViewerName = viewerName ?: local?.viewerName
        val unchanged = local?.accessToken == access &&
            local.refreshToken == nextRefresh &&
            local.expiresAtMs == expiresAt &&
            local.viewerId == nextViewerId &&
            local.viewerName == nextViewerName &&
            local.generation == incomingGeneration
        if (unchanged) {
            // Same session: just retire a lingering disconnect marker so it
            // cannot be republished over the live token on the next push.
            store.clearSignedOutMarker()
            store.setNeedsReconnect(false)
            return
        }

        store.save(
            KitsuToken(
                accessToken = access,
                refreshToken = nextRefresh,
                expiresAtMs = expiresAt,
                viewerId = nextViewerId,
                viewerName = nextViewerName,
                // A1: the adopted pair keeps the sender's generation.
                generation = incomingGeneration
            )
        )
        AuthSyncTrace.record(PrefsPayloadBuilder.KEY_KITSU_AUTH, profileId, AuthSyncTrace.ADOPTED)
        if (live) resetKitsuStateAfterSessionChange()
    }

    /**
     * One pulled MAL session, on the Kitsu shape ([applyKitsuAuth]).
     *
     * No reset hook follows an adoption, and the absence is the answer rather
     * than an omission: MAL's write path addresses `my_list_status` by TITLE, so
     * it keeps no `animeId -> entry id` map that could belong to the previous
     * account (unlike the Kitsu and AniList libraries). Nothing derived is
     * cached for a session change to invalidate - state `none`.
     */
    private fun applyMalAuth(
        context: Context,
        payload: JsonObject,
        profileId: String?,
        live: Boolean
    ) {
        fun text(key: String): String =
            (payload[key] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()

        val access = text(MalTokenStore.KEY_ACCESS_TOKEN)
        val refresh = text(MalTokenStore.KEY_REFRESH_TOKEN)
        val expiresAt = text(MalTokenStore.KEY_EXPIRES_AT).toLongOrNull() ?: 0L
        val incomingGeneration =
            text(MalTokenStore.KEY_GENERATION).toLongOrNull() ?: 0L
        val signedOut = text(MalAuthRules.SIGNED_OUT_FIELD) == "true"

        val store = malAuthStore(context, profileId)
        val local = store.read()

        if (access.isBlank()) {
            if (!MalAuthRules.clearsSession(access, signedOut)) return
            if (local == null && !store.isSignedOut()) return
            store.markSignedOut()
            AuthSyncTrace.record(PrefsPayloadBuilder.KEY_MAL_AUTH, profileId, AuthSyncTrace.TOMBSTONED)
            return
        }

        val adopt = MalAuthRules.shouldAdopt(
            incomingAccess = access,
            incomingExpiresAt = expiresAt,
            localAccess = local?.accessToken,
            localExpiresAt = local?.expiresAtMs ?: 0L,
            nowMs = System.currentTimeMillis(),
            incomingGeneration = incomingGeneration,
            localGeneration = local?.generation ?: 0L
        )
        if (!adopt) {
            AuthSyncTrace.record(
                PrefsPayloadBuilder.KEY_MAL_AUTH,
                profileId,
                AuthSyncTrace.REFUSED_STALE
            )
            return
        }

        store.recordAccountGeneration(incomingGeneration)
        val nextRefresh = MalAuthRules.adoptedRefreshToken(
            incomingAccess = access,
            incomingRefresh = refresh,
            incomingExpiresAt = expiresAt,
            localAccess = local?.accessToken,
            localRefresh = local?.refreshToken,
            localExpiresAt = local?.expiresAtMs ?: 0L
        )
        val unchanged = local?.accessToken == access &&
            local.refreshToken == nextRefresh &&
            local.expiresAtMs == expiresAt &&
            local.generation == incomingGeneration
        if (unchanged) {
            store.clearSignedOutMarker()
            store.setNeedsReconnect(false)
            return
        }

        // A different session on this profile may be a different MAL account, so
        // the cached display name must not answer for it: the Settings row's
        // "connected as" is re-read from /users/@me under the adopted token.
        if (local?.accessToken != access) store.clearViewerName()

        store.save(
            MalToken(
                accessToken = access,
                refreshToken = nextRefresh,
                expiresAtMs = expiresAt,
                // A1: the adopted pair keeps the sender's generation.
                generation = incomingGeneration
            )
        )
        AuthSyncTrace.record(PrefsPayloadBuilder.KEY_MAL_AUTH, profileId, AuthSyncTrace.ADOPTED)
    }

    /**
     * One pulled AniList session, on the Kitsu shape (see [applyKitsuAuth]).
     *
     * There is no refresh half to preserve: AniList issues no refresh token, so
     * the blob is the token, its deadline and the identity. An expired incoming
     * token with nothing local is refused before it lands (see
     * [AniListAuthRules.shouldAdopt]) - a session that reports "connected" while
     * every call fails is worse than no session.
     */
    private fun applyAnilistAuth(
        context: Context,
        payload: JsonObject,
        profileId: String?,
        live: Boolean
    ) {
        fun text(key: String): String =
            (payload[key] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()

        val access = text(AniListTokenStore.KEY_ACCESS_TOKEN)
        val expiresAt = text(AniListTokenStore.KEY_EXPIRES_AT).toLongOrNull() ?: 0L
        val viewerId = text(AniListTokenStore.KEY_VIEWER_ID).toIntOrNull()?.takeIf { it > 0 }
        val viewerName = text(AniListTokenStore.KEY_VIEWER_NAME).takeIf { it.isNotBlank() }
        val signedOut = text(AniListAuthRules.SIGNED_OUT_FIELD) == "true"

        val store = anilistAuthStore(context, profileId)
        val local = store.read()

        if (access.isBlank()) {
            if (!AniListAuthRules.clearsSession(access, signedOut)) return
            if (local == null && !store.signedOut()) return
            store.markSignedOut()
            AuthSyncTrace.record(
                PrefsPayloadBuilder.KEY_ANILIST_AUTH,
                profileId,
                AuthSyncTrace.TOMBSTONED
            )
            if (live) resetAniListStateAfterSessionChange()
            return
        }

        val adopt = AniListAuthRules.shouldAdopt(
            incomingAccess = access,
            incomingExpiresAt = expiresAt,
            incomingAccountId = viewerId?.toString(),
            localAccess = local?.accessToken,
            localExpiresAt = local?.expiresAtMs ?: 0L,
            localAccountId = local?.viewerId?.toString(),
            nowMs = System.currentTimeMillis()
        )
        if (!adopt) {
            AuthSyncTrace.record(
                PrefsPayloadBuilder.KEY_ANILIST_AUTH,
                profileId,
                AuthSyncTrace.REFUSED_STALE
            )
            return
        }

        val nextViewerId = viewerId ?: local?.viewerId
        val nextViewerName = viewerName ?: local?.viewerName
        val unchanged = local?.accessToken == access &&
            local.expiresAtMs == expiresAt &&
            local.viewerId == nextViewerId &&
            local.viewerName == nextViewerName
        if (unchanged) {
            store.clearSignedOutMarker()
            return
        }

        store.save(
            AniListToken(
                accessToken = access,
                expiresAtMs = expiresAt,
                viewerId = nextViewerId,
                viewerName = nextViewerName
            )
        )
        AuthSyncTrace.record(
            PrefsPayloadBuilder.KEY_ANILIST_AUTH,
            profileId,
            AuthSyncTrace.ADOPTED
        )
        if (live) resetAniListStateAfterSessionChange()
    }

    /**
     * One pulled BingeCat mapping: which BingeCat profile this KBStream profile
     * reads, from the account (see [BingeCatProfileMapRules]).
     *
     * Three shapes, like the session's: a tombstoned blank unmaps this device, a
     * live mapping is adopted when it may replace the local one, and an identical
     * mapping is a no-op. The local store stays the store of record on the device
     * - this writes the same id and name `BingeCatProfileMap.set` would - and the
     * stamp it records is the pulled one, so the adopted choice is never
     * re-published as newer than it is.
     *
     * We never publish a pulled id here: applying is a receive, and a device that
     * merely received must not answer.
     */
    private fun applyBingeCatProfileMap(
        context: Context,
        payload: JsonObject,
        profileId: String?,
        live: Boolean
    ) {
        fun text(key: String): String =
            (payload[key] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()

        val incomingId = text(BingeCatProfileMapRules.PROFILE_ID_FIELD)
            .toLongOrNull()
            ?.takeIf { it > 0L }
        val incomingName = text(BingeCatProfileMapRules.PROFILE_NAME_FIELD)
        val cleared = text(BingeCatProfileMapRules.CLEARED_FIELD) == "true"
        val incomingUpdatedAt = payloadUpdatedAt(payload) ?: 0L

        // The mapping's own store for THIS row's profile (a realtime row can name
        // a sibling), addressed with the same name and keys the local class uses.
        val mapPrefs = profilePrefs(
            context,
            com.kennyb1201.kbstream.data.bingecat.BingeCatProfileMap.PREFS_NAME,
            profileId
        )
        val localId = mapPrefs
            .getLong(com.kennyb1201.kbstream.data.bingecat.BingeCatProfileMap.KEY_PROFILE_ID, 0L)
            .takeIf { it > 0L }
        val syncPrefs = bingecatMapSyncPrefs(context, profileId)
        val localWrittenAt = syncPrefs.getLong(BINGECAT_MAP_WRITTEN_AT, 0L)

        if (!BingeCatProfileMapRules.shouldApply(
                incomingProfileId = incomingId,
                incomingCleared = cleared,
                localProfileId = localId,
                incomingUpdatedAt = incomingUpdatedAt,
                localWrittenAt = localWrittenAt
            )
        ) {
            return
        }

        if (incomingId == null) {
            mapPrefs.edit()
                .remove(com.kennyb1201.kbstream.data.bingecat.BingeCatProfileMap.KEY_PROFILE_ID)
                .remove(com.kennyb1201.kbstream.data.bingecat.BingeCatProfileMap.KEY_PROFILE_NAME)
                .apply()
            syncPrefs.edit()
                .putLong(BINGECAT_MAP_WRITTEN_AT, incomingUpdatedAt)
                .putBoolean(BINGECAT_MAP_CLEARED, true)
                .apply()
        } else {
            mapPrefs.edit()
                .putLong(
                    com.kennyb1201.kbstream.data.bingecat.BingeCatProfileMap.KEY_PROFILE_ID,
                    incomingId
                )
                .putString(
                    com.kennyb1201.kbstream.data.bingecat.BingeCatProfileMap.KEY_PROFILE_NAME,
                    incomingName.takeIf { it.isNotBlank() }
                )
                .apply()
            syncPrefs.edit()
                .putLong(BINGECAT_MAP_WRITTEN_AT, incomingUpdatedAt)
                .putBoolean(BINGECAT_MAP_CLEARED, false)
                .apply()
        }
        if (live) resetBingeCatStateAfterMappingChange(context)
    }

    /**
     * The mapping just changed on the on-screen profile.
     *
     * Only the repository's cached snapshot goes: it was read for the PREVIOUS
     * BingeCat profile, and serving it after a mapping change would show another
     * profile's lists until the next read (the same trap the cache's own
     * `mappedId` guard closes).
     */
    private fun resetBingeCatStateAfterMappingChange(context: Context) {
        runCatching {
            com.kennyb1201.kbstream.data.bingecat.BingeCatRepository
                .getInstance(context)
                .onSyncedMappingChanged()
        }.onFailure {
            android.util.Log.w(TAG, "bingecat reset after synced mapping change failed: ${it.message}")
        }
    }

    /**
     * The BingeCat session just changed on the on-screen profile.
     *
     * The cached snapshot goes, because it was read with the previous session's
     * token; the mapping stays, because it is this profile's choice about which
     * BingeCat profile to read and the account behind it is the same one the
     * viewer just connected on the other device. Nothing in the local library,
     * watch history or resume rows is touched - the same line
     * [com.kennyb1201.kbstream.data.bingecat.BingeCatRepository.disconnect]
     * draws.
     */
    private fun resetBingeCatStateAfterSessionChange(context: Context) {
        runCatching {
            com.kennyb1201.kbstream.data.bingecat.BingeCatRepository
                .getInstance(context)
                .onSyncedSessionChanged()
        }.onFailure {
            android.util.Log.w(TAG, "bingecat reset after synced session change failed: ${it.message}")
        }
    }

    /**
     * The Kitsu session just changed on the on-screen profile (F5).
     *
     * The library's `animeId -> entry id` cache belongs to the PREVIOUS account,
     * so a leftover id would PATCH the other account's entry - or, after a
     * tombstone, write under a dead grant. Local history, resume rows and watched
     * markers are the viewer's and stay untouched.
     */
    private fun resetKitsuStateAfterSessionChange() {
        runCatching {
            com.kennyb1201.kbstream.data.kitsu.KitsuLibrary.onSyncedSessionChanged()
        }.onFailure {
            android.util.Log.w(TAG, "kitsu reset after synced session change failed: ${it.message}")
        }
    }

    /**
     * The AniList session just changed on the on-screen profile (F5).
     *
     * Same hazard as Kitsu's, with no re-create backstop: a cached
     * `mediaId -> list-entry id` from the previous account can make a
     * `DeleteMediaListEntry` delete the wrong account's entry outright.
     */
    private fun resetAniListStateAfterSessionChange() {
        runCatching {
            com.kennyb1201.kbstream.data.anime.AniListLibrary.onSyncedSessionChanged()
        }.onFailure {
            android.util.Log.w(TAG, "anilist reset after synced session change failed: ${it.message}")
        }
    }

    /**
     * The Trakt session just changed on the on-screen profile, so everything
     * derived from the PREVIOUS account goes: the repository's watched snapshot
     * and every watched set the shared repository cached. Local history, resume
     * rows and watched markers are the viewer's and stay untouched - the same
     * line [TraktRepository.revokeAndClear] draws.
     */
    private fun resetTraktStateAfterSessionChange(context: Context) {
        runCatching {
            com.kennyb1201.kbstream.data.trakt.TraktRepository.getInstance(context)
                .onSyncedSessionChanged()
            com.kennyb1201.kbstream.data.watched.WatchedStatusRepository.invalidateAllCaches()
        }.onFailure {
            android.util.Log.w(TAG, "trakt reset after synced session change failed: ${it.message}")
        }
    }

    /**
     * Adopts the account's service credentials, one key at a time.
     *
     * Per key and by edit stamp, so a viewer who pasted the TorBox key on one TV
     * and the MDBList key on the other keeps both, and so a deliberate clear
     * (a blank with a newer stamp) still propagates. Only the keys the account
     * copy carries are touched: a device's own key is never blanked by a blob
     * that simply has no entry for it.
     */
    private fun applyApiKeys(context: Context, payload: JsonObject, profileId: String?) {
        val stamps = payload[ApiKeySyncRules.TIMESTAMPS_FIELD] as? JsonObject ?: return
        val keys = payload[ApiKeySyncRules.KEYS_FIELD] as? JsonObject
        var adopted = false
        stamps.forEach { (name, stampValue) ->
            // Allowlist, the same rule the display applier has: a blob written by
            // a build that knows a key this one does not must not have it written
            // into this device's store.
            if (name !in com.kennyb1201.kbstream.data.settings.AppPreferences.SYNCED_API_KEYS) {
                return@forEach
            }
            val remoteEditedAt = (stampValue as? kotlinx.serialization.json.JsonPrimitive)
                ?.content?.toLongOrNull() ?: return@forEach
            val localEditedAt = com.kennyb1201.kbstream.data.settings.AppPreferences
                .apiKeyEditedAt(context, name, profileId)
            if (!ApiKeySyncRules.remoteKeyWins(remoteEditedAt, localEditedAt)) return@forEach
            val value = (keys?.get(name) as? kotlinx.serialization.json.JsonPrimitive)
                ?.content.orEmpty()
            // A blank in the account copy is not a clear (2026-12-12): writing it
            // here blanked a key this profile did hold and stamped the blank with
            // the remote time, so the good value could not be published back
            // either. Skip it and leave both the value and the stamp alone.
            if (!ApiKeySyncRules.valueTravels(value)) return@forEach
            com.kennyb1201.kbstream.data.settings.AppPreferences
                .adoptApiKeyFromSync(context, name, value, remoteEditedAt, profileId)
            adopted = true
        }
        if (adopted) {
            com.kennyb1201.kbstream.data.settings.AppPreferences.markApiKeysAdopted(
                context,
                payloadUpdatedAt(payload) ?: System.currentTimeMillis(),
                profileId,
                // The id of the key that sealed the row THIS device just opened.
                // Stored with the stamp so a later ring change re-opens the
                // publish gate on a device that holds keys but never edited one
                // (see AppPreferences.apiKeysAdoptedKeyId).
                com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing.keyId()
            )
        }
    }

    private fun decodeOrderedPayload(
        payload: JsonObject,
        key: String
    ): IptvOrderedSync.State? = when (val raw = payload[key]) {
        is JsonObject -> IptvOrderedSync.decode(raw.toString())
        is JsonPrimitive -> IptvOrderedSync.decode(raw.content)
        else -> null
    }

    private fun decodeOverridePayload(payload: JsonObject): IptvChannelOverrideSync.State? =
        when (val raw = payload[IptvChannelOverrideSync.STATE_KEY]) {
            is JsonObject -> IptvChannelOverrideSync.decode(raw.toString())
            is JsonPrimitive -> IptvChannelOverrideSync.decode(raw.content)
            else -> null
        }

    private fun mergeOrderedState(
        guidePrefs: SharedPreferences,
        stateKey: String,
        legacyKey: String,
        remote: IptvOrderedSync.State,
        legacyAsJson: Boolean,
        legacySetToRemove: String?
    ) {
        val local = when (stateKey) {
            IptvOrderedSync.FAVORITE_ORDER_STATE_KEY ->
                IptvOrderedSync.decode(guidePrefs.getString(stateKey, null))
                    ?: IptvOrderedSync.stateFromNewline(guidePrefs.getString(legacyKey, null))
            IptvOrderedSync.RECENT_ORDER_STATE_KEY ->
                IptvOrderedSync.decode(guidePrefs.getString(stateKey, null))
                    ?: IptvOrderedSync.stateFromNewline(guidePrefs.getString(legacyKey, null))
            else ->
                IptvOrderedSync.decode(guidePrefs.getString(stateKey, null))
                    ?: IptvOrderedSync.stateFromJsonArray(guidePrefs.getString(legacyKey, null))
        }
        val merged = IptvOrderedSync.merge(local, remote)
        val order = IptvOrderedSync.applyOrder(merged)
        val legacy = if (legacyAsJson) {
            IptvOrderedSync.encodeLegacyJson(order)
        } else {
            IptvOrderedSync.encodeLegacyNewline(order)
        }
        val encoded = IptvOrderedSync.encode(merged)
        val editor = guidePrefs.edit()
        var changed = false
        if (merged != local || guidePrefs.getString(stateKey, null) != encoded) {
            editor.putString(stateKey, encoded)
            changed = true
        }
        if (guidePrefs.getString(legacyKey, null) != legacy) {
            editor.putString(legacyKey, legacy)
            changed = true
        }
        if (legacySetToRemove != null && guidePrefs.contains(legacySetToRemove)) {
            editor.remove(legacySetToRemove)
            changed = true
        }
        if (changed) editor.apply()
    }

    private fun applyIptv(
        context: Context,
        payload: JsonObject,
        profileId: String?,
        live: Boolean
    ) {
        val prefs = profilePrefs(context, "iptv_prefs", profileId)
        val remoteUpdated = payloadUpdatedAt(payload)
        val guidePrefs = profilePrefs(context, "iptv_guide_preferences", profileId)
        // H2: merge each selection item independently before the whole-blob
        // config gate below. A config edit from one device must not discard a
        // sibling's concurrent favorite/hidden edit, and a local removal carries
        // a tombstone so an older remote list cannot bring the item back.
        IptvSelectionSync.SET_KEYS.forEach { key ->
            val remoteSet = (payload[key] as? kotlinx.serialization.json.JsonArray)
                ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                ?.toSet()
                ?: return@forEach
            val remoteTimes = (payload["${key}_times"]
                as? kotlinx.serialization.json.JsonObject)
                ?.mapNotNull { (item, value) ->
                    (value as? kotlinx.serialization.json.JsonPrimitive)
                        ?.content?.toLongOrNull()?.let { item to it }
                }
                ?.toMap()
                .orEmpty()
            val store = if (key == "hidden_channel_ids") prefs else guidePrefs
            val localSet = store.getStringSet(key, emptySet()).orEmpty().toSet()
            val localTimes = IptvSelectionSync.readTimes(store, key)
            val mergedSet = IptvSelectionSync.mergeSet(
                localSet,
                localTimes,
                remoteSet,
                remoteTimes,
                remoteUpdated ?: 0L
            )
            val mergedTimes = IptvSelectionSync.mergeTimes(localTimes, remoteTimes)
            if (mergedSet != localSet || mergedTimes != localTimes) {
                IptvSelectionSync.writeMerged(store, key, mergedSet, mergedTimes)
            }
        }
        // Batch D5: merge remote group order per group (newest wins, tombstones
        // survive) before the config gate, so a reorder on a sibling lands even
        // when the config itself is older. Never replace the whole local order.
        val remoteOrderState = when (val raw = payload[IptvGroupOrderSync.STATE_KEY]) {
            is kotlinx.serialization.json.JsonObject ->
                IptvGroupOrderSync.decode(raw.toString())
            is kotlinx.serialization.json.JsonPrimitive ->
                IptvGroupOrderSync.decode(raw.content)
            else -> null
        }
        if (remoteOrderState != null) {
            val localOrderState = IptvGroupOrderSync.readState(guidePrefs)
            val mergedOrderState = IptvGroupOrderSync.merge(localOrderState, remoteOrderState)
            val mergedLegacy = IptvGroupOrderSync.encodeLegacyOrder(
                IptvGroupOrderSync.applyOrder(mergedOrderState)
            )
            if (mergedOrderState != localOrderState ||
                mergedLegacy != guidePrefs.getString(IptvGroupOrderSync.LEGACY_ORDER_KEY, null)
            ) {
                guidePrefs.edit()
                    .putString(
                        IptvGroupOrderSync.STATE_KEY,
                        IptvGroupOrderSync.encode(mergedOrderState)
                    )
                    .putString(IptvGroupOrderSync.LEGACY_ORDER_KEY, mergedLegacy)
                    .apply()
            }
        }
        // Batch F: merge manual favorite order, recents order, channel override
        // fields and channel order per item (newest wins, tombstones survive)
        // before the config gate, so a reorder/rename lands even when the
        // config itself is older.
        decodeOrderedPayload(payload, IptvOrderedSync.FAVORITE_ORDER_STATE_KEY)?.let { remote ->
            mergeOrderedState(
                guidePrefs,
                IptvOrderedSync.FAVORITE_ORDER_STATE_KEY,
                IptvOrderedSync.FAVORITE_ORDER_LEGACY_KEY,
                remote,
                legacyAsJson = false,
                legacySetToRemove = null
            )
        }
        decodeOrderedPayload(payload, IptvOrderedSync.RECENT_ORDER_STATE_KEY)?.let { remote ->
            mergeOrderedState(
                guidePrefs,
                IptvOrderedSync.RECENT_ORDER_STATE_KEY,
                IptvOrderedSync.RECENT_ORDER_LEGACY_KEY,
                remote,
                legacyAsJson = false,
                legacySetToRemove = "recent_channels"
            )
        }
        decodeOrderedPayload(payload, IptvOrderedSync.CHANNEL_ORDER_STATE_KEY)?.let { remote ->
            mergeOrderedState(
                guidePrefs,
                IptvOrderedSync.CHANNEL_ORDER_STATE_KEY,
                IptvOrderedSync.CHANNEL_ORDER_LEGACY_KEY,
                remote,
                legacyAsJson = true,
                legacySetToRemove = null
            )
        }
        decodeOverridePayload(payload)?.let { remote ->
            val local = IptvChannelOverrideSync.decode(
                guidePrefs.getString(IptvChannelOverrideSync.STATE_KEY, null)
            ) ?: IptvChannelOverrideSync.State()
            val merged = IptvChannelOverrideSync.merge(local, remote)
            val fields = ChannelOverrides.encodeFields(IptvChannelOverrideSync.toMap(merged))
            val encoded = IptvChannelOverrideSync.encode(merged)
            if (merged != local ||
                guidePrefs.getString(ChannelOverrides.FIELDS_KEY, null) != fields ||
                guidePrefs.getString(IptvChannelOverrideSync.STATE_KEY, null) != encoded
            ) {
                guidePrefs.edit()
                    .putString(IptvChannelOverrideSync.STATE_KEY, encoded)
                    .putString(ChannelOverrides.FIELDS_KEY, fields)
                    .apply()
            }
        }
        // A remote config wins only when its edit is strictly NEWER than this
        // profile's own last edit here — not, as it used to be, when it beat
        // `iptv_synced_at`: that key was stamped even when the apply wrote
        // nothing, so an EMPTY blob from a device that had never configured
        // IPTV both changed nothing locally and blocked the real config from
        // ever landing on any device that pulled it (see [IptvConfigRules]).
        if (!IptvConfigRules.shouldApply(remoteUpdated, prefs.getLong(IPTV_EDITED_AT_KEY, 0L))) {
            return
        }

        // A3: read through the pure rule so absence (older payload) keeps the
        // local value while present-but-blank is a REMOVAL. Before this, a
        // blank scalar was skipped, so removing the main playlist / EPG URL /
        // name on one device never removed it on its siblings, and CLEAR only
        // propagated the extras half.
        val remote = IptvConfigRules.readConfig(payload)
        val beforePlaylistUrl = prefs.getString("playlist_url", "").orEmpty()
        val beforePlaylistName = prefs.getString("playlist_name", "").orEmpty()
        val beforeEpgUrl = prefs.getString("epg_url", "").orEmpty()
        val beforeExtraPlaylistUrl = prefs.getString("extra_playlist_urls", "").orEmpty()
        val beforeExtraEpgUrl = prefs.getString("extra_epg_urls", "").orEmpty()
        val nextPlaylistUrl = remote.playlistUrl ?: beforePlaylistUrl
        val nextPlaylistName = remote.playlistName ?: beforePlaylistName
        val nextEpgUrl = remote.epgUrl ?: beforeEpgUrl
        val nextExtraPlaylistUrl = remote.extraPlaylistUrls?.joinToString("\n")
            ?: beforeExtraPlaylistUrl
        val nextExtraEpgUrl = remote.extraEpgUrls?.joinToString("\n") ?: beforeExtraEpgUrl

        val editor = prefs.edit()
        if (remote.playlistUrl != null) editor.putString("playlist_url", nextPlaylistUrl)
        if (remote.playlistName != null) editor.putString("playlist_name", nextPlaylistName)
        if (remote.epgUrl != null) editor.putString("epg_url", nextEpgUrl)
        if (remote.extraPlaylistUrls != null) {
            editor.putString("extra_playlist_urls", nextExtraPlaylistUrl)
        }
        if (remote.extraEpgUrls != null) {
            editor.putString("extra_epg_urls", nextExtraEpgUrl)
        }
        val configChanged =
            nextPlaylistUrl != beforePlaylistUrl ||
                nextPlaylistName != beforePlaylistName ||
                nextEpgUrl != beforeEpgUrl ||
                nextExtraPlaylistUrl != beforeExtraPlaylistUrl ||
                nextExtraEpgUrl != beforeExtraEpgUrl
        // Selection sets were merged per item above; only the remaining guide
        // reminder state is written here.
        val guideEditor = guidePrefs.edit()
        var guideChanged = false
        (payload["source_order"] as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
            ?.joinToString("\n")
            ?.takeIf { it != guidePrefs.getString("source_order", "").orEmpty() }
            ?.let { order ->
                guideEditor.putString("source_order", order)
                guideChanged = true
            }
        (payload["programme_reminders_json"] as? kotlinx.serialization.json.JsonPrimitive)
            ?.content
            ?.takeIf { it.isNotBlank() }
            ?.let { raw ->
                if (raw != guidePrefs.getString("programme_reminders_json", null)) {
                    guideEditor.putString("programme_reminders_json", raw)
                    guideChanged = true
                }
            }
        if (guideChanged) guideEditor.apply()
        editor.putLong(IPTV_SYNCED_AT_KEY, remoteUpdated ?: System.currentTimeMillis())
        editor.apply()
        // The adopted config is not a LOCAL edit: record what this device now
        // holds, so the next build's change tracker does not read the adoption
        // as a change of ours and echo the same config back with a new stamp
        // (the same "adopt, do not echo" rule the addons blob follows).
        prefs.edit().putString(IPTV_SNAPSHOT_KEY, iptvSignature(context, profileId)).apply()

        // Trigger IPTV reload / refresh scheduling when ANY part of the source
        // config changed - including a removal that leaves the primary blank
        // and a CLEAR that empties every source. The worker reads the same
        // profile-scoped prefs, so a removed EPG URL is no longer in its
        // refresh set, and schedule() cancels/keeps work from the live set.
        if (live &&
            configChanged &&
            nextPlaylistUrl != prefs.getString("playlist_applied_url", null)
        ) {
            prefs.edit().putString("playlist_applied_url", nextPlaylistUrl).apply()
            runCatching {
                com.kennyb1201.kbstream.data.iptv.EpgRefreshScheduler.schedule(context)
            }
        } else if (live && configChanged) {
            // EPG/extras-only change or a same-URL CLEAR: still re-schedule,
            // because the URL list the worker reads may have just shrunk.
            runCatching {
                com.kennyb1201.kbstream.data.iptv.EpgRefreshScheduler.schedule(context)
            }
        }
    }

    private fun applyWatchedOverrides(
        context: Context,
        payload: JsonObject,
        profileId: String?
    ) {
        val arr = payload["overrides"] as? kotlinx.serialization.json.JsonArray ?: return
        val set = arr.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }.toSet()

        val prefs = profilePrefs(context, WatchedOverridesRules.STORE, profileId)
        val deliberateClear =
            (payload[WatchedOverridesRules.CLEARED_FIELD]
                as? kotlinx.serialization.json.JsonPrimitive)
                ?.content == "true"
        // Never a bare putStringSet: an empty blob from a device that never
        // hand-marked anything (or an older blob than this device's own last
        // mark) used to erase the local set, which is the wipe this guard
        // closes — see [WatchedOverridesRules].
        val localSyncedAt =
            maxOf(
                prefs.getLong(WatchedOverridesRules.EDITED_AT_KEY, 0L),
                prefs.getLong(WatchedOverridesRules.SYNCED_AT_KEY, 0L)
            )
        if (!WatchedOverridesRules.shouldApply(
                payloadUpdatedAt(payload),
                localSyncedAt,
                set,
                deliberateClear
            )
        ) {
            return
        }

        val appliedAt = payloadUpdatedAt(payload) ?: System.currentTimeMillis()
        val localKeys =
            prefs.getStringSet(WatchedOverridesRules.SET_KEY, emptySet()).orEmpty()
        val localKeyStamps = WatchedOverridesRules.decodeStamps(
            prefs.getString(WatchedOverridesRules.KEY_STAMPS_KEY, null)
        )
        val localRemoved = WatchedOverridesRules.decodeStamps(
            prefs.getString(WatchedOverridesRules.REMOVED_KEY, null)
        )

        if (set.isEmpty() && deliberateClear) {
            // The sender means to hold nothing, and that is an unmark of every
            // key it held: recording each one is what stops an older mark still
            // sitting on another device from putting the title back.
            val unmarked = LinkedHashMap(localRemoved)
            (localKeys + localKeyStamps.keys).forEach { key -> unmarked[key] = appliedAt }
            prefs.edit()
                .putStringSet(WatchedOverridesRules.SET_KEY, emptySet())
                .putString(
                    WatchedOverridesRules.KEY_STAMPS_KEY,
                    WatchedOverridesRules.encodeStamps(emptyMap())
                )
                .putString(
                    WatchedOverridesRules.REMOVED_KEY,
                    WatchedOverridesRules.encodeStamps(unmarked)
                )
                .putLong(WatchedOverridesRules.SYNCED_AT_KEY, appliedAt)
                .apply()
            return
        }

        // Per key, not wholesale: what this device marked and the sender never
        // heard about is KEPT, and the sender's own marks are adopted
        // individually by their stamps (see [WatchedOverridesRules.merge]).
        val merge = WatchedOverridesRules.merge(
            incoming = set,
            incomingStamps = stampsFrom(payload, WatchedOverridesRules.TIMESTAMPS_FIELD),
            incomingRemoved = stampsFrom(payload, WatchedOverridesRules.REMOVED_FIELD),
            localKeys = localKeys,
            localStamps = WatchedOverridesRules.opinions(localKeyStamps, localRemoved)
        )

        val nextKeys = (localKeys + merge.added) - merge.removed
        val nextKeyStamps = LinkedHashMap(localKeyStamps)
        val nextRemoved = LinkedHashMap(localRemoved)
        merge.stamps.forEach { (key, stamp) ->
            if (key in merge.removed) {
                nextKeyStamps.remove(key)
                nextRemoved[key] = stamp
            } else {
                nextRemoved.remove(key)
                nextKeyStamps[key] = stamp
            }
        }
        // The stamp map only ever names keys the set holds: a key that left with
        // no stamp of its own is the removed map's business, and a stale entry
        // here would read as an opinion this device does not hold.
        nextKeyStamps.keys.retainAll(nextKeys)

        prefs.edit()
            .putStringSet(WatchedOverridesRules.SET_KEY, nextKeys)
            .putString(
                WatchedOverridesRules.KEY_STAMPS_KEY,
                WatchedOverridesRules.encodeStamps(nextKeyStamps)
            )
            .putString(
                WatchedOverridesRules.REMOVED_KEY,
                WatchedOverridesRules.encodeStamps(nextRemoved)
            )
            .putLong(WatchedOverridesRules.SYNCED_AT_KEY, appliedAt)
            .apply()
    }

    /** The `{key: stamp}` field of a payload as a map; absent reads as empty. */
    private fun stampsFrom(payload: JsonObject, field: String): Map<String, Long> {
        val obj = payload[field] as? JsonObject ?: return emptyMap()
        return obj
            .mapNotNull { (key, value) ->
                (value as? kotlinx.serialization.json.JsonPrimitive)
                    ?.content
                    ?.toLongOrNull()
                    ?.let { at -> key to at }
            }
            .toMap()
    }

    private fun payloadUpdatedAt(payload: JsonObject): Long? =
        (payload["updatedAt"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull()
}
