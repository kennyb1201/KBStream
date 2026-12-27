package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch E (IPTV strings before French): E1 setup/manager copy plus A-D copy
 * debt, E2 Batch G entry doors, E3 Batch F favorites/recents/overrides, and
 * H3's own metered toggles. The exact key list below is the batch's denominator
 * and every key must exist in en/es/de/ja in the same commit.
 */
class IptvBatchEContractTest {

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

    private val tv by lazy { read("com/kennyb1201/kbstream/ui/iptv/GuideScreen.kt") }
    private val mobile by lazy { read("com/kennyb1201/kbstream/ui/mobile/GuideScreenMobile.kt") }
    private val vm by lazy { read("com/kennyb1201/kbstream/ui/iptv/IptvViewModel.kt") }
    private val iptvText by lazy { read("com/kennyb1201/kbstream/data/iptv/IptvText.kt") }
    private val refresh by lazy { read("com/kennyb1201/kbstream/data/iptv/GuideRefreshStatus.kt") }
    private val progress by lazy { read("com/kennyb1201/kbstream/data/iptv/GuideImportProgress.kt") }
    private val rules by lazy { read("com/kennyb1201/kbstream/ui/iptv/GuideRules.kt") }
    private val freeLineup by lazy { read("com/kennyb1201/kbstream/data/iptv/FreeLineup.kt") }
    private val epgSources by lazy { read("com/kennyb1201/kbstream/data/iptv/EpgSources.kt") }
    private val backup by lazy { read("com/kennyb1201/kbstream/data/backup/BackupManager.kt") }

    private val newKeys = listOf(
        "guide_a11y_disable_source", "guide_a11y_enable_source", "guide_catchup_failed",
        "guide_clear_body", "guide_copy_sources_action", "guide_copy_sources_blurb",
        "guide_copy_sources_copied", "guide_copy_sources_empty",
        "guide_copy_sources_no_profile", "guide_copy_sources_title",
        "guide_copy_sources_unlock", "guide_draft_leave_apply", "guide_draft_leave_discard",
        "guide_draft_leave_stay", "guide_draft_leave_title", "guide_entry_settings_desc",
        "guide_entry_settings_title", "guide_favorite_move_down", "guide_favorite_move_up",
        "guide_favorites_clear_all", "guide_favorites_clear_body",
        "guide_favorites_clear_title", "guide_favorites_count", "guide_favorites_empty",
        "guide_favorites_manager", "guide_favorites_manager_blurb", "guide_file_import",
        "guide_file_import_hint", "guide_file_import_invalid",
        "guide_file_import_no_channels", "guide_file_import_no_picker",
        "guide_file_import_too_large", "guide_file_import_unreadable",
        "guide_free_tv_installed", "guide_free_tv_name", "guide_free_tv_repair",
        "guide_group_ungrouped", "guide_hide_all_groups_body",
        "guide_import_data_ended", "guide_import_failed_download",
        "guide_import_failed_storage", "guide_import_megabytes",
        "guide_import_outcome_cancelled", "guide_import_outcome_empty_feed",
        "guide_import_outcome_imported", "guide_import_outcome_unchanged",
        "guide_import_programs", "guide_import_replacing_stuck",
        "guide_import_saving_programs", "guide_import_some_sources_failed",
        "guide_import_source_progress", "guide_import_storage_full",
        "guide_import_xumo_partial", "guide_manager_search_groups", "guide_mask_field",
        "guide_move_group_down_named", "guide_move_group_up_named",
        "guide_move_source_down", "guide_move_source_up",
        "guide_number_duplicate_disclosure", "guide_number_unassigned",
        "guide_override_clear", "guide_override_clear_all",
        "guide_override_clear_all_body", "guide_override_clear_all_title",
        "guide_override_clear_body", "guide_override_clear_title",
        "guide_override_duplicate_number", "guide_override_logo",
        "guide_override_logo_hint", "guide_override_logo_invalid",
        "guide_override_move_down", "guide_override_move_up",
        "guide_override_number_invalid", "guide_override_rename",
        "guide_override_rename_hint", "guide_override_renumber",
        "guide_override_renumber_hint", "guide_override_reorder",
        "guide_overrides_blurb", "guide_overrides_title", "guide_paste_extra_line",
        "guide_recents_clear_all", "guide_recents_clear_body",
        "guide_recents_clear_title", "guide_recents_count", "guide_recents_empty",
        "guide_recents_manager", "guide_recents_manager_blurb",
        "guide_recents_remove", "guide_recents_title", "guide_refresh_failing",
        "guide_refresh_last_imported", "guide_refresh_not_imported",
        "guide_remove_free_tv_body", "guide_remove_guide_source_body",
        "guide_remove_guide_source_title", "guide_remove_source_body",
        "guide_remove_source_named", "guide_remove_source_title",
        "guide_restore_no_iptv", "guide_restore_older_iptv", "guide_reveal_field",
        "guide_setup_diag_channels", "guide_setup_diag_epg_importing",
        "guide_setup_diag_epg_optional", "guide_setup_diag_epg_provided",
        "guide_setup_diag_epg_starting", "guide_setup_diag_extra_epg",
        "guide_setup_diag_name", "guide_setup_diag_playlist_missing",
        "guide_setup_diag_playlist_ready", "guide_setup_error_duplicate_source",
        "guide_setup_error_epg_loading", "guide_setup_error_epg_required",
        "guide_setup_error_invalid_url", "guide_setup_error_no_channels",
        "guide_setup_error_no_sources", "guide_setup_error_playlist_required",
        "guide_setup_error_source_limit", "guide_share_offer_add",
        "guide_share_offer_body", "guide_share_offer_title", "guide_show_all_body",
        "guide_show_all_groups_body", "guide_source_disable",
        "guide_source_disabled_state", "guide_source_enable",
        "guide_source_enabled_state", "guide_source_failed",
        "guide_url_downgrade_warning", "guide_url_warning_body",
        "guide_url_warning_title", "settings_app_update_metered",
        "settings_app_update_metered_desc", "settings_guide_refresh_metered",
        "settings_guide_refresh_metered_desc"
    )

    @Test
    fun `every Batch E key lands once in en es de and ja`() {
        listOf("values", "values-es", "values-de", "values-ja").forEach { locale ->
            val text = File(resRoot, "$locale/strings.xml").readText()
            newKeys.forEach { key ->
                val count = Regex("<string name=\"$key\">").findAll(text).count()
                assertEquals("$locale must have exactly one $key", 1, count)
            }
        }
        assertEquals("exact Batch E denominator", 137, newKeys.distinct().size)
        val strings = File(resRoot, "values/strings.xml").readText()
        assertTrue(strings.contains("<string name=\"guide_free_tv_name\">Free TV</string>"))
        assertTrue(strings.contains("<string name=\"guide_group_ungrouped\">Ungrouped</string>"))
    }

    @Test
    fun `E1 setup and manager copy debt is extracted with English fallbacks`() {
        listOf(
            "Guide not imported on this device yet" to "refreshNotImported",
            "Guide refresh failing — IMPORT GUIDE retries now" to "refreshFailing",
            "replacing stuck import" to "importReplacingStuck",
            "Guide storage failed: " to "importStorageFailed",
            "Some EPG sources failed: " to "importSomeSourcesFailed",
            "Playlist URL is required" to "setupPlaylistRequired",
            "Playlist loading is in progress. Please wait before importing EPG." to
                "setupEpgLoading",
            "Xumo guide walk hit its page cap — skipped so it is not marked complete" to
                "importXumoPartial",
            "EPG importing: starting…" to "diagEpgStarting"
        ).forEach { (fallback, fn) ->
            assertTrue("IptvText carries $fn fallback", iptvText.contains(fallback))
            assertTrue("IptvText defines $fn", iptvText.contains("fun $fn("))
        }
        assertFalse(refresh.contains("\"Guide not imported"))
        assertFalse(refresh.contains("\"Guide refresh failing"))
        assertFalse(progress.contains("\"replacing stuck import\""))
        assertFalse(progress.contains("\"Guide unchanged on server"))
        assertFalse(rules.contains("\"Playlist missing\""))
        assertFalse(vm.contains("\"Playlist URL is required\""))
        assertFalse(vm.contains("\"EPG URL is required\""))
        assertFalse(vm.contains("\"Some EPG sources failed: \""))
        assertFalse(vm.contains("R.string.addons_url_warning_body"))
        assertFalse(vm.contains("addons_enter_https_url"))
        assertFalse(vm.contains("addons_builder_limit"))
        assertFalse(backup.contains("This backup carries no IPTV setup"))
        assertFalse(backup.contains("This backup's IPTV setup is from an older build"))
        assertTrue(freeLineup.contains("IptvText.freeTvInstalled()"))
        assertTrue(freeLineup.contains("IptvText.freeTvName()"))
        assertTrue(epgSources.contains("IptvText.freeTvName()"))
        listOf("TV" to tv, "phone" to mobile).forEach { (name, src) ->
            assertTrue("$name uses reveal/mask copy", src.contains("guide_reveal_field") &&
                src.contains("guide_mask_field"))
            assertTrue("$name uses IPTV source toggle copy",
                src.contains("guide_source_enable") && src.contains("guide_source_disable"))
            assertTrue("$name uses IPTV source failure copy", src.contains("guide_source_failed"))
            assertTrue("$name uses IPTV remove confirm copy",
                src.contains("guide_remove_source_body") &&
                    src.contains("guide_remove_guide_source_body") &&
                    src.contains("guide_clear_body") &&
                    src.contains("guide_remove_free_tv_body"))
            assertTrue("$name uses draft leave copy",
                src.contains("guide_draft_leave_apply") &&
                    src.contains("guide_draft_leave_discard") &&
                    src.contains("guide_draft_leave_stay"))
            assertTrue("$name uses IPTV warning copy",
                src.contains("guide_url_warning_title") && src.contains("guide_url_warning_body"))
            assertTrue("$name uses Free repair copy", src.contains("guide_free_tv_repair"))
            assertTrue("$name uses Ungrouped copy", src.contains("guide_group_ungrouped"))
            assertFalse("$name drops add-on confirm copy", src.contains("addons_remove_body"))
            assertFalse("$name drops add-on warning copy", src.contains("addons_url_warning"))
        }
        assertTrue(tv.contains("guide_search_channels"))
        assertTrue(mobile.contains("guide_manager_search_groups"))
        assertTrue(tv.contains("guide_manager_search_groups"))
    }

    @Test
    fun `E2 and E3 entry doors and future batches have their copy ready`() {
        listOf(
            "guide_entry_settings_title", "guide_entry_settings_desc",
            "guide_copy_sources_title", "guide_copy_sources_blurb",
            "guide_copy_sources_action", "guide_share_offer_title",
            "guide_share_offer_body", "guide_share_offer_add",
            "guide_file_import", "guide_file_import_hint",
            "guide_file_import_invalid", "guide_file_import_too_large",
            "guide_favorites_manager", "guide_favorites_clear_title",
            "guide_recents_manager", "guide_recents_clear_title",
            "guide_overrides_title", "guide_override_rename",
            "guide_override_renumber", "guide_override_logo",
            "guide_override_reorder", "guide_override_clear_all"
        ).forEach { key ->
            assertTrue("future copy key $key exists", newKeys.contains(key))
        }
    }
}
