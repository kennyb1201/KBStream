package com.kennyb1201.kbstream.data.settings

import android.content.Context
import android.content.SharedPreferences
import com.kennyb1201.kbstream.BuildConfig
import com.kennyb1201.kbstream.data.debrid.CachedTorBoxAccount
import com.kennyb1201.kbstream.data.debrid.TorBoxAccountRules
import com.kennyb1201.kbstream.data.debrid.torboxKeyFingerprint
import com.kennyb1201.kbstream.data.security.SecureTokenStore
import com.kennyb1201.kbstream.data.tvdb.TvdbVerifyStatus
import com.kennyb1201.kbstream.domain.streamengine.AutoPlayQuality
import com.kennyb1201.kbstream.domain.streamengine.AutoplayBitrate
import kotlin.math.abs
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Persistent player defaults stored in SharedPreferences.
 *
 * These values are loaded when the player opens and provide the
 * starting point for each session. They can be overridden per-session
 * in the player overlay settings panel.
 *
 * The home screen Settings screen edits these values. The player
 * reads them once at creation and lets the user override during playback.
 */
object AppPreferences {

    private const val PREFS_NAME = "kbstream_player_prefs"

    /**
     * The DEVICE store's file name, un-namespaced on purpose: [prefs] is a
     * profile's file (`<id>.<PREFS_NAME>`).
     *
     * Nothing lives here any more. The six keys it held (the Home layout, its
     * dwell, and the billboard settings that go with them) are per-profile since
     * spec 2026-11-15, and the one reader left is [layoutValue]'s seed: what is
     * in this file is what the pre-move build stored, kept so that no profile's
     * layout flips on the update, and never written again.
     */
    private const val DEVICE_PREFS_NAME = "kbstream_device_prefs"

    /**
     * The per-key "this profile has already been seeded" flag,
     * `__layout_seeded__<key>`, kept in the PROFILE's own file (spec 2026-11-15,
     * F2).
     *
     * Per KEY, not one flag for the family - the same lesson as the
     * `device_decided_<key>` flag this replaces (spec 2026-11-12, render-path
     * B1): a single read of one key must not decide the other five. And once a
     * profile is seeded it is never seeded again, which is what keeps the device
     * store from reaching back in after a viewer sets a profile's layout.
     */
    private const val LAYOUT_SEEDED_PREFIX = "__layout_seeded__"

    // Keys
    private const val KEY_DEFAULT_BUFFER_MODE = "default_buffer_mode"       // 0=balanced, 1=low-latency, 2=auto
    // G1: playback speed is profile-scoped, so episode/title changes keep it and
    // a profile switch starts that profile's own speed.
    private const val KEY_PLAYBACK_SPEED = "player_playback_speed"
    private const val KEY_DEFAULT_SUBTITLE_SIZE = "default_subtitle_size"   // 0=small, 1=normal, 2=large, 3=XL
    private const val KEY_DEFAULT_SUBTITLE_BG = "default_subtitle_bg"       // 0=none, 1=semi, 2=solid, 3=text
    private const val KEY_DEFAULT_SUBTITLE_POSITION = "default_subtitle_position" // 0=low, 1=mid, 2=high
    private const val KEY_DEFAULT_SUBTITLE_COLOR = "default_subtitle_color"
    private const val KEY_DEFAULT_SUBTITLE_EDGE = "default_subtitle_edge"   // 0=none, 1=outline, 2=shadow
    private const val KEY_DEFAULT_SUBTITLE_OPACITY = "default_subtitle_opacity" // 0..100
    private const val KEY_DEFAULT_SUBTITLE_TYPEFACE = "default_subtitle_typeface" // 0 default, 1 serif, 2 mono
    private const val KEY_SUBTITLE_FOLLOW_SYSTEM = "subtitle_follow_system"
    private const val KEY_PLAYER_TITLE_PREFS = "player_title_prefs"         // synced per-show memory JSON
    private const val KEY_SUBTITLE_MODE = "subtitle_mode"                   // 0=off, 1=forced only, 2=on
    private const val KEY_AUTO_PLAY_NEXT = "auto_play_next"
    private const val KEY_PREWARM_NEXT_EPISODE = "prewarm_next_episode"
    // Automatic skipping of IntroDB segments. Both default OFF: moving the
    // playhead with no press is opted into, never assumed.
    private const val KEY_AUTO_SKIP_INTRO = "auto_skip_intro"
    private const val KEY_ALLOW_METERED_UPDATES = "allow_metered_updates"
    private const val KEY_ALLOW_METERED_GUIDE_UPDATES = "allow_metered_guide_updates"
    private const val KEY_AUTO_SKIP_CREDITS = "auto_skip_credits"
    private const val KEY_AUTO_SKIP_RECAP = "auto_skip_recap"
    private const val KEY_AUTO_SKIP_OUTRO = "auto_skip_outro"
    // Wrong-timing suppressions (spec 2026-12-16, F4): newline-separated
    // (parentId|season|episode|kind|source) keys, per profile and synced.
    private const val KEY_HIDDEN_SKIP_SEGMENTS = "hidden_skip_segments"
    private const val KEY_CHAPTER_SCRUB_SNAP = "chapter_scrub_snap"
    // Per-install anonymous UUID for AniSkip downvotes; device-local, never logged.
    private const val KEY_ANISKIP_VOTE_INSTALL_ID = "aniskip_vote_install_id"
    private const val KEY_AUTO_SELECT_STREAM = "auto_select_stream"
    // Which add-ons autoplay may ask (spec 2026-12-14, F1). Per profile and
    // synced: a viewing choice, not a device capability. The value of the second
    // key is a newline-joined list of install keys (see AutoplayAddonPool).
    private const val KEY_AUTOPLAY_ADDON_MODE = "autoplay_addon_mode"
    private const val KEY_AUTOPLAY_ADDON_KEYS = "autoplay_addon_keys"
    private const val KEY_USE_STREAM_RANKER = "use_stream_ranker"
    // Ceiling on what auto-play may start (see AutoPlayQuality):
    // 0=auto, 1=4K, 2=1080p, 3=720p. DEVICE-LOCAL, not synced: it is what THIS
    // box can decode, so a stick's 1080p answer must not become the phone's
    // (see PrefsPayloadBuilder.EXCLUDED_PREF_KEYS).
    private const val KEY_MAX_AUTO_PLAY_QUALITY = "max_auto_play_quality"
    // The bitrate this box's line has already proven it can hold, in Mbps,
    // learned from playback outcomes and not from any setting (see
    // AutoplayBitrate). Absent = unbounded = today's behaviour. DEVICE-LOCAL
    // like the ceiling above: TorBox CDN throughput on the phone says nothing
    // about the TV's hoster links (see PrefsPayloadBuilder.EXCLUDED_PREF_KEYS).
    private const val KEY_LEARNED_SUSTAINABLE_MBPS = "learned_sustainable_mbps"
    // How long auto-play keeps collecting stream add-ons after it already holds
    // a source it could start, before it picks from what it has. Device-local:
    // how long is worth waiting is a property of this box's add-ons and network,
    // not of the profile (see PrefsPayloadBuilder.EXCLUDED_PREF_KEYS).
    private const val KEY_AUTO_PLAY_WAIT_SEC = "auto_play_wait_sec"
    private const val KEY_BINGE_GROUP_PREFER = "binge_group_prefer"
    private const val KEY_BINGE_GROUP_REUSE = "binge_group_reuse"
    private const val KEY_BINGE_GROUP_FALLBACK = "binge_group_fallback"
    private const val KEY_STILL_THERE_PROMPT = "still_there_prompt"
    private const val KEY_STILL_THERE_EPISODES = "still_there_episodes"
    private const val KEY_ENABLE_TUNNELING = "enable_tunneling"
    // Matching the panel's refresh rate to the content. Device-local: what a
    // box's display can do is a property of that box, exactly like the decoder
    // choices it sits beside (see PrefsPayloadBuilder.EXCLUDED_PREF_KEYS).
    private const val KEY_MATCH_FRAME_RATE = "match_frame_rate"
    // Whether this panel's whole-number rate is preferred over the fractional
    // one that sits closer to the content (audit AFR S1). Device-local for the
    // same reason, and its own key so the two questions can be answered
    // separately on one box.
    private const val KEY_PREFER_WHOLE_FRAME_RATE = "prefer_whole_frame_rate"
    private const val KEY_ENABLE_PIP = "enable_pip"
    private const val KEY_PLAYER_ENGINE = "player_engine" // see PLAYER_ENGINE_* / PlayerEngine
    private const val KEY_MPV_FOR_ANIME = "mpv_for_anime" // see getMpvForAnime / AnimeDetect
    private const val KEY_MPV_FOR_24FPS_1080 = "mpv_for_24fps_1080" // see getMpvFor24Fps1080 / PlayerEngine
    private const val KEY_MPV_VO = "mpv_vo" // see getMpvVoMode / MpvVideoOutput
    private const val KEY_MPV_HWDEC_ENABLED = "mpv_hwdec_enabled" // per-profile-device until Batch F device store
    private const val KEY_MPV_UNAVAILABLE_VERSION = "mpv_unavailable_version" // device store, Batch E4
    // Which installed app plays a title when the engine above is EXTERNAL, and
    // whether to ask each time instead of going straight to it. Both are
    // device-local for the same reason the engine itself is: which video
    // players are installed is a property of this box, not of the account.
    private const val KEY_EXTERNAL_PLAYER_PACKAGE = "external_player_package"
    private const val KEY_EXTERNAL_PLAYER_LABEL = "external_player_label"
    private const val KEY_EXTERNAL_PLAYER_ASK = "external_player_ask_each_time"
    private const val KEY_CUSTOM_EXTERNAL_PLAYER_PACKAGE = "custom_external_player_package"
    private const val KEY_CUSTOM_EXTERNAL_PLAYER_LABEL = "custom_external_player_label"

    /**
     * The anime trackers' public usernames (spec 2026-11-13, F2).
     *
     * A username, not a credential: v1 reads public lists only, so there is no
     * token to keep in the secure store and nothing here is a secret. An empty
     * value is "not connected", which is what keeps both legs dormant.
     */
    private const val KEY_ANILIST_USERNAME = "anilist_username"
    private const val KEY_KITSU_USERNAME = "kitsu_username"
    private const val KEY_EXTERNAL_TRUST_RETURN = "external_player_trust_return"
    private const val KEY_DECODER_MODE = "decoder_mode" // legacy toggle, migrated below
    private const val KEY_DECODER_PRIORITY = "decoder_priority" // combined (one release), migrated below
    private const val KEY_VIDEO_DECODER = "video_decoder" // legacy key, removed on migration
    private const val KEY_AUDIO_DECODER = "audio_decoder"                      // 0=auto, 1=ffmpeg-only
    private const val KEY_AUDIO_DOWNMIX = "audio_downmix_target"               // 0=auto, 2=stereo, 6=5.1 (see PlayerAudioTuning)
    private const val KEY_AUDIO_DIALOGUE_BOOST = "audio_dialogue_boost"       // 0=off .. PlayerAudioTuning.DIALOGUE_MAX
    private const val KEY_AUDIO_VOLUME_BOOST_DB = "audio_volume_boost_db"     // 0-15 dB, with the limiter
    private const val KEY_AUDIO_NIGHT_MODE = "audio_night_mode"               // compress the mix's dynamic range
    private const val KEY_AUDIO_NIGHT_STRENGTH = "audio_night_strength"       // gentle / standard / strong (normalized)
    private const val KEY_VISUAL_NIGHT_ENABLED = "visual_night_enabled"       // separate visual dim/warm toggle, default off
    private const val KEY_VISUAL_NIGHT_DIM = "visual_night_dim"               // 0..60 percent
    private const val KEY_VISUAL_NIGHT_WARMTH = "visual_night_warmth"         // 0..100 percent
    private const val KEY_VISUAL_NIGHT_SCHEDULE_START = "visual_night_schedule_start" // minutes of day
    private const val KEY_VISUAL_NIGHT_SCHEDULE_END = "visual_night_schedule_end"     // minutes of day
    private const val KEY_AUDIO_OUTPUT = "audio_output_mode"                 // 0=auto, 1=passthrough, 2=decode (see PlayerAudioTuning)
    private const val KEY_DV_COMPAT_MODE = "dv_compat_mode"                  // 0=p7->8.1, 1=none, 3=strip all (2=legacy auto+hdr10+, 4=legacy combined 8.1)
    private const val KEY_STRIP_HDR10_PLUS = "strip_hdr10_plus"             // independent of the DV mode
    private const val KEY_HDR_CHROME_DIM = "hdr_chrome_dim"                 // dim the player chrome while HDR is engaged (off by default)
    private const val KEY_CONVERT_P7_TO_81 = "dv_convert_p7_to_81"          // P7 → Profile 8.1 (independent of the DV mode)
    private const val KEY_CONVERT_P5_TO_81 = "dv_convert_p5_to_81"          // P5 → Profile 8.1 (independent of the DV mode)
    private const val KEY_DV_PASSTHROUGH_FAILED_AT = "dv_passthrough_failed_at" // learned: box's DV decoder failed, 0 = none
    private const val KEY_P5_GLES_CORRECTION = "dv_p5_gles_correction"      // legacy: P5 GLES color path is derived now, see getP5GlesCorrection
    private const val KEY_DEFAULT_ASPECT_RATIO = "default_aspect_ratio"     // 0=fit, 1=zoom, 2=fill
    private const val KEY_APP_LANGUAGE = "app_language" // "" = Auto, else supported 2-letter code
    private const val KEY_APP_LANGUAGE_SEEDED = "app_language_defaults_seeded" // one-time audio/sub seed flag
    private const val KEY_APP_REGION = "app_region" // ISO country code, default US
    private const val KEY_PREFERRED_AUDIO_LANG = "preferred_audio_language"   // BCP-47 tag or "" for auto
    private const val KEY_PREFER_DESCRIPTIVE_AUDIO = "prefer_descriptive_audio" // prefer AD track when present
    private const val KEY_PREFERRED_SUBTITLE_LANG = "preferred_subtitle_language" // BCP-47 tag or "" for auto
    private const val KEY_PREFER_SDH_SUBTITLES = "prefer_sdh_subtitles" // prefer_sdh / prefer_regular / none
    private const val KEY_HERO_TRAILER_AUTOPLAY = "hero_trailer_autoplay"
    private const val KEY_HERO_TRAILER_MUTED = "hero_trailer_muted"
    private const val KEY_HERO_TRAILER_DELAY_MS = "hero_trailer_delay_ms"
    private const val KEY_DETAIL_TRAILER_AUTOPLAY = "detail_trailer_autoplay"
    private const val KEY_DETAIL_TRAILER_DELAY_MS = "detail_trailer_delay_ms"

    /**
     * YouTube PO token minting for trailers (see data/youtube/PoTokenProvider).
     * Device-LOCAL, and deliberately not synced: whether a box can mint at all
     * is a property of that box (some Fire OS builds ship no usable WebView),
     * and a TV's answer must not switch a phone's minter off. Default ON: the
     * layer degrades to pre-token requests on its own, so there is nothing to
     * protect a viewer from by defaulting it off.
     */
    private const val KEY_YOUTUBE_PO_TOKEN_ENABLED = "youtube_po_token_enabled"

    /**
     * Which tracker's resume point Continue Watching believes. Synced, so the
     * whole account agrees about what "continue watching" means; every linked
     * tracker still scrobbles and receives watched marks either way.
     */
    private const val KEY_RESUME_AUTHORITY = "resume_authority"
    private const val KEY_USE_24H_CLOCK = "use_24h_clock"
    private const val KEY_NOTIFY_NEW_EPISODES = "new_episode_notifications"
    private const val KEY_LIVE_REMINDER_NOTIFICATIONS = "live_reminder_notifications"
    private const val KEY_SHOW_CATALOG_TYPE = "home_rail_show_catalog_type"
    private const val KEY_SHOW_ADDON_NAME = "home_rail_show_addon_name"
    private const val KEY_SEARCH_SHOW_CATALOG_TYPE = "search_rail_show_catalog_type"
    private const val KEY_SEARCH_SHOW_ADDON_NAME = "search_rail_show_addon_name"
    private const val KEY_POSTER_SIZE = "poster_size"                       // 0=small, 1=medium, 2=large
    private const val KEY_HOME_LAYOUT = "home_layout"                       // "modern" | "spotlight"
    private const val KEY_HOME_CARD_EXPAND_MS = "home_card_expand_ms"       // 0=no expand, else ms
    private const val KEY_POSTER_CAPTION_TITLE = "poster_caption_title"
    private const val KEY_POSTER_CAPTION_YEAR = "poster_caption_year"
    private const val KEY_POSTER_CAPTION_RATING = "poster_caption_rating"
    // The OMDb key's secure-store slot, named `omdb_api_key` for back-compat.
    // Public because the credentials blob must single it out (see
    // SyncPrefsPayload.buildApiKeys): this is ALSO the name of the pre-MDBList
    // plaintext ratings slot, and the OMDB path must never read that slot
    // through migrateApiKey.
    const val KEY_OMDB_API_KEY = "omdb_api_key"
    private const val KEY_MDBLIST_API_KEY = "mdblist_api_key"
    /** Explicit disconnect/off switch for MDBList; stops built-in fallback reseeding. */
    private const val KEY_MDBLIST_OFF = "mdblist_off"
    // Anime Skip's client id (anime-skip.com/account/api-clients). A credential
    // like the keys below: encrypted, profile-scoped, and in [SYNCED_API_KEYS].
    // It is NOT an API key the app can ship - the service rate-limits per id and
    // its own example id is published as heavily throttled - so it is only ever
    // the one the viewer registered.
    private const val KEY_ANIME_SKIP_CLIENT_ID = "anime_skip_client_id"
    /**
     * The viewer's own TheTVDB key (audit 2026-12-15). Optional, and blank is
     * the normal state: blank means "use the key this build was compiled with"
     * ([com.kennyb1201.kbstream.data.tvdb.TvdbConfig.apiKey]), which is the
     * app's own project key. A viewer who registered their own TVDB key pastes
     * it here and it takes precedence - the same shape fanart.tv's personal key
     * has. Encrypted, profile-scoped and synced like every other credential.
     */
    private const val KEY_TVDB_API_KEY = "tvdb_api_key"
    // TheTVDB's optional SUBSCRIBER PIN (spec 2026-11-13). Only a viewer with a
    // TVDB subscription ($11.99/yr) has one, and only then does `/v4/login`
    // carry it: the docs say to remove the field entirely otherwise. The PROJECT
    // key, which the app does ship, is what makes orders work with no PIN at all.
    // It lives in the same encrypted, profile-scoped key store as the rest
    // (never in the APK, never logged) and is in [SYNCED_API_KEYS] like them, so
    // a PIN pasted on one TV reaches the others.
    private const val KEY_TVDB_PIN = "tvdb_pin"
    // The credential pair a probe last answered for, as a digest (spec
    // 2026-12-14, F1; see data/tvdb/TvdbCredentials.kt). Beside the credentials
    // themselves, in the encrypted, profile-scoped store: it is a fact about
    // them, never a copy of them.
    private const val KEY_TVDB_VERIFIED_FOR = "__tvdb_verified_for__"
    private const val KEY_TVDB_REJECTED_FOR = "__tvdb_rejected_for__"
    // Last transport failure for a pair (spec 2026-12-15, F3): separate from a
    // refusal so Settings shows unreachable instead of Rejected or "Not checked
    // yet". Only the pair's digest and the failure class word are kept.
    private const val KEY_TVDB_UNREACHABLE_FOR = "__tvdb_unreachable_for__"
    private const val KEY_TVDB_UNREACHABLE_CLASS = "__tvdb_unreachable_class__"

    /**
     * The viewer's own fanart.tv key (`client_key`). Optional, and unlike the
     * project key it is a credential: it is what buys the 2-day artwork delay
     * instead of 7, and it lives here - encrypted, profile-scoped, synced - for
     * the same reason every other account key does (spec 2026-11-13, F2).
     */
    private const val KEY_FANART_CLIENT_KEY = "fanart_client_key"
    // TheSportsDB's OPTIONAL personal key (spec 2026-11-13 F1). The app ships the
    // published test key `123` as a constant, so a blank value here is the normal
    // state and the Hub works anyway; a viewer who pays for a dedicated key pastes
    // it and gets the higher limit. It is a credential, so it lives in the same
    // encrypted, profile-scoped store as the rest and SYNCS like them - a paid key
    // is pasted once, not once per television.
    private const val KEY_THESPORTSDB_KEY = "thesportsdb_api_key"
    private const val KEY_OPENSUBTITLES_API_KEY = "opensubtitles_api_key"
    private const val KEY_TORBOX_API_KEY = "torbox_api_key"
    private const val KEY_TORBOX_LIBRARY_SYNC = "torbox_library_sync"
    private const val KEY_TORBOX_RESOLVE_CREATE = "torbox_resolve_create"
    private const val KEY_TORBOX_CACHED_ONLY = "torbox_cached_only"

    /**
     * TorBox cloud FILES in the stream picker, per profile.
     *
     * OFF by default, and deliberately so (spec F4a): the cloud list is a
     * situational tool - a file downloaded straight into TorBox that no add-on
     * returns - not a second source list the viewer wants on every title. With
     * it off, the picker only offers the one row that says a cloud file exists
     * for this episode (F4c); with nothing matching it is untouched (F4d).
     */
    private const val KEY_TORBOX_CLOUD_ROWS = "torbox_cloud_rows"
    // The TorBox key the last successful VERIFY was made for, as a digest (see
    // torboxKeyFingerprint). Beside the key itself, in the encrypted, profile-
    // scoped store: it is a fact about that credential, and the Settings row is
    // the only reader.
    private const val KEY_TORBOX_VERIFIED_FOR = "__torbox_verified_for__"
    // The last good /user/me answer, scoped to the key it was read for (spec
    // 2026-12-16, F3). Device-local and profile-scoped; no identity field is
    // stored here.
    private const val KEY_TORBOX_ACCOUNT_FOR = "__torbox_account_for__"
    private const val KEY_TORBOX_ACCOUNT_STATUS = "__torbox_account_status__"
    // The account-copy stamp of the synced service credentials (see
    // SYNCED_API_KEYS), kept beside them in the encrypted, profile-scoped store.
    private const val KEY_API_KEYS_SYNCED_AT = "__api_keys_synced_at__"

    /**
     * The key-ring id the adopted [KEY_API_KEYS_SYNCED_AT] stamp came from.
     *
     * A sibling's fresh key ring (a password reset) re-wraps the account's data
     * key under a NEW id, and every blob sealed with the old one stops opening.
     * Without this, a device that adopted the account's keys once keeps its
     * publish gate shut forever, because its own edit stamps are older than the
     * stamp it adopted - so nothing ever re-seals them under the new key and the
     * device that started the fresh ring stays empty-handed (the Fire Stick
     * report: "the keys are on every other device just not the stick").
     */
    private const val KEY_API_KEYS_SYNCED_KID = "__api_keys_synced_kid__"
    private const val KEY_AUTO_FETCH_SUBTITLES = "auto_fetch_subtitles"
    // Spoiler-free browsing: an episode the viewer has not started is listed
    // without its own title, still or synopsis (see data/spoiler/SpoilerFree).
    // Synced: a viewing preference, and the two people sharing a TV are
    // exactly the two who disagree about it.
    private const val KEY_SPOILER_FREE = "spoiler_free"
    private const val KEY_HIDE_UPCOMING = "home_rail_hide_upcoming"

    /**
     * F6 experiment: decode the full-bleed heroes in software instead of as
     * hardware bitmaps. Rails are software regardless (see getSoftwareImageBitmaps).
     */
    private const val KEY_SOFTWARE_IMAGE_BITMAPS = "software_image_bitmaps"
    // Hide finished titles from every Home rail (not from Up Next or the
    // Library). Synced like the digital filter beside it: it is a statement
    // about what the viewer wants offered to them, and the other TV in the
    // house should not have to be told separately.
    private const val KEY_HIDE_WATCHED_ON_HOME = "home_rail_hide_watched"
    // The cellular data saver (see getCellularDataSaver). Device-local.
    private const val KEY_CELLULAR_DATA_SAVER = "cellular_data_saver"
    // Dynamic color (see getDynamicColor). Device-local (Batch F4).
    private const val KEY_DYNAMIC_COLOR = "dynamic_color"
    // The KB folder whose "Open in Grid" layout pin is on (see
    // getKbFolderGridPin). ONE folder at a time on purpose: the press means
    // "show me THIS folder as a grid", and a set of pinned folders would make
    // the next one silently inherit a layout nobody asked for. Device-local,
    // like the decode ceiling beside it: a layout that suits a television is
    // not a statement about the phone in the same profile.
    private const val KEY_KB_FOLDER_GRID_PIN = "kb_folder_grid_pin"
    // Per-folder, per-profile grid pins (Drilldowns G3). JSON map folderId ->
    // "grid" (or "" tombstone for an explicit unpin). This key lives in the
    // profile's own prefs and syncs like the other per-profile arrangement
    // prefs; the old single-folder KEY_KB_FOLDER_GRID_PIN remains read-only as
    // the seed for folders with no synced pin entry.
    private const val KEY_KB_FOLDER_GRID_PINS = "kb_folder_grid_pins"
    private const val KEY_BROWSE_ENGLISH_ONLY = "browse_english_only"
    private const val KEY_LANDSCAPE_CARDS = "home_landscape_cards"
    private const val KEY_LANDSCAPE_POSTERS = "landscape_posters"
    // The phone Detail page's episode layout: false = the vertical list
    // (default), true = the horizontal episode rail. Screen geometry like the
    // two switches above it - see notifyDisplayPrefChanged.
    private const val KEY_DETAIL_EPISODE_RAIL = "detail_episode_rail"
    // Where to Watch on Detail (spec 2026-12-16, F3). Per-profile and synced
    // like the other display prefs. Default ON: absent means on, including for
    // profiles created before this key existed.
    private const val KEY_DETAIL_WATCH_PROVIDERS = "detail_watch_providers"
    // The Home billboard (see the billboard section below): the phone's hero and
    // the TV's Spotlight hero. Per-PROFILE since spec 2026-11-15 - the cycle, the
    // feeds and the trailer mode are one profile's arrangement of its own Home,
    // not a property of the box.
    private const val KEY_BILLBOARD_ENABLED = "home_billboard_enabled"
    private const val KEY_BILLBOARD_FEEDS = "home_billboard_feeds"
    private const val KEY_BILLBOARD_CYCLE_MS = "home_billboard_cycle_ms"
    private const val KEY_BILLBOARD_TRAILER_MODE = "home_billboard_trailer_mode"
    private const val KEY_BILLBOARD_TRAILER_DELAY_MS = "home_billboard_trailer_delay_ms"
    private const val KEY_BILLBOARD_TRAILER_MUTED = "home_billboard_trailer_muted"
    private const val KEY_POSTER_PARTIAL_WATCH_BADGE = "poster_partial_watch_badge"
    private const val KEY_POSTER_BORDER_STRENGTH = "poster_border_strength" // 0=off, 1=subtle (default), 2=medium, 3=strong
    private const val KEY_POSTER_EDGE = "poster_edge" // 0=straight, 1=rounded (default), 2=pill
    private const val KEY_BADGES_ABOVE_FILE = "badges_above_file"            // badge chips above (true) or below the file name
    // Which ESPN leagues the sports hub renders; a Set<String> of league paths.
    private const val KEY_SPORTS_LEAGUES = "sports_enabled_leagues"
    // The viewer's own league order, a newline-separated run of league paths.
    private const val KEY_SPORTS_LEAGUE_ORDER = "sports_league_order"
    private const val KEY_SPORTS_FAVORITE_TEAMS = "sports_favorite_teams"
    private const val KEY_SPORTS_GAME_REMINDERS = "sports_game_reminders"
    private const val KEY_SPORTS_PLACE_LEAGUE = "sports_hub_place_league"
    private const val KEY_SPORTS_PLACE_VIEW = "sports_hub_place_view"
    private const val KEY_SPORTS_PLACE_DAY = "sports_hub_place_day"
    private const val KEY_SPORTS_PLACE_DAY_STAMP = "sports_hub_place_day_stamp"
    // Which settings pane to reopen on, by SettingsPane name. Device-local on
    // purpose: the pane someone was last reading says nothing about the
    // account, and syncing it would drag a phone's "Data & Backup" onto the TV.
    private const val KEY_LAST_SETTINGS_PANE = "last_settings_pane"
    // Whether a LAUNCH opens on Who's Watching. Device-local on purpose: a
    // television in a living room wants the picker every time, a phone that
    // only ever signs in as one person does not - and that is a property of
    // how this device is used, not of the account (see
    // PrefsPayloadBuilder.EXCLUDED_PREF_KEYS).
    private const val KEY_SHOW_PROFILE_PICKER = "show_profile_picker"
    private fun prefs(context: Context): SharedPreferences =
        Prefs.file(context, com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(context, PREFS_NAME))

    /**
     * Decodes the two stores the launch path reads off the main thread.
     *
     * A preference file is a disk read, and after the move to DataStore it is
     * still a disk read on first touch - the shim serves it from memory after
     * that. This is the one place that knows which of the thousand-odd reads
     * happen before the first frame, so it is the one place that warms them.
     * Safe to call before a profile exists: the names resolve to whatever
     * [prefs] would open right now.
     */
    fun warm(context: Context) {
        Prefs.warm(
            context,
            com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(context, PREFS_NAME),
            DEVICE_PREFS_NAME
        )
    }

    /**
     * The DEVICE store: the pre-move home of the Home arrangement family (spec
     * 2026-11-12), un-namespaced because it belonged to the box rather than to
     * any profile.
     *
     * It is read-only now, and read by exactly one thing: [layoutValue]'s
     * one-time seed. The layout, its dwell and the billboard settings that go
     * with them moved into each profile's file (spec 2026-11-15), so a profile
     * switch draws THAT profile's Home instead of the box's.
     */
    private fun devicePrefs(context: Context): SharedPreferences =
        Prefs.file(context, DEVICE_PREFS_NAME)

    /**
     * Batch F1: the device-store family. One answer per box, every profile,
     * migrated lazily from the active profile's old per-profile value. These
     * keys never sync and never ride a per-profile backup.
     */
    internal val DEVICE_PREF_KEYS: Set<String> = setOf(
        KEY_DEFAULT_BUFFER_MODE,
        KEY_AUDIO_DECODER,
        KEY_AUDIO_DOWNMIX,
        KEY_AUDIO_DIALOGUE_BOOST,
        KEY_AUDIO_VOLUME_BOOST_DB,
        KEY_AUDIO_OUTPUT,
        KEY_ENABLE_TUNNELING,
        KEY_MATCH_FRAME_RATE,
        KEY_PREFER_WHOLE_FRAME_RATE,
        KEY_ENABLE_PIP,
        KEY_MPV_VO,
        KEY_MPV_HWDEC_ENABLED,
        KEY_MPV_UNAVAILABLE_VERSION,
        KEY_DV_COMPAT_MODE,
        KEY_STRIP_HDR10_PLUS,
        KEY_CONVERT_P7_TO_81,
        KEY_CONVERT_P5_TO_81,
        KEY_DV_PASSTHROUGH_FAILED_AT,
        KEY_DEFAULT_ASPECT_RATIO,
        KEY_MAX_AUTO_PLAY_QUALITY,
        KEY_CELLULAR_DATA_SAVER,
        KEY_DYNAMIC_COLOR
    )

    /**
     * Reads a device-store value, seeding it once from the active profile when
     * the device store has no answer yet. A fresh install with neither value
     * writes nothing; once seeded, a profile switch never changes the answer.
     */
    private fun seedDevicePref(context: Context, key: String): Any? {
        val device = devicePrefs(context)
        device.all[key]?.let { return it }
        val inherited = runCatching { prefs(context).all[key] }.getOrNull() ?: return null
        val editor = device.edit()
        when (inherited) {
            is Boolean -> editor.putBoolean(key, inherited)
            is Int -> editor.putInt(key, inherited)
            is Long -> editor.putLong(key, inherited)
            is Float -> editor.putFloat(key, inherited)
            is String -> editor.putString(key, inherited)
            else -> return null
        }
        editor.apply()
        return inherited
    }

    private fun deviceInt(context: Context, key: String, fallback: Int): Int =
        (seedDevicePref(context, key) as? Int) ?: fallback

    private fun deviceLong(context: Context, key: String, fallback: Long): Long =
        (seedDevicePref(context, key) as? Long) ?: fallback

    private fun deviceBoolean(context: Context, key: String, fallback: Boolean): Boolean =
        (seedDevicePref(context, key) as? Boolean) ?: fallback

    private fun deviceString(context: Context, key: String, fallback: String): String =
        (seedDevicePref(context, key) as? String) ?: fallback

    /** Writes one device-store value only; the profile prefs are never touched. */
    private fun writeDevicePref(context: Context, key: String, value: Any) {
        val editor = devicePrefs(context).edit()
        when (value) {
            is Boolean -> editor.putBoolean(key, value)
            is Int -> editor.putInt(key, value)
            is Long -> editor.putLong(key, value)
            is Float -> editor.putFloat(key, value)
            is String -> editor.putString(key, value)
            else -> return
        }
        editor.apply()
    }

    /**
     * A Home-arrangement value: THIS PROFILE's own, seeded once from the device
     * store the pre-move build wrote (spec 2026-11-15, F2).
     *
     * The six keys used to be device-level (spec 2026-11-12), so the move that
     * made them per-profile owes every profile an answer to "what was this TV on
     * before?": no profile's layout may flip on the update. This is the mirror
     * image of the inheritance it replaces - the seed comes FROM the device
     * store, and only when the profile holds nothing for that key and has not
     * been seeded yet.
     *
     * Per key, and only once a profile exists. The per-key flag is the same
     * lesson as the one-shot seed that poisoned a field box (render-path B1 in
     * the 2026-11-12 spec): one read must not decide the other five. And
     * `prefs()` resolves to the LEGACY global file while no profile is active,
     * so a read in that window must decide nothing at all.
     *
     * Once seeded, the device store is never consulted again for that profile:
     * setting profile 1 to Modern leaves profile 2 where it was. The old device
     * values are left in place, never written, never deleted - no bulk migration
     * and no data loss. What this cannot do is recover per-profile intent, which
     * the old code never stored: every profile starts from the layout the box
     * had, and a viewer who wants another sets it once, in Settings.
     */
    private fun layoutValue(context: Context, key: String): Any? {
        val profile = prefs(context)
        profile.all[key]?.let { return it }
        if (profile.getBoolean(LAYOUT_SEEDED_PREFIX + key, false)) return null
        // No active profile: `prefs()` is the legacy global file here, so there
        // is no profile to seed and this read must not decide one.
        val profileId = runCatching {
            com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(context)
        }.getOrNull()
        if (profileId.isNullOrBlank()) return null
        val inherited = runCatching { devicePrefs(context).all[key] }.getOrNull()
        profile.edit().apply {
            when (inherited) {
                is Boolean -> putBoolean(key, inherited)
                is Int -> putInt(key, inherited)
                is Long -> putLong(key, inherited)
                is Float -> putFloat(key, inherited)
                is String -> putString(key, inherited)
            }
            putBoolean(LAYOUT_SEEDED_PREFIX + key, true)
        }.apply()
        return inherited
    }

    /**
     * [prefs] for ONE NAMED profile, for the sync layer's owning-profile apply
     * ([com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier.applyForProfile]):
     * a realtime row for a profile that is not the active one must be applied to
     * THAT profile's store, never the one on screen. A null [profileId] is the
     * active profile, exactly [prefs].
     */
    private fun prefs(context: Context, profileId: String?): SharedPreferences =
        if (profileId == null) {
            prefs(context)
        } else {
            Prefs.file(context, com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(profileId, PREFS_NAME))
        }

    // ── Buffer mode ──────────────────────────────────────────────────
    fun getDefaultBufferMode(context: Context): Int =
        deviceInt(context, KEY_DEFAULT_BUFFER_MODE, 0)

    fun setDefaultBufferMode(context: Context, mode: Int) {
        writeDevicePref(context, KEY_DEFAULT_BUFFER_MODE, mode)
    }

    fun getPlaybackSpeed(context: Context): Float =
        prefs(context).getFloat(KEY_PLAYBACK_SPEED, 1f).takeIf { it > 0f } ?: 1f

    fun setPlaybackSpeed(context: Context, speed: Float) {
        prefs(context).edit().putFloat(KEY_PLAYBACK_SPEED, speed).apply()
    }

    // ── Learned bitrate ceiling ──────────────────────────────────────

    /**
     * The average bitrate, in Mbps, this device's line has proven it can hold —
     * or null when nothing has been learned yet.
     *
     * Written only by playback outcomes (see [noteQualifiedStall] and
     * [noteCleanPlayback]), never by a setting: the gate it feeds is the auto-
     * play pick's, and a viewer who has never stalled anything has no ceiling at
     * all. Deliberately not synced — it describes this box's connection, not the
     * account.
     */
    fun getLearnedSustainableMbps(context: Context): Float? {
        val p = prefs(context)
        if (!p.contains(KEY_LEARNED_SUSTAINABLE_MBPS)) return null
        // A synced blob from a build that wrote this key as a Long, or a corrupt
        // value, reads as "nothing learned" rather than throwing on the first
        // auto-play of every launch.
        val value = try {
            p.getFloat(KEY_LEARNED_SUSTAINABLE_MBPS, 0f)
        } catch (_: ClassCastException) {
            return null
        }
        return value.takeIf { it > 0f }
    }

    /** Replaces the learned ceiling; null clears it. */
    fun setLearnedSustainableMbps(context: Context, mbps: Float?) {
        if (mbps == null || mbps <= 0f) {
            prefs(context).edit().remove(KEY_LEARNED_SUSTAINABLE_MBPS).apply()
        } else {
            prefs(context).edit().putFloat(KEY_LEARNED_SUSTAINABLE_MBPS, mbps).apply()
        }
    }

    /**
     * Records a QUALIFIED stall on a row worth [estimateMbps]: creates the
     * ceiling, or lowers it. Returns true when the store changed.
     *
     * Only the engines' own qualified signals call this (Exo's rebuffer
     * downshift, MPV's stall watchdog giving up) — a single short rebuffer, a
     * startup burst, a seek, a pause, or an abandoned session writes nothing,
     * which is what keeps one bad minute from capping a good line.
     */
    fun noteQualifiedStall(context: Context, estimateMbps: Double?): Boolean {
        val next = AutoplayBitrate.afterStall(getLearnedSustainableMbps(context), estimateMbps)
            ?: return false
        setLearnedSustainableMbps(context, next)
        return true
    }

    /**
     * Records a clean play (60 s past the first frame, no qualified stall) of a
     * row worth [estimateMbps]: raises an existing ceiling to it, never creates
     * one. Returns true when the store changed.
     *
     * This is the way back up after a bad night: the gate never blocks a manual
     * press, so playing the heavy row clean re-opens it for auto-play too.
     */
    fun noteCleanPlayback(context: Context, estimateMbps: Double?): Boolean {
        val next = AutoplayBitrate.afterCleanPlay(getLearnedSustainableMbps(context), estimateMbps)
            ?: return false
        setLearnedSustainableMbps(context, next)
        return true
    }

    // ── Subtitle size ────────────────────────────────────────────────
    // These two sync with the rest of the display prefs, so they need the
    // tolerant dual-type read (same pattern as getPosterSize): this build
    // stores an Int, the sync applier stores a Long, and a raw getInt on a
    // Long-stored value throws — mid-recomposition in Settings or at player
    // start, which is the worst possible place for it.
    fun getSubtitleFollowSystem(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SUBTITLE_FOLLOW_SYSTEM, false)

    fun setSubtitleFollowSystem(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SUBTITLE_FOLLOW_SYSTEM, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    fun getDefaultSubtitleSize(context: Context): Int {
        if (getSubtitleFollowSystem(context)) {
            return com.kennyb1201.kbstream.ui.player.SystemCaptionReader
                .subtitleSizeIndex(context)
        }
        return readIntPref(context, KEY_DEFAULT_SUBTITLE_SIZE, 1)
    }

    fun setDefaultSubtitleSize(context: Context, size: Int) {
        prefs(context).edit().putInt(KEY_DEFAULT_SUBTITLE_SIZE, size).apply()
        syncDisplayPrefsBlob(context)
    }

    /**
     * True when the viewer (or a synced/backup pref) has chosen a size, or
     * follow-system supplies one. Only an untouched install uses the clean
     * photo-relative default; every explicit size still overrides it.
     */
    fun hasExplicitSubtitleSize(context: Context): Boolean =
        getSubtitleFollowSystem(context) || prefs(context).contains(KEY_DEFAULT_SUBTITLE_SIZE)

    // ── Subtitle background ──────────────────────────────────────────
    fun getDefaultSubtitleBackground(context: Context): Int {
        if (getSubtitleFollowSystem(context)) {
            return com.kennyb1201.kbstream.ui.player.SystemCaptionReader
                .subtitleBackgroundIndex(context)
        }
        return readIntPref(context, KEY_DEFAULT_SUBTITLE_BG, 0)
    }

    fun setDefaultSubtitleBackground(context: Context, bg: Int) {
        prefs(context).edit().putInt(KEY_DEFAULT_SUBTITLE_BG, bg).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Subtitle position ────────────────────────────────────────────
    // 0 = low (the placement every earlier build used), 1 = mid, 2 = high.
    // A display pref like size/background, so it rides the same sync blob.
    fun getDefaultSubtitlePosition(context: Context): Int =
        readIntPref(context, KEY_DEFAULT_SUBTITLE_POSITION, 0)

    fun setDefaultSubtitlePosition(context: Context, position: Int) {
        prefs(context).edit().putInt(KEY_DEFAULT_SUBTITLE_POSITION, position).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Subtitle colour / edge / opacity / typeface (Batch I2/I3) ────
    fun getDefaultSubtitleColor(context: Context): Int =
        if (getSubtitleFollowSystem(context)) {
            com.kennyb1201.kbstream.ui.player.SystemCaptionReader.subtitleColor(context)
        } else {
            readIntPref(
                context,
                KEY_DEFAULT_SUBTITLE_COLOR,
                com.kennyb1201.kbstream.ui.player.SubtitleOverlayStyle.COLOR_WHITE
            )
        }

    fun setDefaultSubtitleColor(context: Context, color: Int) {
        prefs(context).edit().putInt(KEY_DEFAULT_SUBTITLE_COLOR, color).apply()
        syncDisplayPrefsBlob(context)
    }

    fun getDefaultSubtitleEdge(context: Context): Int =
        if (getSubtitleFollowSystem(context)) {
            com.kennyb1201.kbstream.ui.player.SystemCaptionReader.subtitleEdgeIndex(context)
        } else {
            readIntPref(
                context,
                KEY_DEFAULT_SUBTITLE_EDGE,
                com.kennyb1201.kbstream.ui.player.SubtitleOverlayStyle.EDGE_OUTLINE
            )
        }

    fun setDefaultSubtitleEdge(context: Context, edge: Int) {
        prefs(context).edit().putInt(KEY_DEFAULT_SUBTITLE_EDGE, edge).apply()
        syncDisplayPrefsBlob(context)
    }

    fun getDefaultSubtitleOpacity(context: Context): Int =
        if (getSubtitleFollowSystem(context)) {
            com.kennyb1201.kbstream.ui.player.SystemCaptionReader.subtitleOpacityPercent(context)
        } else {
            readIntPref(context, KEY_DEFAULT_SUBTITLE_OPACITY, 100).coerceIn(0, 100)
        }

    fun setDefaultSubtitleOpacity(context: Context, opacity: Int) {
        prefs(context).edit().putInt(KEY_DEFAULT_SUBTITLE_OPACITY, opacity.coerceIn(0, 100)).apply()
        syncDisplayPrefsBlob(context)
    }

    fun getDefaultSubtitleTypeface(context: Context): Int =
        if (getSubtitleFollowSystem(context)) {
            com.kennyb1201.kbstream.ui.player.SystemCaptionReader.subtitleTypefaceIndex(context)
        } else {
            readIntPref(context, KEY_DEFAULT_SUBTITLE_TYPEFACE, 0)
        }

    fun setDefaultSubtitleTypeface(context: Context, typeface: Int) {
        prefs(context).edit().putInt(KEY_DEFAULT_SUBTITLE_TYPEFACE, typeface).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Synced per-show player memory (Batch I5) ─────────────────────
    fun getPlayerTitlePrefsJson(context: Context): String? =
        prefs(context).getString(KEY_PLAYER_TITLE_PREFS, null)

    fun setPlayerTitlePrefsJson(context: Context, json: String) {
        prefs(context).edit().putString(KEY_PLAYER_TITLE_PREFS, json).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Clean SDH captions ───────────────────────────────────────────
    // Drops the parts of a deaf/hard-of-hearing caption that serve the
    // soundtrack rather than the dialogue - the sound descriptions, the lyric
    // lines and the speaker labels - leaving the words (see
    // ui.player.SdhCaptionCleaner). OFF by default: it is lossy on purpose, so
    // it is opted into rather than applied to every caption track unasked.
    // Synced: "stop captioning the explosions" is a statement about how the
    // viewer wants to watch, and it should hold on their other TV too.
    private const val KEY_CLEAN_SDH_CAPTIONS = "clean_sdh_captions"

    fun getCleanSdhCaptions(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CLEAN_SDH_CAPTIONS, false)

    fun setCleanSdhCaptions(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_CLEAN_SDH_CAPTIONS, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Auto-skip intros / recaps / credits / outros ─────────────────
    fun getAutoSkipIntro(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_SKIP_INTRO, false)

    fun setAutoSkipIntro(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_SKIP_INTRO, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    /**
     * F1: recap has its own toggle; a profile that never wrote one inherits
     * the bundled intro value once, then keeps its own state.
     */
    fun getAutoSkipRecap(context: Context): Boolean {
        val store = prefs(context)
        if (store.contains(KEY_AUTO_SKIP_RECAP)) {
            return store.getBoolean(KEY_AUTO_SKIP_RECAP, false)
        }
        val migrated = getAutoSkipIntro(context)
        store.edit().putBoolean(KEY_AUTO_SKIP_RECAP, migrated).apply()
        return migrated
    }

    fun setAutoSkipRecap(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_SKIP_RECAP, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    /** F1: outro inherits the bundled credits value once on first read. */
    fun getAutoSkipOutro(context: Context): Boolean {
        val store = prefs(context)
        if (store.contains(KEY_AUTO_SKIP_OUTRO)) {
            return store.getBoolean(KEY_AUTO_SKIP_OUTRO, false)
        }
        val migrated = getAutoSkipCredits(context)
        store.edit().putBoolean(KEY_AUTO_SKIP_OUTRO, migrated).apply()
        return migrated
    }

    fun setAutoSkipOutro(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_SKIP_OUTRO, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    /** F6: snap a scrub release to the nearest chapter mark; default on. */
    fun getChapterScrubSnap(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CHAPTER_SCRUB_SNAP, true)

    fun setChapterScrubSnap(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_CHAPTER_SCRUB_SNAP, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    /** Batch H3: app-update downloads on metered connections. */
    fun getAllowMeteredUpdates(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ALLOW_METERED_UPDATES, false)

    fun setAllowMeteredUpdates(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ALLOW_METERED_UPDATES, enabled).apply()
    }

    /**
     * Batch H3: the guide/playlist metered toggle is its own setting, default
     * OFF. The app-update toggle above no longer implies guide megabytes, and
     * these downloads no longer borrow its answer.
     */
    fun getAllowMeteredGuideUpdates(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ALLOW_METERED_GUIDE_UPDATES, false)

    fun setAllowMeteredGuideUpdates(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ALLOW_METERED_GUIDE_UPDATES, enabled).apply()
    }

    /** App updates only: the phone's choice, never the TV's problem. */
    fun meteredUpdatesAllowed(context: Context): Boolean =
        com.kennyb1201.kbstream.FormFactor.isTv || getAllowMeteredUpdates(context)

    /** Playlist/guide downloads: governed only by their own toggle. */
    fun guideMeteredUpdatesAllowed(context: Context): Boolean =
        getAllowMeteredGuideUpdates(context)

    fun getAutoSkipCredits(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_SKIP_CREDITS, false)

    fun setAutoSkipCredits(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_SKIP_CREDITS, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Wrong-timing skip suppressions (spec 2026-12-16, F4) ──────────────
    internal fun getHiddenSkipSegments(context: Context): Set<com.kennyb1201.kbstream.ui.player.IntroDbSuppression> {
        val now = System.currentTimeMillis()
        return com.kennyb1201.kbstream.ui.player.decodeIntroDbSuppressions(
            prefs(context).getString(KEY_HIDDEN_SKIP_SEGMENTS, null)
        ).filterNot { it.isExpired(now) }.toSet()
    }

    fun getHiddenSkipSegmentCount(context: Context): Int =
        getHiddenSkipSegments(context).size

    internal fun hideSkipSegment(
        context: Context,
        suppression: com.kennyb1201.kbstream.ui.player.IntroDbSuppression
    ) {
        val next = getHiddenSkipSegments(context) + suppression
        prefs(context).edit().putString(
            KEY_HIDDEN_SKIP_SEGMENTS,
            com.kennyb1201.kbstream.ui.player.encodeIntroDbSuppressions(next)
        ).apply()
        syncDisplayPrefsBlob(context)
    }

    /** F3: per-item undo of one hidden segment, without touching the rest. */
    internal fun removeHiddenSkipSegment(
        context: Context,
        suppression: com.kennyb1201.kbstream.ui.player.IntroDbSuppression
    ) {
        val next = getHiddenSkipSegments(context) - suppression
        prefs(context).edit().putString(
            KEY_HIDDEN_SKIP_SEGMENTS,
            com.kennyb1201.kbstream.ui.player.encodeIntroDbSuppressions(next)
        ).apply()
        syncDisplayPrefsBlob(context)
    }

    fun clearHiddenSkipSegments(context: Context) {
        // Store the empty string rather than removing the key: an empty value
        // is a display-pref change the sync snapshot can publish, so a clear
        // reaches the sibling device too.
        prefs(context).edit().putString(KEY_HIDDEN_SKIP_SEGMENTS, "").apply()
        syncDisplayPrefsBlob(context)
    }

    /**
     * The stable per-install UUID for AniSkip's anonymous wrong-timing votes.
     * Device-local (not synced, never logged), generated once and reused.
     */
    fun getOrCreateAniSkipVoteInstallId(context: Context): String {
        val store = devicePrefs(context)
        val existing = runCatching { store.getString(KEY_ANISKIP_VOTE_INSTALL_ID, null) }
            .getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        if (existing != null) return existing
        val created = java.util.UUID.randomUUID().toString()
        runCatching {
            store.edit().putString(KEY_ANISKIP_VOTE_INSTALL_ID, created).apply()
        }
        return created
    }

    /**
     * Reads an Int pref that older builds wrote with putInt and the sync
     * applier writes with putLong. SharedPreferences type-checks the cast, so
     * the mismatch is a ClassCastException rather than a wrong default.
     */
    private fun readIntPref(context: Context, key: String, fallback: Int): Int =
        readIntPref(prefs(context), key, fallback)

    private fun readIntPref(prefs: SharedPreferences, key: String, fallback: Int): Int =
        try {
            prefs.getInt(key, fallback)
        } catch (e: ClassCastException) {
            try {
                prefs.getLong(key, fallback.toLong()).toInt()
            } catch (_: Exception) {
                fallback
            }
        }

    // ── Auto-play next episode
    fun getAutoPlayNext(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_PLAY_NEXT, false)

    fun setAutoPlayNext(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_PLAY_NEXT, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    /**
     * Whether the next episode's sources are asked for while the current one is
     * still playing (spec 2026-12-06, the optional preload).
     *
     * On by default, because the cost is one add-on round trip the viewer can
     * switch off and the benefit is the handoff starting on a list already in
     * hand. Off means every handoff resolves exactly as it did before this
     * existed - slower, but with nothing fetched early. Device-local: it is a
     * bandwidth/habit answer for this box, like the player's own settings, not a
     * viewing preference to push to a sibling TV.
     */
    fun getPrewarmNextEpisode(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PREWARM_NEXT_EPISODE, true)

    fun setPrewarmNextEpisode(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_PREWARM_NEXT_EPISODE, enabled).apply()
    }

    // ── End-of-episode panels ────────────────────────────────────────
    //
    // Two panels can open as a title's credits roll: the Up Next card (there is
    // an aired next episode to chain into) and the Because-you-watched row
    // (there is not, so it recommends something else instead). Each has its own
    // switch and its own point in the runtime, stored as a percentage of the
    // file, so a viewer can keep one and not the other - and decide how early
    // either lands.
    //
    // Worth knowing when the Up Next switch is off: that card is where the
    // Auto-play Next countdown lives and where the "Are you still there?" binge
    // watchdog asks, so switching it off ends an episode without chaining to the
    // next one.
    private const val KEY_NEXT_EPISODE_POPUP = "next_episode_popup"
    private const val KEY_NEXT_EPISODE_POPUP_PERCENT = "next_episode_popup_percent"
    private const val KEY_BECAUSE_YOU_WATCHED_POPUP = "because_you_watched_popup"
    private const val KEY_BECAUSE_YOU_WATCHED_POPUP_PERCENT = "because_you_watched_popup_percent"

    /**
     * The quick jumps the settings screen offers above the fine control,
     * closest to the end of the file first.
     */
    val END_PANEL_PERCENT_OPTIONS = listOf(99, 98, 97, 95, 90)

    /**
     * The point is stored in TENTHS of a percent rather than whole percents, so
     * it can be nudged in 0.5 steps ([END_PANEL_POINT_STEP_TENTHS] tenths at a
     * time). Staying an Int keeps it safe everywhere the pref travels: the sync
     * applier writes every number back as a Long, so a fractional percent would
     * be dropped by the cloud merge instead of syncing.
     */
    const val END_PANEL_POINT_STEP_TENTHS = 5

    /**
     * Roughly the last half-minute of a typical episode (98.0%), which is where
     * these panels have always opened.
     */
    const val DEFAULT_END_PANEL_POINT_TENTHS = 980

    /**
     * The band a stored point is clamped into: at 100% the panel would have no
     * runtime left to appear in, and below [MIN_END_PANEL_POINT_TENTHS] it is
     * mid-episode, which is not what "as the credits roll" means. A value
     * synced from a build with different options still lands somewhere sane.
     */
    const val MIN_END_PANEL_POINT_TENTHS = 800
    const val MAX_END_PANEL_POINT_TENTHS = 990

    /** The point as the settings screen shows it: "98%" / "98.5%". */
    fun endPanelPointLabel(tenths: Int): String {
        val point = tenths.coerceIn(MIN_END_PANEL_POINT_TENTHS, MAX_END_PANEL_POINT_TENTHS)
        return if (point % 10 == 0) "${point / 10}%" else "${point / 10}.${point % 10}%"
    }

    /** One 0.5-step move from [tenths] (negative = earlier), kept in the band. */
    fun stepEndPanelPoint(tenths: Int, steps: Int): Int =
        (tenths + steps * END_PANEL_POINT_STEP_TENTHS).coerceIn(
            MIN_END_PANEL_POINT_TENTHS,
            MAX_END_PANEL_POINT_TENTHS
        )

    /**
     * A stored point as tenths of a percent. Older builds wrote a whole percent
     * (90..99) under the same key, and a tenths value never falls below
     * [MIN_END_PANEL_POINT_TENTHS] — so anything under 100 is one of those, and
     * scaling it by ten keeps the exact point that user had chosen. Pure, so the
     * migration is unit-tested rather than only exercised on a real upgrade.
     */
    internal fun endPanelPointTenthsFromStored(raw: Int): Int {
        val tenths = if (raw < 100) raw * 10 else raw
        return tenths.coerceIn(MIN_END_PANEL_POINT_TENTHS, MAX_END_PANEL_POINT_TENTHS)
    }

    private fun readEndPanelPointTenths(context: Context, key: String): Int =
        endPanelPointTenthsFromStored(
            readIntPref(context, key, DEFAULT_END_PANEL_POINT_TENTHS)
        )

    /** The Up Next card: the next episode, shown as the credits roll. */
    fun getNextEpisodePopup(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NEXT_EPISODE_POPUP, true)

    fun setNextEpisodePopup(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_NEXT_EPISODE_POPUP, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    fun getNextEpisodePopupPointTenths(context: Context): Int =
        readEndPanelPointTenths(context, KEY_NEXT_EPISODE_POPUP_PERCENT)

    fun setNextEpisodePopupPointTenths(context: Context, tenths: Int) {
        prefs(context).edit()
            .putInt(
                KEY_NEXT_EPISODE_POPUP_PERCENT,
                tenths.coerceIn(MIN_END_PANEL_POINT_TENTHS, MAX_END_PANEL_POINT_TENTHS)
            )
            .apply()
        syncDisplayPrefsBlob(context)
    }

    /** Because you watched: recommendations, when there is no next episode. */
    fun getBecauseYouWatched(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BECAUSE_YOU_WATCHED_POPUP, true)

    fun setBecauseYouWatched(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BECAUSE_YOU_WATCHED_POPUP, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    fun getBecauseYouWatchedPointTenths(context: Context): Int =
        readEndPanelPointTenths(context, KEY_BECAUSE_YOU_WATCHED_POPUP_PERCENT)

    fun setBecauseYouWatchedPointTenths(context: Context, tenths: Int) {
        prefs(context).edit()
            .putInt(
                KEY_BECAUSE_YOU_WATCHED_POPUP_PERCENT,
                tenths.coerceIn(MIN_END_PANEL_POINT_TENTHS, MAX_END_PANEL_POINT_TENTHS)
            )
            .apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Auto-select top stream on streams screen
    fun getAutoSelectStream(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_SELECT_STREAM, false)

    fun setAutoSelectStream(context: Context, enabled: Boolean) {
        // No display-prefs push: this key is in
        // [PrefsPayloadBuilder.EXCLUDED_PREF_KEYS], so the builder would never
        // publish it and the push was a silent no-op (settings reorg U4). The
        // value stays on this device, which is the whole reason it is excluded -
        // auto-select waits on THIS box's add-ons and connection.
        prefs(context).edit().putBoolean(KEY_AUTO_SELECT_STREAM, enabled).apply()
    }

    // ── Which add-ons autoplay may ask (spec 2026-12-14, F1) ────────
    //
    // Two keys rather than one, because "All" and "Custom with every add-on
    // ticked" are different answers to the same future question: an add-on
    // installed later joins All on its own, while Custom leaves it unticked
    // until the viewer says otherwise. Collapsing them into "empty means All"
    // would make those two indistinguishable.
    //
    // PER PROFILE and SYNCED, like the other playback prefs: which add-ons a
    // household member lets autoplay ask is a viewing choice (the bedroom TV
    // may only be allowed the English add-on), not a device capability - and
    // the add-on installs themselves are per profile and synced too. The keys
    // are install URLs, not names, so a rename cannot change the selection.
    //
    // Stored as a newline-joined string because the sync blob is primitive-only
    // (a StringSet has no representation there); see AutoplayAddonPool.
    // [KEY_AUTOPLAY_ADDON_MODE] and [KEY_AUTOPLAY_ADDON_KEYS] sit in the
    // companion with the rest of the keys.
    fun getAutoplayAddonMode(context: Context): String =
        prefs(context).getString(KEY_AUTOPLAY_ADDON_MODE, null)
            ?: com.kennyb1201.kbstream.data.addon.AutoplayAddonPool.MODE_ALL

    fun getAutoplayAddonKeys(context: Context): String =
        prefs(context).getString(KEY_AUTOPLAY_ADDON_KEYS, null).orEmpty()

    /** The viewer's selection, normalised (see [AutoplayAddonPool.read]). */
    fun autoplayAddonSelection(
        context: Context
    ): com.kennyb1201.kbstream.data.addon.AutoplayAddonPool.Selection =
        com.kennyb1201.kbstream.data.addon.AutoplayAddonPool.read(
            getAutoplayAddonMode(context),
            getAutoplayAddonKeys(context)
        )

    fun setAutoplayAddonSelection(
        context: Context,
        selection: com.kennyb1201.kbstream.data.addon.AutoplayAddonPool.Selection
    ) {
        val chosen = selection.normalised()
        prefs(context).edit()
            .putString(KEY_AUTOPLAY_ADDON_MODE, chosen.mode)
            .putString(
                KEY_AUTOPLAY_ADDON_KEYS,
                com.kennyb1201.kbstream.data.addon.AutoplayAddonPool.encode(chosen)
            )
            .apply()
        // A synced pref: the other TV comes up with the same selection on its
        // next blob (the builder publishes this store's own keys).
        syncDisplayPrefsBlob(context)
    }

    // ── Stream ranker on/off (off = keep addon-provided order) ──────
    fun getUseStreamRanker(context: Context): Boolean =
        prefs(context).getBoolean(KEY_USE_STREAM_RANKER, true)

    fun setUseStreamRanker(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_USE_STREAM_RANKER, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Max auto-play quality ────────────────────────────────────────
    // A ceiling on the source auto-play picks (see AutoPlayQuality). The
    // picker still lists every source; only the automatic pick is constrained.
    //
    // DEVICE-LOCAL on purpose: what a box can decode is a property of that
    // box, not of the account - a 1080p ceiling chosen for a Fire TV Stick
    // says nothing about the phone in the same profile - so this stops at the
    // local revision like Poster Size and never rides the display-prefs blob.
    fun getMaxAutoPlayQuality(context: Context): Int =
        deviceInt(context, KEY_MAX_AUTO_PLAY_QUALITY, AutoPlayQuality.CAP_AUTO)

    fun setMaxAutoPlayQuality(context: Context, cap: Int) {
        writeDevicePref(context, KEY_MAX_AUTO_PLAY_QUALITY, cap)
        notifyDisplayPrefChanged()
    }

    /**
     * The range [KEY_AUTO_PLAY_WAIT_SEC] may hold, in whole seconds.
     *
     * It used to be three fixed chips - 4 / 10 / 20 - which is one choice too
     * few for a taste that has no natural steps: a viewer on a slow add-on wants
     * 25, and a viewer who cannot stand waiting wants 2. Any number in this
     * range is accepted, and the range is also what a stored value is clamped
     * into, so it is the only thing standing between a corrupt pref and a Play
     * press that waits minutes.
     */
    const val AUTO_PLAY_WAIT_SEC_MIN = 1
    const val AUTO_PLAY_WAIT_SEC_MAX = 30

    /** Ten seconds: the middle the three old chips bracketed. */
    const val AUTO_PLAY_WAIT_SEC_DEFAULT = 10

    /**
     * The values still offered as one-press chips beside the stepper.
     *
     * Kept because they are what most people pick - 4 is "start now", 20 is "I
     * would rather wait than start the wrong source", 10 is the middle - and a
     * chip is one press where the stepper is several. They are conveniences,
     * not the vocabulary: [getAutoPlayWaitSec] accepts any value in
     * [AUTO_PLAY_WAIT_SEC_MIN]..[AUTO_PLAY_WAIT_SEC_MAX].
     */
    val AUTO_PLAY_WAIT_SEC_QUICK_PICKS = listOf(4, 10, 20)

    /**
     * How long auto-play keeps collecting add-ons after the first startable
     * answer, in seconds.
     *
     * The read is clamped rather than trusted because this is a stored value: an
     * install that downgrades, a corrupt blob or a hand-edited pref must not be
     * able to turn the press of Play into a several-minute wait, and a zero must
     * not disable the grace and start on the very first answer either. A value
     * inside the range is obeyed exactly - 7 and 23 are both legal choices now,
     * which is what makes this a setting instead of three presets.
     */
    fun getAutoPlayWaitSec(context: Context): Int =
        clampAutoPlayWaitSec(
            readIntPref(context, KEY_AUTO_PLAY_WAIT_SEC, AUTO_PLAY_WAIT_SEC_DEFAULT)
        )

    /**
     * [seconds] brought into [AUTO_PLAY_WAIT_SEC_MIN]..[AUTO_PLAY_WAIT_SEC_MAX].
     *
     * Split out of the read/write pair so the domain rule is testable without a
     * Context (see AutoPlayWaitSettingTest): it is the whole guard against a
     * stored 0, a negative, or a value from another build turning Play into a
     * wait nobody asked for. Values inside the range pass through unchanged -
     * 7 and 23 are legal, which is what makes this a number and not a preset.
     */
    fun clampAutoPlayWaitSec(seconds: Int): Int =
        seconds.coerceIn(AUTO_PLAY_WAIT_SEC_MIN, AUTO_PLAY_WAIT_SEC_MAX)

    /** The same setting as a duration, for the resolver that spends it. */
    fun getAutoPlayWaitMs(context: Context): Long = getAutoPlayWaitSec(context) * 1_000L

    fun setAutoPlayWaitSec(context: Context, seconds: Int) {
        prefs(context).edit()
            .putInt(KEY_AUTO_PLAY_WAIT_SEC, clampAutoPlayWaitSec(seconds))
            .apply()
        notifyDisplayPrefChanged()
    }

    // ── Cellular data saver ────────────────────────────────────────
    //
    // On by default and device-local: it is a statement about THIS device's
    // connection (the same reasoning as the decode ceiling beside it), and the
    // app's standing cellular caution is that nothing large is spent on a data
    // plan without being asked for. What it does is narrow, not silent:
    //
    //  - auto-play's quality ceiling becomes 1080p while the connection is
    //    metered, so a phone does not open a 60 Mbps 4K file on its data plan;
    //  - the self-updater does not start a download on a metered connection.
    //
    // Everything else is untouched - the picker still lists every source, and
    // a manual press on a 4K row still plays it. Turning it off restores the
    // viewer's own ceiling everywhere.
    fun getCellularDataSaver(context: Context): Boolean =
        deviceBoolean(context, KEY_CELLULAR_DATA_SAVER, true)

    fun setCellularDataSaver(context: Context, enabled: Boolean) {
        writeDevicePref(context, KEY_CELLULAR_DATA_SAVER, enabled)
        notifyDisplayPrefChanged()
    }

    // ── KB folder layout pin ────────────────────────────────────────
    //
    // "Open in Grid" on a KB folder used to be visit-level state held by the
    // screen's ViewModel, so it survived a trip to a title's Detail page but
    // not leaving the folder: press Back and the same folder came back in the
    // layout its manifest asks for, which reads as the app forgetting a choice
    // the viewer had just made. The pin is the same press recorded against the
    // folder id, so the next visit opens the way the last one was left -
    // until the viewer turns it off, which is the only thing that clears it.
    private fun parseKbFolderGridPins(raw: String?): MutableMap<String, String> {
        val pins = LinkedHashMap<String, String>()
        if (raw.isNullOrBlank()) return pins
        runCatching {
            val obj = org.json.JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                pins[key] = obj.optString(key, "")
            }
        }
        return pins
    }

    private fun encodeKbFolderGridPins(pins: Map<String, String>): String {
        val obj = org.json.JSONObject()
        pins.toSortedMap().forEach { (key, value) -> obj.put(key, value) }
        return obj.toString()
    }

    /** The profile's stored per-folder grid pins (pinned folders only). */
    fun kbFolderGridPins(context: Context): Map<String, String> =
        parseKbFolderGridPins(prefs(context).getString(KEY_KB_FOLDER_GRID_PINS, null))
            .filterValues { it == "grid" }

    /**
     * Whether [folderId] is pinned to grid for the ACTIVE profile. The map's
     * entry (including a tombstone) wins; only a folder with no synced pin
     * falls back to the old device-local single value as its seed.
     */
    fun getKbFolderGridPin(context: Context, folderId: String): String? {
        if (folderId.isBlank()) return null
        val prefs = prefs(context)
        val pins = parseKbFolderGridPins(prefs.getString(KEY_KB_FOLDER_GRID_PINS, null))
        if (pins.containsKey(folderId)) {
            return folderId.takeIf { pins[folderId] == "grid" }
        }
        val legacy = prefs.getString(KEY_KB_FOLDER_GRID_PIN, null)
        return legacy?.takeIf { it == folderId }
    }

    fun setKbFolderGridPin(context: Context, folderId: String, pinned: Boolean) {
        if (folderId.isBlank()) return
        val prefs = prefs(context)
        val pins = parseKbFolderGridPins(prefs.getString(KEY_KB_FOLDER_GRID_PINS, null))
        // A tombstone is kept so an unpin on this device overrides a sibling's
        // older pinned map when the two are merged during sync.
        pins[folderId] = if (pinned) "grid" else ""
        val editor = prefs.edit().putString(KEY_KB_FOLDER_GRID_PINS, encodeKbFolderGridPins(pins))
        if (prefs.getString(KEY_KB_FOLDER_GRID_PIN, null) == folderId) {
            editor.remove(KEY_KB_FOLDER_GRID_PIN)
        }
        editor.apply()
        notifyDisplayPrefChanged()
    }

    /**
     * Merger for the synced per-folder pin map: local entries plus remote ones,
     * remote winning per folder. Keeping the union preserves a folder pinned on
     * the other TV while a tombstone from the incoming device still clears an
     * unpin that happened here.
     */
    fun mergeKbFolderGridPinMaps(localJson: String?, remoteJson: String?): String {
        val merged = parseKbFolderGridPins(localJson)
        merged.putAll(parseKbFolderGridPins(remoteJson))
        return encodeKbFolderGridPins(merged)
    }

    /**
     * The auto-play ceiling to use RIGHT NOW: the viewer's own choice, narrowed
     * to 1080p while the cellular data saver applies.
     *
     * Every auto-play call site reads this rather than
     * [getMaxAutoPlayQuality], so "what a box can decode" and "what this
     * connection should spend" cannot be honoured by only one of the five
     * screens that start a stream by themselves.
     */
    fun getEffectiveAutoPlayQuality(context: Context): Int {
        val chosen = getMaxAutoPlayQuality(context)
        if (!getCellularDataSaver(context)) return chosen
        if (!NetworkMetering.isMetered(context)) return chosen
        // A CEILING, not a default (spec D5): the saver caps what the
        // connection may spend at 1080p, so both ceilings above it narrow to
        // it - CAP_AUTO ("whatever is best") and an explicit 4K alike. Narrow
        // only the looser ones: an explicit 720p stays 720p, because a ceiling
        // never raises what the viewer already limited.
        return when (chosen) {
            AutoPlayQuality.CAP_AUTO, AutoPlayQuality.CAP_2160 -> AutoPlayQuality.CAP_1080
            else -> chosen
        }
    }

    // ── Binge group (Stremio behaviorHints.bingeGroup) ───────────────
    //
    // prefer  — when the next episode's sources load, put streams that
    //           belong to the previous episode's bingeGroup first so the
    //           auto-pick continues the same link/quality.
    // reuse   — if a matching group is NOT found, keep trying the previous
    //           episode's exact stream anyway (same addon / same name) on the
    //           theory that the provider just hasn't tagged the next file.
    // fallback— if neither group-match nor reuse produced a playable stream,
    //           fall back to the normal ranked top stream instead of stopping
    //           autoplay. When reuse is on, fallback only fires after reuse
    //           itself has failed.
    fun getBingeGroupPrefer(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BINGE_GROUP_PREFER, true)

    fun setBingeGroupPrefer(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BINGE_GROUP_PREFER, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    fun getBingeGroupReuse(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BINGE_GROUP_REUSE, true)

    fun setBingeGroupReuse(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BINGE_GROUP_REUSE, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    fun getBingeGroupFallback(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BINGE_GROUP_FALLBACK, true)

    fun setBingeGroupFallback(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BINGE_GROUP_FALLBACK, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── "Are you still there?" binge watchdog ────────────────────────
    // After N consecutive episodes that were auto-advanced (the user never
    // touched the remote), pause on a prompt so the app doesn't binge all
    // night unattended. Stored count lives in its own prefs file so it is
    // trivially resettable from anywhere.
    fun getStillTherePrompt(context: Context): Boolean =
        prefs(context).getBoolean(KEY_STILL_THERE_PROMPT, true)

    fun setStillTherePrompt(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_STILL_THERE_PROMPT, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    fun getStillThereEpisodes(context: Context): Long {
        val p = prefs(context)
        // Tolerant read: the sync applier writes numbers as Long, but older
        // builds wrote this key with putInt. getInt on a Long-stored value
        // (and getLong on an Int-stored one) throws ClassCastException —
        // which used to detonate mid-recomposition in Settings and kill the
        // app (Sentry ANDROID-A). Accept both storage types.
        return try {
            p.getLong(KEY_STILL_THERE_EPISODES, 3L)
        } catch (e: ClassCastException) {
            try {
                p.getInt(KEY_STILL_THERE_EPISODES, 3).toLong()
            } catch (_: Exception) {
                3L
            }
        }
    }

    fun setStillThereEpisodes(context: Context, episodes: Long) {
        prefs(context).edit().putLong(KEY_STILL_THERE_EPISODES, episodes).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── New-episode notifications ────────────────────────────────────
    // On by default: the checker only alerts for shows this profile already
    // watches, so the volume is inherently low. The toggle is synced with the
    // other behavior prefs ("am I a notifications person" is not device-
    // specific), while the per-show already-notified snapshot stays local.
    fun getNewEpisodeNotifications(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NOTIFY_NEW_EPISODES, true)

    /** Profile-scoped read for the reminder worker (every profile is covered). */
    fun getNewEpisodeNotificationsForProfile(context: Context, profileId: String): Boolean =
        prefs(context, profileId).getBoolean(KEY_NOTIFY_NEW_EPISODES, true)

    fun setNewEpisodeNotifications(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_NOTIFY_NEW_EPISODES, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    /**
     * "REMIND ME" alerts for live programs, delivered as system
     * notifications. On by default: pressing REMIND ME in the guide is already
     * an explicit request for an alert, and until now nothing delivered it
     * outside the guide screen.
     */
    fun getLiveReminderNotifications(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LIVE_REMINDER_NOTIFICATIONS, true)

    fun setLiveReminderNotifications(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_LIVE_REMINDER_NOTIFICATIONS, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Notification permission prompt ───────────────────────────────
    // Device-local on purpose and NOT part of the synced display blob: "this
    // phone has spent its one POST_NOTIFICATIONS prompt" is a fact about this
    // install's system dialog, not about the viewer. Syncing it would let a
    // sibling device skip its own prompt.
    private const val KEY_NOTIFICATION_PERMISSION_ASKED = "notification_permission_asked"

    fun getNotificationPermissionAsked(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NOTIFICATION_PERMISSION_ASKED, false)

    fun setNotificationPermissionAsked(context: Context, asked: Boolean) {
        prefs(context).edit().putBoolean(KEY_NOTIFICATION_PERMISSION_ASKED, asked).apply()
    }

    private const val BINGE_STATE_PREFS = "kbstream_binge_state"
    private const val KEY_CONSECUTIVE_AUTOPLAYS = "consecutive_autoplays"

    private fun bingeStatePrefs(context: Context): SharedPreferences =
        Prefs.file(context, com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(context, BINGE_STATE_PREFS))

    /** Episodes auto-advanced in a row without user input. */
    fun getConsecutiveAutoplays(context: Context): Int =
        bingeStatePrefs(context).getInt(KEY_CONSECUTIVE_AUTOPLAYS, 0)

    fun setConsecutiveAutoplays(context: Context, count: Int) {
        bingeStatePrefs(context)
            .edit().putInt(KEY_CONSECUTIVE_AUTOPLAYS, count.coerceAtLeast(0)).apply()
    }

    fun resetConsecutiveAutoplays(context: Context) {
        setConsecutiveAutoplays(context, 0)
    }

    // ── Tunneled playback ────────────────────────────────────────────
    fun getEnableTunneling(context: Context): Boolean =
        deviceBoolean(context, KEY_ENABLE_TUNNELING, false)

    fun setEnableTunneling(context: Context, enabled: Boolean) {
        writeDevicePref(context, KEY_ENABLE_TUNNELING, enabled)
    }

    // ── Match Content Frame Rate ────────────────────────────────────
    // Off by default: it changes what the whole panel does, so it is opted into
    // (see FrameRateMatcher).
    fun getMatchFrameRate(context: Context): Boolean =
        deviceBoolean(context, KEY_MATCH_FRAME_RATE, false)

    fun setMatchFrameRate(context: Context, enabled: Boolean) {
        writeDevicePref(context, KEY_MATCH_FRAME_RATE, enabled)
    }

    /**
     * Whether the panel's whole-number rate beats a fractional one that sits
     * closer to the content (audit AFR S1).
     *
     * 23.976 fps film is an exact multiple of both 23.976 Hz and 24.000 Hz, so
     * the ladder's closest-rate rule always asks for 23.976 - the mathematically
     * better answer (0.1% drift, one frame per 41 s). But the panel is what has
     * to present it, and the one field result that exists is film that still
     * judders with matching on. Arithmetic cannot separate those two, so this is
     * the lever that does: on, 24.000 Hz wins the tie inside a multiple (and
     * 30.000 over 29.970, the same shape). Film's 60 Hz pulldown fallback is a
     * later step and is not affected.
     *
     * Off by default, device-local, and only consulted while
     * [getMatchFrameRate] is on: which rates a panel handles well is a property
     * of that panel, so the answer comes from comparing two playbacks on the box
     * in question, never from a default. Not part of the display-prefs blob for
     * the same reason the toggle beside it is not.
     */
    fun getPreferWholeFrameRate(context: Context): Boolean =
        deviceBoolean(context, KEY_PREFER_WHOLE_FRAME_RATE, false)

    fun setPreferWholeFrameRate(context: Context, enabled: Boolean) {
        writeDevicePref(context, KEY_PREFER_WHOLE_FRAME_RATE, enabled)
    }

    // ── Picture-in-Picture ──────────────────────────────────────────
    fun getEnablePip(context: Context): Boolean =
        deviceBoolean(context, KEY_ENABLE_PIP, false)

    fun setEnablePip(context: Context, enabled: Boolean) {
        // No display-prefs push: `enable_pip` is EXCLUDED (a box that cannot do
        // PIP must not be switched on by another one's answer), so the push
        // published nothing (settings reorg U4).
        writeDevicePref(context, KEY_ENABLE_PIP, enabled)
    }

    // ── Playback engine ───────────────────────────────────────────────
    /**
     * Which engine plays a title, plus what happens when it fails. Read
     * through [com.kennyb1201.kbstream.data.player.PlayerEngine], which also
     * accounts for whether this device has the backup engine at all.
     *
     * Deliberately NOT part of syncDisplayPrefsBlob: whether a box can decode
     * a file is a property of that box, not of the account. Syncing this would
     * flip a Fire TV Stick onto MPV because a Shield was set to it.
     */
    fun getPlayerEngine(context: Context): Int =
        readIntPref(context, KEY_PLAYER_ENGINE, PLAYER_ENGINE_EXO)

    fun setPlayerEngine(context: Context, engine: Int) {
        prefs(context).edit().putInt(KEY_PLAYER_ENGINE, engine).apply()
    }

    /**
     * Open ANIME titles in MPV even when the engine above is ExoPlayer.
     *
     * Anime is where the backup engine earns its place on a TV: libass renders
     * the fansub ASS/SSA typesetting the way it was authored, and libmpv's
     * FFmpeg decoders play the 10-bit/Hi10P and 4:4:4 profiles release groups
     * ship, which a box's MediaCodec list frequently refuses (or hands out and
     * then fails on). Detection is AnimeDetect's job and the decision is
     * PlayerEngine.prefersMpvForLaunch's (both in data/player), which is where
     * the launch's anime verdict is finally applied.
     *
     * Off by default. Deliberately NOT part of syncDisplayPrefsBlob, for the
     * same reason the engine itself is not: what a box can decode is a
     * property of that box, so turning this on for the living-room Shield must
     * not flip a Fire TV Stick onto MPV.
     */
    fun getMpvForAnime(context: Context): Boolean =
        // G4: ON for profiles that never set it; an explicit OFF is stored and
        // preserved (defaultValue only applies while the key is absent).
        prefs(context).getBoolean(KEY_MPV_FOR_ANIME, true)

    fun setMpvForAnime(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_MPV_FOR_ANIME, enabled).apply()
    }

    /**
     * Open 24 fps titles at 1080p and below in MPV even when the engine above is
     * ExoPlayer.
     *
     * The case this exists for is the panel, not the codec: a TCL (field,
     * 2026-11-23) exposes only 60 Hz and 30 Hz modes, so a 24 fps file sits on
     * 60 Hz with 3:2 pulldown judder while the decoder is keeping up perfectly -
     * and the same file is smooth in MPV, whose own presentation timing paces it
     * cleanly. 4K, Dolby Vision, live TV, DRM and HLS sources stay on ExoPlayer;
     * the file's rate and height are read from its own head before play (see
     * PlayerEngine.prefersMpvForLaunch), never from a release name.
     *
     * Off by default. Deliberately NOT part of syncDisplayPrefsBlob, for the same
     * reason the anime row is not: what a box can decode is a property of that
     * box, so turning this on for the TCL must not flip the phone or a Fire TV
     * Stick onto MPV.
     */
    fun getMpvFor24Fps1080(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MPV_FOR_24FPS_1080, false)

    fun setMpvFor24Fps1080(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_MPV_FOR_24FPS_1080, enabled).apply()
    }

    /**
     * Which video output the MPV engine opens with — the knob for the 6.51
     * mpvlibAndroid swap's black screens.
     *
     * That library swap fixed black screen on one box and introduced it on
     * another: with `vo=gpu` + `gpu-context=android` the Fire TV Stick 4K Plus
     * (MediaTek) decodes and plays audio but never gets a frame onto the
     * Surface, so the video output has to be chosen per device. (The
     * `updateAcquireFence: Did not find frame` line those reports quote is the
     * platform's, not mpv's and not SurfaceFlinger's, and it reports frames
     * being queued rather than lost — see
     * [com.kennyb1201.kbstream.ui.player.MpvPlayerView.publishAttachedSurfaceSize].) [com.kennyb1201.kbstream.ui.player.MpvVideoOutput]
     * owns that choice; this is only where the override is stored. [MPV_VO_AUTO]
     * leaves it to that device table, and the three explicit modes are what lets
     * a viewer cycle the options on the box itself to find one that works —
     * which is the whole field test for the row.
     *
     * Device-local, deliberately NOT part of syncDisplayPrefsBlob: which video
     * output a GPU can deliver frames with is a property of that box, exactly
     * like the decoders beside it, so syncing it would drag one TV's working
     * configuration onto a box that black-screens with it.
     */
    fun getMpvVoMode(context: Context): String =
        deviceString(context, KEY_MPV_VO, MPV_VO_AUTO)
            .takeIf { it in MPV_VO_MODES }
            ?: MPV_VO_AUTO

    fun setMpvVoMode(context: Context, mode: String) {
        writeDevicePref(
            context,
            KEY_MPV_VO,
            mode.takeIf { it in MPV_VO_MODES } ?: MPV_VO_AUTO
        )
    }

    /**
     * MPV hardware/software decode choice (Batch E5). Per-profile-device until
     * Batch F moves it to the true device store: the choice describes what this
     * box's decoders can do, so it persists across sessions here but never
     * syncs. Default true (hardware), with Software surviving new sessions on
     * boxes whose decoder pool is wedged.
     */
    fun getMpvHardwareDecoding(context: Context): Boolean =
        deviceBoolean(context, KEY_MPV_HWDEC_ENABLED, true)

    fun setMpvHardwareDecoding(context: Context, enabled: Boolean) {
        writeDevicePref(context, KEY_MPV_HWDEC_ENABLED, enabled)
    }

    /** The app version code that last failed to load libmpv on this device, or null. */
    fun getMpvUnavailableVersion(context: Context): Int? =
        devicePrefs(context).getInt(KEY_MPV_UNAVAILABLE_VERSION, -1)
            .takeIf { it > 0 }

    fun setMpvUnavailableVersion(context: Context, versionCode: Int) {
        devicePrefs(context).edit()
            .putInt(KEY_MPV_UNAVAILABLE_VERSION, versionCode)
            .apply()
    }

    fun clearMpvUnavailableVersion(context: Context) {
        devicePrefs(context).edit().remove(KEY_MPV_UNAVAILABLE_VERSION).apply()
    }

    /**
     * The app the External engine hands a title to (package name), or null
     * when nothing has been chosen yet. Read through
     * [com.kennyb1201.kbstream.data.player.ExternalPlayer], which resolves a
     * stored choice that is no longer installed back to a real one.
     */
    fun getExternalPlayerPackage(context: Context): String? =
        prefs(context).getString(KEY_EXTERNAL_PLAYER_PACKAGE, null)
            ?.takeIf { it.isNotBlank() }

    /**
     * Remembers which app plays externally, along with its display name so the
     * settings row can say "VLC" instead of a package name - and so a player
     * that has since been uninstalled can still be named in the UI.
     */
    fun setExternalPlayer(context: Context, packageName: String?, label: String?) {
        prefs(context).edit()
            .putString(KEY_EXTERNAL_PLAYER_PACKAGE, packageName)
            .putString(KEY_EXTERNAL_PLAYER_LABEL, label)
            .apply()
    }

    /** The AniList username whose public anime list is read, or null. */
    fun getAniListUsername(context: Context): String? =
        prefs(context).getString(KEY_ANILIST_USERNAME, null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    /** Raw stored value: null never set, "" tombstone, otherwise the name. */
    fun rawAniListUsername(context: Context): String? =
        prefs(context).getString(KEY_ANILIST_USERNAME, null)

    /**
     * Saves - or, with a blank value, forgets - the AniList username.
     *
     * The username is the profile's anime identity, not this device's: the
     * legs read it on every device that shares the account, so it rides the
     * display blob (spec 2026-11-29). A clear is written as the EMPTY STRING,
     * never as a removal - a removed key is absent from the payload, so the
     * sibling would keep its stale name forever; "" is the tombstone, and
     * [getAniListUsername] already reads it as absent.
     */
    fun setAniListUsername(context: Context, username: String?) {
        prefs(context).edit()
            .putString(KEY_ANILIST_USERNAME, username?.trim().orEmpty())
            .apply()
        syncDisplayPrefsBlob(context)
    }

    /** The Kitsu username whose public anime library is read, or null. */
    fun getKitsuUsername(context: Context): String? =
        prefs(context).getString(KEY_KITSU_USERNAME, null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    fun rawKitsuUsername(context: Context): String? =
        prefs(context).getString(KEY_KITSU_USERNAME, null)

    /**
     * Saves - or, with a blank value, forgets - the Kitsu username.
     *
     * The AniList twin's rules, for its reasons: it syncs, and a clear is an
     * empty string rather than a missing key (see [setAniListUsername]).
     */
    fun setKitsuUsername(context: Context, username: String?) {
        prefs(context).edit()
            .putString(KEY_KITSU_USERNAME, username?.trim().orEmpty())
            .apply()
        syncDisplayPrefsBlob(context)
    }

    /** The remembered app's display name, or null when none is chosen. */
    fun getExternalPlayerLabel(context: Context): String? =
        prefs(context).getString(KEY_EXTERNAL_PLAYER_LABEL, null)
            ?.takeIf { it.isNotBlank() }

    /**
     * An app the viewer picked by hand for external playback, or null when the
     * engine should go by what the probe found.
     *
     * Device-local like the pick beside it, and stored separately for a reason:
     * this one exists for an app the probe CANNOT see - a TV build whose
     * manifest declares no video request at all - so it is not a remembered
     * probe match, it is an override of the probe. Clearing it has to fall back
     * to detection rather than forget both, which is why it is not simply
     * written through [setExternalPlayer].
     */
    fun getCustomExternalPlayerPackage(context: Context): String? =
        prefs(context).getString(KEY_CUSTOM_EXTERNAL_PLAYER_PACKAGE, null)
            ?.takeIf { it.isNotBlank() }

    /** The hand-picked app's display name, or null when none is picked. */
    fun getCustomExternalPlayerLabel(context: Context): String? =
        prefs(context).getString(KEY_CUSTOM_EXTERNAL_PLAYER_LABEL, null)
            ?.takeIf { it.isNotBlank() }

    /**
     * Remembers - or, with a null package, forgets - the hand-picked app.
     *
     * The label is kept beside the package for the same reason the probe's pick
     * keeps one: the settings row has to name the choice, and it has to keep
     * naming it after the app is uninstalled, when the package can no longer be
     * resolved to anything.
     */
    fun setCustomExternalPlayer(context: Context, packageName: String?, label: String?) {
        prefs(context).edit()
            .putString(KEY_CUSTOM_EXTERNAL_PLAYER_PACKAGE, packageName)
            .putString(KEY_CUSTOM_EXTERNAL_PLAYER_LABEL, label)
            .apply()
    }

    /**
     * Ask which app to use for every playback instead of going straight to the
     * remembered one. Off by default: a box with one player installed should
     * just play.
     */
    fun getExternalPlayerAsk(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXTERNAL_PLAYER_ASK, false)

    fun setExternalPlayerAsk(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EXTERNAL_PLAYER_ASK, enabled).apply()
    }

    /**
     * Treat a return from the external player as the end of the title.
     *
     * A hand-off's playhead is a wall-clock estimate unless the player reports
     * one of its own - VLC reports nothing at all. Pause or scrub for the
     * credits and the estimate comes back short of the completion threshold on
     * a title that really was watched to the end, which meant no Up Next /
     * because-you-watched card and no "watched" mark. With this on, the return
     * itself is taken as finishing the title. Off by default: a title backed out
     * of early counts as finished too, so it is only worth turning on if you
     * watch external titles through to the end.
     */
    fun getExternalTrustReturn(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXTERNAL_TRUST_RETURN, false)

    fun setExternalTrustReturn(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EXTERNAL_TRUST_RETURN, enabled).apply()
    }

    // ── Decoder priority (KB-style) ───────────────────────────────
    // Audio decoder priority (KB-style): position of the FFmpeg audio
    // extension relative to MediaCodec.
    // 0 = Device decoders only (no FFmpeg audio)
    // 1 = Prefer device decoders (FFmpeg fallback behind MediaCodec)
    // 2 = Prefer app decoders (FFmpeg audio first; decodes DTS/TrueHD)
    const val AUDIO_DECODER_DEVICE_ONLY = 0
    const val AUDIO_DECODER_PREFER_DEVICE = 1
    const val AUDIO_DECODER_PREFER_APP = 2

    private fun migrateDecoderPrefs(context: Context) {
        val device = devicePrefs(context)
        if (device.contains(KEY_AUDIO_DECODER)) return
        val sp = prefs(context)
        val audio = when {
            sp.contains(KEY_AUDIO_DECODER) -> sp.getInt(KEY_AUDIO_DECODER, AUDIO_DECODER_PREFER_DEVICE)
            sp.contains(KEY_DECODER_PRIORITY) -> when (sp.getInt(KEY_DECODER_PRIORITY, 1)) {
                0 -> AUDIO_DECODER_DEVICE_ONLY
                2 -> AUDIO_DECODER_PREFER_APP
                else -> AUDIO_DECODER_PREFER_DEVICE
            }
            sp.contains(KEY_DECODER_MODE) -> when (sp.getInt(KEY_DECODER_MODE, 0)) {
                1 -> AUDIO_DECODER_PREFER_APP
                else -> AUDIO_DECODER_PREFER_DEVICE
            }
            else -> return
        }
        device.edit().putInt(KEY_AUDIO_DECODER, audio.coerceIn(0, 2)).apply()
        if (sp.contains(KEY_VIDEO_DECODER) || sp.contains(KEY_DECODER_PRIORITY) ||
            sp.contains(KEY_DECODER_MODE)
        ) {
            sp.edit()
                .remove(KEY_VIDEO_DECODER)
                .remove(KEY_DECODER_PRIORITY)
                .remove(KEY_DECODER_MODE)
                .apply()
        }
    }

    fun getAudioDecoder(context: Context): Int {
        migrateDecoderPrefs(context)
        return devicePrefs(context).getInt(KEY_AUDIO_DECODER, AUDIO_DECODER_PREFER_DEVICE)
    }

    fun setAudioDecoder(context: Context, priority: Int) {
        writeDevicePref(context, KEY_AUDIO_DECODER, priority.coerceIn(0, 2))
    }

    // ── Audio downmix / dialogue / volume ────────────────────────────────
    // The global defaults for the app's own PCM audio path (see
    // AudioDownmixProcessor). A title can override all three from the player's
    // panel; those live in PlayerTitlePrefs, which falls back to these.
    //
    //   downmix: 0 = Auto (leave the layout to the device/HAL), 2 = stereo,
    //            6 = 5.1
    //   dialogue: 0 = off, 1..DIALOGUE_MAX = stacked center/phantom-center
    //             lifts, set with the player panel's and the settings screen's
    //             own ± steppers (levels 1 and 2 are the old "Low" and "High")
    //   volume: overall gain in dB, 0-15, applied with the limiter
    fun getAudioDownmix(context: Context): Int =
        deviceInt(context, KEY_AUDIO_DOWNMIX, AudioDefaults.DOWNMIX_AUTO)

    fun setAudioDownmix(context: Context, target: Int) {
        writeDevicePref(
            context,
            KEY_AUDIO_DOWNMIX,
            when (target) {
                AudioDefaults.DOWNMIX_STEREO -> AudioDefaults.DOWNMIX_STEREO
                AudioDefaults.DOWNMIX_SURROUND -> AudioDefaults.DOWNMIX_SURROUND
                else -> AudioDefaults.DOWNMIX_AUTO
            }
        )
    }

    /**
     * The top of the scale comes from [AudioDefaults.DIALOGUE_MAX], not a
     * literal: levels 1 and 2 are the "Low" and "High" this used to offer, so a
     * stored value keeps the exact meaning it had, and a value written by a
     * newer build is clamped by the same ceiling the UI steps to.
     */
    fun getAudioDialogueBoost(context: Context): Int =
        deviceInt(context, KEY_AUDIO_DIALOGUE_BOOST, 0)
            .coerceIn(0, AudioDefaults.DIALOGUE_MAX)

    fun setAudioDialogueBoost(context: Context, level: Int) {
        writeDevicePref(
            context,
            KEY_AUDIO_DIALOGUE_BOOST,
            level.coerceIn(0, AudioDefaults.DIALOGUE_MAX)
        )
    }

    fun getAudioVolumeBoostDb(context: Context): Int =
        deviceInt(context, KEY_AUDIO_VOLUME_BOOST_DB, 0).coerceIn(0, 15)

    fun setAudioVolumeBoostDb(context: Context, db: Int) {
        writeDevicePref(context, KEY_AUDIO_VOLUME_BOOST_DB, db.coerceIn(0, 15))
    }

    /**
     * Night Mode: compresses the mix's dynamic range, so quiet passages (whispers,
     * dialogue under score) come up and loud peaks come down at a fixed TV volume.
     *
     * Off by default, and applied by each engine through the audio path it already
     * owns (the Exo chain's compressor, MPV's `dynaudnorm` filter) - neither is a
     * dialogue boost or a volume boost, and it stacks with both.
     *
     * SYNCED, unlike the three tuning keys above it: it is a viewing preference
     * about content (some mixes are unwatchable at night), not an answer about
     * this room's speakers, so flipping it on the phone must reach the TV. See
     * `PrefsPayloadBuilder.SYNCED_PREF_KEYS`.
     */
    fun getAudioNightMode(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUDIO_NIGHT_MODE, false)

    fun setAudioNightMode(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUDIO_NIGHT_MODE, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    /**
     * C5: Night Mode strength, per-profile synced with the toggle. Missing or
     * corrupt values fall back to Standard, the original curve.
     */
    fun getAudioNightStrength(context: Context): String {
        val raw = prefs(context).getString(KEY_AUDIO_NIGHT_STRENGTH, AUDIO_NIGHT_STRENGTH_STANDARD)
            ?.trim()
            ?.lowercase()
        return if (raw != null && raw in AUDIO_NIGHT_STRENGTH_VALUES) {
            raw
        } else {
            AUDIO_NIGHT_STRENGTH_STANDARD
        }
    }

    fun setAudioNightStrength(context: Context, strength: String) {
        val normalized = strength.trim().lowercase()
            .takeIf { it in AUDIO_NIGHT_STRENGTH_VALUES }
            ?: AUDIO_NIGHT_STRENGTH_STANDARD
        prefs(context).edit().putString(KEY_AUDIO_NIGHT_STRENGTH, normalized).apply()
        syncDisplayPrefsBlob(context)
    }

    fun observeAudioNightStrength(context: Context): Flow<String> = callbackFlow {
        val store = prefs(context)
        fun current(): String {
            val raw = store.getString(KEY_AUDIO_NIGHT_STRENGTH, AUDIO_NIGHT_STRENGTH_STANDARD)
                ?.trim()?.lowercase()
            return if (raw != null && raw in AUDIO_NIGHT_STRENGTH_VALUES) {
                raw
            } else {
                AUDIO_NIGHT_STRENGTH_STANDARD
            }
        }
        trySend(current())
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == KEY_AUDIO_NIGHT_STRENGTH) trySend(current())
        }
        store.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { store.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    /**
     * C6: visual night is its own synced per-profile setting, default OFF. It
     * never reads or writes the audio Night Mode key.
     */
    fun getVisualNightEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_VISUAL_NIGHT_ENABLED, false)

    fun setVisualNightEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_VISUAL_NIGHT_ENABLED, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    fun getVisualNightDim(context: Context): Int =
        prefs(context).getInt(KEY_VISUAL_NIGHT_DIM, 30).coerceIn(0, 60)

    fun setVisualNightDim(context: Context, percent: Int) {
        prefs(context).edit().putInt(KEY_VISUAL_NIGHT_DIM, percent.coerceIn(0, 60)).apply()
        syncDisplayPrefsBlob(context)
    }

    fun getVisualNightWarmth(context: Context): Int =
        prefs(context).getInt(KEY_VISUAL_NIGHT_WARMTH, 35).coerceIn(0, 100)

    fun setVisualNightWarmth(context: Context, percent: Int) {
        prefs(context).edit().putInt(KEY_VISUAL_NIGHT_WARMTH, percent.coerceIn(0, 100)).apply()
        syncDisplayPrefsBlob(context)
    }

    fun getVisualNightScheduleStart(context: Context): Int =
        prefs(context).getInt(KEY_VISUAL_NIGHT_SCHEDULE_START, 0).coerceIn(0, 1439)

    fun setVisualNightScheduleStart(context: Context, minutes: Int) {
        prefs(context).edit().putInt(KEY_VISUAL_NIGHT_SCHEDULE_START, minutes.coerceIn(0, 1439)).apply()
        syncDisplayPrefsBlob(context)
    }

    fun getVisualNightScheduleEnd(context: Context): Int =
        prefs(context).getInt(KEY_VISUAL_NIGHT_SCHEDULE_END, 0).coerceIn(0, 1439)

    fun setVisualNightScheduleEnd(context: Context, minutes: Int) {
        prefs(context).edit().putInt(KEY_VISUAL_NIGHT_SCHEDULE_END, minutes.coerceIn(0, 1439)).apply()
        syncDisplayPrefsBlob(context)
    }

    fun observeVisualNight(context: Context): Flow<Boolean> = callbackFlow {
        val store = prefs(context)
        fun current(): Boolean = store.getBoolean(KEY_VISUAL_NIGHT_ENABLED, false)
        trySend(current())
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == KEY_VISUAL_NIGHT_ENABLED) trySend(current())
        }
        store.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { store.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    const val AUDIO_NIGHT_STRENGTH_GENTLE = "gentle"
    const val AUDIO_NIGHT_STRENGTH_STANDARD = "standard"
    const val AUDIO_NIGHT_STRENGTH_STRONG = "strong"
    private val AUDIO_NIGHT_STRENGTH_VALUES = setOf(
        AUDIO_NIGHT_STRENGTH_GENTLE,
        AUDIO_NIGHT_STRENGTH_STANDARD,
        AUDIO_NIGHT_STRENGTH_STRONG
    )

    /**
     * Watches the synced Night Mode value so a change pulled from another
     * device is applied to a live player session instead of waiting for the
     * next title. The same callbackFlow shape as the screensaver settings.
     */
    fun observeAudioNightMode(context: Context): Flow<Boolean> = callbackFlow {
        val store = prefs(context)
        fun current(): Boolean = store.getBoolean(KEY_AUDIO_NIGHT_MODE, false)
        trySend(current())
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == KEY_AUDIO_NIGHT_MODE) {
                trySend(current())
            }
        }
        store.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { store.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    /**
     * Decode-vs-passthrough (see [com.kennyb1201.kbstream.ui.player.PlayerAudioTuning.requiresDecode]).
     * Auto by default, so an untouched install behaves exactly as it did:
     * bitstream to a capable receiver unless the app's own audio tuning is
     * switched on, at which point the sink must carry PCM for that tuning to be
     * audible.
     */
    fun getAudioOutput(context: Context): Int =
        deviceInt(context, KEY_AUDIO_OUTPUT, AudioDefaults.AUDIO_OUTPUT_AUTO)
            .coerceIn(
                AudioDefaults.AUDIO_OUTPUT_AUTO,
                AudioDefaults.AUDIO_OUTPUT_DECODE
            )

    fun setAudioOutput(context: Context, mode: Int) {
        writeDevicePref(
            context,
            KEY_AUDIO_OUTPUT,
            mode.coerceIn(
                AudioDefaults.AUDIO_OUTPUT_AUTO,
                AudioDefaults.AUDIO_OUTPUT_DECODE
            )
        )
    }

    // ── Dolby Vision compatibility ─────────────────────────────────────
    // 0 = "P7 → 8.1" (Auto): convert dual-layer Profile 7 (dvcc-declared, or
    //     sniffed in-band on plain-HEVC remuxes) to Profile 8.1 in the
    //     bitstream so it plays through the hardware HEVC decoder on Dolby
    //     Vision displays that accept 8.1 but not Blu-ray P7. Every other DV
    //     profile (4/5/8) passes through untouched so a Dolby-Vision display
    //     plays it as real Dolby Vision — unless the P5 → 8.1 toggle below is
    //     on, which converts P5 (ICtCp) to 8.1 too.
    // 1 = None: pass streams through untouched (for devices that handle DV
    //     natively, or to compare against the default behavior).
    // 3 = Strip All: rewrite every DV profile — 4/5/7/8 — for TVs without
    //     Dolby Vision. P5 is a best-effort plain-HEVC fallback (no HDR10
    //     base, colors may be off).
    // The P5 → 8.1 conversion is an independent toggle that composes with the
    // "P7 → 8.1" mode: when on, P5 is converted to Profile 8.1 in the
    // bitstream (RPU metadata rewritten per dovi_tool convert mode 2,
    // enhancement layer dropped, single-layer VPS, codec dvhe/dvh1.08) for
    // Dolby Vision displays that accept 8.1 but not ICtCp P5. It is ignored
    // in "None" and "Strip All" modes. P5 pixels stay ICtCp in the stream —
    // the GLES shader / FFmpeg color path converts them for display. P4/P8
    // are never 8.1-converted; they follow the mode (Strip All strips them to
    // HDR10, otherwise they pass through as native DV).
    // HDR10+ (ST 2094-40) stripping is a separate toggle: getStripHdr10Plus.
    /**
     * Playback engines. EXO is the default and still falls back to MPV when a
     * stream cannot be opened; EXO_ONLY exists for a box with good decoders, so
     * "it failed" stays "it failed" instead of changing player mid-title.
     */
    const val PLAYER_ENGINE_EXO = 0
    const val PLAYER_ENGINE_EXO_ONLY = 1
    const val PLAYER_ENGINE_MPV = 2

    /**
     * Hand the title to an installed external video app (VLC, MX Player, ...)
     * instead of playing it in-app. The session is still ours: the wrapper
     * activity records the playhead, scrobbles and raises the same end-of-
     * episode panels when the title finishes. See ExternalPlayerActivity.
     */
    const val PLAYER_ENGINE_EXTERNAL = 3

    /**
     * The MPV engine's video output, stored as [getMpvVoMode]. [MPV_VO_AUTO] is
     * the device-specific default (see MpvVideoOutput); the other three are the
     * explicit modes the settings row offers for finding a working
     * configuration on a box that black-screens.
     */
    const val MPV_VO_AUTO = "auto"

    /**
     * The GPU output's stored name. It is `gpu` and NOT `gpu-next`, even though
     * the `vo` this resolves to is `gpu-next` (see [MpvVideoOutput]): these
     * strings are written to disk, so renaming one resets the setting on every
     * install and orphans whatever was stored. The stored name is the user's
     * name for "the GPU output"; which mpv output that is, is
     * [MpvVideoOutput]'s to decide.
     */
    const val MPV_VO_GPU = "gpu"
    const val MPV_VO_MEDIACODEC_EMBED = "mediacodec_embed"
    const val MPV_VO_GPU_VULKAN = "gpu-vulkan"

    /**
     * The `vo` the GPU path actually opens: `gpu-next`, mpv's libplacebo
     * renderer and the one the linked AAR is built for (`-Ddovi=enabled`). Kept
     * beside [MPV_VO_GPU] so the stored name and the mpv output it resolves to
     * are visible in one place.
     */
    const val MPV_VO_GPU_NEXT = "gpu-next"

    /**
     * Every value [getMpvVoMode] will store or read back. A stored value outside
     * this list reads as [MPV_VO_AUTO] rather than being handed to mpv as a
     * `vo` it has no implementation for.
     */
    val MPV_VO_MODES = listOf(
        MPV_VO_AUTO,
        MPV_VO_GPU,
        MPV_VO_MEDIACODEC_EMBED,
        MPV_VO_GPU_VULKAN
    )

    const val DV_COMPAT_AUTO = 0
    const val DV_COMPAT_OFF = 1
    // Legacy value of the old "Auto + strip HDR10+" mode. Kept so prefs from
    // earlier builds migrate cleanly — reading it now behaves as the "P7 →
    // 8.1" mode with the HDR10+ strip toggle turned on.
    const val DV_COMPAT_AUTO_HDR10_PLUS_LEGACY = 2
    const val DV_COMPAT_ALL = 3
    // Legacy value of the old combined "8.1" mode (converted both P5 and P7).
    // Reading it now migrates to the "P7 → 8.1" mode with the P5 → 8.1
    // toggle on.
    const val DV_COMPAT_TO_81 = 4

    fun getDvCompatMode(context: Context): Int {
        // Batch F1: the DV mode is device-store state. A fresh install has
        // neither store populated and reads Auto without writing anything.
        val mode = deviceInt(context, KEY_DV_COMPAT_MODE, DV_COMPAT_AUTO)
        if (mode == DV_COMPAT_AUTO_HDR10_PLUS_LEGACY) {
            writeDevicePref(context, KEY_DV_COMPAT_MODE, DV_COMPAT_AUTO)
            writeDevicePref(context, KEY_STRIP_HDR10_PLUS, true)
            // Mirror the migration into the active profile for pre-F tests and
            // any stale reader that still looks at the legacy per-profile key.
            prefs(context).edit()
                .putInt(KEY_DV_COMPAT_MODE, DV_COMPAT_AUTO)
                .putBoolean(KEY_STRIP_HDR10_PLUS, true)
                .apply()
            return DV_COMPAT_AUTO
        }
        if (mode == DV_COMPAT_TO_81) {
            writeDevicePref(context, KEY_DV_COMPAT_MODE, DV_COMPAT_AUTO)
            writeDevicePref(context, KEY_CONVERT_P7_TO_81, true)
            writeDevicePref(context, KEY_CONVERT_P5_TO_81, true)
            prefs(context).edit()
                .putInt(KEY_DV_COMPAT_MODE, DV_COMPAT_AUTO)
                .putBoolean(KEY_CONVERT_P7_TO_81, true)
                .putBoolean(KEY_CONVERT_P5_TO_81, true)
                .apply()
            return DV_COMPAT_AUTO
        }
        return mode
    }

    fun setDvCompatMode(context: Context, mode: Int) {
        writeDevicePref(context, KEY_DV_COMPAT_MODE, mode)
        // Touching the DV mode is the user's "try again" — drop the learned
        // device capability so the next DV title probes passthrough afresh
        // (see getDvPassthroughFailedAt).
        devicePrefs(context).edit().remove(KEY_DV_PASSTHROUGH_FAILED_AT).apply()
    }

    // ── Learned Dolby Vision capability of THIS box ───────────────────────
    // Some devices advertise a video/dolby-vision decoder, report
    // format_supported=YES, and then fail the DV decoder on the first frame
    // (TCL/Realtek: OMX_ErrorInsufficientResources, 0x80001000). That is a
    // property of the hardware, not of the file, so the player records when it
    // happened and lets the auto mode start DV titles stripped instead of
    // repeating the failed attempt on every viewing. The timestamp (not a
    // bool) keeps it self-healing: DolbyVisionCompat
    // .DV_PASSTHROUGH_FAILURE_TTL_MS decides when to probe again, and changing
    // the DV mode clears it outright.
    fun getDvPassthroughFailedAt(context: Context): Long =
        deviceLong(context, KEY_DV_PASSTHROUGH_FAILED_AT, 0L)

    fun setDvPassthroughFailedAt(context: Context, atMillis: Long) {
        writeDevicePref(context, KEY_DV_PASSTHROUGH_FAILED_AT, atMillis)
    }

    fun clearDvPassthroughFailure(context: Context) {
        if (getDvPassthroughFailedAt(context) == 0L) return
        devicePrefs(context).edit().remove(KEY_DV_PASSTHROUGH_FAILED_AT).apply()
    }

    // ── Per-profile 8.1 conversion toggles ───────────────────────────────
    // P7 → 8.1 is now the "P7 → 8.1" mode itself (DV_COMPAT_AUTO), not a
    // separate UI toggle: it relabels the profile digits, drops the enhancement
    // layer and re-emits the RPUs as 8.1 metadata, which is a real conversion
    // because Profile 7's base layer is HDR10. The P5 toggle below composes
    // with that mode, but P5 is handled differently — see getConvertP5To81.
    // Ignored in "None" and "Strip All" modes. The stored P7 flag is kept only
    // for legacy-pref migration (the old combined "8.1" mode); DV_COMPAT_AUTO
    // always implies P7 → 8.1.
    /**
     * Effective state of the P5 conversion: "this session rewrites Profile 5
     * tracks".
     *
     * Profile 5 is single-layer ICtCp and has no HDR10 base layer, so no
     * bitstream-level rewrite can change its pixels — showing them as Rec.2020
     * PQ is what a green and purple picture is. The conversion is therefore only
     * ever done as a *strip* to plain HEVC with the GPU color path engaged (see
     * [getP5GlesCorrection] and p5GlesPathWanted in the player), never as the
     * Profile 8.1 relabel it used to be.
     *
     * That conversion is required, not optional, on a device with no Dolby
     * Vision decoder to play P5 for us: such a box renders ICtCp as Rec.2020 PQ
     * however the track is advertised, so passing it through cannot produce a
     * correct picture. On a device that does advertise a Dolby Vision decoder,
     * only the user's toggle triggers it — P5 otherwise plays natively as Dolby
     * Vision, which is the best picture that device can show. (Ignored in
     * "None" — byte-exact playback — and in "Strip All", which converts P5
     * anyway.)
     */
    fun getConvertP5To81(context: Context): Boolean {
        if (deviceBoolean(context, KEY_CONVERT_P5_TO_81, false)) return true
        return isP5ConversionRequired(context)
    }

    /**
     * True when this device cannot play Profile 5 as provided — it advertises no
     * Dolby Vision decoder, so the ICtCp planes have to be converted on the GPU.
     * The P5 conversion is implied (and its settings switch locked on) whenever
     * this holds, because passthrough cannot produce a correct picture here:
     * ICtCp rendered as Rec.2020 PQ is green and purple.
     */
    fun isP5ConversionRequired(context: Context): Boolean =
        getDvCompatMode(context) == DV_COMPAT_AUTO &&
            !com.kennyb1201.kbstream.data.player.DolbyVisionCapability.supportsNativeDolbyVision

    fun setConvertP5To81(context: Context, enabled: Boolean) {
        writeDevicePref(context, KEY_CONVERT_P5_TO_81, enabled)
    }

    /**
     * Effective state of the P5 raw-plane GLES color path. It is no longer a
     * user choice — there is no settings switch for it any more, because as a
     * standalone toggle it could only misfire:
     *
     *  - with P5 left as Dolby Vision there is no stripped HEVC track for the
     *    plane renderer to claim (it only takes video/hevc), so the switch did
     *    nothing; and
     *  - in "None" it hid the player view with nothing able to feed the GL
     *    view — a black screen with audio.
     *
     * So it runs exactly while a P5 conversion does: Strip All, the P5 → HDR10
     * toggle, or a device with no Dolby Vision decoder to play Profile 5 (see
     * [getConvertP5To81]). The stored legacy flag is intentionally ignored; the
     * key is kept only so an existing install's prefs stay readable.
     */
    fun getP5GlesCorrection(context: Context): Boolean {
        val mode = getDvCompatMode(context)
        if (mode == DV_COMPAT_OFF) return false
        return mode == DV_COMPAT_AUTO && getConvertP5To81(context)
    }

    // ── HDR10+ (ST 2094-40) stripping ──────────────────────────────────
    // Independent of the DV mode above: removes dynamic HDR10+ metadata from
    // plain-HEVC (HDR10+ without DV) and DV-converted streams, for displays
    // that black-screen on HDR10+ content. Works alongside the P7 → 8.1 and
    // Strip All modes; in None mode it strips HDR10+ only and never touches DV.
    fun getStripHdr10Plus(context: Context): Boolean =
        deviceBoolean(context, KEY_STRIP_HDR10_PLUS, false)

    fun setStripHdr10Plus(context: Context, enabled: Boolean) {
        writeDevicePref(context, KEY_STRIP_HDR10_PLUS, enabled)
    }

    // ── Dimming the player chrome on HDR ─────────────────────────────
    // The chrome drew itself at 72% while HDR was engaged (spec 2026-12-08,
    // F7), on the reasoning that a full-white bar over a tone-mapped OLED
    // fights the picture. Field verdict on round 3: "i dont think i like the
    // player overlay getting dimmed" - so what was a fixed level is now the
    // viewer's choice, and OFF is the default for everyone, including an
    // install that has been dimming since F7 (no migration preserves it).
    //
    // It follows the display-pref class like the rest of player chrome: the
    // profile's own `kbstream_player_prefs` file, pushed as part of the display
    // blob, so turning it on in the living room brings it on at the other TV.
    fun getHdrChromeDim(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HDR_CHROME_DIM, false)

    fun setHdrChromeDim(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HDR_CHROME_DIM, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // Appearance B4: Light / Standard / Deep. Stored as the level name so an
    // older or newer build can fall back to Standard for an unknown value; the
    // pure rule in PlayerHdrDim owns the clamp to the legibility floor.
    private const val KEY_HDR_DIM_LEVEL = "hdr_chrome_dim_level"

    fun getHdrChromeDimLevel(context: Context): String =
        prefs(context).getString(KEY_HDR_DIM_LEVEL, "standard") ?: "standard"

    fun setHdrChromeDimLevel(context: Context, level: String) {
        prefs(context).edit().putString(KEY_HDR_DIM_LEVEL, level).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Default aspect ratio ─────────────────────────────────────────
    fun getDefaultAspectRatio(context: Context): Int =
        com.kennyb1201.kbstream.data.player.AspectRatioRules.clamp(
            deviceInt(context, KEY_DEFAULT_ASPECT_RATIO, 0)
        )

    fun setDefaultAspectRatio(context: Context, ratio: Int) {
        // No display-prefs push: `default_aspect_ratio` is EXCLUDED (it is a
        // letterboxing choice made against this screen), so the push published
        // nothing (settings reorg U4).
        writeDevicePref(context, KEY_DEFAULT_ASPECT_RATIO, ratio)
    }

    // ── Preferred audio language ──────────────────────────────────────
    // Empty string = auto (let ExoPlayer decide)
    fun getPreferredAudioLanguage(context: Context): String =
        prefs(context).getString(KEY_PREFERRED_AUDIO_LANG, "") ?: ""

    fun setPreferredAudioLanguage(context: Context, lang: String) {
        prefs(context).edit().putString(KEY_PREFERRED_AUDIO_LANG, lang).apply()
        syncDisplayPrefsBlob(context)
    }

    /** Batch M: prefer a descriptive-audio track when one exists, language first. */
    fun getPreferDescriptiveAudio(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PREFER_DESCRIPTIVE_AUDIO, false)

    fun setPreferDescriptiveAudio(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_PREFER_DESCRIPTIVE_AUDIO, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Preferred subtitle language ───────────────────────────────────
    // Empty string = auto (don't force any subtitle)
    fun getPreferredSubtitleLanguage(context: Context): String {
        if (getSubtitleFollowSystem(context)) {
            return com.kennyb1201.kbstream.ui.player.SystemCaptionReader
                .subtitleLocaleLanguage(context)
        }
        return prefs(context).getString(KEY_PREFERRED_SUBTITLE_LANG, "") ?: ""
    }

    fun setPreferredSubtitleLanguage(context: Context, lang: String) {
        prefs(context).edit().putString(KEY_PREFERRED_SUBTITLE_LANG, lang).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Hearing-impaired preference: prefer SDH / prefer regular / none ──
    // Default prefer regular. Stored as a short string so sync carries the
    // profile's choice like the subtitle language and mode.
    fun getHearingPreference(context: Context): String =
        com.kennyb1201.kbstream.data.player.HearingPreferenceRules.normalize(
            prefs(context).getString(KEY_PREFER_SDH_SUBTITLES, null)
        )

    fun setHearingPreference(context: Context, preference: String) {
        prefs(context).edit()
            .putString(
                KEY_PREFER_SDH_SUBTITLES,
                com.kennyb1201.kbstream.data.player.HearingPreferenceRules.normalize(preference)
            )
            .apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Subtitle mode: off / forced only / on ────────────────────────
    // 0 = never arm a subtitle on its own, 1 = forced (foreign-dialogue and
    // sign) tracks only, 2 = follow the preferred subtitle language. Stored as
    // an Int so an unknown value from a newer build degrades to 2 rather than
    // to subtitles the viewer never asked for. The constants live in the UI
    // layer's SubtitleModeRules - this layer must not depend on ui.player, so
    // the default is spelled here and pinned by a test against that object.
    fun getSubtitleMode(context: Context): Int {
        if (getSubtitleFollowSystem(context)) {
            return if (com.kennyb1201.kbstream.ui.player.SystemCaptionReader.read(context).enabled) {
                2
            } else {
                0
            }
        }
        return readIntPref(context, KEY_SUBTITLE_MODE, 2)
    }

    fun setSubtitleMode(context: Context, mode: Int) {
        prefs(context).edit().putInt(KEY_SUBTITLE_MODE, mode).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Auto-fetch subtitles when the stream carries none ────────────
    // Off by default: it only does anything with an OpenSubtitles key, which
    // most viewers have not set, so it has to be opted into rather than
    // silently armed. Even on, it still requires a preferred subtitle language
    // and a key. Synced: a viewing preference, not a device one.
    fun getAutoFetchSubtitles(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_FETCH_SUBTITLES, false)

    fun setAutoFetchSubtitles(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_FETCH_SUBTITLES, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Spoiler-free browsing ────────────────────────────────────────
    // Off by default: whether an episode name is a spoiler depends on how the
    // viewer watches, and the whole point is that they opt in.
    fun getSpoilerFree(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SPOILER_FREE, false)

    fun setSpoilerFree(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SPOILER_FREE, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Resume authority (Continue Watching) ───────────────────────────
    fun getResumeAuthority(context: Context): ResumeAuthority =
        ResumeAuthority.fromStorage(
            prefs(context).getString(KEY_RESUME_AUTHORITY, null)
        )

    fun setResumeAuthority(context: Context, authority: ResumeAuthority) {
        prefs(context).edit()
            .putString(KEY_RESUME_AUTHORITY, authority.storageValue)
            .apply()
        syncDisplayPrefsBlob(context)
        // Re-merge the rail now: the toggle changes which source's position
        // wins, and Home only rebuilds on its own triggers (resume, return,
        // the 15-minute tick) otherwise.
        com.kennyb1201.kbstream.data.watched.ContinueWatchingRefreshBus
            .requestRefresh()
    }

    // ── YouTube PO tokens (trailers) ──────────────────────────────────
    fun getYouTubePoTokenEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_YOUTUBE_PO_TOKEN_ENABLED, true)

    fun setYouTubePoTokenEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_YOUTUBE_PO_TOKEN_ENABLED, enabled).apply()
    }

    // ── Hero trailer autoplay (Home hero) ─────────────────────────────
    fun getHeroTrailerAutoplay(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HERO_TRAILER_AUTOPLAY, true)

    fun setHeroTrailerAutoplay(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HERO_TRAILER_AUTOPLAY, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Hero trailer audio (Home hero) ─────────────────────────────
    // Default is sound ON — this only exists to let users silence the
    // hero trailers entirely while keeping the visual autoplay.
    fun getHeroTrailerMuted(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HERO_TRAILER_MUTED, false)

    fun setHeroTrailerMuted(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HERO_TRAILER_MUTED, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Hero trailer dwell (how long focus must rest before it plays) ─────
    /**
     * The waits the settings screen offers, in milliseconds.
     *
     * The dwell is not a nicety: it is what separates "the viewer stopped on
     * this title" from "the focus passed through it", so the trailer is only
     * ever armed for a stop. How long a stop takes is the viewer's own, which
     * is why this is a choice at all — someone who finds trailers starting
     * while they browse wants a longer wait, not the toggle off.
     *
     * "Now" is a real option rather than a hidden one: it arms the trailer for
     * every title the focus touches, which the settings row says out loud.
     * Shared by the hero, Detail and billboard dwell rows (spec 2026-12-17).
     */
    val HERO_TRAILER_DELAY_OPTIONS_MS = listOf(0L, 2_000L, 4_000L, 6_000L, 8_000L)

    /** The dwell both heroes have always used, and what an install starts on. */
    const val DEFAULT_HERO_TRAILER_DELAY_MS = 4_000L

    fun getHeroTrailerDelayMs(context: Context): Long =
        heroTrailerDelayFromStored(
            prefs(context).getLong(KEY_HERO_TRAILER_DELAY_MS, DEFAULT_HERO_TRAILER_DELAY_MS)
        )

    fun setHeroTrailerDelayMs(context: Context, ms: Long) {
        prefs(context).edit()
            .putLong(KEY_HERO_TRAILER_DELAY_MS, heroTrailerDelayFromStored(ms))
            .apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Detail trailer autoplay/delay (phone Detail page) ─────────────
    // Absent keys inherit the locally stored hero value at read time and
    // write nothing: the inherited value is a starting seed only, and the
    // first explicit Detail pick pins that field on its own.
    fun getDetailTrailerAutoplay(context: Context): Boolean {
        val p = prefs(context)
        return if (p.contains(KEY_DETAIL_TRAILER_AUTOPLAY)) {
            p.getBoolean(KEY_DETAIL_TRAILER_AUTOPLAY, true)
        } else {
            getHeroTrailerAutoplay(context)
        }
    }

    fun setDetailTrailerAutoplay(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_DETAIL_TRAILER_AUTOPLAY, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    fun getDetailTrailerDelayMs(context: Context): Long {
        val p = prefs(context)
        return if (p.contains(KEY_DETAIL_TRAILER_DELAY_MS)) {
            heroTrailerDelayFromStored(
                p.getLong(KEY_DETAIL_TRAILER_DELAY_MS, DEFAULT_HERO_TRAILER_DELAY_MS)
            )
        } else {
            getHeroTrailerDelayMs(context)
        }
    }

    fun setDetailTrailerDelayMs(context: Context, ms: Long) {
        prefs(context).edit()
            .putLong(KEY_DETAIL_TRAILER_DELAY_MS, heroTrailerDelayFromStored(ms))
            .apply()
        syncDisplayPrefsBlob(context)
    }

    /** How a dwell reads on its chip: "Now", "2s", … */
    fun heroTrailerDelayLabel(ms: Long): String {
        val seconds = heroTrailerDelayFromStored(ms) / 1_000L
        return if (seconds <= 0L) "Now" else "${seconds}s"
    }

    /**
     * A stored dwell as one of [HERO_TRAILER_DELAY_OPTIONS_MS].
     *
     * Snapped to the NEAREST option rather than falling back to the default:
     * the pref syncs, so it can arrive from a build that offered a different
     * list, and the user picked a wait — the closest one on offer is far more
     * likely to be the wait they meant than this build's own default. Pure, so
     * the snapping is unit-tested rather than only exercised on a real merge.
     */
    internal fun heroTrailerDelayFromStored(raw: Long): Long =
        HERO_TRAILER_DELAY_OPTIONS_MS.minByOrNull { option -> abs(option - raw) }
            ?: DEFAULT_HERO_TRAILER_DELAY_MS

    // ── Home billboard (the phone's hero and the TV's Spotlight hero) ────
    //
    // The cycling hero at the top of Home on both surfaces: which feed it
    // shows, how long each page holds, whether a page offers a trailer, and the
    // billboard's own trailer delay and mute - plus the on/off switch. All of
    // them are PER-PROFILE (spec 2026-11-15): they travel with the layout they
    // belong to, so profile 2's billboard and 2s dwell stay with profile 2.
    // They sync TV to TV only (spec 2026-11-12): the
    // television's Spotlight hero is the same billboard the phone draws, so one
    // TV's answers are the other TV's, while a phone neither publishes nor adopts
    // them (see
    // [com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.TV_SCOPED_SYNC_KEYS]).

    /** The feed key that means "TMDB trending of the day", the default. */
    const val BILLBOARD_TRENDING_DAY_FEED = "trending_day"

    /** The default feed, and what an empty selection restores. */
    val DEFAULT_BILLBOARD_FEEDS: List<String> = listOf(BILLBOARD_TRENDING_DAY_FEED)

    /**
     * The holds the billboard offers, in milliseconds. 0 is "Manual only"
     * (no auto-advance; swipe, chevrons and dots are the only way page to
     * page), which is a real option rather than a hidden one.
     */
    val BILLBOARD_CYCLE_OPTIONS_MS = listOf(0L, 3_000L, 6_000L, 10_000L, 15_000L)

    /** The hold an install starts on. */
    const val DEFAULT_BILLBOARD_CYCLE_MS = 6_000L

    fun getHomeBillboardEnabled(context: Context): Boolean =
        layoutValue(context, KEY_BILLBOARD_ENABLED) as? Boolean ?: true

    fun setHomeBillboardEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BILLBOARD_ENABLED, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    /**
     * The chosen feeds, in the order they were picked (which is the merge
     * order), or the default when nothing is stored.
     *
     * A selection is never empty: clearing every feed restores
     * [DEFAULT_BILLBOARD_FEEDS], because an empty feed is a state the picker
     * cannot represent and Home answers it by hiding the billboard entirely.
     */
    fun getHomeBillboardFeeds(context: Context): List<String> =
        billboardFeedsFromStored(layoutValue(context, KEY_BILLBOARD_FEEDS) as? String)

    fun setHomeBillboardFeeds(context: Context, feeds: List<String>) {
        prefs(context).edit()
            .putString(KEY_BILLBOARD_FEEDS, encodeBillboardFeeds(feeds))
            .apply()
        syncDisplayPrefsBlob(context)
    }

    fun getHomeBillboardCycleMs(context: Context): Long =
        billboardCycleFromStored(
            layoutValue(context, KEY_BILLBOARD_CYCLE_MS) as? Long
                ?: DEFAULT_BILLBOARD_CYCLE_MS
        )

    fun setHomeBillboardCycleMs(context: Context, ms: Long) {
        prefs(context).edit()
            .putLong(KEY_BILLBOARD_CYCLE_MS, billboardCycleFromStored(ms))
            .apply()
        syncDisplayPrefsBlob(context)
    }

    fun getHomeBillboardTrailerMode(context: Context): BillboardTrailerMode =
        BillboardTrailerMode.fromStorage(
            // A Number, not an Int: the profile stores the Int this app writes,
            // and the sync applier an adopted Long (see applyDisplayPrefs).
            (layoutValue(context, KEY_BILLBOARD_TRAILER_MODE) as? Number)?.toInt()
                ?: BillboardTrailerMode.OFF.storageValue
        )

    fun setHomeBillboardTrailerMode(context: Context, mode: BillboardTrailerMode) {
        prefs(context).edit()
            .putInt(KEY_BILLBOARD_TRAILER_MODE, mode.storageValue)
            .apply()
        syncDisplayPrefsBlob(context)
    }

    fun getHomeBillboardTrailerDelayMs(context: Context): Long {
        val p = prefs(context)
        return if (p.contains(KEY_BILLBOARD_TRAILER_DELAY_MS)) {
            heroTrailerDelayFromStored(
                p.getLong(KEY_BILLBOARD_TRAILER_DELAY_MS, DEFAULT_HERO_TRAILER_DELAY_MS)
            )
        } else {
            getHeroTrailerDelayMs(context)
        }
    }

    fun setHomeBillboardTrailerDelayMs(context: Context, ms: Long) {
        prefs(context).edit()
            .putLong(KEY_BILLBOARD_TRAILER_DELAY_MS, heroTrailerDelayFromStored(ms))
            .apply()
        syncDisplayPrefsBlob(context)
    }

    fun getHomeBillboardTrailerMuted(context: Context): Boolean {
        val p = prefs(context)
        return if (p.contains(KEY_BILLBOARD_TRAILER_MUTED)) {
            p.getBoolean(KEY_BILLBOARD_TRAILER_MUTED, false)
        } else {
            getHeroTrailerMuted(context)
        }
    }

    fun setHomeBillboardTrailerMuted(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BILLBOARD_TRAILER_MUTED, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    /**
     * The stored feed list as an ordered, de-duplicated list of keys.
     *
     * A newline-separated String rather than a StringSet for the same reason
     * the sports league order is one: the order IS the merge order, and a set
     * has none. Blank entries are dropped, and an absent or all-blank value is
     * the default feed - never "no feeds".
     */
    internal fun billboardFeedsFromStored(raw: String?): List<String> {
        val parsed = raw
            .orEmpty()
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        return parsed.ifEmpty { DEFAULT_BILLBOARD_FEEDS }
    }

    /** [billboardFeedsFromStored]'s writer: the list as one newline-separated String. */
    internal fun encodeBillboardFeeds(feeds: List<String>): String =
        feeds
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString("\n")

    /**
     * A stored cycle as one of [BILLBOARD_CYCLE_OPTIONS_MS], snapped to the
     * nearest option for the same reason as the hero-trailer dwell: an older
     * build's value has to keep meaning something close to what was picked.
     */
    internal fun billboardCycleFromStored(raw: Long): Long =
        BILLBOARD_CYCLE_OPTIONS_MS.minByOrNull { option -> abs(option - raw) }
            ?: DEFAULT_BILLBOARD_CYCLE_MS

    // ── TV screensaver (the TV screens' idle ambient overlay) ────────
    //
    // Device-local and sync-excluded on purpose (the same decision the
    // screen-geometry prefs made): how long THIS television sits idle before
    // the app takes the screen over is a fact about the panel in the room, not
    // about the account, and it applies to every profile on it. Neither key is
    // in SYNCED_PREF_KEYS, and neither writer publishes the display blob.
    //
    // ON by default: the overlay is the app's answer to a television left on a
    // static Home (burn-in, and a screen that looks frozen), so an install that
    // never opens Settings still gets it. The switch is the way out, and it is
    // stored: a viewer who turns it OFF keeps that, because the key is then
    // present and reads false - only a device that has never answered falls
    // through to this default.
    private const val KEY_SCREENSAVER_ENABLED = "screensaver_enabled"
    private const val KEY_SCREENSAVER_TIMEOUT_MINUTES = "screensaver_timeout"

    /** Idle waits the row offers, in minutes. */
    val SCREENSAVER_TIMEOUT_OPTIONS_MINUTES = listOf(2, 5, 10, 15)

    /** The idle wait an install starts on. */
    const val DEFAULT_SCREENSAVER_TIMEOUT_MINUTES = 5

    fun getScreensaverEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SCREENSAVER_ENABLED, true)

    fun setScreensaverEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SCREENSAVER_ENABLED, enabled).apply()
    }

    fun getScreensaverTimeoutMinutes(context: Context): Int =
        screensaverTimeoutFromStored(
            prefs(context)
                .getInt(
                    KEY_SCREENSAVER_TIMEOUT_MINUTES,
                    DEFAULT_SCREENSAVER_TIMEOUT_MINUTES
                )
        )

    fun setScreensaverTimeoutMinutes(context: Context, minutes: Int) {
        prefs(context).edit()
            .putInt(KEY_SCREENSAVER_TIMEOUT_MINUTES, screensaverTimeoutFromStored(minutes))
            .apply()
    }

    /** The two screensaver switch values as one live snapshot. */
    data class ScreensaverSettings(
        val enabled: Boolean,
        val timeoutMinutes: Int
    )

    /**
     * Watches the per-profile switch and wait chips. A Settings change applies
     * to the host on the same visit instead of waiting for ON_RESUME.
     */
    fun observeScreensaverSettings(context: Context): Flow<ScreensaverSettings> = callbackFlow {
        val prefs = prefs(context)
        fun current(): ScreensaverSettings = ScreensaverSettings(
            enabled = prefs.getBoolean(KEY_SCREENSAVER_ENABLED, true),
            timeoutMinutes = screensaverTimeoutFromStored(
                prefs.getInt(
                    KEY_SCREENSAVER_TIMEOUT_MINUTES,
                    DEFAULT_SCREENSAVER_TIMEOUT_MINUTES
                )
            )
        )
        trySend(current())
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null ||
                key == KEY_SCREENSAVER_ENABLED ||
                key == KEY_SCREENSAVER_TIMEOUT_MINUTES
            ) {
                trySend(current())
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    // ── Screensaver resolved genres ──────────────────────────────────
    //
    // Which genres each title resolved, keyed "<id>:<type>". Per PROFILE
    // because prefs() is, and because a kids profile's Home resolves different
    // titles than an adult one. This is a cache, not a setting: no row reads it,
    // no blob publishes it, and it is written as a side effect of a detail
    // lookup. It lives beside the switch because it exists only to keep the
    // overlay's corner label honest across process restarts - see
    // [decodeScreensaverGenres] for the format and the cap.
    private const val KEY_SCREENSAVER_GENRES = "screensaver_genres"

    /** Every genre line this profile has resolved, keyed "<id>:<type>". */
    fun getScreensaverGenres(context: Context): Map<String, String> =
        decodeScreensaverGenres(prefs(context).getString(KEY_SCREENSAVER_GENRES, null))

    /**
     * Records one resolved genre line, write-through, bounded to
     * [SCREENSAVER_GENRE_CACHE_LIMIT] entries.
     *
     * A read-modify-write rather than a StringSet: the eviction order has to be
     * defined, and SharedPreferences sets have none. The cost is one small
     * string read and write per resolved title, which happens in the idle wait
     * and on a hero focus - never on a slide's draw.
     */
    fun setScreensaverGenre(context: Context, key: String, genre: String) {
        val next = putScreensaverGenre(getScreensaverGenres(context), key, genre)
        prefs(context).edit()
            .putString(KEY_SCREENSAVER_GENRES, encodeScreensaverGenres(next))
            .apply()
    }

    // ── Screensaver resolved backdrops ─────────────────────────────────
    //
    // The clean (textless-first) backdrop each title resolved, keyed
    // "<id>:<type>", per PROFILE like the genre map above and for the same
    // reason: a kids profile's Home resolves different titles. Purely a cache
    // - no row reads it - written by the idle wait and read at startup to seed
    // the in-memory memo, so a cold start's first show is not limited to what
    // this evening happened to warm (spec 2026-11-30, F3).
    private const val KEY_SCREENSAVER_BACKDROPS = "screensaver_backdrops"

    /** Every clean backdrop this profile has resolved, keyed "<id>:<type>". */
    fun getScreensaverBackdrops(context: Context): Map<String, String> =
        decodeScreensaverBackdrops(prefs(context).getString(KEY_SCREENSAVER_BACKDROPS, null))

    /**
     * Records one resolved clean backdrop, write-through, bounded to
     * [SCREENSAVER_BACKDROP_CACHE_LIMIT] entries.
     *
     * A read-modify-write for the same reason as the genre cache: the eviction
     * order has to be defined, and a StringSet has none. One small string read
     * and write per resolved title, in the idle wait - never on a slide's draw.
     */
    fun setScreensaverBackdrop(context: Context, key: String, url: String) {
        val next = putScreensaverBackdrop(getScreensaverBackdrops(context), key, url)
        prefs(context).edit()
            .putString(KEY_SCREENSAVER_BACKDROPS, encodeScreensaverBackdrops(next))
            .apply()
    }

    // ── Screensaver rotation's shown set ───────────────────────────────
    //
    // The "<id>:<type>" keys the overlay has shown since its last full cycle,
    // oldest first, per PROFILE. The next show draws only the titles that are
    // not here (see `screensaverRotation`), so a cold start resumes the cycle
    // instead of restarting it with the same first thirty titles (spec
    // 2026-11-30, F2). Not a setting: no row reads it.
    private const val KEY_SCREENSAVER_SHOWN = "screensaver_shown"

    /** The rotation's shown keys, oldest first. */
    fun getScreensaverShown(context: Context): LinkedHashSet<String> =
        decodeScreensaverShown(prefs(context).getString(KEY_SCREENSAVER_SHOWN, null))

    /**
     * Publishes the rotation's shown set, oldest first, bounded to
     * [SCREENSAVER_SHOWN_CACHE_LIMIT] entries.
     *
     * One write per show (not per slide): the whole drawn set lands at arm
     * time, because a show that is interrupted has still shown what it drew.
     */
    fun setScreensaverShown(context: Context, shown: Collection<String>) {
        var bounded = LinkedHashSet<String>()
        shown.forEach { key -> bounded = putScreensaverShown(bounded, key) }
        prefs(context).edit()
            .putString(KEY_SCREENSAVER_SHOWN, encodeScreensaverShown(bounded))
            .apply()
    }

    /** The chip's caption for a stored wait. */
    fun screensaverTimeoutLabel(minutes: Int): String = "$minutes min"

    /**
     * A stored wait as one of [SCREENSAVER_TIMEOUT_OPTIONS_MINUTES], snapped to
     * the nearest option for the same reason the hero-trailer dwell is: a value
     * written by an older build has to keep meaning something close to what was
     * picked, and anything absurd is clamped to the offered range.
     */
    internal fun screensaverTimeoutFromStored(raw: Int): Int =
        SCREENSAVER_TIMEOUT_OPTIONS_MINUTES.minByOrNull { option -> abs(option - raw) }
            ?: DEFAULT_SCREENSAVER_TIMEOUT_MINUTES

    // ── 24-hour clock (every clock the app draws) ─────────────────────
    // The player overlay read this first, which is why the section used to name
    // it. It is the app's clock convention now: the guide's cells and ruler, its
    // header, the sports hub, the zap banner and the catch-up caption all read
    // it (see `ui.components.rememberUse24HourClock`).
    fun getUse24HourClock(context: Context): Boolean =
        prefs(context).getBoolean(KEY_USE_24H_CLOCK, false)

    fun setUse24HourClock(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_USE_24H_CLOCK, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── AMOLED black theme ─────────────────────────────────────
    // The read/write is plain prefs. Mirroring the value into the theme's live
    // state is the theme's job, not this store's: see
    // `ui.theme.refreshThemeMirrors`, which every reader calls. Keeping the
    // mirror there is what lets this file live in the data layer with no UI
    // import at all.
    private const val KEY_AMOLED_BLACK = "amoled_black"

    /**
     * Batch G3: a new profile starts with the creating profile's appearance -
     * accent, AMOLED, Pure Black, poster edge/border/size and both landscape
     * switches. Writes the explicit target file so it is safe inside a profile
     * editor transaction, before the new profile is activated.
     */
    internal fun copyAppearanceThemeForNewProfile(
        context: Context,
        sourceProfileId: String?,
        targetProfileId: String
    ) {
        if (sourceProfileId.isNullOrBlank() || sourceProfileId == targetProfileId) return
        val source = prefs(context, sourceProfileId)
        val target = prefs(context, targetProfileId)
        val editor = target.edit()
        APPEARANCE_THEME_KEYS.forEach { key ->
            val value = source.all[key] ?: return@forEach
            when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is String -> editor.putString(key, value)
            }
        }
        editor.apply()
    }

    private val APPEARANCE_THEME_KEYS = listOf(
        "accent_index",
        "custom_accent_color",
        "amoled_black",
        "pure_black_surface",
        "poster_edge",
        "poster_border_strength",
        "poster_size",
        "home_landscape_cards",
        "landscape_posters"
    )

    fun getAmoledBlack(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AMOLED_BLACK, false)

    fun setAmoledBlack(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AMOLED_BLACK, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Pure black surface (cards/panels/containers join the background) ──
    private const val KEY_PURE_BLACK_SURFACE = "pure_black_surface"

    fun getPureBlackSurface(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PURE_BLACK_SURFACE, false)

    fun setPureBlackSurface(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_PURE_BLACK_SURFACE, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Dynamic color (Material You on the phone) ──────────────────────
    // Batch F4: per-DEVICE, default OFF. It is a fact about THIS phone's
    // wallpaper - a television has none and profiles on one handset share the
    // handset - so switching profile never flips it and it never syncs. The
    // legacy per-profile value seeds the device store once, then the device
    // answer is authoritative.
    fun getDynamicColor(context: Context): Boolean =
        deviceBoolean(context, KEY_DYNAMIC_COLOR, false)

    fun setDynamicColor(context: Context, enabled: Boolean) {
        writeDevicePref(context, KEY_DYNAMIC_COLOR, enabled)
    }

    // ── Accent colour (the app-wide theme accent) ──────────────────────
    // An INDEX into the accent palette (see ui.theme.KBAccentPalette) rather
    // than a stored ARGB value: this keeps the data layer free of UI imports
    // and of colour literals, and lets the palette own the actual colours.
    // Like the AMOLED toggles, the pref is the source of truth and
    // `ui.theme.refreshThemeMirrors` mirrors it into the live theme state.
    private const val KEY_ACCENT_INDEX = "accent_index"

    // readIntPref, NOT a raw getInt: this key syncs, and the sync applier
    // writes every numeric pref with putLong (it only has the value's string
    // form, not its type). A raw getInt then throws
    // ClassCastException("java.lang.Long cannot be cast to java.lang.Integer")
    // on any device that pulled the accent from another - Sentry ANDROID-R,
    // app 0.5. Every other synced Int here already goes through readIntPref
    // for the same reason.
    fun getAccentIndex(context: Context, default: Int = 0): Int =
        readIntPref(context, KEY_ACCENT_INDEX, default)

    fun setAccentIndex(context: Context, index: Int) {
        prefs(context).edit().putInt(KEY_ACCENT_INDEX, index).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Custom accent colour (the "Custom" swatch) ─────────────────────
    // The ARGB the picker holds when the accent index is the custom sentinel
    // (see ui.theme.CUSTOM_ACCENT_INDEX); `0` means "no custom colour yet",
    // which is safe because fully transparent black is not a usable accent.
    //
    // SYNCED, like the palette index beside it: a colour mixed on one TV is a
    // viewing preference - the viewer wants the other TV to come up wearing it,
    // not to be told to mix it again - so it rides the same display blob. That
    // is also why the reader goes through readIntPref: the sync applier writes
    // every numeric pref with putLong, and a raw getInt throws
    // ClassCastException on the receiving device.
    private const val KEY_CUSTOM_ACCENT = "custom_accent_color"

    fun getCustomAccent(context: Context): Int =
        readIntPref(context, KEY_CUSTOM_ACCENT, 0)

    fun setCustomAccent(context: Context, argb: Int) {
        prefs(context).edit().putInt(KEY_CUSTOM_ACCENT, argb).apply()
        syncDisplayPrefsBlob(context)
    }

    /**
     * Writes the accent index and custom colour as ONE atomic pair so the
     * sync builder stamps them together and a sibling can never adopt a new
     * palette index beside an old custom colour (or the reverse). Palette
     * picks pass 0 so the stale custom colour is cleared.
     */
    fun setAccentPair(context: Context, index: Int, customArgb: Int) {
        prefs(context)
            .edit()
            .putInt(KEY_ACCENT_INDEX, index)
            .putInt(KEY_CUSTOM_ACCENT, customArgb)
            .apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Home rail titles: show catalog type ───────────────────────────
    fun getHomeRailShowCatalogType(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_CATALOG_TYPE, false)

    fun setHomeRailShowCatalogType(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_CATALOG_TYPE, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Home rail titles: show addon name ─────────────────────────────
    fun getHomeRailShowAddonName(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_ADDON_NAME, false)

    fun setHomeRailShowAddonName(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_ADDON_NAME, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Hold to glide ─────────────────────────────────────────────────
    // Default ON: it changes HOLD behavior only. A single press still moves one
    // card, and the behavior it replaces - focus bouncing card to card under a
    // held key - is the jank it removes. Deliberately NOT synced and not in the
    // display blob: this is how the remote in the viewer's hand behaves, and a
    // value arriving from a sibling TV would flip the walk under a scroll.
    private const val KEY_HOLD_TO_GLIDE = "hold_to_glide"

    fun getHoldToGlide(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HOLD_TO_GLIDE, true)

    fun setHoldToGlide(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HOLD_TO_GLIDE, enabled).apply()
    }

    // ── Search rails (add-on search only): show catalog type ──────────
    // Governs the addon search rails on the Search screen (AIOMetadata,
    // Cinemeta, ...) — NOT the built-in TMDB results, which never carry a
    // catalog type. Mirrors the home-rail toggle.
    fun getSearchRailShowCatalogType(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SEARCH_SHOW_CATALOG_TYPE, false)

    fun setSearchRailShowCatalogType(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SEARCH_SHOW_CATALOG_TYPE, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Search rails (add-on search only): show addon name ────────────
    fun getSearchRailShowAddonName(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SEARCH_SHOW_ADDON_NAME, false)

    fun setSearchRailShowAddonName(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SEARCH_SHOW_ADDON_NAME, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Poster size (all screens) ─────────────────────────────────────
    // 0=small 110x165, 1=medium 124x186 (default), 2=large 140x210. Stored
    // as a Long because the display-prefs sync blob round-trips numbers as
    // Long on the receiving device.
    fun getPosterSize(context: Context): Long {
        val p = prefs(context)
        // Same tolerant dual-type read as getStillThereEpisodes: legacy
        // builds stored this with putInt, the sync applier stores Long.
        return try {
            p.getLong(KEY_POSTER_SIZE, 1L)
        } catch (e: ClassCastException) {
            try {
                p.getInt(KEY_POSTER_SIZE, 1).toLong()
            } catch (_: Exception) {
                1L
            }
        }
    }

    fun setPosterSize(context: Context, size: Long) {
        prefs(context).edit().putLong(KEY_POSTER_SIZE, size).apply()
        // Batch G1: screen geometry follows the profile like Edge, so a size
        // set on one device reaches siblings and phones.
        syncDisplayPrefsBlob(context)
    }

    // ── TV Home layout (per-profile, synced TV to TV) ──────────────────────
    //
    // The TV Home's presentation: `modern` is the hero-that-follows-focus it
    // has always been, `spotlight` is the cycling billboard hero plus the
    // expanding rail card. Both are read only on a TV - the phone never offers
    // the choice and its Home is the same code either way.
    //
    // PER-PROFILE (spec 2026-11-15), and it always should have been: two people
    // sharing a TV want two Homes. profile 2 on Spotlight and profile 1 on Modern
    // is the case that started this - the old code had ONE layout for the box, so
    // switching to profile 1 kept profile 2's arrangement. It lives in [prefs]
    // with the six-key bundle it belongs to (this key, its dwell, the billboard
    // settings) and syncs like every other display pref, PER PROFILE - but still
    // only TV to TV, never to a phone: see
    // [com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.TV_SCOPED_SYNC_KEYS].
    // Batch G1: the screen GEOMETRY family (`poster_size`,
    // `home_landscape_cards`, `landscape_posters`) now syncs per profile like
    // Edge - a size or card shape set on one device reaches the same profile's
    // other devices.
    fun getHomeLayout(context: Context): String {
        val stored = layoutValue(context, KEY_HOME_LAYOUT) as? String
        return stored?.takeIf { it.isNotBlank() } ?: "modern"
    }

    fun setHomeLayout(context: Context, layout: String) {
        prefs(context).edit().putString(KEY_HOME_LAYOUT, layout).apply()
        syncDisplayPrefsBlob(context)
    }

    /**
     * How long a rail card must hold focus before Spotlight expands it.
     *
     * 0 is "No expand": the layout stays Spotlight - billboard and rails
     * unchanged - and no card ever previews. The default two seconds is slow
     * enough that a held D-pad scroll never flashes an expansion, quick enough
     * that a settled card opens promptly, and inside the six-second trailer
     * delay so the trailer can still follow it.
     */
    fun getHomeCardExpandMs(context: Context): Long =
        layoutValue(context, KEY_HOME_CARD_EXPAND_MS) as? Long ?: 2_000L

    fun setHomeCardExpandMs(context: Context, ms: Long) {
        prefs(context).edit().putLong(KEY_HOME_CARD_EXPAND_MS, ms).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Poster captions (all screens except Home rails) ───────────────
    // Each screen shows only what its data source provides: search tiles
    // honor all three, collection tiles honor title/year, etc. Home rails
    // are poster-only and unaffected.
    fun getPosterCaptionTitle(context: Context): Boolean =
        prefs(context).getBoolean(KEY_POSTER_CAPTION_TITLE, true)

    fun setPosterCaptionTitle(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_POSTER_CAPTION_TITLE, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    fun getPosterCaptionYear(context: Context): Boolean =
        prefs(context).getBoolean(KEY_POSTER_CAPTION_YEAR, true)

    fun setPosterCaptionYear(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_POSTER_CAPTION_YEAR, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    fun getPosterCaptionRating(context: Context): Boolean =
        prefs(context).getBoolean(KEY_POSTER_CAPTION_RATING, true)

    fun setPosterCaptionRating(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_POSTER_CAPTION_RATING, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    /**
     * The MDBList / OpenSubtitles / TorBox keys are credentials, not display
     * preferences: each one is a live bearer token for a service, so it lives
     * in the encrypted [SecureTokenStore] rather than the plaintext, cloud-
     * synced pref file. The store is profile-scoped like [prefs], so each
     * profile keeps its own keys.
     */
    private fun apiKeyPrefs(context: Context): SharedPreferences =
        apiKeyPrefs(context, null)

    /** [apiKeyPrefs] for ONE NAMED profile (see [prefs]' own overload). */
    private fun apiKeyPrefs(context: Context, profileId: String?): SharedPreferences =
        SecureTokenStore.prefs(
            context,
            if (profileId == null) {
                com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(
                    context,
                    "kbstream_api_keys"
                )
            } else {
                com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(
                    profileId,
                    "kbstream_api_keys"
                )
            }
        )

    /**
     * Moves a key out of the old plaintext pref file and into [apiKeyPrefs], the
     * first time a getter runs after the upgrade. The plaintext copy is dropped
     * either way, so no credential is left in the clear.
     */
    private fun migrateApiKey(context: Context, keyName: String): String =
        migrateApiKey(context, keyName, keyName)

    /**
     * The cross-slot form: [fromKey]'s plaintext value moves into the secure
     * store under [toKey].
     *
     * The same-name form above is right for every key whose plaintext slot WAS
     * its own. MDBList is the exception: its pre-rename slot was OMDb's, so the
     * value has to land - and be stamped - under the MDBList name, or the next
     * read finds nothing there and the credential is stranded under a key that
     * belongs to a different service.
     */
    private fun migrateApiKey(context: Context, fromKey: String, toKey: String): String {
        val legacy = prefs(context).getString(fromKey, "")?.trim().orEmpty()
        if (legacy.isBlank()) return ""
        apiKeyPrefs(context).edit().putString(toKey, legacy).apply()
        prefs(context).edit().remove(fromKey).apply()
        // A migrated key is a real credential this device holds: stamp it, so
        // the sync blob can carry it to the account's other devices instead of
        // treating it as something this device never touched (see
        // [SYNCED_API_KEYS]). Under [toKey], the slot the value now lives in.
        stampApiKeyEdit(context, toKey, System.currentTimeMillis())
        return legacy
    }

    // ── Service credentials that travel with the account ──────────────
    //
    // TorBox / OpenSubtitles / MDBList keys, which used to be plaintext synced
    // prefs and became device-local when they moved into the encrypted store.
    // Device-local was too strong: each of them is an account-level credential
    // the viewer pastes ONCE, and having to paste it again on the second TV -
    // for every profile - is the "the API keys don't sync" report. They now
    // ride the account's sync rows as their own blob (see
    // com.kennyb1201.kbstream.data.sync.SyncPrefsPayload.KEY_API_KEYS), exactly
    // as the Simkl session does, while staying encrypted at rest here.

    /** The credentials the sync blob carries. Names are wire format. */
    val SYNCED_API_KEYS: List<String> = listOf(
        KEY_TORBOX_API_KEY,
        KEY_OPENSUBTITLES_API_KEY,
        KEY_MDBLIST_API_KEY,
        KEY_OMDB_API_KEY,
        KEY_ANIME_SKIP_CLIENT_ID,
        KEY_FANART_CLIENT_KEY,
        KEY_THESPORTSDB_KEY,
        // TheTVDB's two optional values (audit 2026-12-15): the viewer's own key
        // and the subscriber PIN that goes with it. Both are pasted once and
        // belong to the account, not to one television.
        KEY_TVDB_API_KEY,
        KEY_TVDB_PIN
    )

    private fun apiKeySyncStampKey(keyName: String) = "__sync_ts__$keyName"

    /**
     * When [keyName] was last edited ON THIS DEVICE (a paste, a clear, or the
     * legacy migration), or 0 when this device never touched it.
     *
     * The stamp, not the value, is what decides the merge: a key this device
     * never edited has no opinion about it, and must not overwrite the account's
     * copy with the blank it holds.
     */
    fun apiKeyEditedAt(context: Context, keyName: String, profileId: String? = null): Long =
        apiKeyPrefs(context, profileId).getLong(apiKeySyncStampKey(keyName), 0L)

    /** Records a local edit of [keyName]. */
    fun stampApiKeyEdit(context: Context, keyName: String, at: Long) {
        apiKeyPrefs(context).edit().putLong(apiKeySyncStampKey(keyName), at).apply()
    }

    /**
     * Publishes the credentials blob now that a key changed, so the other
     * devices get it without waiting for the next bulk push. Signed out (or
     * before the app context is bound) it is a no-op — the bulk push covers it.
     */
    private fun pushApiKeysBlob() {
        com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext?.let { appContext ->
            com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueuePrefs(
                appContext,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_API_KEYS,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.buildApiKeys(appContext)
            )
        }
    }

    /**
     * The stored value of [keyName] alone: no build-time fallback (a shipped
     * default is not the viewer's credential and must not travel), and a legacy
     * plaintext key is migrated into the encrypted store first.
     */
    fun storedApiKey(context: Context, keyName: String): String {
        val stored = apiKeyPrefs(context).getString(keyName, "")?.trim().orEmpty()
        if (stored.isNotBlank()) return stored
        return migrateApiKey(context, keyName)
    }

    /**
     * Adopts one key from the account copy: writes the value AND its edit stamp
     * as the remote sent them, so the pull is never mistaken for a local edit
     * (the same "adopt, do not echo" rule the other blobs follow).
     */
    fun adoptApiKeyFromSync(
        context: Context,
        keyName: String,
        value: String,
        editedAt: Long,
        profileId: String? = null
    ) {
        apiKeyPrefs(context, profileId).edit()
            .putString(keyName, value.trim())
            .putLong(apiKeySyncStampKey(keyName), editedAt)
            .apply()
        // Never leave a plaintext copy behind (a remote clear included). The
        // OMDB key is the one exception: its plaintext `omdb_api_key` slot is
        // NOT OMDB's own legacy copy - it is the pre-MDBList ratings slot that
        // getMdbListApiKey's migration still owns. An adopted OMDB key must not
        // clear that slot out from under a migration the device has not run yet,
        // or the viewer's ratings key would be lost.
        if (keyName != KEY_OMDB_API_KEY) {
            prefs(context, profileId).edit().remove(keyName).apply()
        }
    }

    /**
     * The stamp of the account copy this device last adopted, for the push gate
     * (see com.kennyb1201.kbstream.data.sync.ApiKeySyncRules.shouldPublish).
     */
    fun apiKeysCloudAt(context: Context): Long =
        apiKeyPrefs(context).getLong(KEY_API_KEYS_SYNCED_AT, 0L)

    fun markApiKeysAdopted(
        context: Context,
        at: Long,
        profileId: String? = null,
        keyId: String = ""
    ) {
        apiKeyPrefs(context, profileId).edit()
            .putLong(KEY_API_KEYS_SYNCED_AT, at)
            .putString(KEY_API_KEYS_SYNCED_KID, keyId)
            .apply()
    }

    /**
     * The key-ring id the adopted credential blob was sealed with, or "" when
     * this profile has never adopted one. Compared with the ring's CURRENT id:
     * a difference means the blob this device adopted cannot be opened by, or
     * was not written under, the key the account uses now.
     */
    fun apiKeysAdoptedKeyId(context: Context): String =
        apiKeyPrefs(context).getString(KEY_API_KEYS_SYNCED_KID, "").orEmpty()

    // ── MDBList API key (critic ratings: IMDb / RT / Metacritic / more) ─
    // Stored here so the user can paste their mdblist.com key without
    // rebuilding. A PASTED key wins; the build-time BuildConfig key
    // (local.properties / env) is the fallback, so a build that ships one still
    // rates titles and verifies without a paste. A key left over in the old
    // OMDb slot migrates once so nobody silently loses their ratings row.
    /** True when a key was pasted by the viewer (never the built-in fallback). */
    fun hasPastedMdbListApiKey(context: Context): Boolean =
        getMdbListPastedApiKey(context).isNotBlank()

    /** Only the viewer's pasted key, for fields and reveal paths; built-in never returns here. */
    fun getMdbListPastedApiKey(context: Context): String {
        val secure = apiKeyPrefs(context)
        val stored = secure.getString(KEY_MDBLIST_API_KEY, "")?.trim().orEmpty()
        if (stored.isNotBlank()) return stored
        return migrateApiKey(context, KEY_MDBLIST_API_KEY)
            .ifBlank { migrateApiKey(context, KEY_OMDB_API_KEY, KEY_MDBLIST_API_KEY) }
    }

    fun isMdbListOff(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MDBLIST_OFF, false)

    /** The built-in key is a shared fallback: never on kids, never after disconnect. */
    fun isMdbListBuiltInActive(context: Context): Boolean {
        if (isMdbListOff(context)) return false
        if (com.kennyb1201.kbstream.data.sync.ProfileStorage
                .effectiveProfile(context)?.kidsMaxAge != null
        ) return false
        return BuildConfig.MDBLIST_API_KEY.trim().isNotBlank()
    }

    fun disconnectMdbList(context: Context) {
        apiKeyPrefs(context).edit().remove(KEY_MDBLIST_API_KEY).apply()
        prefs(context).edit().putBoolean(KEY_MDBLIST_OFF, true).apply()
        stampApiKeyEdit(context, KEY_MDBLIST_API_KEY, System.currentTimeMillis())
        pushApiKeysBlob()
    }

    fun getMdbListApiKey(context: Context): String {
        val secure = apiKeyPrefs(context)
        val stored = secure.getString(KEY_MDBLIST_API_KEY, "")?.trim().orEmpty()
        if (stored.isNotBlank()) return stored

        // Cross-slot, deliberately: the OMDb-named plaintext slot is the
        // PRE-MDBLIST ratings slot, so its value is an MDBList key and has to
        // land under [KEY_MDBLIST_API_KEY]. The same-name form used here wrote
        // it under [KEY_OMDB_API_KEY] instead, which broke the migration twice
        // over - MDBList served the key exactly once (the next read found both
        // its slots empty) while the OMDb getter started handing a ratings key
        // to the OMDb client, and a genuine OMDb key pasted later was clobbered
        // by the next MDBList read.
        //
        // Devices that already ran the old path cannot be repaired here: a
        // value sitting under [KEY_OMDB_API_KEY] in the secure store is
        // indistinguishable from a genuine OMDb key (both are stamped under
        // that name), so this fixes the migration going forward and never
        // guesses which of the two a stored value is.
        val legacy = migrateApiKey(context, KEY_MDBLIST_API_KEY)
            .ifBlank { migrateApiKey(context, KEY_OMDB_API_KEY, KEY_MDBLIST_API_KEY) }
        if (legacy.isNotBlank()) return legacy
        // Built-in is a shared fallback only: off after disconnect, and never
        // active on a kids profile without a parent-pasted key.
        if (!isMdbListBuiltInActive(context)) return ""
        // The build-time key is the FALLBACK (a pasted key always wins). This
        // getter used to stop at "" while the comment promised BuildConfig
        // precedence, so on a build that shipped a key the ratings worked but
        // Settings showed an empty field and VERIFY said "No key pasted yet
        // (SI-P2-1). One chain now serves ratings, Verify and isConfigured.
        return BuildConfig.MDBLIST_API_KEY.trim()
    }

    fun setMdbListApiKey(context: Context, key: String) {
        val trimmed = key.trim()
        if (trimmed.isBlank()) {
            // Clearing is an explicit disconnect: the built-in key must not reseed.
            apiKeyPrefs(context).edit().remove(KEY_MDBLIST_API_KEY).apply()
            prefs(context).edit()
                .remove(KEY_MDBLIST_API_KEY)
                .putBoolean(KEY_MDBLIST_OFF, true)
                .apply()
        } else {
            apiKeyPrefs(context).edit().putString(KEY_MDBLIST_API_KEY, trimmed).apply()
            // Never leave a plaintext copy behind; a pasted key wins and re-enables.
            prefs(context).edit()
                .remove(KEY_MDBLIST_API_KEY)
                .putBoolean(KEY_MDBLIST_OFF, false)
                .apply()
        }
        stampApiKeyEdit(context, KEY_MDBLIST_API_KEY, System.currentTimeMillis())
        pushApiKeysBlob()
    }

    // ── Anime Skip client id (the fifth intro-skip source) ────────────
    // Registered by the viewer at anime-skip.com/account/api-clients, sent as
    // the `X-Client-ID` header. Blank is the normal state on a new install and
    // means only that the Anime Skip leg of the skip chain never runs; the other
    // four sources are unaffected and nothing is reported.
    //
    // The id SYNCS (it is in [SYNCED_API_KEYS]) so registering once on one TV
    // reaches the account's other devices on the next pull - the same mechanism
    // the MDBList key uses. It never appears in a diagnostics paste: nothing
    // logs it and it is not part of any exported setting.
    fun getAnimeSkipClientId(context: Context): String =
        apiKeyPrefs(context).getString(KEY_ANIME_SKIP_CLIENT_ID, "")?.trim().orEmpty()

    fun setAnimeSkipClientId(context: Context, clientId: String) {
        apiKeyPrefs(context).edit().putString(KEY_ANIME_SKIP_CLIENT_ID, clientId.trim()).apply()
        // Never leave a plaintext copy behind.
        prefs(context).edit().remove(KEY_ANIME_SKIP_CLIENT_ID).apply()
        stampApiKeyEdit(context, KEY_ANIME_SKIP_CLIENT_ID, System.currentTimeMillis())
        pushApiKeysBlob()
    }

    // ── TheSportsDB personal key (optional) ────────────────────────────
    // The Hub's second sports source ships the published free test key, so blank
    // is the normal state and means nothing but "use the shared key". A viewer
    // with a paid dedicated key pastes it here (thesportsdb.com, $9/mo Single
    // Developer): the client prefers it, and the request's own rate-limit budget
    // is then theirs rather than the whole internet's.
    //
    // The key SYNCS (it is in [SYNCED_API_KEYS]) so it is pasted once per account,
    // exactly like the MDBList and Anime Skip values beside it. It never reaches a
    // log line, a diagnostics paste, or the APK.
    fun getTheSportsDbKey(context: Context): String =
        apiKeyPrefs(context).getString(KEY_THESPORTSDB_KEY, "")?.trim().orEmpty()

    fun setTheSportsDbKey(context: Context, key: String) {
        apiKeyPrefs(context).edit().putString(KEY_THESPORTSDB_KEY, key.trim()).apply()
        // Never leave a plaintext copy behind.
        prefs(context).edit().remove(KEY_THESPORTSDB_KEY).apply()
        stampApiKeyEdit(context, KEY_THESPORTSDB_KEY, System.currentTimeMillis())
        pushApiKeysBlob()
    }

    /**
     * The viewer's fanart.tv personal key (`client_key`), or blank when they have
     * none.
     *
     * Sent beside the build's project key on every fanart request (see
     * data/fanart/FanartRules); a blank answer simply sends the project key
     * alone, which is the 7-day tier. The key never reaches the build, a log
     * line, or the app's own diagnostics - and it is synced like every other
     * account credential here, so it is pasted once for the whole account.
     */
    fun getFanartClientKey(context: Context): String =
        apiKeyPrefs(context).getString(KEY_FANART_CLIENT_KEY, "")?.trim().orEmpty()

    fun setFanartClientKey(context: Context, key: String) {
        apiKeyPrefs(context).edit().putString(KEY_FANART_CLIENT_KEY, key.trim()).apply()
        // Never leave a plaintext copy behind.
        prefs(context).edit().remove(KEY_FANART_CLIENT_KEY).apply()
        stampApiKeyEdit(context, KEY_FANART_CLIENT_KEY, System.currentTimeMillis())
        pushApiKeysBlob()
    }

    // ── OpenSubtitles API key (in-player online subtitle search) ─────
    // Free key from opensubtitles.com. Device-local now: a credential must not
    // travel in the synced pref blob (or sit in the plaintext file).
    fun getOpensubtitlesApiKey(context: Context): String {
        val secure = apiKeyPrefs(context)
        val stored = secure.getString(KEY_OPENSUBTITLES_API_KEY, "")?.trim().orEmpty()
        if (stored.isNotBlank()) return stored
        return migrateApiKey(context, KEY_OPENSUBTITLES_API_KEY)
    }

    fun setOpensubtitlesApiKey(context: Context, key: String) {
        apiKeyPrefs(context).edit().putString(KEY_OPENSUBTITLES_API_KEY, key.trim()).apply()
        prefs(context).edit().remove(KEY_OPENSUBTITLES_API_KEY).apply()
        stampApiKeyEdit(context, KEY_OPENSUBTITLES_API_KEY, System.currentTimeMillis())
        pushApiKeysBlob()
    }

    // ── TorBox API key (cached-status badges in the stream picker) ────
    // Optional. With no key the picker is exactly as before, with no "Cached"
    // chips (see TorBoxClient). Device-local now, like the other credentials.
    fun getTorboxApiKey(context: Context): String {
        val secure = apiKeyPrefs(context)
        val stored = secure.getString(KEY_TORBOX_API_KEY, "")?.trim().orEmpty()
        if (stored.isNotBlank()) return stored
        return migrateApiKey(context, KEY_TORBOX_API_KEY)
    }

    fun setTorboxApiKey(context: Context, key: String) {
        val normalized = key.trim()
        // A DIFFERENT key is a new question, so the old answer stops applying.
        // Re-writing the SAME key must keep it: the Settings field commits on
        // every blur (done, focus loss, paste), and wiping the record there
        // would put the row back to "Saved" the moment the viewer tapped
        // anywhere else - the exact report this record exists to answer.
        val previous = storedApiKey(context, KEY_TORBOX_API_KEY)
        apiKeyPrefs(context).edit().putString(KEY_TORBOX_API_KEY, normalized).apply()
        prefs(context).edit().remove(KEY_TORBOX_API_KEY).apply()
        if (normalized != previous) {
            clearTorboxVerification(context)
            clearTorboxAccountStatus(context)
            // A key change invalidates every in-memory TorBox cache leg (A1).
            com.kennyb1201.kbstream.data.debrid.TorBoxCloudCache.invalidate()
            com.kennyb1201.kbstream.data.debrid.TorBoxClient.invalidateCache()
            com.kennyb1201.kbstream.data.debrid.TorBoxResolve.invalidateCache()
            if (previous.isNotBlank()) {
                runCatching {
                    com.kennyb1201.kbstream.data.debrid.TorBoxResolveMemoStore.clearScope(
                        context,
                        previous,
                        com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(context)
                    )
                }
            }
        }
        stampApiKeyEdit(context, KEY_TORBOX_API_KEY, System.currentTimeMillis())
        pushApiKeysBlob()
    }

    // ── TorBox key verification, remembered ───────────────────────────
    //
    // VERIFY is a live read of the account, so its answer belongs to this
    // device - but it used to live ONLY in the Settings row's own state, which
    // dies with the screen: the viewer pressed VERIFY, saw "Connected", left
    // Settings and came back to a row that said "Saved" again, with no way to
    // tell a key this TV had already probed from one it had never touched. The
    // answer is remembered against the key it was made for (a fingerprint, not
    // the key), and a different key takes it away.

    /** Records that [context]'s current TorBox key was accepted by VERIFY. */
    fun markTorboxVerified(context: Context) {
        val key = storedApiKey(context, KEY_TORBOX_API_KEY)
        if (key.isBlank()) return
        apiKeyPrefs(context).edit()
            .putString(KEY_TORBOX_VERIFIED_FOR, torboxKeyFingerprint(key))
            .apply()
    }

    /** Forgets a remembered verification (a rejected key, or a cleared one). */
    fun clearTorboxVerification(context: Context) {
        apiKeyPrefs(context).edit().remove(KEY_TORBOX_VERIFIED_FOR).apply()
    }

    /**
     * Whether the key stored NOW is the one this device last verified.
     *
     * False for a blank key, a key that was replaced, and a key whose probe was
     * rejected - the row then shows its plain "Saved" line and offers VERIFY,
     * which is the truth: nothing has confirmed this key on this device.
     */
    fun isTorboxVerified(context: Context): Boolean {
        val key = storedApiKey(context, KEY_TORBOX_API_KEY)
        if (key.isBlank()) return false
        val remembered =
            apiKeyPrefs(context).getString(KEY_TORBOX_VERIFIED_FOR, "").orEmpty()
        return remembered.isNotEmpty() && remembered == torboxKeyFingerprint(key)
    }

    // ── TorBox account status, cached per profile and key ──────────────

    /** The last good `/user/me` answer for the CURRENT key, or null. */
    internal fun getCachedTorboxAccountStatus(context: Context): CachedTorBoxAccount? {
        val key = storedApiKey(context, KEY_TORBOX_API_KEY)
        if (key.isBlank()) return null
        val secure = apiKeyPrefs(context)
        val remembered = secure.getString(KEY_TORBOX_ACCOUNT_FOR, "").orEmpty()
        if (remembered.isEmpty() || remembered != torboxKeyFingerprint(key)) return null
        return TorBoxAccountRules.decodeCached(secure.getString(KEY_TORBOX_ACCOUNT_STATUS, null))
    }

    /** Saves a good account answer under the fingerprint of the current key. */
    internal fun saveTorboxAccountStatus(
        context: Context,
        status: CachedTorBoxAccount
    ) {
        val key = storedApiKey(context, KEY_TORBOX_API_KEY)
        if (key.isBlank()) return
        apiKeyPrefs(context).edit()
            .putString(KEY_TORBOX_ACCOUNT_FOR, torboxKeyFingerprint(key))
            .putString(KEY_TORBOX_ACCOUNT_STATUS, TorBoxAccountRules.encodeCached(status))
            .apply()
    }

    /** Forgets the cached account answer (key rejected or key changed). */
    fun clearTorboxAccountStatus(context: Context) {
        apiKeyPrefs(context).edit()
            .remove(KEY_TORBOX_ACCOUNT_FOR)
            .remove(KEY_TORBOX_ACCOUNT_STATUS)
            .apply()
    }

    // ── TheTVDB key and subscriber PIN (alternate episode orders) ────
    //
    // The KEY is optional and blank is the normal state: blank means the build's
    // own project key is used (TvdbConfig.apiKey), which is what every shipped
    // build has. A viewer who registered their own TVDB key pastes it here and
    // it wins - see TvdbConfig.apiKey(context).
    //
    // The PIN is optional too, and only a viewer who pays for a TVDB
    // subscription has one; it belongs to whichever key is in use and is only
    // needed when that key is a user-supported one.
    //
    // Both are encrypted and profile-scoped like every credential here, and
    // synced (they are in [SYNCED_API_KEYS]) so they are pasted once.
    fun getTvdbApiKey(context: Context): String =
        apiKeyPrefs(context).getString(KEY_TVDB_API_KEY, "")?.trim().orEmpty()

    fun setTvdbApiKey(context: Context, key: String) {
        val clean = key.trim()
        if (apiKeyValueRejection(clean) != null) return
        apiKeyPrefs(context).edit().putString(KEY_TVDB_API_KEY, clean).apply()
        // Never leave a plaintext copy behind.
        prefs(context).edit().remove(KEY_TVDB_API_KEY).apply()
        stampApiKeyEdit(context, KEY_TVDB_API_KEY, System.currentTimeMillis())
        pushApiKeysBlob()
    }

    fun getTvdbPin(context: Context): String =
        apiKeyPrefs(context).getString(KEY_TVDB_PIN, "")?.trim().orEmpty()

    fun setTvdbPin(context: Context, pin: String) {
        val clean = pin.trim()
        if (apiKeyValueRejection(clean) != null) return
        apiKeyPrefs(context).edit().putString(KEY_TVDB_PIN, clean).apply()
        // Never leave a plaintext copy behind.
        prefs(context).edit().remove(KEY_TVDB_PIN).apply()
        stampApiKeyEdit(context, KEY_TVDB_PIN, System.currentTimeMillis())
        pushApiKeysBlob()
    }

    // ── TheTVDB probe verdict (spec 2026-12-14, F1) ──────────────
    // The Settings row shows Working / Rejected from this, and a replaced key
    // reads as unchecked because the digest of the credential pair no longer
    // matches. The digest is the only thing kept - never the key or the PIN.
    fun markTvdbVerified(context: Context, fingerprint: String) {
        if (fingerprint.isBlank()) return
        apiKeyPrefs(context).edit()
            .putString(KEY_TVDB_VERIFIED_FOR, fingerprint)
            .remove(KEY_TVDB_REJECTED_FOR)
            .remove(KEY_TVDB_UNREACHABLE_FOR)
            .remove(KEY_TVDB_UNREACHABLE_CLASS)
            .apply()
    }

    fun markTvdbRejected(context: Context, fingerprint: String) {
        if (fingerprint.isBlank()) return
        apiKeyPrefs(context).edit()
            .putString(KEY_TVDB_REJECTED_FOR, fingerprint)
            .remove(KEY_TVDB_VERIFIED_FOR)
            .remove(KEY_TVDB_UNREACHABLE_FOR)
            .remove(KEY_TVDB_UNREACHABLE_CLASS)
            .apply()
    }

    /**
     * Records a transport failure for [fingerprint] (spec 2026-12-15, F3).
     *
     * This is reachability, not a Working/Rejected verdict: it does not clear a
     * real verdict and does not prove anything about the key.
     */
    fun markTvdbUnreachable(context: Context, fingerprint: String, errorClass: String) {
        if (fingerprint.isBlank()) return
        val safeClass = errorClass.trim().takeIf { it.isNotEmpty() && it.length <= 64 } ?: "unknown"
        apiKeyPrefs(context).edit()
            .putString(KEY_TVDB_UNREACHABLE_FOR, fingerprint)
            .putString(KEY_TVDB_UNREACHABLE_CLASS, safeClass)
            .apply()
    }

    /** The last transport class for [fingerprint], or null when none applies. */
    fun tvdbUnreachableClass(context: Context, fingerprint: String): String? {
        if (fingerprint.isBlank()) return null
        val p = apiKeyPrefs(context)
        if (p.getString(KEY_TVDB_VERIFIED_FOR, "") == fingerprint) return null
        if (p.getString(KEY_TVDB_REJECTED_FOR, "") == fingerprint) return null
        if (p.getString(KEY_TVDB_UNREACHABLE_FOR, "") != fingerprint) return null
        return p.getString(KEY_TVDB_UNREACHABLE_CLASS, "")?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun clearTvdbVerification(context: Context) {
        apiKeyPrefs(context).edit()
            .remove(KEY_TVDB_VERIFIED_FOR)
            .remove(KEY_TVDB_REJECTED_FOR)
            .remove(KEY_TVDB_UNREACHABLE_FOR)
            .remove(KEY_TVDB_UNREACHABLE_CLASS)
            .apply()
    }

    fun tvdbVerifyStatus(context: Context, fingerprint: String): TvdbVerifyStatus {
        if (fingerprint.isBlank()) return TvdbVerifyStatus.UNCHECKED
        val p = apiKeyPrefs(context)
        return when {
            p.getString(KEY_TVDB_VERIFIED_FOR, "") == fingerprint -> TvdbVerifyStatus.WORKING
            p.getString(KEY_TVDB_REJECTED_FOR, "") == fingerprint -> TvdbVerifyStatus.REJECTED
            else -> TvdbVerifyStatus.UNCHECKED
        }
    }

    // ── OMDb API key (awards text on the Detail screen) ──────────────
    // Optional key from omdbapi.com. With none saved the Awards fact simply
    // does not appear (see data/omdb/OmdbRepository); a blank key is never an
    // error. Stored encrypted and profile-scoped like the other credentials.
    //
    // The key SYNCS (it is in [SYNCED_API_KEYS]) so a paste on one TV reaches
    // the account's other devices, but it is never read through
    // [storedApiKey]/[migrateApiKey]: the plaintext `omdb_api_key` pref is the
    // PRE-MDBLIST ratings slot, whose contents belong to getMdbListApiKey's own
    // one-time migration (a key pasted there was an MDBList key). Migrating that
    // slot here — or letting the credentials blob read it via storedApiKey —
    // would race that migration and could publish the viewer's ratings key
    // under OMDB's name. The getter and the publish path both read the secure
    // store directly, under the same slot name this key has always had.
    fun getOmdbApiKey(context: Context): String =
        apiKeyPrefs(context).getString(KEY_OMDB_API_KEY, "")?.trim().orEmpty()

    fun setOmdbApiKey(context: Context, key: String) {
        apiKeyPrefs(context).edit().putString(KEY_OMDB_API_KEY, key.trim()).apply()
        // Deliberately NO prefs(context).edit().remove(KEY_OMDB_API_KEY) here:
        // that plaintext slot is the pre-MDBList ratings key getMdbListApiKey
        // still migrates out of, not an OMDB copy, so clearing it on a paste
        // could lose the viewer's ratings key. (The other keys can clear their
        // plaintext copies because those slots really were their own.)
        stampApiKeyEdit(context, KEY_OMDB_API_KEY, System.currentTimeMillis())
        pushApiKeysBlob()
    }

    // ── Add TorBox cloud files to the Library ────────────────────────
    // Off by default. With a TorBox key entered and this on, the account's
    // TorBox torrents are resolved and added to My List (see TorBoxLibrarySync).
    // Synced: which cloud titles a viewer keeps is a library preference, not a
    // device capability.
    fun getTorboxLibrarySync(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TORBOX_LIBRARY_SYNC, false)

    fun setTorboxLibrarySync(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TORBOX_LIBRARY_SYNC, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Add a missing torrent when a cached hash source is pressed ────
    // Off by default. A source that is only an infohash cannot be played by
    // this app without the viewer's debrid account, and the only way to play
    // one the account does not hold yet is to add it there first
    // (see data/debrid/TorBoxResolve). That is a write to the viewer's own
    // TorBox account: it shows up in their cloud, and if TorBox's cached verdict
    // is stale it is a real download against their quota. Hence opt-in, and
    // hence the wording of the Settings row rather than a silent default.
    //
    // Synced, like the library sync beside it: it is a statement about the
    // ACCOUNT (what this viewer lets the app put in it), not about one device's
    // screen or decoder, so the other TV in the house should not have to be told
    // separately - and a viewer who turns it off wants that everywhere.
    fun getTorboxResolveCreate(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TORBOX_RESOLVE_CREATE, false)

    fun setTorboxResolveCreate(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TORBOX_RESOLVE_CREATE, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Cached sources only, in the picker ───────────────────────────
    // Off by default (spec F1), and deliberately so: a viewer with no TorBox
    // key sees today's list, and so does one who wants the uncached rows on
    // screen (to add one in TorBox's own app, say). The default is a constant
    // here and nowhere else - the filter itself asks this question and must
    // never bake "on" into its rule. Changing the default later is this line.
    //
    // This pref only ever HIDES rows in the picker (see StreamsViewModel): it
    // does not touch resolving, auto-play, the walk or downloads, all of which
    // already refuse an uncached hash on their own terms.
    //
    // Synced, like the two TorBox rows above: it is a statement about the
    // account (what this viewer wants served from it), not about one device's
    // screen or decoder, so setting it once covers the household's TVs.
    fun getTorboxCachedOnly(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TORBOX_CACHED_ONLY, false)

    fun setTorboxCachedOnly(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TORBOX_CACHED_ONLY, enabled).apply()
        // Also the picker's cue to re-publish: the list is a view over the rows
        // it already holds, so a toggle re-filters in place instead of fetching
        // again (see StreamsViewModel.reapplyCachedOnlyFilter).
        syncDisplayPrefsBlob(context)
    }

    // ── TorBox cloud files in the stream picker ──────────────────────
    //
    // Per profile, like the sync's own toggle: one shared household TorBox
    // account, each profile deciding what IT sees (spec F5b). A profile with
    // this on sees its account's cloud rows on the titles it opens; a profile
    // with it off sees the single "Show TorBox cloud file" offer where a file
    // matches. Off by default - see the key's own note.
    //
    // Synced with the profile, like the two TorBox switches above: it is a
    // statement about what this viewer wants offered, so the phone and the TV
    // should not disagree about it.
    fun getTorboxCloudRows(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TORBOX_CLOUD_ROWS, false)

    fun setTorboxCloudRows(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TORBOX_CLOUD_ROWS, enabled).apply()
        // The picker re-publishes from what it already holds (see
        // StreamsViewModel.revealCloudRows), so flipping this in the offer row
        // reveals the rows without a second fetch.
        syncDisplayPrefsBlob(context)
    }

    // ── Home rails: hide not-yet-released titles (digital filter) ─────
    fun getHomeRailHideUpcoming(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HIDE_UPCOMING, false)

    fun setHomeRailHideUpcoming(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HIDE_UPCOMING, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Art: software bitmaps (F6 experiment, 2026-11-20; rescoped 2026-11-21) ──
    //
    // OFF means the two full-bleed heroes (Home, Detail) decode in hardware;
    // every rail tile, poster and logo stays software either way. It began as a
    // global switch, and the A/B on the TCL showed why it cannot be one:
    // hardware decoding was faster per image (worst decode 2647ms -> 1258ms) but
    // an evicted hardware bitmap's pixels are native, so nothing collects them -
    // 53MB of dead art sat outside the 48MB cache budget and the system trimmed
    // the rail mid-scroll (see data/image/BackdropArt).
    //
    // Read once, when the image loader is built, so a change applies on the next
    // launch - which is exactly how an A/B is measured.
    fun getSoftwareImageBitmaps(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SOFTWARE_IMAGE_BITMAPS, false)

    fun setSoftwareImageBitmaps(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SOFTWARE_IMAGE_BITMAPS, enabled).apply()
    }

    // ── Home rails: hide titles this profile has finished ────────────
    //
    // Off by default, exactly like the Library's own WATCHED HIDDEN filter is:
    // a rail that silently drops what the viewer just finished reads as a rail
    // that lost a title. Only COMPLETED titles are hidden - a title with a
    // resume point is still being watched, and Home's Up Next rail is where it
    // belongs, not something to sweep away.
    fun getHomeRailHideWatched(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HIDE_WATCHED_ON_HOME, false)

    fun setHomeRailHideWatched(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HIDE_WATCHED_ON_HOME, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Pick something choices (per profile, synced TV/phone) ─────────
    private const val KEY_PICKER_RUNTIME = "picker_runtime"
    private const val KEY_PICKER_MOOD = "picker_mood"
    private const val KEY_PICKER_SOURCES = "picker_sources"
    private const val KEY_COLLECTION_SORT = "collection_sort"

    fun getCollectionSort(context: Context): com.kennyb1201.kbstream.ui.collection.CollectionSort =
        com.kennyb1201.kbstream.ui.collection.CollectionSort.fromName(
            prefs(context).getString(KEY_COLLECTION_SORT, null)
        )

    fun setCollectionSort(
        context: Context,
        value: com.kennyb1201.kbstream.ui.collection.CollectionSort
    ) {
        prefs(context).edit().putString(KEY_COLLECTION_SORT, value.name).apply()
        syncDisplayPrefsBlob(context)
    }

    fun getPickerRuntime(context: Context): String? =
        prefs(context).getString(KEY_PICKER_RUNTIME, null)

    fun setPickerRuntime(context: Context, value: String) {
        prefs(context).edit().putString(KEY_PICKER_RUNTIME, value).apply()
        syncDisplayPrefsBlob(context)
    }

    fun getPickerMood(context: Context): String? =
        prefs(context).getString(KEY_PICKER_MOOD, null)

    fun setPickerMood(context: Context, value: String) {
        prefs(context).edit().putString(KEY_PICKER_MOOD, value).apply()
        syncDisplayPrefsBlob(context)
    }

    fun getPickerSources(context: Context): String? =
        prefs(context).getString(KEY_PICKER_SOURCES, null)

    fun setPickerSources(context: Context, value: String) {
        prefs(context).edit().putString(KEY_PICKER_SOURCES, value).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Whole-app language (per profile, synced, default Auto) ───────
    //
    // Auto returns "" and leaves every existing behaviour byte-identical.
    // The one-time seeding rule fills audio/subtitle only on the first
    // explicit pick when each is still Auto; deliberate choices are never
    // overwritten and later picks never re-seed.
    fun getAppLanguage(context: Context): String =
        AppLanguage.normalize(prefs(context).getString(KEY_APP_LANGUAGE, AppLanguage.AUTO))

    fun getAppLanguageDefaultsSeeded(context: Context): Boolean =
        prefs(context).getBoolean(KEY_APP_LANGUAGE_SEEDED, false)

    // ── Region (per profile, synced, default US) ─────────────────────
    fun getAppRegion(context: Context): String =
        AppRegion.normalize(prefs(context).getString(KEY_APP_REGION, AppRegion.DEFAULT))

    fun setAppRegion(context: Context, region: String) {
        prefs(context).edit().putString(KEY_APP_REGION, AppRegion.normalize(region)).apply()
        syncDisplayPrefsBlob(context)
    }

    fun setAppLanguage(context: Context, language: String) {
        val after = AppLanguage.normalize(language)
        val before = getAppLanguage(context)
        val alreadySeeded = getAppLanguageDefaultsSeeded(context)
        val plan = AppLanguage.seedDefaults(
            explicitBefore = before,
            explicitAfter = after,
            alreadySeeded = alreadySeeded,
            audioPreference = getPreferredAudioLanguage(context),
            subtitlePreference = getPreferredSubtitleLanguage(context)
        )
        val editor = prefs(context).edit().putString(KEY_APP_LANGUAGE, after)
        if (plan.seeded != alreadySeeded) {
            editor.putBoolean(KEY_APP_LANGUAGE_SEEDED, plan.seeded)
        }
        plan.audio?.let { editor.putString(KEY_PREFERRED_AUDIO_LANG, it) }
        plan.subtitle?.let { editor.putString(KEY_PREFERRED_SUBTITLE_LANG, it) }
        editor.apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Browse & discover: original-language catalogs ────────────────
    //
    // On by default. Every discover rail behind the Search browse chips then
    // sends with_original_language=en, so a Studio/Service/Genre/Keyword/
    // Decade page is an English catalog instead of a worldwide one — which is
    // what the rails kept surfacing (foreign broadcasters' slates, anime
    // shorts, non-US soap operas) no matter how the sort was floored.
    //
    // Off is the escape hatch for the categories where English-only is
    // actively wrong: Animation (anime is Japanese), and the Spanish-language
    // networks (Telemundo, Univision) whose catalog is Spanish by definition.
    fun getBrowseEnglishOnly(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BROWSE_ENGLISH_ONLY, true)

    fun setBrowseEnglishOnly(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BROWSE_ENGLISH_ONLY, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Home rails: landscape backdrop cards instead of posters ───────
    fun getHomeLandscapeCards(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LANDSCAPE_CARDS, false)

    fun setHomeLandscapeCards(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_LANDSCAPE_CARDS, enabled).apply()
        // Batch G1: Home landscape joins the synced per-profile appearance set.
        syncDisplayPrefsBlob(context)
    }

    // ── Global landscape posters (every poster surface, not just Home) ─
    // A separate switch from the Home-rails one above, and the two must not
    // bleed into each other: [landscapePostersActive] is the every-surface
    // switch alone, while a Home surface asks [homeLandscapeActive], which the
    // everywhere switch also turns on. The Home switch must never reach a
    // non-Home surface.
    fun getLandscapePosters(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LANDSCAPE_POSTERS, false)

    fun setLandscapePosters(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_LANDSCAPE_POSTERS, enabled).apply()
        // Batch G1: Landscape Posters joins the synced per-profile appearance set.
        syncDisplayPrefsBlob(context)
    }

    /**
     * The "Landscape Posters Everywhere" switch alone: true when every poster
     * surface — not just Home — renders 16:9 landscape cards. A Home surface
     * must ask [homeLandscapeActive] instead, or the Home-rails switch would
     * reshape the whole app (the bug this split fixes).
     */
    fun landscapePostersActive(context: Context): Boolean =
        getLandscapePosters(context)

    /**
     * The landscape state for a HOME surface: on when the everywhere switch is
     * on, or the Home-rails switch is on. This is the only place the Home
     * switch is allowed to matter.
     */
    fun homeLandscapeActive(context: Context): Boolean =
        getLandscapePosters(context) || getHomeLandscapeCards(context)

    // ── Detail: the episode area's layout, vertical list or sideways rail ──
    //
    // Screen geometry, not identity, and device-local on purpose: how a season
    // is best browsed on a 6.7" phone says nothing about what a 65" television
    // should draw - and the TV page does not read this pref at all, so the two
    // cannot drift onto each other's answer. It stops at
    // [notifyDisplayPrefChanged] rather than [syncDisplayPrefsBlob] for the
    // same reason as Poster Size and the landscape pair (see
    // PrefsPayloadBuilder.SYNCED_PREF_KEYS).
    //
    // Default false - the vertical list - so an install that never touches the
    // Settings → Posters & Browsing → Episode layout row is exactly the screen
    // it was before that row existed.
    fun getDetailEpisodeRail(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DETAIL_EPISODE_RAIL, false)

    fun setDetailEpisodeRail(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_DETAIL_EPISODE_RAIL, enabled).apply()
        notifyDisplayPrefChanged()
    }

    // ── Detail: Where to Watch row ────────────────────────────────────────
    // Per-profile and synced, default ON (absent = on). Off means Detail does
    // not fetch providers and does not paint the row or its attribution.
    fun getWatchProvidersEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DETAIL_WATCH_PROVIDERS, true)

    fun setWatchProvidersEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_DETAIL_WATCH_PROVIDERS, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Poster eye badge: shows started-but-not-finished shows ────────
    fun getPosterPartialWatchBadge(context: Context): Boolean =
        prefs(context).getBoolean(KEY_POSTER_PARTIAL_WATCH_BADGE, true)

    fun setPosterPartialWatchBadge(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_POSTER_PARTIAL_WATCH_BADGE, enabled).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Poster border: the faint edge every poster tile draws ─────────
    // A display pref like poster size, so it rides the same sync blob: the
    // strength someone likes is a viewing preference, not a device capability.
    // Stored as an Int ordinal (see PosterBorder), read through the tolerant
    // dual-type helper because the sync applier writes numbers back as Long.
    //
    // The default is 1 (PosterBorder.SUBTLE), spelled as a plain Int because a
    // data-layer store must not reach into the UI enum that draws the border.
    // PosterBorderDefaultTest pins the two together.
    internal const val DEFAULT_POSTER_BORDER_STRENGTH = 1

    fun getPosterBorderStrength(context: Context): Int =
        readIntPref(
            context,
            KEY_POSTER_BORDER_STRENGTH,
            // Kept in lock-step with PosterBorder.DEFAULT (SUBTLE) by a unit
            // test; the data layer cannot reference the UI enum that draws it.
            DEFAULT_POSTER_BORDER_STRENGTH
        )

    fun setPosterBorderStrength(context: Context, strength: Int) {
        prefs(context).edit().putInt(KEY_POSTER_BORDER_STRENGTH, strength).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Poster edge (corner shape, all poster surfaces) ──────────────
    // 0=straight, 1=rounded (default), 2=pill. Spelled as a plain Int for the
    // same reason as the border strength: the data layer must not reference
    // the UI enum that draws the shape. PosterEdgeDefaultTest pins it to
    // PosterEdge.DEFAULT.
    internal const val DEFAULT_POSTER_EDGE = 1

    fun getPosterEdge(context: Context): Int =
        readIntPref(
            context,
            KEY_POSTER_EDGE,
            DEFAULT_POSTER_EDGE
        )

    fun setPosterEdge(context: Context, edge: Int) {
        prefs(context).edit().putInt(KEY_POSTER_EDGE, edge).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Stream badges: chips above or below the file name ────────────
    /**
     * Where a source's badge chips sit relative to the file name, in both the
     * player's source picker and the streams screen. True = above the name
     * (the default; the chips read as a header over the file they describe).
     */
    fun getBadgesAboveFile(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BADGES_ABOVE_FILE, true)

    fun setBadgesAboveFile(context: Context, above: Boolean) {
        prefs(context).edit().putBoolean(KEY_BADGES_ABOVE_FILE, above).apply()
        syncDisplayPrefsBlob(context)
    }

    // ── Settings: the pane the rail should reopen on ─────────────────
    /** A [com.kennyb1201.kbstream.ui.settings.SettingsPane] name, or null. */
    fun getLastSettingsPane(context: Context): String? =
        prefs(context).getString(KEY_LAST_SETTINGS_PANE, null)

    fun setLastSettingsPane(context: Context, pane: String) {
        prefs(context).edit().putString(KEY_LAST_SETTINGS_PANE, pane).apply()
    }

    // ── Who's Watching on launch ──────────────────────────────────────
    /**
     * True (the default, and the app's behaviour before the row existed) means a
     * cold launch opens on Who's Watching so every session starts under a
     * chosen identity. False skips the picker and goes straight into the last
     * used profile, which `ProfileManager.init` has already re-established.
     *
     * DEVICE-LOCAL: how a particular screen is shared is not an account fact.
     * It stops at [notifyDisplayPrefChanged] and is never enqueued, exactly like
     * Poster Size and the episode layout.
     */
    fun getShowProfilePicker(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_PROFILE_PICKER, true)

    fun setShowProfilePicker(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_PROFILE_PICKER, enabled).apply()
        notifyDisplayPrefChanged()
    }

    // ── Sports hub: which leagues the hub renders ─────────────────────
    /**
     * The ESPN league paths the sports hub is allowed to show and fetch.
     *
     * Stored as the league PATHS (`"basketball/nba"`) rather than an index or
     * a label: the catalog can be reordered or relabelled without silently
     * changing what somebody had turned on, and an entry this build no longer
     * knows is simply ignored by
     * [com.kennyb1201.kbstream.data.sports.SportsLeagues.enabled].
     *
     * Per profile via [prefs], like the other content preferences - a profile
     * with a tiny playlist wants a smaller hub. Every league is the default (see
     * [com.kennyb1201.kbstream.data.sports.SportsLeagues.DEFAULT_ENABLED]), so
     * no sport is hidden from a viewer who watches all of them; the hub's
     * leagues panel is what narrows it. Synced to the account (see
     * [syncDisplayPrefsBlob]), so the other TV comes up with the same hub.
     */
    fun getSportsEnabledLeagues(context: Context): Set<String> =
        readSportsSet(context, KEY_SPORTS_LEAGUES)
            ?: com.kennyb1201.kbstream.data.sports.SportsLeagues.DEFAULT_ENABLED

    fun setSportsEnabledLeagues(context: Context, leagues: Set<String>) {
        prefs(context).edit().putString(KEY_SPORTS_LEAGUES, encodeSportsSet(leagues)).apply()
        syncDisplayPrefsBlob(context)
    }

    /**
     * Turns one league on or off around whatever is already enabled.
     *
     * Read-modify-write through [getSportsEnabledLeagues], so an untoggled
     * league keeps its state and a first-ever toggle starts from the defaults
     * rather than from an empty set.
     */
    fun setSportsLeagueEnabled(context: Context, path: String, enabled: Boolean) {
        val current = getSportsEnabledLeagues(context)
        val next = if (enabled) current + path else current - path
        setSportsEnabledLeagues(context, next)
    }

    /**
     * The viewer's own league order, as a run of league paths.
     *
     * Empty means "catalog order", which is what a fresh install gets and what
     * an install that never touched the move controls keeps: nothing has to be
     * written for the default to be right, and a partial list still resolves
     * (see [com.kennyb1201.kbstream.data.sports.SportsLeagues.ordered]).
     *
     * Stored as paths for the same reason the enabled set is: the catalog can
     * gain a league or be relabelled without silently shuffling somebody's
     * arrangement, and a path this build no longer knows is ignored rather than
     * crashing the order. Synced per profile, like the enabled set beside it.
     */
    fun getSportsLeagueOrder(context: Context): List<String> =
        prefs(context).getString(KEY_SPORTS_LEAGUE_ORDER, "").orEmpty()
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    fun setSportsLeagueOrder(context: Context, order: List<String>) {
        prefs(context).edit()
            .putString(KEY_SPORTS_LEAGUE_ORDER, order.joinToString("\n"))
            .apply()
        syncDisplayPrefsBlob(context)
    }

    /**
     * The teams the hub's FAVORITES tab is built from, as
     * [com.kennyb1201.kbstream.data.sports.SportsTeam.favoriteKey] strings.
     *
     * Per profile via [prefs], exactly like the league toggles beside it: who
     * you follow is part of whose hub it is, and a kids profile's fandom is not
     * the parent's. Synced to the account, so a followed team follows the
     * viewer onto every TV.
     */
    fun getSportsFavoriteTeams(context: Context): Set<String> =
        readSportsSet(context, KEY_SPORTS_FAVORITE_TEAMS).orEmpty()

    fun setSportsFavoriteTeams(context: Context, teams: Set<String>) {
        prefs(context).edit().putString(KEY_SPORTS_FAVORITE_TEAMS, encodeSportsSet(teams)).apply()
        syncDisplayPrefsBlob(context)
    }

    /**
     * Adds or removes one team around whatever is already favourited, and
     * returns the result so the caller does not have to re-read the store.
     *
     * Read-modify-write through [getSportsFavoriteTeams], the way
     * [setSportsLeagueEnabled] works: a toggle is a delta, and the next one has
     * to start from the set the last one left behind.
     */
    fun setSportsTeamFavorite(
        context: Context,
        key: String,
        favorite: Boolean
    ): Set<String> {
        val current = getSportsFavoriteTeams(context)
        val next = if (favorite) current + key else current - key
        setSportsFavoriteTeams(context, next)
        return next
    }

    /**
     * Whether the hub may post a reminder when a followed team's game is about
     * to start.
     *
     * Default ON: following a team IS the opt-in, and a viewer who followed a
     * team has already said they care when it plays. The worker is only ever
     * scheduled while at least one team is followed, so the default costs
     * nothing to somebody who never used the hub.
     *
     * Synced with its sports siblings (settings reorg Q4): this is a per-profile
     * viewing choice, not a device capability - a viewer who turned reminders off
     * on the TV does not want the phone buzzing about the same game. Two
     * consequences are deliberate:
     *
     *  - a device that never touched the switch publishes NOTHING for it, so no
     *    default is written onto the account on upgrade and the other device's
     *    own value stands until someone toggles it;
     *  - the merge is per key with its own edit stamp, so this answer never
     *    reverts a newer edit to the followed teams or the enabled leagues.
     *
     * The per-GAME requests in SportsReminderStore do NOT travel: only this
     * master follows the profile, and each device still schedules and notifies
     * from its own followed-team set.
     */
    fun getSportsGameReminders(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SPORTS_GAME_REMINDERS, true)

    /** Profile-scoped sports reads for the reminder worker (every profile is covered). */
    fun getSportsEnabledLeaguesForProfile(context: Context, profileId: String): Set<String> =
        readSportsSet(prefs(context, profileId), KEY_SPORTS_LEAGUES)
            ?: com.kennyb1201.kbstream.data.sports.SportsLeagues.DEFAULT_ENABLED

    fun getSportsFavoriteTeamsForProfile(context: Context, profileId: String): Set<String> =
        readSportsSet(prefs(context, profileId), KEY_SPORTS_FAVORITE_TEAMS).orEmpty()

    fun getSportsGameRemindersForProfile(context: Context, profileId: String): Boolean =
        prefs(context, profileId).getBoolean(KEY_SPORTS_GAME_REMINDERS, true)

    fun getSportsPlaceLeagueForProfile(context: Context, profileId: String): String =
        prefs(context, profileId).getString(KEY_SPORTS_PLACE_LEAGUE, "").orEmpty()

    fun getSportsPlaceViewForProfile(context: Context, profileId: String): String =
        prefs(context, profileId).getString(KEY_SPORTS_PLACE_VIEW, "").orEmpty()

    fun getSportsPlaceDayForProfile(context: Context, profileId: String): Int =
        readIntPref(prefs(context, profileId), KEY_SPORTS_PLACE_DAY, 0)

    fun getSportsPlaceDayStampForProfile(context: Context, profileId: String): String =
        prefs(context, profileId).getString(KEY_SPORTS_PLACE_DAY_STAMP, "").orEmpty()

    /** The last hub place left on this profile: league/tab, view and day. */
    fun getSportsPlaceLeague(context: Context): String =
        prefs(context).getString(KEY_SPORTS_PLACE_LEAGUE, "").orEmpty()

    fun getSportsPlaceView(context: Context): String =
        prefs(context).getString(KEY_SPORTS_PLACE_VIEW, "").orEmpty()

    fun getSportsPlaceDay(context: Context): Int =
        readIntPref(context, KEY_SPORTS_PLACE_DAY, 0)

    fun getSportsPlaceDayStamp(context: Context): String =
        prefs(context).getString(KEY_SPORTS_PLACE_DAY_STAMP, "").orEmpty()

    fun setSportsPlace(context: Context, leaguePath: String, viewName: String, dayOffset: Int) {
        prefs(context).edit()
            .putString(KEY_SPORTS_PLACE_LEAGUE, leaguePath)
            .putString(KEY_SPORTS_PLACE_VIEW, viewName)
            .putInt(KEY_SPORTS_PLACE_DAY, dayOffset)
            .putString(KEY_SPORTS_PLACE_DAY_STAMP, java.time.LocalDate.now().toString())
            .apply()
        syncDisplayPrefsBlob(context)
    }

    fun setSportsGameReminders(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SPORTS_GAME_REMINDERS, enabled).apply()
        // Publishes the answer for the account, exactly as the three siblings
        // above do. There is no reschedule here for the RECEIVING device: an
        // arriving value cannot rearm another box's WorkManager, so the round
        // itself reads this switch before it posts (SportsNotificationWorker.run).
        syncDisplayPrefsBlob(context)
    }

    /**
     * A stored league/team set, or null when the key was never written.
     *
     * Newline-separated String rather than a StringSet so the value can ride the
     * display-prefs sync blob, whose payload carries JSON primitives only - a
     * StringSet has no representation there and so could never leave the device.
     * A set written by an older build is still read back as one, so the format
     * change is invisible to an upgrading install.
     */
    private fun readSportsSet(context: Context, key: String): Set<String>? =
        readSportsSet(prefs(context), key)

    private fun readSportsSet(prefs: SharedPreferences, key: String): Set<String>? =
        when (val raw = prefs.all[key]) {
            is String -> raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            is Set<*> -> raw.filterIsInstance<String>().toSet()
            else -> null
        }

    /** The stored form of a sports set. Paths and keys carry no newline of their own. */
    private fun encodeSportsSet(values: Set<String>): String =
        values.filter { it.isNotBlank() }.joinToString("\n")

    /**
     * The value the display-prefs blob carries for a stored sports set, or null
     * when there is nothing for it to carry.
     *
     * [readSportsSet] is the local READ of a set, and it accepts both formats
     * because an upgrading install may still hold the legacy StringSet. Sync
     * needs the EMISSION, and a StringSet has no representation in the
     * primitive-only display blob (`prefsValueString` in SyncPrefsPayload drops
     * anything that is not a JSON primitive), so that stored value was left out
     * of the payload: the arrangement read back fine on the device it was set on
     * and never reached the other TV until each setting was re-saved.
     * Normalizing here, beside
     * [encodeSportsSet], keeps the format knowledge in one place.
     *
     * A String is returned exactly as stored: it is already the setters' form,
     * and re-splitting and re-joining it could only reorder or drop something
     * the app itself reads back verbatim. A legacy Set normalizes to that same
     * newline-separated form; an empty result stays absent, the way a key that
     * was never written already is.
     */
    internal fun sportsSetForSync(value: Any?): String? =
        when (value) {
            is String -> value
            is Set<*> ->
                encodeSportsSet(value.filterIsInstance<String>().toSet()).ifEmpty { null }
            else -> null
        }

    /**
     * A display pref changed on THIS device: tick the same counter a pulled
     * blob ticks, so a screen already composed re-reads it (see
     * [com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier.notifyLocalPrefChange]).
     *
     * Local only by design: it is what the DEVICE-LOCAL display prefs reach
     * their readers through. Batch G1 moved `poster_size`,
     * `home_landscape_cards` and `landscape_posters` into the synced
     * per-profile set, so their setters use [syncDisplayPrefsBlob] instead.
     */
    private fun notifyDisplayPrefChanged() {
        com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier.notifyLocalPrefChange()
    }

    /**
     * Cross-device sync: called by every setter of a SYNCED pref. Debounced
     * inside SupabaseSync (outbox coalescing), so spamming toggles is cheap.
     */
    internal fun syncDisplayPrefsBlob(context: Context) {
        // A local edit is a change every tile reading this pref has to see, not
        // only the switch that wrote it.
        notifyDisplayPrefChanged()
        com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext?.let { appContext ->
            com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueuePrefs(
                appContext,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_DISPLAY_PREFS,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.buildDisplayPrefs(appContext)
            )
        }
    }
}
