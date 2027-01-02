package com.kennyb1201.kbstream.data.debrid

import android.content.Context
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.sync.ProfileSession
import com.kennyb1201.kbstream.data.sync.ProfileStorage

/**
 * Identity captured when an async TorBox write starts (Batch A2).
 *
 * TorBox is one shared account, so this never splits the account or creates a
 * per-profile cloud. It pins the LOCAL bookkeeping: an add, mark, report or
 * delete that started under one profile/key must never land in a profile or
 * account the viewer switched to while the request was in flight.
 */
internal data class TorBoxWriteIdentity(
    val profileId: String?,
    val keyFingerprint: String
) {
    fun matches(context: Context): Boolean =
        ProfileStorage.activeProfileId(context) == profileId &&
            currentKeyFingerprint(context) == keyFingerprint

    fun matchesLive(context: Context): Boolean =
        ProfileSession.liveProfileId(context) == profileId &&
            currentKeyFingerprint(context) == keyFingerprint

    fun matchesKey(context: Context): Boolean =
        currentKeyFingerprint(context) == keyFingerprint

    fun matchesProfile(context: Context): Boolean =
        ProfileStorage.activeProfileId(context) == profileId

    /**
     * Shared create-door fence rechecked immediately before every create POST.
     * Returns the refusal code, or null when key, profile and kids state still
     * match. Unknown/delayed identity is refused by [TorBoxResolve.isKidsProfile].
     */
    fun createRefusal(context: Context): String? {
        if (!matchesKey(context)) return "KEY_CHANGED"
        if (!matchesProfile(context)) return "PROFILE_CHANGED"
        TorBoxResolve.profileMismatchRefusal(context)?.let { return it }
        if (TorBoxResolve.isKidsProfile(context)) return "KIDS_PROFILE"
        return null
    }

    /**
     * Playback read/mint fence: key and profile must still be the ones the
     * stream was resolved under. The kids term is deliberately absent here so
     * an owned stream on the same profile remains playable for kids; creates
     * still go through [createRefusal].
     */
    fun playbackRefusal(context: Context): String? {
        if (!matchesKey(context)) return "KEY_CHANGED"
        if (!matchesProfile(context)) return "PROFILE_CHANGED"
        TorBoxResolve.profileMismatchRefusal(context)?.let { return it }
        if (TorBoxResolve.noActiveProfile(context)) return "PROFILE_MISMATCH"
        return null
    }

    companion object {
        fun currentKeyFingerprint(context: Context): String {
            val key = AppPreferences.getTorboxApiKey(context)
            return if (key.isBlank()) "" else torboxKeyFingerprint(key)
        }

        /** Captures the active profile and current key before a UI write. */
        fun capture(context: Context): TorBoxWriteIdentity = TorBoxWriteIdentity(
            profileId = ProfileStorage.activeProfileId(context),
            keyFingerprint = currentKeyFingerprint(context)
        )

        /** Captures the live session profile a sync round is allowed to write. */
        fun captureLive(context: Context): TorBoxWriteIdentity? {
            val profileId = ProfileSession.liveProfileId(context) ?: return null
            return TorBoxWriteIdentity(profileId, currentKeyFingerprint(context))
        }

        fun forProfile(context: Context, profileId: String?): TorBoxWriteIdentity =
            TorBoxWriteIdentity(profileId, currentKeyFingerprint(context))
    }
}
