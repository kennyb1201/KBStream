package com.kennyb1201.kbstream.data.download

import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.settings.AppLanguage
import java.util.Locale

/**
 * Resource-backed Downloads copy (Batch E).
 *
 * Compose surfaces use `stringResource` for static labels and this helper for
 * state, reason, gate, and notification text that is derived from persisted
 * codes. The helper resolves the active profile's UI language through
 * [AppLanguage.localizedContext]; when no application context is configured
 * (JVM tests), the English fallback keeps the rules deterministic.
 */
internal object DownloadText {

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

    /** Legacy English sentences kept only for old-record decoding and JVM tests. */
    fun legacyMissing(): String = "This download is no longer on this phone"
    fun legacyInterrupted(): String = "The download was interrupted"
    fun legacyFailed(): String = "The download failed"
    fun legacyResolveFailed(): String = "TorBox could not prepare this source"
    fun legacyNoSource(): String = "This source has no playable link"
    fun legacyNotEnoughSpace(): String = "Not enough space for this download"
    fun legacyOutOfSpace(): String = "Out of space"
    fun legacyOffline(): String = "Connect to download"
    fun legacyNoStorage(): String = "This device has no room for downloads"
    fun legacyAlreadyDownloaded(): String = "Already downloaded"
    fun legacyNotFound(): String = "This download is no longer listed"
    fun legacyTvRefused(): String = "Downloads aren't available on this device"
    fun legacyLiveRefused(): String = "Live channels can't be downloaded"
    fun legacyDrmReason(): String = "Downloads aren't available for protected titles"
    fun legacyBudgetReason(): String =
        "Android paused downloads for today. Apps get six hours of " +
            "background transfer a day; press Resume to continue, or they " +
            "pick up on a later launch."

    fun stateLabel(state: DownloadState, percent: Float? = null): String = when (state) {
        DownloadState.QUEUED -> string(R.string.download_state_queued, "Queued")
        DownloadState.DOWNLOADING -> {
            val whole = percent?.takeIf { it >= 0f }?.toInt()
            if (whole == null) {
                string(R.string.download_state_downloading, "Downloading")
            } else {
                string(
                    R.string.download_state_downloading_percent,
                    "Downloading (%1\$d%%)",
                    whole
                )
            }
        }

        DownloadState.PAUSED -> string(R.string.download_state_paused, "Paused")
        DownloadState.DOWNLOADED -> string(R.string.download_state_downloaded, "Downloaded")
        DownloadState.FAILED -> string(R.string.download_state_failed, "Failed")
        DownloadState.DELETED -> string(R.string.download_state_deleted, "Deleted")
    }

    fun stateLabel(record: DownloadRecord): String = when (record.state) {
        DownloadState.FAILED -> record.reason?.takeIf { it.isNotBlank() }
            ?.let { reason ->
                string(
                    R.string.download_state_failed_reason,
                    "Failed (%1\$s)",
                    failureReason(reason) ?: reason
                )
            }
            ?: stateLabel(DownloadState.FAILED)

        DownloadState.PAUSED -> record.reason?.takeIf { it.isNotBlank() }
            ?.let { reason ->
                string(
                    R.string.download_state_with_reason,
                    "%1\$s · %2\$s",
                    stateLabel(DownloadState.PAUSED),
                    failureReason(reason) ?: reason
                )
            }
            ?: stateLabel(DownloadState.PAUSED, record.percent)

        else -> stateLabel(record.state, record.percent)
    }

    fun waitingUnmetered(): String = string(
        R.string.download_state_waiting_unmetered,
        "Waiting for unmetered network"
    )

    fun statusLine(record: DownloadRecord): String =
        if (record.waitingForNetwork) {
            string(
                R.string.download_state_with_reason,
                "%1\$s · %2\$s",
                stateLabel(record.state, record.percent),
                waitingUnmetered()
            )
        } else {
            stateLabel(record)
        }

    private fun reasonText(code: String?): String? = when (code) {
        null -> null
        DownloadFailureCode.NETWORK ->
            string(R.string.download_reason_network, "Network error")
        DownloadFailureCode.OUT_OF_SPACE ->
            string(R.string.download_reason_out_of_space, "Out of space")
        DownloadFailureCode.MISSING ->
            string(R.string.download_reason_missing, legacyMissing())
        DownloadFailureCode.INTERRUPTED ->
            string(R.string.download_reason_interrupted, legacyInterrupted())
        DownloadFailureCode.FAILED ->
            string(R.string.download_reason_failed, legacyFailed())
        DownloadFailureCode.RESOLVE_FAILED ->
            string(R.string.download_reason_resolve_failed, legacyResolveFailed())
        DownloadFailureCode.NO_SOURCE ->
            string(R.string.download_reason_no_source, legacyNoSource())
        DownloadFailureCode.NOT_ENOUGH_SPACE ->
            string(R.string.download_reason_not_enough_space, legacyNotEnoughSpace())
        DownloadFailureCode.NO_STORAGE ->
            string(R.string.download_reason_no_storage, legacyNoStorage())
        DownloadFailureCode.OFFLINE ->
            string(R.string.download_reason_offline, legacyOffline())
        DownloadFailureCode.INCOMPLETE ->
            string(R.string.download_reason_incomplete, "The download is incomplete")
        DownloadFailureCode.STORAGE_UNAVAILABLE ->
            string(
                R.string.download_reason_storage_unavailable,
                "Download storage is unavailable"
            )
        DownloadFailureCode.BUDGET ->
            string(R.string.download_reason_budget, legacyBudgetReason())
        DownloadFailureCode.ALREADY_DOWNLOADED ->
            string(R.string.download_reason_already_downloaded, legacyAlreadyDownloaded())
        DownloadFailureCode.NOT_FOUND ->
            string(R.string.download_reason_not_found, legacyNotFound())
        DownloadFailureCode.TV_REFUSED ->
            string(R.string.download_reason_tv_refused, legacyTvRefused())
        DownloadFailureCode.LIVE_REFUSED ->
            string(R.string.download_reason_live_refused, legacyLiveRefused())
        DownloadFailureCode.DRM_REFUSED ->
            string(R.string.download_gate_drm, legacyDrmReason())
        DownloadFailureCode.KIDS_REFUSED ->
            string(R.string.detail_kids_blocked, "This title isn't available on this profile.")
        else -> null
    }

    /**
     * Paints a persisted reason: new records carry a code; known legacy English
     * reasons map to their code; unknown legacy text (possibly a raw exception)
     * is replaced by the generic localized failure, never shown verbatim.
     */
    fun failureReason(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val code = DownloadFailureCode.fromStored(raw)
        return if (code != null) {
            reasonText(code) ?: string(R.string.download_reason_failed, legacyFailed())
        } else {
            string(R.string.download_reason_failed, legacyFailed())
        }
    }

    fun refusalReason(raw: String?): String {
        val value = raw?.takeIf { it.isNotBlank() } ?: return string(
            R.string.download_reason_failed,
            legacyFailed()
        )
        return failureReason(DownloadFailureCode.fromMessage(value)) ?: value
    }

    fun gateReason(raw: String?): String? =
        raw?.takeIf { it.isNotBlank() }?.let {
            string(R.string.download_gate_drm, legacyDrmReason())
        }

    fun gateOffline(): String = string(R.string.download_gate_offline, legacyOffline())

    fun downloadLabel(): String = string(R.string.download_action_download, "Download")

    /** SourcePicker Batch H3: long-press menu vocabulary consumed by Batch I. */
    fun menuDetails(): String = string(R.string.streams_menu_details, "Details")

    fun menuCopyLink(): String = string(R.string.streams_menu_copy_link, "Copy link")

    fun menuMarkDead(): String = string(R.string.streams_menu_mark_dead, "Mark as dead")

    fun actionPlayDownloaded(): String =
        string(R.string.download_action_play_downloaded, "Play downloaded")

    fun actionDelete(): String = string(R.string.download_action_delete, "Delete")

    fun actionPause(): String = string(R.string.download_action_pause, "Pause")

    fun actionResume(): String = string(R.string.download_action_resume, "Resume")

    fun actionRetry(): String = string(R.string.download_action_retry, "Retry")

    fun actionCancelDownload(): String =
        string(R.string.download_action_cancel_download, "Cancel download")

    fun downloadingQuality(quality: String): String =
        string(R.string.download_toast_downloading_quality, "Downloading %1\$s", quality)

    fun preparingDownload(): String =
        string(R.string.download_toast_preparing, "Preparing download…")

    fun retryingDownload(): String =
        string(R.string.download_toast_retrying, "Retrying download…")

    fun openFailed(): String =
        string(R.string.download_toast_open_failed, "Could not open this download")

    fun notificationStarting(): String =
        string(R.string.download_notification_starting, "Starting…")

    fun notificationCancel(): String =
        string(R.string.download_notification_cancel, "Cancel")

    fun notificationPausedTitle(): String =
        string(R.string.download_notification_paused_title, "Downloads paused")

    fun budgetReason(): String = string(R.string.download_reason_budget, legacyBudgetReason())

    fun notificationTitle(
        runningCount: Int,
        firstTitle: String?,
        owningProfileId: String?,
        activeProfileId: String?,
        activeProfileIsKids: Boolean
    ): String = when {
        runningCount > 1 -> string(
            R.string.download_notification_title_items,
            "Downloading %1\$d items",
            runningCount
        )
        runningCount == 1 &&
            firstTitle != null &&
            owningProfileId == activeProfileId &&
            !activeProfileIsKids -> string(
            R.string.download_notification_title_named,
            "Downloading %1\$s",
            firstTitle
        )
        runningCount == 1 -> string(
            R.string.download_notification_title_downloading,
            "Downloading"
        )
        else -> string(
            R.string.download_notification_title_downloads,
            "Downloads"
        )
    }

    fun outOfSpaceReason(): String =
        string(R.string.download_reason_out_of_space, legacyOutOfSpace())

    fun notEnoughSpace(): String =
        string(R.string.download_reason_not_enough_space, legacyNotEnoughSpace())
}
