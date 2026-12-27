package com.kennyb1201.kbstream.data.iptv

import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.settings.AppLanguage
import java.util.Locale

/**
 * Resource-backed IPTV setup and manager copy (Batch E).
 *
 * Compose surfaces use `stringResource` for static labels and this helper for
 * state, progress, diagnostic and restore text owned by pure rules and the
 * ViewModel. The helper resolves the active profile's UI language through
 * [AppLanguage.localizedContext]; when no application context is configured
 * (JVM tests), the English fallback keeps the rules deterministic.
 */
internal object IptvText {

    private fun string(id: Int, fallback: String, vararg args: Any): String {
        val context = AppLanguage.configuredContext()
        if (context != null) {
            val localized = runCatching { AppLanguage.localizedContext(context) }
                .getOrDefault(context)
            val value = runCatching {
                if (args.isEmpty()) localized.getString(id)
                else localized.getString(id, *args)
            }.getOrNull()
            if (value != null) return value
        }
        return if (args.isEmpty()) {
            fallback
        } else {
            String.format(Locale.US, fallback, *args)
        }
    }

    fun refreshNotImported(): String = string(
        R.string.guide_refresh_not_imported,
        "Guide not imported on this device yet"
    )

    fun refreshLastImported(label: String, time: String): String = string(
        R.string.guide_refresh_last_imported,
        "Guide last imported from %1\$s %2\$s",
        label,
        time
    )

    fun refreshFailing(): String = string(
        R.string.guide_refresh_failing,
        "Guide refresh failing — IMPORT GUIDE retries now"
    )

    fun freeTvName(): String = string(R.string.guide_free_tv_name, "Free TV")

    fun freeTvInstalled(): String = string(
        R.string.guide_free_tv_installed,
        "Free TV (built-in)"
    )

    fun importReplacingStuck(): String = string(
        R.string.guide_import_replacing_stuck,
        "replacing stuck import"
    )

    fun importSourceProgress(index: Int, count: Int): String = string(
        R.string.guide_import_source_progress,
        "source %1\$d/%2\$d",
        index,
        count
    )

    fun importSavingPrograms(grouped: String): String = string(
        R.string.guide_import_saving_programs,
        "saving %1\$s programs",
        grouped
    )

    fun importMegabytes(megabytes: String): String = string(
        R.string.guide_import_megabytes,
        "%1\$s MB",
        megabytes
    )

    fun importPrograms(grouped: String): String = string(
        R.string.guide_import_programs,
        "%1\$s programs",
        grouped
    )

    fun importDataEnded(text: String, ended: String): String = string(
        R.string.guide_import_data_ended,
        "%1\$s · Guide data ended %2\$s",
        text,
        ended
    )

    fun importOutcomeImported(grouped: String): String = string(
        R.string.guide_import_outcome_imported,
        "Imported %1\$s programs",
        grouped
    )

    fun importOutcomeUnchanged(channels: String, programs: String): String = string(
        R.string.guide_import_outcome_unchanged,
        "Guide unchanged on server (%1\$s channels · %2\$s programs)",
        channels,
        programs
    )

    fun importOutcomeEmptyFeed(): String = string(
        R.string.guide_import_outcome_empty_feed,
        "Feed returned no programs — kept your existing guide"
    )

    fun importOutcomeCancelled(): String = string(
        R.string.guide_import_outcome_cancelled,
        "Import cancelled — your guide is unchanged"
    )

    fun importDownloadFailed(detail: String): String = string(
        R.string.guide_import_failed_download,
        "Guide download failed: %1\$s",
        detail
    )

    fun importStorageFailed(detail: String): String = string(
        R.string.guide_import_failed_storage,
        "Guide storage failed: %1\$s",
        detail
    )

    fun importStorageFull(): String = string(
        R.string.guide_import_storage_full,
        "storage full"
    )

    fun importSomeSourcesFailed(message: String): String = string(
        R.string.guide_import_some_sources_failed,
        "Some EPG sources failed: %1\$s",
        message
    )

    fun importXumoPartial(): String = string(
        R.string.guide_import_xumo_partial,
        "Xumo guide walk hit its page cap — skipped so it is not marked complete"
    )

    fun catchupFailed(): String = string(
        R.string.guide_catchup_failed,
        "Couldn't load this channel's catch-up — the guide source didn't answer. " +
            "Check your connection and try again."
    )

    fun setupMissingSource(): String = string(
        R.string.guide_enter_an_m3u_url_to_load_channels,
        "Enter an M3U URL to load channels"
    )

    fun setupInvalidUrl(): String = string(
        R.string.guide_setup_error_invalid_url,
        "Enter a valid http:// or https:// URL"
    )

    fun setupDuplicateSource(): String = string(
        R.string.guide_setup_error_duplicate_source,
        "This source is already installed"
    )

    fun setupSourceLimit(limit: Int): String = string(
        R.string.guide_setup_error_source_limit,
        "Not saved — %1\$d is the playlist source limit",
        limit
    )

    fun setupPlaylistRequired(): String = string(
        R.string.guide_setup_error_playlist_required,
        "Playlist URL is required"
    )

    fun setupEpgRequired(): String = string(
        R.string.guide_setup_error_epg_required,
        "EPG URL is required"
    )

    fun setupEpgLoading(): String = string(
        R.string.guide_setup_error_epg_loading,
        "Playlist loading is in progress. Please wait before importing EPG."
    )

    fun setupNoSources(): String = string(
        R.string.guide_setup_error_no_sources,
        "No playlist sources are configured"
    )

    fun setupNoChannels(): String = string(
        R.string.guide_setup_error_no_channels,
        "The playlist sources returned no channels"
    )

    fun urlDowngradeWarning(): String = string(
        R.string.guide_url_downgrade_warning,
        "This source redirected from https:// to http://. KBStream stopped the connection; " +
            "use a source that stays on https://."
    )

    fun restoreNoIptv(): String = string(
        R.string.guide_restore_no_iptv,
        "This backup carries no IPTV setup, so Live TV sources were left as they are."
    )

    fun restoreOlderIptv(): String = string(
        R.string.guide_restore_older_iptv,
        "This backup's IPTV setup is from an older build; its missing source fields " +
            "were left as they are."
    )

    fun diagPlaylistMissing(): String = string(
        R.string.guide_setup_diag_playlist_missing,
        "Playlist missing"
    )

    fun diagPlaylistReady(): String = string(
        R.string.guide_setup_diag_playlist_ready,
        "Playlist ready"
    )

    fun diagEpgOptional(): String = string(
        R.string.guide_setup_diag_epg_optional,
        "EPG optional"
    )

    fun diagEpgProvided(): String = string(
        R.string.guide_setup_diag_epg_provided,
        "EPG provided"
    )

    fun diagExtraEpg(count: Int): String = string(
        R.string.guide_setup_diag_extra_epg,
        "Extra EPG x%1\$d",
        count
    )

    fun diagChannels(count: Int): String = string(
        R.string.guide_setup_diag_channels,
        "Channels %1\$d",
        count
    )

    fun diagEpgImporting(label: String): String = string(
        R.string.guide_setup_diag_epg_importing,
        "EPG importing: %1\$s",
        label
    )

    fun diagEpgStarting(): String = string(
        R.string.guide_setup_diag_epg_starting,
        "EPG importing: starting…"
    )

    fun diagName(name: String): String = string(
        R.string.guide_setup_diag_name,
        "Name: %1\$s",
        name
    )
}
