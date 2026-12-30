package com.kennyb1201.kbstream

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch O2: string extraction scaffold and behavior-identical English.
 */
class BatchO2StringsContractTest {

    @Test
    fun `extracted strings live in resources and English text is unchanged`() {
        val res = findResRoot()
        val strings = File(res, "values/strings.xml").readText()
        val expected = listOf(
            "poster_no_image" to "No Image",
            "badge_watched" to "Watched",
            "badge_started" to "Started, not finished",
            "action_retry" to "RETRY",
            "action_close" to "CLOSE",
            "guide_watch_now" to "WATCH NOW",
            "guide_dismiss" to "DISMISS",
            "actor_movies" to "MOVIES",
            "actor_tv_shows" to "TV SHOWS",
            "actor_directing_writing" to "DIRECTING &amp; WRITING",
            "actor_no_credits" to "No credits to show for this person.",
            "search_hint" to "Search titles, people, collections, studios, keywords…",
            "search_field_label" to "Search",
            "filter_titles_label" to "Filter titles"
        )
        expected.forEach { (name, value) ->
            assertTrue("missing string $name", strings.contains("<string name=\"$name\">$value</string>"))
        }
        assertFalse("no Nuvio in user-visible strings", strings.contains("Nuvio"))
        // Extracted strings are referenced through stringResource in the tree.
        val main = findMainRoot()
        val source = main.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .joinToString("\n") { it.readText() }
        expected.forEach { (name, _) ->
            assertTrue("stringResource(R.string.$name) not used", source.contains("R.string.$name"))
        }
    }

    @Test
    fun `remote and setup screens have no literal-first Text and all keys resolve`() {
        val res = findResRoot()
        val strings = File(res, "values/strings.xml").readText()
        val main = findMainRoot()
        val literalText = Regex("\\bText\\s*\\(\\s*(?:text\\s*=\\s*)?\"")
        listOf(
            "ui/remote/RemoteScreen.kt",
            "ui/settings/SetupFromDeviceDialog.kt",
            "ui/settings/SyncSection.kt",
            "ui/settings/ResumeAuthorityRow.kt",
            "ui/settings/ScreensaverTimeoutRow.kt",
            "ui/settings/HeroTrailerDelayRow.kt",
            "ui/settings/DialogueBoostRow.kt",
            "ui/settings/RemoteSection.kt",
            "ui/addons/CopyAddonsDialog.kt",
            "ui/components/KBQrCode.kt",
            "ui/components/VoiceSearch.kt",
            "ui/settings/TorBoxAddWebDownloadDialog.kt",
            "ui/detail/TraktReviewCompose.kt",
            "ui/settings/BackupDialogs.kt",
            "ui/settings/AutoplayAddonsDialog.kt",
            "ui/sync/PasswordRecoveryFlow.kt",
            "ui/mobile/DownloadsScreenMobile.kt",
            "ui/detail/DetailRatingsPhone.kt",
            "ui/components/TitleRatingDialog.kt",
            "ui/detail/WatchProvidersCluster.kt",
            "ui/sync/SyncPasswordGateHost.kt",
            "ui/settings/KitsuConnectDialog.kt",
            "ui/detail/DetailRatingsStrip.kt",
            "ui/components/LaunchSplash.kt",
            "ui/settings/MalConnectDialog.kt",
            "ui/settings/StatsScreen.kt",
            "ui/mobile/StatsScreenMobile.kt",
            "ui/sync/TvPairing.kt",
            "ui/components/touch/KBEpisodeTouch.kt",
            "ui/settings/YearReviewScreen.kt",
            "ui/detail/DetailRatingsGrid.kt",
            "ui/settings/AniListConnectDialog.kt",
            "ui/sync/SyncRingUnlockPrompt.kt",
            "ui/trakt/TraktConnectScreen.kt",
            "ui/mobile/TraktConnectScreenMobile.kt",
            "ui/components/PosterCard.kt",
            "ui/home/SpotlightPreview.kt",
            "ui/actor/ActorScreen.kt",
            "ui/mobile/ActorScreenMobile.kt",
            "ui/mobile/GuideGridMobileView.kt",
            "ui/search/PickerScreen.kt",
            "ui/search/SearchScreenPart2.kt",
            "ui/components/LibraryPicker.kt",
            "ui/bingecat/BingeCatConnectScreen.kt",
            "ui/mobile/BingeCatConnectScreenMobile.kt",
            "ui/onboarding/OnboardingScreen.kt",
            "ui/mobile/OnboardingScreenMobile.kt",
            "ui/profiles/ProfilePickerScreen.kt",
            "ui/mobile/ProfilePickerScreenMobile.kt",
            "ui/publiclists/PublicListsScreen.kt",
            "ui/mobile/PublicListsScreenMobile.kt",
            "ui/simkl/SimklConnectScreen.kt",
            "ui/mobile/SimklConnectScreenMobile.kt",
            "ui/bingecat/BingeCatPublicListsScreen.kt",
            "ui/mobile/BingeCatPublicListsScreenMobile.kt",
            "ui/profiles/ProfileEditScreen.kt",
            "ui/mobile/ProfileEditScreenMobile.kt",
            "ui/addons/AddonsComponents.kt",
            "ui/addons/AddonsScreen.kt",
            "ui/mobile/AddonsScreenMobile.kt",
            "ui/settings/SettingsScreen.kt",
            "ui/mobile/SettingsScreenMobile.kt",
            "ui/mobile/SportsHubScreenMobile.kt",
            "ui/sports/SportsHubScreen.kt",
            "ui/iptv/GuideScreen.kt",
            "ui/mobile/GuideScreenMobile.kt",
            "ui/mobile/DetailScreenMobile.kt",
            "ui/mobile/CatalogBuilderScreenMobile.kt",
            "ui/mobile/HomeManagerDialogMobile.kt",
            "ui/addons/AddonsHomeManagerDialog.kt",
            "ui/library/LibraryScreen.kt",
            "ui/library/LibraryCalendarPane.kt",
            "ui/streams/StreamsScreen.kt",
            "ui/mobile/StreamsScreenMobile.kt",
            "ui/collection/CollectionScreen.kt",
            "ui/detail/DetailEpisodeMenu.kt",
            "MainActivity.kt",
            "ui/mobile/CollectionScreenMobile.kt",
            "ui/studio/StudioScreen.kt",
            "ui/tag/TagScreen.kt",
            "ui/decade/DecadeScreen.kt",
            "ui/mobile/BrowseSectionsMobile.kt",
            "ui/home/CatalogGridScreen.kt",
            "ui/mobile/LibraryScreenMobile.kt",
            "ui/home/HomeScreen.kt",
            "ui/mobile/HomeScreenMobile.kt",
            "ui/components/PosterContextMenu.kt",
            "ui/components/touch/TouchContextMenu.kt",
            "ui/search/SearchScreen.kt",
            "ui/mobile/SearchScreenMobile.kt",
            "ui/settings/TorBoxCloudListDialog.kt"
        ).forEach { relative ->
            val source = File(main, relative).readText()
            val allowed = when (relative) {
                "ui/settings/SettingsScreen.kt" -> listOf(
                    "FRAME RATE DIAGNOSTICS",
                    "A TV only blanks the screen to change rate"
                )
                "ui/mobile/SportsHubScreenMobile.kt",
                "ui/sports/SportsHubScreen.kt" -> listOf(
                    "text = \"@\"",
                    "text = \"-\""
                )
                "ui/mobile/HomeScreenMobile.kt" -> listOf(
                    "text = \"KBSTREAM\""
                )
                "ui/mobile/SettingsScreenMobile.kt" -> listOf(
                    "text = \"\$label (\$code)\""
                )
                "ui/mobile/GuideGridMobileView.kt" -> listOf(
                    "text = \"★\""
                )
                "ui/streams/StreamsScreen.kt",
                "ui/mobile/StreamsScreenMobile.kt" -> listOf(
                    "text = \"⋮\""
                )
                else -> null
            }
            if (allowed != null) {
                literalText.findAll(source).forEach { match ->
                    val snippet = source.substring(
                        match.range.first,
                        minOf(source.length, match.range.last + 160)
                    )
                    assertTrue(
                        "unlisted literal-first Text left in $relative",
                        allowed.any { snippet.contains(it) }
                    )
                }
            } else {
                assertFalse("literal-first Text left in $relative", literalText.containsMatchIn(source))
            }
            val refs = Regex("""R\.string\.([a-z0-9_]+)""")
                .findAll(source).map { it.groupValues[1] }.toSet()
            refs.forEach { key ->
                assertTrue("missing resource $key for $relative", strings.contains("name=\"$key\""))
            }
        }
    }

    @Test
    fun `sync section English copy stays byte-identical in resources`() {
        val strings = File(findResRoot(), "values/strings.xml").readText()
        val expected = listOf(
            "action_cancel" to "CANCEL",
            "email_placeholder" to "Email",
            "password_placeholder" to "Password",
            "sync_now" to "SYNC NOW",
            "sync_sign_out" to "SIGN OUT",
            "sync_signed_in_as" to "Signed in as %1\$s",
            "sync_your_account" to "your account",
            "sync_last_sync" to "Last sync: %1\$s",
            "sync_syncing" to "Syncing…",
            "sync_sign_in_methods" to "SIGN-IN METHODS",
            "sync_email_password_line" to "Email + password: %1\$s",
            "sync_set" to "Set",
            "sync_not_set" to "Not set",
            "sync_google_line" to "Google: %1\$s",
            "sync_linked" to "Linked",
            "sync_not_linked" to "Not linked",
            "sync_unlink_google" to "UNLINK GOOGLE",
            "sync_delete_account_button" to "DELETE ACCOUNT…",
            "sync_delete_also_local_on" to "ALSO CLEAR THIS DEVICE: ON",
            "sync_delete_also_local_off" to "ALSO CLEAR THIS DEVICE: OFF",
            "sync_deleting" to "DELETING…",
            "sync_delete_forever" to "DELETE FOREVER",
            "sync_account_deleted" to "Account deleted. This device is signed out.",
            "sync_password_hint" to "Password (6+ characters)",
            "sync_signing_in" to "SIGNING IN…",
            "sync_sign_in" to "SIGN IN",
            "sync_create_account" to "CREATE ACCOUNT"
        )
        expected.forEach { (name, value) ->
            assertTrue("missing string $name", strings.contains("<string name=\"$name\">$value</string>"))
        }
        assertTrue(
            strings.contains("Each device connects Simkl separately. Decoder settings stay per-device.")
        )
    }

    @Test
    fun `settings row and remote section English copy stays in resources`() {
        val strings = File(findResRoot(), "values/strings.xml").readText()
        val expected = listOf(
            "action_forget" to "FORGET",
            "resume_source_label" to "Resume Source",
            "screensaver_after_label" to "Screensaver After",
            "hero_trailer_delay_label" to "Hero Trailer Delay",
            "dialogue_boost_label" to "Dialogue Boost",
            "remote_pair_code_title" to "Pair code",
            "remote_tv_discoverable" to "This TV is discoverable on your Wi-Fi.",
            "remote_tv_no_network" to "This TV has no network address right now.",
            "remote_pin_unset" to "----",
            "remote_pair_code_hint" to
                "Enter this code once in KBStream on your phone: Settings → Remote. " +
                "It expires after %1\$d minutes.",
            "remote_no_phones" to "No phones paired yet.",
            "remote_paired_phones" to "PAIRED PHONES",
            "qr_scan_to_open" to "SCAN TO OPEN",
            "qr_code_description" to "QR code for %1\$s",
            "voice_search_prompt" to "Search KBStream",
            "voice_search_label" to "Voice search",
            "copy_addons_title" to "COPY ADD-ONS",
            "copy_addons_no_profile" to "There is no other profile to copy from.",
            "copy_addons_empty" to "That profile has no add-ons installed.",
            "copy_addons_checked" to "[x]",
            "copy_addons_unchecked" to "[  ]",
            "copy_addons_copy_selected" to "COPY SELECTED",
            "torbox_web_link_placeholder" to "Paste a file-host link",
            "torbox_web_cancel" to "Cancel",
            "torbox_web_adding" to "Adding…",
            "torbox_web_add" to "Add to TorBox",
            "trakt_review_title" to "Write a review",
            "trakt_review_placeholder" to "What did you think?",
            "trakt_review_words" to "%1\$d words",
            "trakt_review_min_words" to "Reviews need at least 5 words",
            "trakt_review_reconnect" to "RECONNECT",
            "trakt_review_spoiler_on" to "SPOILER: ON",
            "trakt_review_spoiler_off" to "SPOILER: OFF",
            "trakt_review_posting" to "POSTING…",
            "trakt_review_post" to "POST",
            "trakt_review_tile_connect" to "Connect Trakt to review",
            "trakt_review_tile_write_tv" to "WRITE A REVIEW",
            "trakt_review_tile_connect_tv" to "CONNECT TRAKT TO REVIEW",
            "action_back" to "BACK",
            "action_import" to "IMPORT",
            "backup_export_plaintext_title" to "Export without a passphrase?",
            "backup_export_title" to "Encrypt the backup",
            "backup_export_unencrypted" to "EXPORT UNENCRYPTED",
            "backup_export_unencrypted_more" to "EXPORT UNENCRYPTED…",
            "backup_save_encrypted" to "SAVE ENCRYPTED",
            "backup_import_title" to "This backup is encrypted",
            "backup_import_wrong" to
                "That passphrase did not open this backup. Nothing was changed.",
            "backup_passphrase_placeholder" to "Passphrase",
            "backup_profile_conflict_title" to "This backup is for a different profile",
            "backup_choice_no" to "NO",
            "backup_import_anyway" to "IMPORT ANYWAY",
            "autoplay_addons_title" to "Autoplay add-ons",
            "autoplay_addons_all" to "All add-ons",
            "autoplay_addons_asked" to "Asked by autoplay",
            "autoplay_addons_not_asked" to "Not asked by autoplay",
            "autoplay_addons_on" to "On",
            "autoplay_addons_off" to "Off",
            "action_ok" to "OK",
            "new_password_placeholder" to "New password (6+)",
            "recovery_title_expired" to "Reset link expired",
            "recovery_title_set" to "Set a new password",
            "recovery_expired_note" to
                "This reset link is expired or already used. Request a new one.",
            "recovery_confirm_password_placeholder" to "Confirm new password",
            "recovery_saving" to "SAVING…",
            "recovery_set_password" to "SET PASSWORD",
            "recovery_passwords_mismatch" to "The two passwords do not match.",
            "recovery_reset_in" to "RESET IN %1\$ds",
            "recovery_forgot_password" to "FORGOT PASSWORD?",
            "recovery_generic_note" to
                "We never say whether an email has an account. One request per minute.",
            "change_password_current_placeholder" to "Current password",
            "change_password_changing" to "CHANGING…",
            "change_password_button" to "CHANGE PASSWORD",
            "change_password_done" to "Password changed.",
            "change_password_failed" to "Could not change password.",
            "action_play" to "PLAY",
            "action_delete" to "DELETE",
            "action_pause" to "PAUSE",
            "action_resume" to "RESUME",
            "action_remove" to "REMOVE",
            "download_settings_title" to "Download Settings",
            "download_over_cellular" to "Download on metered networks",
            "download_delete_after_finish" to "Delete after finishing",
            "downloads_title" to "DOWNLOADS",
            "downloads_empty_badge" to "Nothing downloaded yet",
            "downloads_count_on_phone" to "%1\$d on this phone · %2\$s",
            "ratings_phone_title" to "Ratings · %1\$s",
            "ratings_phone_season_short" to "S%1\$d",
            "ratings_phone_episode_short" to "E%1\$d",
            "ratings_phone_season_episode" to "S%1\$d · E%2\$d",
            "ratings_phone_score_source" to "%1\$s · %2\$s",
            "ratings_phone_episode_label" to "Episode %1\$d",
            "ratings_phone_watched_mark" to "✓",
            "rating_caption_none" to "No rating yet",
            "rating_caption_liked" to "Liked",
            "rating_caption_disliked" to "Disliked",
            "rating_plate_desc_current" to "Rate %1\$d out of 10 — current rating",
            "rating_plate_desc" to "Rate %1\$d out of 10",
            "rating_dialog_number" to "%1\$d",
            "rating_remove" to "Remove rating",
            "rating_cancel" to "Cancel",
            "rating_cancel_hint" to "Cancel, no changes",
            "rating_dialog_title" to "RATE THIS TITLE",
            "watch_providers_more" to "+%1\$d",
            "watch_providers_attribution" to "Streaming data provided by JustWatch · %1\$s",
            "sync_password_create_title" to "SET A SYNC PASSWORD",
            "sync_password_create_body" to
                "This password encrypts your synced keys and connected services. " +
                "Google signs you in, but only this password unlocks them. " +
                "We can\\'t recover it for you.",
            "sync_password_unlock_title" to "UNLOCK YOUR KEYS",
            "sync_password_unlock_body" to
                "Enter your sync password to unlock your keys on this device. " +
                "This is not your Google password.",
            "sync_password_placeholder_new" to "Sync password (6+)",
            "sync_password_placeholder" to "Sync password",
            "sync_password_confirm_placeholder" to "Confirm sync password",
            "sync_password_phrase_hint" to
                "A short phrase you won\\'t forget beats a short password.",
            "sync_password_skip_consequence" to
                "Sync will work, but your connected services and API keys won\\'t sync " +
                "to this device until you unlock.",
            "sync_password_creating" to "CREATING…",
            "sync_password_unlocking" to "UNLOCKING…",
            "sync_password_set_button" to "SET SYNC PASSWORD",
            "sync_password_unlock_button" to "UNLOCK AND SYNC",
            "sync_password_not_now" to "NOT NOW",
            "empty_account_notice_title" to "New KBStream account",
            "empty_account_notice_body" to
                "This Google account created a new, empty KBStream account. " +
                "If you meant to use your existing account, sign out and sign in " +
                "with that email instead.",
            "action_connect" to "CONNECT",
            "action_connecting" to "CONNECTING…",
            "action_disconnect" to "DISCONNECT",
            "kitsu_title" to "Kitsu",
            "kitsu_email_placeholder" to "Kitsu email",
            "kitsu_password_placeholder" to "Kitsu password",
            "kitsu_username_placeholder" to "Kitsu username",
            "kitsu_missing_credentials" to "Enter your Kitsu email and password",
            "kitsu_public_profile_note" to
                "Or read a PUBLIC Kitsu profile - no account needed.",
            "kitsu_dialog_connected_with_viewer" to
                "Kitsu: %1\$s as %2\$s. Connected reads your list including private, " +
                "writes progress and ratings, and feeds Continue Watching, Calendar " +
                "and Library. Disconnecting stops the writes and keeps everything local.",
            "kitsu_dialog_connected" to
                "Kitsu: %1\$s. Connected reads your list including private, writes " +
                "progress and ratings, and feeds Continue Watching, Calendar and " +
                "Library. Disconnecting stops the writes and keeps everything local.",
            "kitsu_dialog_disconnected" to
                "Kitsu: %1\$s. Connect to read your own list including private and " +
                "write progress and ratings; a username-only entry reads a public " +
                "list only. Connecting stores an access token for this profile, " +
                "encrypted and synced - the email and password are used once and " +
                "never saved.",
            "ratings_source_tvdb" to "TVDB",
            "splash_wordmark" to "KBSTREAM",
            "action_reconnect" to "RECONNECT",
            "mal_title" to "MyAnimeList",
            "mal_no_browser" to
                "This device has no browser to open the authorize page. Scan the code " +
                "below from another device instead.",
            "mal_phone_approve" to
                "Approve KBStream on MyAnimeList, and MAL sends you straight back here. " +
                "Nothing is typed on this screen.",
            "mal_qr_caption" to
                "Scan with your phone: it opens KBStream and approves MAL there. The " +
                "connected session reaches this device through your profile.",
            "mal_qr_phone_needs_app_id" to
                "The phone needs KBStream built with the MAL app id - a build without " +
                "one can only say it is not configured.",
            "mal_label_not_configured" to "MyAnimeList — not configured",
            "mal_label_needs_reconnect" to "MyAnimeList — reconnect needed",
            "mal_label_connected" to "MyAnimeList — connected",
            "mal_label_connected_as" to "MyAnimeList — connected as %1\$s",
            "mal_row_not_configured" to
                "This build has no MyAnimeList app id, so MAL cannot be connected here. " +
                "Nothing in Settings can add one.",
            "mal_row_needs_reconnect" to
                "MyAnimeList refused this profile\\'s session. Reconnect to keep writing " +
                "progress, status and scores to your anime list.",
            "mal_row_connected" to
                "Reading and writing your MyAnimeList anime list%1\$s. Open to " +
                "disconnect - your local history and every other tracker stay as they are.",
            "mal_row_disconnected" to
                "Connect your MyAnimeList account to feed Continue Watching, Upcoming " +
                "and Calendar from your anime list, and write back progress, status " +
                "and scores.",
            "mal_dialog_not_configured" to
                "MyAnimeList is not configured in this build: the app has no client id, " +
                "so the connect cannot start. This is a build problem, not a setting.",
            "mal_dialog_needs_reconnect" to
                "MyAnimeList refused this profile\\'s session token, so nothing is being " +
                "read or written until you reconnect.",
            "mal_dialog_connected_with_viewer" to
                "Connected as %1\$s. Progress, status and scores are written to your MAL " +
                "anime list. Disconnecting stops the writes and keeps everything local.",
            "mal_dialog_connected" to
                "Connected. Progress, status and scores are written to your MAL anime " +
                "list. Disconnecting stops the writes and keeps everything local.",
            "mal_dialog_disconnected" to
                "Connect your MyAnimeList account to write progress, status and scores, " +
                "and to feed Continue Watching, Upcoming and Calendar from your list.",
            "stats_viewing_title" to "VIEWING STATS",
            "stats_finished_subtitle" to
                "Finished watches, counted from this profile\\'s history on this device.",
            "stats_reading_history" to "Reading history…",
            "stats_titles_finished" to "Titles finished",
            "stats_episodes_finished" to "Episodes finished",
            "stats_movies_finished" to "Movies finished",
            "stats_finished_runtime" to "Finished runtime",
            "stats_top_titles" to "TOP TITLES",
            "stats_nothing_finished" to
                "Nothing finished yet — the titles you complete will rank here.",
            "stats_day_streak_one" to "1 day streak",
            "stats_day_streak_many" to "%1\$d day streak",
            "stats_top_show_in_progress" to "in progress",
            "stats_top_show_movie_finished" to "movie finished",
            "stats_top_show_episode_one_finished" to "1 episode finished",
            "stats_top_show_episodes_finished" to "%1\$d episodes finished",
            "stats_top_show_meta" to "%1\$s\\u0020\\u0020·\\u0020\\u0020%2\$s",
            "action_approving" to "APPROVING…",
            "tv_pairing_google_button" to "SIGN IN WITH GOOGLE",
            "tv_pairing_google_title" to "SIGN IN WITH GOOGLE",
            "tv_pairing_body" to
                "Scan with your phone, or open KBStream on your phone and enter this " +
                "code in Settings → Sync.",
            "tv_pairing_approve_title" to "Sign in the TV as %1\$s?",
            "tv_pairing_unavailable" to
                "TV sign-in isn\\'t available right now. Use email and password.",
            "tv_pairing_denied" to "The sign-in was denied on the phone.",
            "tv_pairing_expired" to "This code expired. Close and try again.",
            "tv_pairing_waiting" to "Waiting for your phone… expires in %1\$ds",
            "tv_pairing_starting" to "Starting…",
            "tv_pairing_sign_in_phone_first" to "Sign in on your phone first",
            "tv_pairing_sign_in_phone_body" to
                "Open KBStream on your phone and sign in, then scan the TV\\'s code " +
                "again or enter it in Settings → Sync.",
            "tv_pairing_only_approve" to
                "Only approve a TV you are setting up. The TV will then ask for your " +
                "sync password.",
            "tv_pairing_tv_label" to "TV: %1\$s",
            "tv_pairing_sign_in_again" to "Sign in again, then retry.",
            "tv_pairing_approve_failed" to "Could not approve the TV.",
            "tv_pairing_code_placeholder" to "TV code (XXXX-XXXX)",
            "tv_pairing_approved" to "TV approved.",
            "tv_pairing_sign_in_denied" to "TV sign-in denied.",
            "ratings_source_tmdb" to "TMDB",
            "episode_unavailable" to "UNAVAILABLE",
            "episode_runtime_left" to "%1\$s left",
            "episode_number_badge" to "EPISODE %1\$d",
            "year_review_title" to "YOUR %1\$d IN REVIEW",
            "year_review_subtitle" to
                "This profile\\'s own history, on this device.",
            "year_review_watched_approximate" to "≈ %1\$s watched",
            "year_review_approximate_reason" to
                "Approximate: history keeps one row per title, so this is the " +
                "runtime of what you finished plus where you stopped - not a stopwatch.",
            "year_review_tile_episodes" to "Episodes",
            "year_review_tile_movies" to "Movies",
            "year_review_tile_shows" to "Shows",
            "year_review_busiest_day" to "Busiest day",
            "year_review_longest_streak" to "Longest streak",
            "year_review_days" to "%1\$d days",
            "year_review_missing" to "—",
            "year_review_dot_join" to "%1\$s · %2\$s",
            "year_review_top_shows_header" to "TOP SHOWS · BY EPISODES FINISHED",
            "year_review_movies_header" to "MOVIES · MOST RECENT",
            "year_review_episode_one" to "1 episode",
            "year_review_episodes" to "%1\$d episodes",
            "year_review_first_finished" to "First finished",
            "year_review_last_finished" to "Last finished",
            "year_review_share_button" to "SHARE THIS YEAR",
            "year_review_note" to
                "Counted from completed watches only. Titles you marked watched " +
                "in one tap are left out: a mark is a verdict, not a measured watch.",
            "year_review_empty_title" to "Nothing watched in %1\$d.",
            "year_review_empty_message" to
                "Finish something and it will appear here - the review is built from " +
                "this profile\\'s own history.",
            "year_review_one_hour" to "1 hour",
            "year_review_hours" to "%1\$d hours",
            "year_review_one_minute" to "1 minute",
            "year_review_minutes" to "%1\$d minutes",
            "ratings_grid_title" to "Ratings · %1\$s",
            "ratings_grid_season_episode" to "S%1\$d · E%2\$d",
            "ratings_grid_season" to "S%1\$d",
            "ratings_grid_episode" to "E%1\$d",
            "ratings_grid_episode_fallback" to "Episode %1\$d",
            "ratings_grid_dot_join" to "%1\$s · %2\$s",
            "anilist_title" to "AniList",
            "anilist_dialog_connected" to
                "AniList: %1\$s. Connected reads your list including private, writes " +
                "progress and ratings, and feeds Continue Watching, Calendar and " +
                "Library. Disconnecting stops the writes and keeps everything local.",
            "anilist_dialog_disconnected" to
                "AniList: %1\$s. Connect to read your own list including private and to " +
                "write progress and ratings. A username-only entry reads a public " +
                "list only. Writes inherit your AniList list privacy (public or private).",
            "anilist_no_backend" to
                "This build has no AniList sign-in backend, so connecting is unavailable " +
                "here - the code exchange runs on the server side. The public-profile " +
                "read below still works.",
            "anilist_no_app_id" to
                "This build has no AniList app id, so connecting is unavailable here. " +
                "The public-profile read below still works.",
            "anilist_phone_no_browser" to
                "This device has no browser to open the authorize page. Open the link " +
                "below on another device and approve there - the session arrives " +
                "through your profile.",
            "anilist_phone_approve" to
                "Approve KBStream on AniList, and AniList sends you straight back here. " +
                "Nothing has to be typed.",
            "anilist_tv_steps" to
                "1. On a phone WITH KBStream installed, open this link (or scan the code) " +
                "and approve:\\n%1\$s\\n2. That phone catches the approval and the " +
                "connected session reaches this device through your profile.\\n3. No " +
                "KBStream on the phone? Approve there and paste the code AniList shows " +
                "into the field below.",
            "anilist_not_approved" to
                "Not approved yet. Approve on the phone, then press again.",
            "anilist_checking" to "CHECKING…",
            "anilist_check_for_approval" to "CHECK FOR APPROVAL",
            "anilist_tv_pull_note" to
                "A TV has no browser to catch the approval, so the phone finishes it " +
                "and this pulls the session over.",
            "anilist_code_placeholder" to "AniList code (only if the browser did not return)",
            "anilist_empty_error_phone" to
                "Approve in the browser, or paste the code AniList sent back",
            "anilist_empty_error_tv" to
                "Paste the code AniList sent back, or approve on your phone",
            "anilist_public_profile_note" to
                "Or read a PUBLIC AniList profile - no account needed.",
            "anilist_username_placeholder" to "AniList username",
            "sync_ring_unlock_title" to "Restore your keys",
            "sync_ring_unlock_body" to
                "This device is signed in, but its copy of the sync key is gone " +
                "(a reinstall or a downgrade removes it). Your profiles, history and " +
                "settings are still in your account, and the tracker keys you saved " +
                "on your other devices cannot open here without it. Enter the account " +
                "password to bring them back.",
            "sync_ring_unlock_google_note" to
                "This is your sync password, not your Google password.",
            "sync_ring_unlock_failed" to
                "That password did not open the sync key. Nothing was changed on this " +
                "device or in your account.",
            "sync_ring_reconnect_title" to "Sync key could not be opened",
            "sync_ring_reconnect_body" to
                "Your synced keys and sign-ins were locked with your old password and " +
                "can\\'t be recovered. Start fresh? This device\\'s current sign-ins " +
                "and keys will be re-saved under your new password; other devices will " +
                "need to sign in again.",
            "sync_ring_new_password_placeholder" to "New password",
            "sync_ring_reconnect_warning" to
                "This abandons the old encrypted data in your account. Nothing is " +
                "started without your final press below.",
            "sync_ring_reconnect_failed" to
                "Could not start fresh. Check your connection and try again.",
            "sync_ring_start_fresh" to "START FRESH…",
            "sync_ring_starting" to "STARTING…",
            "sync_ring_start_fresh_now" to "START FRESH NOW",
            "trakt_connect_title" to "TRAKT CONNECT",
            "trakt_connect_body" to
                "Connect your Trakt account to scrobble playback and keep watched state " +
                "in sync. Your watch history stays on this device if you disconnect.",
            "trakt_unconfigured_title" to "Not available in this build",
            "trakt_unconfigured_body" to
                "This build has no Trakt client id, so Trakt cannot be connected. Set " +
                "TRAKT_CLIENT_ID for the build and reinstall.",
            "trakt_needs_reconnect_title" to "Trakt needs reconnecting",
            "trakt_session_refused" to "This device\\'s Trakt session was refused.",
            "trakt_connected_title" to "Account connected",
            "trakt_signed_in_as" to "Signed in as %1\$s.",
            "trakt_connected_body" to "Your Trakt account is connected and ready.",
            "trakt_refreshing" to "REFRESHING…",
            "trakt_refresh" to "REFRESH",
            "trakt_device_link_title" to "Device link required",
            "trakt_device_link_body" to
                "Generate a code, open the verification address on your phone or " +
                "computer, and enter the code.",
            "trakt_code_label" to "CODE",
            "trakt_open_verification" to "OPEN VERIFICATION PAGE",
            "trakt_working" to "WORKING…",
            "trakt_generate_code" to "GENERATE CODE",
            "trakt_disconnect_title" to "Disconnect from Trakt?",
            "trakt_disconnect_body_tv" to
                "This unlinks your Trakt account. Your local watch history, resume " +
                "positions and watched badges are kept exactly as they are.",
            "trakt_disconnect_body_phone" to
                "This unlinks your Trakt account. Your local watch history, resume " +
                "positions and watched badges are kept.",
            "trakt_parent_pin_create_title" to "Set a parent PIN",
            "trakt_parent_pin_create_body" to
                "Linking an account on a kids profile is a parent\\'s action, and this " +
                "device has no parent PIN yet.",
            "trakt_new_pin_placeholder" to "New PIN",
            "trakt_confirm_pin_placeholder" to "Confirm PIN",
            "trakt_set_pin" to "SET PIN",
            "trakt_parent_pin_title" to "Parent PIN required",
            "trakt_parent_pin_body" to
                "Linking an account on a kids profile is a parent\\'s action.",
            "trakt_pin_placeholder" to "••••",
            "trakt_wrong_pin" to "Wrong PIN — try again",
            "trakt_unlock" to "UNLOCK",
            "trakt_movies_watched" to "MOVIES WATCHED",
            "trakt_shows_watched" to "SHOWS WATCHED",
            "spotlight_details_unavailable" to "DETAILS UNAVAILABLE",
            "spotlight_loading_details" to "LOADING DETAILS…",
            "spotlight_details_failed" to "Could not fetch this title\\'s details.",
            "spotlight_fetching_synopsis" to "Fetching the synopsis…",
            "action_go_to_details" to "Go to Details",
            "action_open_detail_page" to "Open this title\\'s detail page",
            "action_try_again" to "TRY AGAIN",
            "error_with_detail" to "Error: %1\$s",
            "actor_load_failed" to "Couldn\\'t load this person.",
            "actor_fallback_name" to "Actor",
            "media_untitled" to "Untitled",
            "actor_known_for" to "Known for %1\$s",
            "actor_view_less" to "VIEW LESS",
            "actor_view_more" to "VIEW MORE",
            "guide_grid_live_channel" to "Live Channel",
            "guide_grid_loading" to "Loading guide…",
            "guide_grid_no_guide" to "No guide data",
            "guide_grid_blank" to "\\u0020",
            "guide_grid_reminder_set" to "REMINDER SET",
            "guide_grid_no_program" to "No program data",
            "guide_grid_channel_line" to "%1\$s · %2\$s",
            "picker_shuffle" to "Shuffle",
            "picker_count" to "%1\$d to pick from",
            "picker_title" to "Pick something",
            "picker_loading" to "Looking through the catalog…",
            "picker_subtitle" to "Runtime, mood and where to look — then shuffle.",
            "picker_back_to_search" to "Back to Search",
            "picker_not_tonight" to "Not tonight",
            "picker_not_tonight_description" to
                "Take this one out of the picker for seven days",
            "picker_nothing_matches" to "Nothing matches",
            "picker_tonight_pick" to "Tonight\\'s pick",
            "picker_play" to "Play",
            "picker_respin" to "Respin",
            "picker_close" to "Close",
            "search_title" to "Search",
            "search_placeholder" to
                "Search titles, people, collections, studios, keywords…",
            "search_searching" to "Searching…",
            "search_one_match" to "1 match",
            "search_matches" to "%1\$d matches",
            "search_from_addons" to "%1\$d from add-ons",
            "search_actors" to "%1\$d actors",
            "search_collections" to "%1\$d collections",
            "search_studios" to "%1\$d studios",
            "search_keywords" to "%1\$d keywords",
            "search_loading_more" to "Loading more…",
            "library_picker_title" to "ADD TO LIST",
            "library_picker_loading" to "Loading lists…",
            "library_picker_remove_failed" to "COULDN\\'T REMOVE",
            "library_picker_add_failed" to "COULDN\\'T ADD",
            "library_picker_removed" to "REMOVED ✓",
            "library_picker_added" to "ADDED ✓",
            "library_picker_new_list_placeholder" to "New list name",
            "library_picker_create" to "CREATE",
            "library_picker_create_list" to "+ CREATE LIST",
            "action_not_now" to "NOT NOW",
            "action_requesting" to "REQUESTING…",
            "action_disconnecting" to "DISCONNECTING…",
            "action_generate_code" to "GENERATE CODE",
            "bingecat_title" to "BINGECAT",
            "bingecat_info_tv" to "Reads your BingeCat watchlist, saved list, lists, and watched history for the profile you pick, and records what you watch there - finished plays and the titles you mark watched or unwatched. It can also save and unsave titles: the Library button adds a title to that profile\\'s watchlist, and the add-to-list dialog adds to and removes from its lists.",
            "bingecat_info_phone" to "Reads your BingeCat watchlist, saved list, lists and watched history for the profile you pick, and records what you watch there - finished plays and the titles you mark watched or unwatched. It can also save and unsave titles.",
            "bingecat_unconfigured_title" to "Not available in this build",
            "bingecat_unconfigured_body" to "This build has no BingeCat client id, so BingeCat cannot be connected. Set BINGECAT_CLIENT_ID for the build and reinstall.",
            "bingecat_reapproval_title" to "Writing needs a reconnect",
            "bingecat_reapproval_body_tv" to "Part of BingeCat is off - this connection was approved before KBStream asked to record plays and to save titles to your watchlist and lists. Reconnect to let KBStream record what you watch and save what you add; your profile choice and cached rows are kept.",
            "bingecat_reapproval_body_phone" to "This connection was approved before KBStream asked to record plays and to save titles. Reconnect to let it record what you watch; your profile choice and cached rows are kept.",
            "bingecat_connected_title" to "Account connected",
            "bingecat_connected_profile" to "Reading and recording BingeCat profile %1\$s.",
            "bingecat_connected_mapped" to "This KBStream profile is mapped to a BingeCat profile.",
            "bingecat_change_profile" to "CHANGE PROFILE",
            "bingecat_browse_public_lists" to "BROWSE PUBLIC LISTS",
            "bingecat_choose_profile_title" to "Choose a BingeCat profile",
            "bingecat_choose_profile_body" to "The connection is account-level. Pick the BingeCat profile this KBStream profile reads - until you do, no BingeCat data is requested.",
            "bingecat_reconnect_title" to "Reconnect required",
            "bingecat_device_link_title" to "Device link required",
            "bingecat_reconnect_body" to "BingeCat no longer accepts this device\\'s session, so your watchlist, saved list and lists cannot be read until you sign in again. Your profile choice and pinned rails are kept. Generate a code to reconnect.",
            "bingecat_device_link_body_tv" to "Generate a code, open the verification address on your phone or computer, and enter the code.",
            "bingecat_device_link_body_phone" to "Generate a code, then approve it on BingeCat\\'s page in this phone\\'s browser.",
            "bingecat_requesting_code_title" to "Requesting a code",
            "bingecat_requesting_code_body" to "Asking BingeCat for a device code…",
            "bingecat_scan_title" to "Scan to connect BingeCat",
            "bingecat_scan_body" to "Point your phone\\'s camera at the code and approve it there. No camera handy? Enter the code below at %1\$s.",
            "bingecat_approve_device_title" to "Approve this device",
            "bingecat_approve_device_body" to "Open BingeCat\\'s approval page in this phone\\'s browser - the code travels with the link - or scan the code from another device.",
            "bingecat_code_label" to "CODE",
            "bingecat_waiting_approval" to "Waiting for approval · %1\$ds left",
            "bingecat_open_approval" to "OPEN APPROVAL PAGE",
            "bingecat_disconnect_title" to "Disconnect from BingeCat?",
            "bingecat_disconnect_body_phone" to "This unlinks your BingeCat account and stops reading its lists. Your My List, watch history and resume rows stay on this device.",
            "bingecat_reading_profiles_title" to "Reading profiles",
            "bingecat_reading_profiles_body" to "Asking BingeCat…",
            "bingecat_no_profiles_title" to "No profiles to choose",
            "bingecat_no_profiles_body" to "BingeCat returned no profiles for this account.",
            "bingecat_reload_profiles" to "RELOAD PROFILES",
            "bingecat_profile_fallback" to "Profile %1\$s",
            "bingecat_profile_main" to "%1\$s (main)",
            "bingecat_mapped" to "MAPPED",
            "onboarding_welcome_title" to "Welcome — set up your sources in a couple of minutes",
            "onboarding_optional_note" to "None of this is required, and every part of it can be changed later in Settings.",
            "onboarding_add_addons_title" to "Add Add-ons",
            "onboarding_add_addons_description" to "Stremio manifests for movies, series &amp; more",
            "onboarding_live_tv_title" to "Live TV",
            "onboarding_live_tv_description" to "Import an M3U playlist and EPG guide",
            "onboarding_connect_simkl_title" to "Connect Simkl",
            "onboarding_connect_simkl_description" to "Scrobble and sync your watched state",
            "onboarding_connect_trakt_title" to "Connect Trakt",
            "onboarding_connect_trakt_description" to "Scrobble playback and sync watched state",
            "onboarding_connect_bingecat_title" to "Connect BingeCat",
            "onboarding_connect_bingecat_description" to "Read and write your BingeCat history",
            "onboarding_anime_trackers_title" to "Anime trackers",
            "onboarding_anime_trackers_description" to "MyAnimeList, AniList or Kitsu",
            "onboarding_start_browsing" to "START BROWSING",
            "onboarding_skip_note" to "You can also skip everything and browse now.",
            "onboarding_anime_dialog_title" to "ANIME TRACKERS",
            "onboarding_anime_dialog_body" to "Each needs its own account. Connected ones are scrobbled from now on.",
            "onboarding_done_title" to "Done",
            "onboarding_done_description" to "Back to setup",
            "onboarding_signed_in_title" to "SIGNED IN — SYNC IS ON",
            "onboarding_sign_in_title" to "SIGN IN TO SYNC (OPTIONAL)",
            "onboarding_signed_in_body" to "%1\$s — watch history, resume positions, watched status, add-ons, IPTV and settings now follow this account to every device.",
            "onboarding_sign_in_body" to "One account keeps every device in step: watch history, resume positions, watched status, add-ons, IPTV and settings.",
            "onboarding_invalid_credentials_note" to "Enter an email and a password of 6+ characters first.",
            "onboarding_footer_tv" to "Any email + password (6+ characters). Already made one on another TV? Sign in with the same email.",
            "onboarding_footer_phone" to "Any email + password (6+ characters). Already made one on another device? Sign in with the same email.",
            "action_save" to "SAVE",
            "profile_picker_title" to "Who\\'s watching?",
            "profile_picker_manage" to "MANAGE",
            "profile_picker_manage_description" to "Manage profiles",
            "profile_picker_unreadable" to "Profiles couldn\\'t be read on this device. Nothing has been deleted - sign in on another device to restore them, then open this screen again.",
            "profile_picker_enter_pin_title" to "Enter PIN",
            "profile_picker_parent_pin_title" to "Parent PIN",
            "profile_picker_parent_pin_create_body_tv" to "This profile asks for a PIN before it can be left, and no PIN is set on this TV yet. Set one now - it stays with the device, not the profile.",
            "profile_picker_parent_pin_create_body_phone" to "This profile asks for a PIN before it can be left, and no PIN is set on this device yet. Set one now - it stays with the device, not the profile.",
            "profile_picker_parent_pin_enter_body" to "Enter this profile\\'s PIN to leave it, or the parent PIN.",
            "profile_picker_new_pin_placeholder" to "New PIN (4 digits)",
            "profile_picker_pin_invalid" to "The parent PIN must be 4 digits",
            "profile_picker_pin_mismatch" to "PINs don\\'t match",
            "public_lists_search_lists" to "SEARCH LISTS",
            "public_lists_allowance_spent_title" to "%1\$s\\'s allowance is spent",
            "public_lists_read_profile_title" to "Read a %1\$s profile",
            "public_lists_reading" to "READING…",
            "public_lists_read_lists" to "READ LISTS",
            "public_lists_public_profiles_note" to "Public profiles need no account of yours: type any username. A private profile answers with a prompt, never an empty list.",
            "public_lists_reading_lists" to "Reading %1\$s\\'s lists…",
            "public_lists_nothing_last_read" to "Nothing to show from the last read.",
            "public_lists_search_title" to "Search public lists",
            "public_lists_search_placeholder" to "List name, theme, owner…",
            "public_lists_searching" to "SEARCHING…",
            "public_lists_search" to "SEARCH",
            "public_lists_search_hint" to "Type at least two characters. Search finds LISTS, never individual titles.",
            "public_lists_official_title" to "%1\$s · OFFICIAL",
            "public_lists_details" to "DETAILS",
            "public_lists_titles" to "Titles",
            "public_lists_reading_titles" to "Reading this list\\'s titles…",
            "public_lists_no_titles" to "This list has no titles %1\$s can show.",
            "public_lists_movie" to "MOVIE",
            "public_lists_series" to "SERIES",
            "public_lists_open" to "OPEN",
            "public_lists_save_saving" to "SAVING…",
            "public_lists_saved" to "SAVED",
            "public_lists_copied" to "COPIED",
            "public_lists_copy" to "COPY",
            "public_lists_saving_status" to "Saving…",
            "simkl_title" to "SIMKL CONNECT",
            "simkl_intro" to "Connect your Simkl account to sync activity and continue watching data.",
            "simkl_unconfigured_title" to "Not available in this build",
            "simkl_unconfigured_body" to "This build has no Simkl client id, so Simkl cannot be connected. Set SIMKL_CLIENT_ID for the build and reinstall.",
            "simkl_connected_title" to "Account connected",
            "simkl_connected_signed_in" to "Signed in as %1\$s.",
            "simkl_connected_ready" to "Your Simkl account is connected and ready.",
            "simkl_fetching_continue" to "Fetching continue watching…",
            "simkl_legacy_session_notice" to "This device is signed in with the old Simkl sign-in. Reconnect to keep syncing after Simkl retires it.",
            "simkl_refresh" to "REFRESH",
            "simkl_device_link_title" to "Device link required",
            "simkl_device_link_body" to "Generate a code, then open the verification URL on your phone or computer and enter the code.",
            "simkl_open_verification_page" to "OPEN VERIFICATION PAGE",
            "simkl_code_label" to "CODE",
            "simkl_expires_in" to "expires in %1\$s",
            "simkl_working" to "WORKING…",
            "simkl_parent_pin_kids_action" to "Linking or disconnecting an account on a kids profile is a parent\\'s action.",
            "simkl_unlock" to "UNLOCK",
            "simkl_movies_watched" to "MOVIES WATCHED",
            "simkl_series_watched" to "SERIES WATCHED",
            "bingecat_lists_title" to "BINGECAT PUBLIC LISTS",
            "bingecat_lists_attribution" to "Community lists on BingeCat. Importing one copies it into your BingeCat profile\\'s lists, where it shows up in Library like any list you made yourself - KBStream does not pick these titles.",
            "bingecat_lists_not_connected_title" to "BingeCat is not connected",
            "bingecat_lists_not_connected_body" to "Connect BingeCat on the BingeCat page first: public lists are read with your own BingeCat session.",
            "bingecat_lists_needs_reapproval_title" to "Reconnect to browse public lists",
            "bingecat_lists_needs_reapproval_body" to "This connection was approved before KBStream asked to read public lists. Reconnect BingeCat to allow it; your profile choice and cached rows are kept.",
            "bingecat_lists_needs_mapping_title" to "Choose a BingeCat profile first",
            "bingecat_lists_needs_mapping_body" to "Importing a list creates it in a BingeCat profile, and this KBStream profile has not picked one yet. Choose it on the BingeCat page, then come back.",
            "bingecat_lists_categories" to "Categories",
            "bingecat_lists_reading_categories" to "Reading BingeCat\\'s categories…",
            "bingecat_lists_no_categories_last_read" to "No categories to show from the last read.",
            "bingecat_lists_no_categories" to "BingeCat returned no categories.",
            "bingecat_lists_subcategories_count" to "%1\$d subcategories",
            "bingecat_lists_open_with_chevron" to "OPEN ›",
            "bingecat_lists_lists_with_chevron" to "LISTS ›",
            "bingecat_lists_reading_category_lists" to "Reading this category\\'s lists…",
            "bingecat_lists_category_empty" to "This category holds no lists yet.",
            "bingecat_lists_search_hint" to "Type at least two characters. Search finds BingeCat LISTS, never individual titles.",
            "bingecat_lists_search_no_results" to "No public lists match that search.",
            "bingecat_lists_importing" to "IMPORTING…",
            "bingecat_lists_import" to "IMPORT",
            "bingecat_lists_save_to_bingecat" to "SAVE TO MY BINGECAT",
            "bingecat_lists_after_import_note" to "This list\\'s titles are readable after you import it, through the imported list in your Library. BingeCat has no public title read for it.",
            "bingecat_lists_rating_note" to "This profile\\'s rating ceiling applies to these titles; BingeCat does not age-screen its public lists.",
            "bingecat_lists_no_titles" to "This list has no titles BingeCat can show.",
            "bingecat_lists_view_lists" to "VIEW LISTS",
            "bingecat_lists_import_confirm_title" to "Import “%1\$s”",
            "bingecat_lists_import_confirm_note" to " · one list per import, so every result belongs to this list.",
            "bingecat_lists_importing_line" to "Importing…",
            "profile_edit_parent_pin_needed" to "A parent PIN is needed for that",
            "profile_edit_required_delete" to "Required to delete this profile",
            "profile_edit_current_pin_incorrect" to "Current PIN is incorrect",
            "profile_edit_new_pin_invalid" to "The new PIN must be 4 digits",
            "profile_edit_pins_mismatch" to "PINs don\\'t match",
            "profile_edit_unreadable" to "This device\\'s profiles couldn\\'t be read, so nothing was saved",
            "profile_edit_required_edit" to "Required to edit %1\$s",
            "profile_edit_new" to "+ New",
            "profile_edit_new_title" to "New profile",
            "profile_edit_edit_title" to "Edit profile",
            "profile_edit_section_name" to "Name",
            "profile_edit_name_placeholder" to "Profile name",
            "profile_edit_press_ok" to "Press OK on a field to type in it.",
            "profile_edit_section_parental" to "Parental lock",
            "profile_edit_pin_is_set" to "A PIN is set. Enter the current PIN to change or remove it.",
            "profile_edit_pin_require" to "Require a 4-digit PIN to open this profile from Who\\'s Watching.",
            "profile_edit_current_pin_placeholder" to "Current PIN",
            "profile_edit_confirm_placeholder_phone" to "Confirm",
            "profile_edit_guest_profile" to "Guest profile",
            "profile_edit_guest_on" to "Home leads with a fixed set of built-in rails - the two Top 10 rows, new releases, airing now, trending, popular and top rated - so this profile needs no add-ons.",
            "profile_edit_guest_off" to "Turn on for a profile that needs no add-ons: Home leads with built-in TMDB rails for movies and shows.",
            "profile_edit_on" to "On",
            "profile_edit_off" to "Off",
            "profile_edit_kids_mode" to "Kids Mode",
            "profile_edit_kids_on" to "Search, discover and home rails only show titles rated at or below the chosen rating for this profile.",
            "profile_edit_kids_off" to "Turn on to filter search and discover to kid-friendly content with a maximum rating.",
            "profile_edit_kids_pg13" to "PG-13 &amp; under",
            "profile_edit_kids_pg" to "PG &amp; under",
            "profile_edit_kids_g" to "G &amp; under",
            "profile_edit_kids_options" to "Kids Mode options",
            "profile_edit_lock_addons_title" to "Lock add-ons",
            "profile_edit_lock_addons_hint" to "Hides the Add-ons screen for this profile so new catalogs can\\'t be installed.",
            "profile_edit_kid_safe_live_tv_title" to "Kid-safe Live TV",
            "profile_edit_kid_safe_live_tv_hint" to "Hides live TV channel groups that don\\'t look kid-focused (cartoons, family, kids).",
            "profile_edit_pin_to_leave_title" to "PIN to leave profile",
            "profile_edit_pin_to_leave_hint_tv" to "Asks for this profile\\'s PIN before switching to a different profile. Requires a PIN below.",
            "profile_edit_pin_to_leave_hint_phone" to "Asks for this profile\\'s PIN before switching to a different profile. Requires a PIN above.",
            "profile_edit_daily_limit_title" to "Daily watch limit",
            "profile_edit_daily_limit_hint" to "Locks this profile once the daily watch time is used up. A PIN unlocks it early.",
            "profile_edit_hour_1" to "1h",
            "profile_edit_hour_2" to "2h",
            "profile_edit_hour_3" to "3h",
            "profile_edit_hour_4" to "4h",
            "profile_edit_bedtime_lock_title" to "Bedtime lock",
            "profile_edit_bedtime_lock_hint" to "Locks this profile from bedtime until 4:00 AM. A PIN unlocks it early.",
            "profile_edit_bedtime_minute_title" to "Bedtime minute",
            "profile_edit_bedtime_minute_hint" to "The exact boundary the lock uses, on top of the hour above. A half hour here is what a 9:30 bedtime means.",
            "profile_edit_minute_00" to ":00",
            "profile_edit_minute_30" to ":30",
            "profile_edit_parent_pin_label" to "Parent PIN",
            "profile_edit_parent_pin_set_tv" to "Set on this TV, and asked for only when a time limit has locked a profile. It unlocks that session - and re-engages when the app restarts.",
            "profile_edit_parent_pin_unset_tv" to "One PIN for this TV, asked for only when a time limit has locked a profile. A lock needs one, so kids profiles can stay PIN-free for daily use.",
            "profile_edit_parent_pin_set_phone" to "Set on this device, and asked for only when a time limit has locked a profile. It unlocks that session - and re-engages when the app restarts.",
            "profile_edit_parent_pin_unset_phone" to "One PIN for this device, asked for only when a time limit has locked a profile. A lock needs one, so kids profiles can stay PIN-free for daily use.",
            "profile_edit_change" to "CHANGE",
            "profile_edit_set" to "SET",
            "profile_edit_section_avatar" to "Avatar",
            "profile_edit_custom_avatar_description" to "Custom avatar",
            "profile_edit_avatar_url_placeholder" to "Avatar image URL (optional)",
            "profile_edit_section_save_delete" to "Save / Delete",
            "profile_edit_parent_pin_protect_reason" to "Set a parent PIN to protect this profile",
            "profile_edit_required_set_limit" to "Required to set this limit",
            "profile_edit_required_change" to "Required to change this profile",
            "profile_edit_remove_photo" to "REMOVE PHOTO",
            "profile_edit_existing_library_note" to "Your existing library (history, add-ons, settings) will be moved into this profile so nothing is lost.",
            "profile_edit_delete_title" to "Delete profile",
            "profile_edit_delete_body" to "Its watch history and progress, downloads, lists and channel guide are deleted with it. This cannot be undone.",
            "profile_edit_parent_prompt_create_body_tv" to "This TV has no PIN yet, and the profile\\'s settings are the parent\\'s to change. Set one now - it stays with the device, not the profile.",
            "profile_edit_parent_prompt_create_body_phone" to "This device has no PIN yet, and the profile\\'s settings are the parent\\'s to change. Set one now - it stays with the device, not the profile.",
            "profile_edit_parent_prompt_enter_body" to "Enter the profile\\'s PIN, or the parent PIN, to continue. Without it nothing is changed.",
            "profile_edit_parent_prompt_verify_body" to "Asked for at the lock screen when a time limit has locked a profile, and to change profile settings.",
            "profile_edit_pin_placeholder" to "PIN",
            "addons_title" to "ADD-ONS",
            "addons_no_resources" to "NO RESOURCES",
            "addons_off_pill" to "OFF",
            "addons_catalog_count_one" to "1 CATALOG",
            "addons_catalog_count_many" to "%1\$d CATALOGS",
            "addons_catalog_singular" to "CATALOG",
            "addons_ok_status" to "OK",
            "addons_offline_upper" to "OFFLINE",
            "addons_online_upper" to "ONLINE",
            "addons_detail_id" to "ID",
            "addons_detail_version" to "VERSION",
            "addons_detail_resources" to "RESOURCES",
            "addons_detail_catalogs" to "CATALOGS",
            "addons_detail_types" to "TYPES",
            "addons_detail_status" to "STATUS",
            "addons_detail_manifest" to "MANIFEST",
            "addons_status_disabled" to "DISABLED — kept installed, not used anywhere",
            "addons_status_unknown" to "Unknown — CHECK HEALTH to verify",
            "addons_status_online" to "Online",
            "addons_status_offline" to "Offline",
            "addons_custom_name" to "CUSTOM NAME",
            "addons_addon_actions" to "ADD-ON ACTIONS",
            "addons_up" to "UP",
            "addons_down" to "DOWN",
            "addons_move_up" to "MOVE UP",
            "addons_move_down" to "MOVE DOWN",
            "addons_rename" to "RENAME",
            "addons_rename_addon" to "RENAME ADD-ON",
            "addons_rename_addon_title" to "Rename add-on",
            "addons_rename_catalog" to "RENAME CATALOG",
            "addons_rename_library_rail" to "RENAME LIBRARY RAIL",
            "addons_rename_rail" to "RENAME RAIL",
            "addons_rename_hint" to "Change the name shown inside KBStream.",
            "addons_configure" to "CONFIGURE",
            "addons_configure_addon" to "CONFIGURE ADD-ON",
            "addons_disable" to "DISABLE",
            "addons_enable" to "ENABLE",
            "addons_enabled" to "ENABLED",
            "addons_refreshing" to "REFRESHING…",
            "addons_refresh" to "REFRESH",
            "addons_refresh_wait" to "Please wait for the current action to finish",
            "addons_refreshing_upper" to "REFRESHING",
            "addons_refresh_all" to "REFRESH ALL",
            "addons_checking_upper" to "CHECKING",
            "addons_check_health" to "CHECK HEALTH",
            "addons_remove" to "REMOVE",
            "addons_remove_title" to "REMOVE ADD-ON?",
            "addons_remove_title_phone" to "Remove add-on?",
            "addons_remove_body" to "Remove %1\$s from KBStream?",
            "addons_no_catalogs" to "This add-on has no catalogs. Use HOME to manage them.",
            "addons_filter_placeholder" to "Filter add-ons by name, id, or resource",
            "addons_filtering" to "FILTERING",
            "addons_filter_title" to "FILTER ADD-ONS",
            "addons_filter_hint" to "Filter by name, id, or resource.",
            "addons_filter_field_placeholder" to "Filter add-ons",
            "addons_apply" to "APPLY",
            "addons_clear" to "CLEAR",
            "addons_no_installed_title" to "NO ADD-ONS INSTALLED",
            "addons_no_installed_body" to "Add a Stremio manifest URL to get started.",
            "addons_add_addon" to "ADD ADD-ON",
            "addons_select_addon_title" to "SELECT AN ADD-ON",
            "addons_select_addon_body" to "Select an add-on to manage its order and settings.",
            "addons_count_zero" to "No add-ons installed",
            "addons_count_one" to "1 add-on installed",
            "addons_count_many" to "%1\$d add-ons installed",
            "addons_none_installed" to "NONE INSTALLED",
            "addons_one_installed" to "1 INSTALLED",
            "addons_many_installed" to "%1\$d INSTALLED",
            "addons_add" to "ADD",
            "addons_adding" to "ADDING…",
            "addons_quick_add" to "QUICK-ADD",
            "addons_copy_from_profile" to "COPY FROM PROFILE",
            "addons_copy_selected" to "COPY SELECTED",
            "addons_copy_dialog_title" to "Copy add-ons",
            "addons_copy_dialog_subtitle" to "Pick a profile, then the add-ons to add here. Anything already installed is skipped.",
            "addons_copy_no_other_profile" to "There is no other profile to copy from.",
            "addons_copy_no_addons" to "That profile has no add-ons installed.",
            "addons_no_filter_matches" to "No add-ons match the filter",
            "addons_add_dialog_title" to "Add add-on",
            "addons_add_dialog_body_tv" to "Paste the add-on\\'s manifest.json URL — or quick-add a popular one below.",
            "addons_add_dialog_body_phone" to "Paste the add-on\\'s manifest.json URL, or quick-add one below.",
            "addons_manifest_url_placeholder" to "https://example.com/manifest.json",
            "addons_paste_tip" to "TIP: With the URL box in focus you can also paste from atvTools on your phone.",
            "addons_send_from_phone" to "SEND FROM PHONE",
            "addons_url_received" to "URL received — press ADD to install.",
            "addons_send_phone_hint" to "Scan the code (or open the address) on your phone, paste the manifest URL, then press Send.",
            "addons_wifi_hint" to "Connect this TV and your phone to the same Wi-Fi to use “Send from phone”.",
            "addons_name_placeholder" to "Add-on name",
            "addons_dismiss" to "DISMISS"
        )
        expected.forEach { (name, value) ->
            assertTrue("missing string $name", strings.contains("<string name=\"$name\">$value</string>"))
        }
        assertTrue(strings.contains("a title\\'s page"))
        assertTrue(strings.contains("tracker\\'s position"))
        assertTrue(strings.contains("player\\'s own panel"))
    }

    @Test
    fun `o2 detector finds zero non-allowlisted visible literals and manifest agrees`() {
        val hits = detectO2Sites()
        val manifest = File(findProjectRoot(), "tools/o2_manifest.json").readText()
        val manifestCount = Regex("\"candidates\":\\s*(\\d+)")
            .find(manifest)?.groupValues?.get(1)?.toInt()
            ?: error("manifest missing candidates")
        assertEquals("manifest count must equal detector hits", manifestCount, hits.size)
        assertEquals(
            "manifest site list must equal detector hits",
            manifestCount,
            Regex("\"shape\":").findAll(manifest).count()
        )
        assertFalse("manifest still records USER_VISIBLE hits", manifest.contains("\"category\": \"USER_VISIBLE\""))
        assertTrue("every manifest hit needs an explicit allowlist reason", manifest.contains("\"category\": \"ALLOWLIST\""))
        assertFalse("manifest has an unexplained site", manifest.contains("\"reason\": null"))
        val offenders = hits.filter { allowlistReason(it.file, it.shape, it.literal) == null }
        assertTrue(
            "non-allowlisted user-visible literals: " +
                offenders.joinToString { "${it.file}:${it.line} ${it.shape} ${it.literal}" },
            offenders.isEmpty()
        )
    }

    @Test
    fun `all R string references resolve and es de ja keep full parity`() {
        val res = findResRoot()
        fun names(locale: String): Set<String> = Regex("<string name=\"([a-z0-9_]+)\"")
            .findAll(File(res, "$locale/strings.xml").readText())
            .map { it.groupValues[1] }.toSet()
        val base = names("values")
        listOf("values-es", "values-de", "values-ja").forEach { locale ->
            val translated = names(locale)
            assertEquals("$locale missing keys", emptySet<String>(), base - translated)
            assertEquals("$locale extra keys", emptySet<String>(), translated - base)
        }
        val refs = Regex("""R\.string\.([A-Za-z0-9_]+)""")
        val missing = findMainRoot().walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                refs.findAll(file.readText()).map { it.groupValues[1] }
            }
            .filter { it !in base }
            .toSet()
        assertEquals("unresolved R.string references", emptySet<String>(), missing)
    }

    @Test
    fun `full locales keep CLDR plural categories and placeholder parity`() {
        val res = findResRoot()
        val full = mapOf(
            "values" to setOf("one", "other"),
            "values-es" to setOf("one", "other"),
            "values-de" to setOf("one", "other"),
            "values-ja" to setOf("other")
        )
        fun strings(locale: String): Map<String, String> = Regex(
            "<string name=\"([^\"]+)\">(.*?)</string>",
            RegexOption.DOT_MATCHES_ALL
        ).findAll(File(res, "$locale/strings.xml").readText())
            .associate { it.groupValues[1] to it.groupValues[2] }
        fun plurals(locale: String): Map<String, Set<String>> = Regex(
            "<plurals name=\"([^\"]+)\">(.*?)</plurals>",
            RegexOption.DOT_MATCHES_ALL
        ).findAll(File(res, "$locale/strings.xml").readText())
            .associate { m ->
                m.groupValues[1] to Regex("<item quantity=\"([^\"]+)\">")
                    .findAll(m.groupValues[2]).map { it.groupValues[1] }.toSet()
            }
        val placeholders = Regex("""%(?:\d+\$)?[A-Za-z%]""")
        fun marks(value: String): List<String> =
            placeholders.findAll(value).map { it.value }.filter { it != "%%" }.toList().sorted()
        val baseStrings = strings("values")
        val basePlurals = plurals("values")
        full.forEach { (locale, categories) ->
            val translated = strings(locale)
            assertEquals("$locale string key set", baseStrings.keys, translated.keys)
            baseStrings.forEach { (key, value) ->
                assertEquals(
                    "$locale placeholder set for $key",
                    marks(value),
                    marks(translated.getValue(key))
                )
            }
            val translatedPlurals = plurals(locale)
            assertEquals("$locale plural key set", basePlurals.keys, translatedPlurals.keys)
            translatedPlurals.forEach { (key, quantities) ->
                assertEquals("$locale plural categories for $key", categories, quantities)
            }
        }
    }

    @Test
    fun `per-app locale config and locale folders are scaffolded`() {
        val res = findResRoot()
        val locales = File(res, "xml/locales_config.xml").readText()
        assertTrue(locales.contains("android:name=\"en\""))
        assertTrue(locales.contains("android:name=\"es\""))
        assertTrue(locales.contains("android:name=\"de\""))
        // Only FULL locales are offered by the system picker; Arabic lands
        // with its dedicated translation/RTL batch.
        assertFalse(locales.contains("android:name=\"ar\""))
        assertTrue(locales.contains("android:name=\"ja\""))
        listOf("values-es", "values-de", "values-fr", "values-ar", "values-ja").forEach { dir ->
            assertTrue("missing locale folder $dir", File(res, dir).isDirectory)
        }
        val manifest = findManifest().readText()
        assertTrue(manifest.contains("android:localeConfig=\"@xml/locales_config\""))
        assertTrue(manifest.contains("android:supportsRtl=\"true\""))
        assertEquals(
            "Shipped UI translations plus the two base folders",
            listOf("values", "values-de", "values-es", "values-fr", "values-ja", "values-v31"),
            res.listFiles { file ->
                file.isDirectory && file.name.startsWith("values") &&
                    file.listFiles()?.any { it.name.endsWith(".xml") } == true
            }?.map { it.name }?.sorted()
        )
        assertTrue(
            "Arabic/RTL waits for its dedicated pass",
            File(res, "values-ar").listFiles { file -> file.name.endsWith(".xml") }.orEmpty().isEmpty()
        )
    }

    private data class O2Hit(val file: String, val line: Int, val shape: String, val literal: String)

    private fun stripInlineComment(input: String): String {
        val out = StringBuilder()
        var inString = false
        var escaped = false
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (inString) {
                out.append(ch)
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
                i++
                continue
            }
            if (ch == '"') {
                inString = true
                out.append(ch)
                i++
                continue
            }
            if (ch == '/' && i + 1 < input.length && input[i + 1] == '/') break
            out.append(ch)
            i++
        }
        return out.toString()
    }

    private fun detectO2Sites(): List<O2Hit> {
        val named = Regex("\\b(text|label|title|placeholder|contentDescription)\\s*=\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
        val textCall = Regex("\\bText\\s*\\(\\s*(?:text\\s*=\\s*)?\"((?:[^\"\\\\]|\\\\.)*)\"")
        val multilineText = Regex("\\bText\\s*\\(\\s*$")
        val nextLiteral = Regex("^\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
        val valPrefix = Regex("\\b(?:val|var)\\s*$")
        val hits = mutableListOf<O2Hit>()
        findMainRoot().walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .sortedBy { it.path }
            .forEach { file ->
                val rel = file.path.replace('\\', '/')
                val lines = file.readLines()
                lines.forEachIndexed { idx, line ->
                    val stripped = line.trimStart()
                    if (listOf("//", "*", "/*", "@").any { stripped.startsWith(it) }) return@forEachIndexed
                    val code = stripInlineComment(line)
                    if (rel.contains("PhoneUrlBridge.kt") &&
                        code.contains("placeholder = \"https://example.com/manifest.json\"")
                    ) return@forEachIndexed
                    val seen = mutableSetOf<String>()
                    named.findAll(code).forEach { m ->
                        val param = m.groupValues[1]
                        val literal = m.groupValues[2]
                        val shape = "named:$param"
                        if (valPrefix.containsMatchIn(code.substring(0, m.range.first))) return@forEach
                        if (literal.length < 2) return@forEach
                        if (!seen.add("${idx + 1}|$shape|$literal")) return@forEach
                        hits.add(O2Hit(rel, idx + 1, shape, literal))
                    }
                    textCall.findAll(code).forEach { m ->
                        val literal = m.groupValues[1]
                        if (literal.length < 2) return@forEach
                        if (!seen.add("${idx + 1}|Text|$literal")) return@forEach
                        hits.add(O2Hit(rel, idx + 1, "Text", literal))
                    }
                    if (multilineText.containsMatchIn(code) && idx + 1 < lines.size) {
                        val m2 = nextLiteral.find(lines[idx + 1])
                        if (m2 != null && m2.groupValues[1].length >= 2) {
                            val literal = m2.groupValues[1]
                            if (seen.add("${idx + 2}|Text|$literal")) {
                                hits.add(O2Hit(rel, idx + 2, "Text", literal))
                            }
                        }
                    }
                }
            }
        return hits
    }

    private fun isInternalLabel(literal: String): Boolean {
        if (literal.isEmpty() || literal[0] !in 'a'..'z') return false
        val dollar = literal.indexOf('$')
        val head = if (dollar >= 0) {
            if (dollar + 1 >= literal.length || literal[dollar + 1] != '{') return false
            if (!literal.endsWith("}")) return false
            literal.substring(0, dollar)
        } else {
            literal
        }
        return head.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == '.' || it == '-' }
    }

    private fun allowlistReason(rel: String, shape: String, literal: String): String? {
        if (literal.none { it in 'A'..'Z' || it in 'a'..'z' }) return "symbol-only display glyph"
        if (literal == "KBSTREAM") return "brand wordmark"
        if (shape == "named:label" && isInternalLabel(literal)) {
            return "internal animation/trace/sync label"
        }
        if (shape == "named:label" && (rel.contains("data/bingecat/") || rel.contains("data/trackers/"))) {
            return "internal sync/history progress label"
        }
        if (rel.endsWith("ui/detail/DetailMediaArt.kt") && shape == "named:title") {
            return "media art card title data"
        }
        if (rel.endsWith("ui/home/HomeViewModel.kt") && shape == "named:title") {
            return "guest spec fallback title, localized at display"
        }
        if (rel.endsWith("ui/detail/DetailScreen.kt") && shape == "named:title" &&
            literal.startsWith("\$displayName S")
        ) {
            return "stream target title format pattern"
        }
        return null
    }

    private fun findProjectRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "tools/o2_manifest.json").isFile) return dir
            dir = dir.parentFile
        }
        throw AssertionError("project root not found")
    }

    private fun findResRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/res")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("res root not found")
    }

    private fun findMainRoot(): File = File(
        findResRoot().parentFile,
        "java/com/kennyb1201/kbstream"
    )

    private fun findManifest(): File = File(findResRoot().parentFile, "AndroidManifest.xml")
}
