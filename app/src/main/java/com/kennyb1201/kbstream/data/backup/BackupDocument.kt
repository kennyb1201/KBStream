package com.kennyb1201.kbstream.data.backup

import org.json.JSONArray
import org.json.JSONObject

/**
 * The backup document's shape and its validation, without Android in them
 * (release blocker spec 2026-12-11, F3 and F5).
 *
 * Export writes version 2: the profile the backup belongs to, the sections it
 * carries, and the sections it deliberately does not. Import validates the
 * WHOLE document before anything is cleared - rows, sections, profile identity -
 * because "refused" has to mean nothing changed, and a half-parsed file that
 * cleared the library first is the failure this class exists to stop.
 *
 * Deliberately no Room and no Context: a JVM test can pin the empty-history
 * distinction, the unreadable-row refusal, the excluded sections and the
 * profile mismatch without a device.
 */
internal object BackupDocument {

    const val APP = "kbstream"
    const val VERSION = 2

    /** The word "complete" is earned by a household export only. */
    const val SCOPE_PROFILE = "profile"
    const val SCOPE_HOUSEHOLD = "household"

    /**
     * Batch F1: the named backup boundary for the device store. Display and
     * audio settings are one answer per box, shared by every profile, so a
     * per-profile backup never carries them.
     */
    const val DEVICE_PREFS_SCOPE_NOTE =
        "Device display and audio settings (Dolby Vision, HDR10+, AFR, aspect, " +
            "quality cap, tunneling, MPV output, decoder and audio tuning) stay on " +
            "this box, shared by every profile, and are not carried by a backup."

    /**
     * Sections a backup must NEVER carry, and an imported file must never
     * contain: the tracker grants are account credentials that arrive by an
     * OAuth round trip on the device that will use them. A file with one of
     * these is refused rather than silently stripped - a document claiming to
     * carry secrets this build never writes is not one this build wrote.
     *
     * `api_keys` and `profiles` LEFT this set on 2026-12-12. They used to be
     * excluded as credentials, and the result was a backup that could not
     * restore a device: the profile list was missing, and the API keys were
     * masked in Settings, so there was no way to carry them across by hand -
     * the field report was "backup export says no profile included". A backup is
     * the user's own file (encrypted unless they explicitly chose otherwise),
     * so it carries both. The profile BLOB carries PIN hashes with it; that is
     * the point of restoring the profile, and the plaintext-export warning names
     * it.
     */
    val EXCLUDED_SECTIONS = setOf(
        "simkl_auth",
        "simkl_link",
        "trakt_auth",
        "bingecat_auth",
        "kitsu_auth",
        "mal_auth",
        "anilist_auth"
    )

    /**
     * Sections this build knows how to apply. Unknown sections are reported
     * instead of being dropped on the floor, and the whole restore is refused
     * before anything is written.
     */
    val ALLOWED_SECTIONS: Set<String> = setOf(
        "display_prefs",
        "library_home_rails",
        "addons",
        "simkl_auth",
        "simkl_link",
        "trakt_auth",
        "bingecat_auth",
        "kitsu_auth",
        "mal_auth",
        "anilist_auth",
        "bingecat_profile_map",
        "iptv_config",
        "api_keys",
        "watched_overrides",
        "kb_home_order",
        "kb_browse_shortcuts",
        "kb_custom_catalogs",
        "kb_collections",
        "badge_pack",
        "library",
        "library_lists",
        "dismissals",
        "taste_signals",
        "hidden_titles",
        "picker_not_tonight",
        "profiles"
    )

    /**
     * The complete set of player preference keys a restore may write. A crafted
     * file cannot inject arbitrary SharedPreferences entries (or nested values)
     * into the player store.
     */
    val ALLOWED_PLAYER_PREFS: Set<String> = setOf(
        "__api_keys_synced_at__", "__api_keys_synced_kid__",
        "__torbox_account_for__", "__torbox_account_status__",
        "__torbox_verified_for__", "__tvdb_rejected_for__",
        "__tvdb_unreachable_class__", "__tvdb_unreachable_for__", "__tvdb_verified_for__",
        "accent_index", "allow_metered_guide_updates", "allow_metered_updates", "amoled_black", "anilist_username",
        "anime_skip_client_id", "aniskip_vote_install_id", "app_language",
        "app_language_defaults_seeded", "app_region", "audio_decoder",
        "audio_dialogue_boost", "audio_downmix_target", "audio_night_mode",
        "audio_night_strength", "visual_night_enabled", "visual_night_dim",
        "visual_night_warmth", "visual_night_schedule_start", "visual_night_schedule_end",
        "audio_output_mode", "audio_volume_boost_db", "auto_fetch_subtitles",
        "auto_play_next", "auto_play_wait_sec", "auto_select_stream", "auto_skip_credits",
        "auto_skip_intro", "auto_skip_outro", "auto_skip_recap", "chapter_scrub_snap",
        "autoplay_addon_keys", "autoplay_addon_mode",
        "badges_above_file", "because_you_watched_popup", "because_you_watched_popup_percent",
        "binge_group_fallback", "binge_group_prefer", "binge_group_reuse",
        "browse_english_only", "cellular_data_saver", "clean_sdh_captions", "collection_sort",
        "consecutive_autoplays", "custom_accent_color", "custom_external_player_label",
        "custom_external_player_package", "decoder_mode", "decoder_priority",
        "default_aspect_ratio", "default_buffer_mode", "default_subtitle_bg",
        "default_subtitle_color", "default_subtitle_edge", "default_subtitle_opacity",
        "default_subtitle_typeface", "default_subtitle_position", "default_subtitle_size",
        "player_title_prefs", "subtitle_follow_system", "detail_episode_rail",
        "detail_trailer_autoplay", "detail_trailer_delay_ms", "detail_watch_providers",
        "dv_compat_mode", "dv_convert_p5_to_81", "dv_convert_p7_to_81", "dv_p5_gles_correction",
        "dv_passthrough_failed_at", "dynamic_color", "enable_pip", "enable_tunneling",
        "external_player_ask_each_time", "external_player_label", "external_player_package",
        "external_player_trust_return", "fanart_client_key", "hdr_chrome_dim",
        "hdr_chrome_dim_level",
        "hero_trailer_autoplay", "hero_trailer_delay_ms", "hero_trailer_muted",
        "hidden_skip_segments", "hold_to_glide", "home_billboard_cycle_ms",
        "home_billboard_enabled", "home_billboard_feeds", "home_billboard_trailer_delay_ms",
        "home_billboard_trailer_mode", "home_billboard_trailer_muted", "home_card_expand_ms",
        "home_landscape_cards", "home_layout", "home_rail_hide_upcoming",
        "home_rail_hide_watched", "home_rail_show_addon_name", "home_rail_show_catalog_type",
        "kb_folder_grid_pin", "kitsu_username", "landscape_posters", "last_settings_pane",
        "learned_sustainable_mbps", "live_reminder_notifications", "match_frame_rate",
        "max_auto_play_quality", "mdblist_api_key", "mpv_for_24fps_1080", "mpv_for_anime",
        "mpv_vo", "new_episode_notifications", "next_episode_popup",
        "next_episode_popup_percent", "notification_permission_asked", "opensubtitles_api_key",
        "picker_mood", "picker_runtime", "picker_sources", "player_engine",
        "player_playback_speed", "poster_border_strength", "poster_caption_rating",
        "poster_caption_title", "poster_caption_year", "poster_edge",
        "poster_partial_watch_badge", "poster_size", "prefer_descriptive_audio",
        "prefer_whole_frame_rate", "preferred_audio_language", "preferred_subtitle_language",
        "prewarm_next_episode", "pure_black_surface", "resume_authority",
        "screensaver_backdrops", "screensaver_enabled", "screensaver_genres",
        "screensaver_shown", "screensaver_timeout", "search_rail_show_addon_name",
        "search_rail_show_catalog_type", "show_profile_picker", "software_image_bitmaps",
        "spoiler_free", "sports_enabled_leagues", "sports_favorite_teams",
        "sports_game_reminders", "sports_hub_place_day", "sports_hub_place_day_stamp",
        "sports_hub_place_league", "sports_hub_place_view", "sports_league_order",
        "still_there_episodes", "still_there_prompt", "strip_hdr10_plus", "subtitle_mode",
        "thesportsdb_api_key", "torbox_api_key", "torbox_cached_only", "torbox_cloud_rows",
        "torbox_library_sync", "torbox_resolve_create", "tvdb_api_key", "tvdb_pin",
        "use_24h_clock", "use_stream_ranker", "video_decoder", "youtube_po_token_enabled"
    )

    /** The identity block the document carries. */
    data class ProfileInfo(
        val id: String?,
        val name: String?,
        val kids: Boolean
    )

    /** A parsed document, validated and still in JSON. */
    data class Parsed(
        val version: Int,
        val scope: String,
        val profile: ProfileInfo,
        val historyRows: List<JSONObject>,
        val watchedRows: List<JSONObject>,
        val sections: List<Pair<String, JSONObject>>,
        val playerPrefs: JSONObject?,
        val addonsJson: String?,
        val watchedOverrides: List<String>,
        val droppedHistory: Int,
        val droppedWatched: Int,
        val exportedAt: Long = 0L
    )

    /** A document this importer refuses, with the sentence the screen shows. */
    class Malformed(message: String) : Exception(message)

    /**
     * Reads and validates [text].
     *
     * The empty-history rule (F5): an ARRAY with no rows is a legitimate empty
     * library and restores as one; a MISSING array is a malformed file and is
     * refused. The >50%-unreadable refusal only applies when rows exist.
     */
    fun parse(text: String): Parsed {
        val json = runCatching { JSONObject(text.trim()) }
            .getOrElse { throw Malformed("Not a valid backup file") }

        if (json.optString("app") != APP) {
            throw Malformed("This file is not a KBStream backup")
        }
        val version = json.optInt("version", 1)
        if (version > VERSION) {
            throw Malformed(
                "This backup was made by a newer version of KBStream (v$version). " +
                    "Update the app, then try again."
            )
        }

        val historyArr = json.optJSONArray("watchHistory")
            ?: throw Malformed(
                "This backup file is missing its watch history and was not imported"
            )
        val parsedRows = (0 until historyArr.length()).mapNotNull { index ->
            historyArr.optJSONObject(index)
        }
        if (parsedRows.size != historyArr.length()) {
            throw Malformed(
                "This backup's watch history is unreadable and nothing was imported. " +
                    "Your library is unchanged."
            )
        }
        val historyRows = parsedRows.filter { row ->
            row.optString("id").isNotBlank() && row.optString("parentId").isNotBlank()
        }
        val droppedHistory = parsedRows.size - historyRows.size
        if (parsedRows.isNotEmpty()) {
            if (historyRows.isEmpty()) {
                throw Malformed(
                    "This backup's watch history is unreadable and nothing was imported. " +
                        "Your library is unchanged."
                )
            }
            if (droppedHistory > parsedRows.size / 2) {
                throw Malformed(
                    "This backup's watch history is damaged ($droppedHistory of " +
                        "${parsedRows.size} entries unreadable) and nothing was imported. " +
                        "Your library is unchanged."
                )
            }
        }

        val watchedArr = json.optJSONArray("watchedStatus")
            ?: throw Malformed(
                "This backup file is missing its watched markers and was not imported"
            )
        val parsedWatched = (0 until watchedArr.length()).mapNotNull { index ->
            watchedArr.optJSONObject(index)
        }
        if (parsedWatched.size != watchedArr.length()) {
            throw Malformed(
                "This backup's watched markers are unreadable and nothing was imported. " +
                    "Your library is unchanged."
            )
        }
        val watchedRows = parsedWatched.filter { row -> row.optString("key").isNotBlank() }
        val droppedWatched = parsedWatched.size - watchedRows.size
        if (parsedWatched.isNotEmpty() && watchedRows.isEmpty()) {
            throw Malformed(
                "This backup's watched markers are unreadable and nothing was imported. " +
                    "Your library is unchanged."
            )
        }

        val profileJson = json.optJSONObject("profile")
        val profile = ProfileInfo(
            id = profileJson?.optString("id")?.takeIf { it.isNotBlank() },
            name = profileJson?.optString("name")?.takeIf { it.isNotBlank() },
            kids = profileJson?.optInt("kidsMaxAge", -1)?.let { it >= 0 } ?: false
        )
        val scope = json.optString("scope", SCOPE_PROFILE)
            .takeIf { it == SCOPE_HOUSEHOLD } ?: SCOPE_PROFILE

        val sections = ArrayList<Pair<String, JSONObject>>()
        val sectionsArr = json.optJSONArray("sections")
        if (sectionsArr != null) {
            for (index in 0 until sectionsArr.length()) {
                val entry = sectionsArr.optJSONObject(index)
                    ?: throw Malformed("This backup's settings are unreadable and nothing was imported.")
                val key = entry.optString("key").trim()
                if (key.isEmpty()) {
                    throw Malformed("This backup's settings are unreadable and nothing was imported.")
                }
                if (key in EXCLUDED_SECTIONS) {
                    throw Malformed(
                        "This backup carries a credential section this app never writes " +
                            "($key) and was not imported. Nothing changed."
                    )
                }
                if (key !in ALLOWED_SECTIONS) {
                    throw Malformed(
                        "This backup carries an unknown settings section ($key) and " +
                            "was not imported. Nothing changed."
                    )
                }
                val payload = entry.optJSONObject("payload")
                    ?: throw Malformed("This backup's settings are unreadable and nothing was imported.")
                sections += key to payload
            }
        }

        val prefs = json.optJSONObject("prefs")
        val playerPrefs: JSONObject? = prefs?.let { block ->
            if (!block.has("player")) return@let null
            val player = block.optJSONObject("player")
                ?: throw Malformed(
                    "This backup's player settings are unreadable and nothing was imported."
                )
            val keys = player.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (key !in ALLOWED_PLAYER_PREFS) {
                    throw Malformed(
                        "This backup carries an unknown player setting ($key) and was not " +
                            "imported. Nothing changed."
                    )
                }
                when (player.get(key)) {
                    is String, is Boolean, is Int, is Long, is Float, is Double -> Unit
                    else -> throw Malformed(
                        "This backup's player settings have the wrong type and nothing " +
                            "was imported."
                    )
                }
            }
            player
        }
        val addonsJson: String? = prefs?.let { block ->
            if (!block.has("addons") || block.isNull("addons")) {
                null
            } else {
                val raw = block.opt("addons")
                if (raw !is String) {
                    throw Malformed(
                        "This backup's add-ons are unreadable and nothing was imported."
                    )
                }
                raw
            }
        }
        val overrides = ArrayList<String>()
        if (prefs?.has("watchedOverrides") == true && !prefs.isNull("watchedOverrides")) {
            val arr = prefs.optJSONArray("watchedOverrides")
                ?: throw Malformed(
                    "This backup's watched overrides are unreadable and nothing was imported."
                )
            for (index in 0 until arr.length()) {
                val raw = arr.opt(index)
                if (raw !is String) {
                    throw Malformed(
                        "This backup's watched overrides are unreadable and nothing was " +
                            "imported."
                    )
                }
                raw.takeIf { it.isNotBlank() }?.let { overrides += it }
            }
        }

        return Parsed(
            version = version,
            scope = scope,
            profile = profile,
            historyRows = historyRows,
            watchedRows = watchedRows,
            sections = sections,
            playerPrefs = playerPrefs,
            addonsJson = addonsJson,
            watchedOverrides = overrides,
            droppedHistory = droppedHistory,
            droppedWatched = droppedWatched,
            exportedAt = json.optLong("exportedAt", 0L)
        )
    }

    /**
     * The sentence the confirmation screen names when the backup is not for
     * the active profile, or null when it is.
     *
     * A kid reading an adult backup is the case that matters: the restore
     * carries watched state and preferences, and only add-ons were ever
     * blocked. The import still allows it, but never silently - the tap on the
     * confirmation is the explicit override.
     */
    fun mismatch(parsed: Parsed, activeId: String?, activeName: String?, activeKids: Boolean): String? {
        val backupName = parsed.profile.name?.takeIf { it.isNotBlank() }
        val target = activeName?.takeIf { it.isNotBlank() } ?: "this profile"
        if (parsed.profile.id == null) {
            return "This backup has no profile identity. Import it into $target?"
        }
        if (parsed.profile.id == activeId && parsed.profile.kids == activeKids) return null
        val source = backupName ?: "another profile"
        val kidsNote = if (parsed.profile.kids) " (kids)" else ""
        return "This backup is for $source$kidsNote. Import into $target?"
    }

    /** A section this importer applies through the sync builders. */
    fun sectionKeys(parsed: Parsed): List<String> = parsed.sections.map { it.first }

    /** Serializes one row without the resume URL (F3: stale signed URLs are credentials). */
    fun stripStreamUrl(row: JSONObject): JSONObject {
        if (row.has("streamUrl")) row.remove("streamUrl")
        return row
    }

    /** Whether every row in [rows] survives [required] being present and non-blank. */
    fun validRows(rows: JSONArray, required: List<String>): Boolean =
        (0 until rows.length()).all { index ->
            val row = rows.optJSONObject(index) ?: return@all false
            required.all { field -> row.optString(field).isNotBlank() }
        }
}
