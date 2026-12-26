package com.kennyb1201.kbstream.data.download

import android.content.Context
import com.kennyb1201.kbstream.data.sync.KidsMode
import com.kennyb1201.kbstream.data.sync.ProfileManager

/**
 * Batch B (Downloads profile/kids ownership): the shared rules that keep one
 * profile's downloads from spending another profile's data or showing another
 * profile's titles.
 *
 * The decisions here are pure so the tests pin them without a device; only
 * [kidsCeilingForProfile] reads profile storage:
 *
 *  - [DownloadOwnership] carries each download's captured cellular permission,
 *    holds it on the owning profile's budget, and matches request headers by
 *    download rather than by whichever profile is active;
 *  - [DownloadAccess] is the ONE visibility gate the list, badge, playback and
 *    notification all read, so a kids ceiling change hides a record everywhere
 *    and raising it restores the same bytes with no re-download.
 */
internal enum class DownloadHold {
    NONE,
    CELLULAR,
    BUDGET
}

/** Why a download is held even though the viewer did not pause it. */
internal object DownloadOwnership {

    /**
     * Media3 stop reason for a download held by its owning profile's cellular
     * rule. 0 is none, 1 is the viewer's pause and [DownloadBudget.STOP_REASON]
     * is the platform budget, so this third value cannot collide with either.
     */
    const val STOP_REASON_CELLULAR = 3

    /**
     * The hold that applies to [record] right now.
     *
     * The budget is checked first, because a spent budget stops the profile's
     * transfers regardless of the network; then the download's OWN cellular
     * permission, never the active profile's toggle. A window that has passed
     * ([DownloadBudget.mayAutoResume]) releases both holds.
     */
    fun holdFor(
        record: DownloadRecord,
        metered: Boolean,
        ownerBudgetExhaustedAt: Long,
        nowMs: Long
    ): DownloadHold = when {
        // The viewer's own pause is never re-labelled a platform or network
        // hold: user-paused rows never auto-resume (Batch C2).
        record.stopReason == DownloadStopReason.USER -> DownloadHold.NONE

        ownerBudgetExhaustedAt > 0L &&
            !DownloadBudget.mayAutoResume(ownerBudgetExhaustedAt, nowMs) -> DownloadHold.BUDGET

        metered && !record.allowCellular -> DownloadHold.CELLULAR
        else -> DownloadHold.NONE
    }

    /** The Media3 stop reason for [hold]; 0 means "no hold". */
    fun stopReasonFor(hold: DownloadHold): Int = when (hold) {
        DownloadHold.NONE -> 0
        DownloadHold.CELLULAR -> STOP_REASON_CELLULAR
        DownloadHold.BUDGET -> DownloadBudget.STOP_REASON
    }

    /**
     * Applies [hold] to a row's painted copy. Only partial rows are painted:
     * completed bytes and failed rows keep their own state. A held transfer
     * keeps its progress fields and reports why it waits.
     */
    fun paint(record: DownloadRecord, hold: DownloadHold): DownloadRecord = when (hold) {
        DownloadHold.NONE -> record

        DownloadHold.BUDGET -> if (
            record.state.isPartial && record.stopReason != DownloadStopReason.USER
        ) {
            record.copy(
                state = DownloadState.PAUSED,
                reason = DownloadFailureCode.BUDGET,
                stopReason = DownloadStopReason.BUDGET,
                waitingForNetwork = false
            )
        } else {
            record
        }

        DownloadHold.CELLULAR -> if (
            record.state.isPartial && record.stopReason != DownloadStopReason.USER
        ) {
            record.copy(
                state = if (record.state == DownloadState.DOWNLOADING) {
                    DownloadState.PAUSED
                } else {
                    record.state
                },
                stopReason = DownloadStopReason.NETWORK,
                waitingForNetwork = true
            )
        } else {
            record
        }
    }

    /**
     * Re-stamps one profile's records with that profile's new toggle value.
     * Called only for the profile whose switch moved; another profile's
     * records are returned untouched.
     */
    fun applyCellularToggle(
        records: List<DownloadRecord>,
        enabled: Boolean,
        ownerProfileId: String? = null
    ): List<DownloadRecord> = records.map { record ->
        if (ownerProfileId != null && record.profileId != ownerProfileId) record
        else if (record.allowCellular == enabled) record
        else record.copy(allowCellular = enabled)
    }

    /**
     * The headers for one request URL, resolved against ALL profiles' records
     * so a mid-transfer profile switch cannot strip a gated host's Referer or
     * Cookie. Exact URL first, then the playlist's directory for its segments.
     */
    fun headersForDownload(records: List<DownloadRecord>, downloadId: String): Map<String, String> =
        records.firstOrNull { it.id == downloadId }?.sourceHeaders.orEmpty()

    /** Exact-URL lookup only; never host/directory prefix matching (Batch D5). */
    fun headersForUrl(records: List<DownloadRecord>, url: String): Map<String, String> =
        records.firstOrNull { it.sourceUrl == url }?.sourceHeaders.orEmpty()

}

/** Result of asking whether a download may be played or painted right now. */
enum class DownloadPlaybackStatus {
    PLAYABLE,

    /** Bytes or record are gone: honest "no longer on this phone". */
    MISSING,

    /** Above the active kids ceiling, or owned by another profile. */
    HIDDEN,

    /** The chosen download storage location is not mounted/usable right now. */
    UNAVAILABLE
}

/**
 * The one visibility gate for owned downloads (Batch B2/B4).
 *
 * The digital-release filter deliberately does NOT appear here: it governs
 * discovery, not possession, so an owned download stays visible even when its
 * title has not reached digital release. The kids ceiling is the opposite and
 * always applies: a record above the active kids profile's ceiling (or whose
 * legacy rating has not been resolved yet) is hidden from the list and refused
 * at play, while its bytes stay on disk until the ceiling is raised or the
 * profile switches.
 */
internal object DownloadAccess {

    fun allowedOnKidsCeiling(record: DownloadRecord, kidsMaxAge: Int?): Boolean {
        if (kidsMaxAge == null) return true
        if (!record.ratingChecked) return false
        val rating = record.rating?.takeIf { it.isNotBlank() } ?: return false
        return KidsMode.allowed(kidsMaxAge, rating)
    }

    /**
     * [ownerProfileId] is the store namespace that owns the record, which is
     * authoritative over a legacy record's own defaulted profileId field.
     */
    fun visibleForOwner(
        record: DownloadRecord,
        ownerProfileId: String?,
        activeProfileId: String?,
        kidsMaxAge: Int?
    ): Boolean {
        if (ownerProfileId != activeProfileId) return false
        return allowedOnKidsCeiling(record, kidsMaxAge)
    }

    fun visibleOnProfile(
        record: DownloadRecord,
        activeProfileId: String?,
        kidsMaxAge: Int?
    ): Boolean = visibleForOwner(record, record.profileId, activeProfileId, kidsMaxAge)

    fun visibleRecords(
        records: List<DownloadRecord>,
        ownerProfileId: String?,
        activeProfileId: String?,
        kidsMaxAge: Int?
    ): List<DownloadRecord> = records.filter { record ->
        visibleForOwner(record, ownerProfileId, activeProfileId, kidsMaxAge)
    }

    /**
     * Batch D4 storage-unavailable paint. The record store is not changed; this
     * is a publish-only overlay until the chosen storage location returns.
     */
    fun paintStorageUnavailable(record: DownloadRecord): DownloadRecord = when (record.state) {
        DownloadState.FAILED, DownloadState.DELETED -> record
        else -> record.copy(
            state = DownloadState.PAUSED,
            reason = DownloadFailureCode.STORAGE_UNAVAILABLE,
            stopReason = DownloadStopReason.NONE,
            waitingForNetwork = false
        )
    }
}

/**
 * The kids ceiling of one named profile. Reads the in-memory active profile
 * when it matches, otherwise the stored profile, so a refresh captured for one
 * profile is gated by THAT profile's ceiling even after a switch.
 */
internal fun kidsCeilingForProfile(context: Context, profileId: String?): Int? {
    if (profileId.isNullOrBlank()) return null
    val active = ProfileManager.activeProfile.value
    if (active?.id == profileId) return active.kidsMaxAge
    return runCatching { ProfileManager.profileFor(context, profileId) }.getOrNull()?.kidsMaxAge
}
