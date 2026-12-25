package com.kennyb1201.kbstream.data.notifications

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.sync.KidsMode
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.settings.AppRegion
import com.kennyb1201.kbstream.data.tmdb.certificationUsOnly
import com.kennyb1201.kbstream.data.settings.AppPreferences
import java.time.LocalDate
import java.time.ZoneId

/**
 * Decides which followed shows have a newly aired episode, and alerts once
 * per episode.
 *
 * The source of "new episode" is TMDB's `last_episode_to_air` — the newest
 * episode that has actually aired — for the shows a profile follows (watched
 * shows on the active profile, plus every explicitly flagged air reminder).
 * The per-profile snapshot in [NewEpisodeStore] is what makes this fire
 * exactly once: without it every run would re-notify the same episode forever.
 *
 * Batch F: every profile is covered in one round. The check captures each
 * profile's identity with its flagged list and writes its baseline and posts
 * its notification under that identity, so a mid-round profile switch never
 * moves a reminder or its snapshot to another profile. A reminder may fire
 * while another profile is active and names the owning profile beside the
 * show; the owning profile's kids ceiling still gates the alert text.
 */
internal class NewEpisodeChecker(private val context: Context) {

    suspend fun run() {
        val appContext = context.applicationContext
        val activeAtStart = ProfileManager.resolveActiveId(appContext)
        val discovered = runCatching { ProfileManager.profileIds(appContext) }
            .getOrDefault(emptyList())
        val profiles: List<String?> =
            if (discovered.isEmpty()) listOf(activeAtStart) else discovered

        // Runs when either kind of follow exists on ANY profile: a profile's
        // new-episode toggle, or an explicitly flagged air reminder. Keeping
        // the active profile's flag read here also preserves the fast bail-out
        // for a device with nothing to check.
        val flagged = AirReminderStore(appContext).flagged()
        val anyWanted = profiles.any { profileId ->
            val profileFlagged = if (profileId == null) {
                flagged
            } else {
                AirReminderStore(appContext, profileId).flagged()
            }
            val enabled = if (profileId == null) {
                AppPreferences.getNewEpisodeNotifications(appContext)
            } else {
                AppPreferences.getNewEpisodeNotificationsForProfile(appContext, profileId)
            }
            enabled || profileFlagged.isNotEmpty()
        }
        if (!anyWanted && flagged.isEmpty()) {
            Log.i(TAG, "new episode notifications off and no air reminders; skipping check")
            return
        }
        // No point spending one TMDB request per show when the OS will drop
        // every alert (notifications revoked in system settings).
        if (!NotificationCenter.canPost(appContext)) {
            Log.i(TAG, "notifications not permitted; skipping check")
            return
        }

        val tmdb = TmdbRepository.getInstance(appContext)
        val now = System.currentTimeMillis()

        for (profileId in profiles) {
            val store = NewEpisodeStore(appContext, profileId)
            val profileFlagged = if (profileId == null) {
                flagged
            } else {
                AirReminderStore(appContext, profileId).flagged()
            }
            val enabled = if (profileId == null) {
                AppPreferences.getNewEpisodeNotifications(appContext)
            } else {
                AppPreferences.getNewEpisodeNotificationsForProfile(appContext, profileId)
            }
            val historyChecked = profileId == null || profileId == activeAtStart
            if (!enabled && profileFlagged.isEmpty()) {
                if (historyChecked) store.retainOnly(emptySet())
                continue
            }
            if (!historyChecked && profileFlagged.isEmpty()) continue

            val followed = followedShowIds(
                appContext = appContext,
                profileId = profileId,
                profileFlagged = profileFlagged,
                activeAtStart = activeAtStart
            )
            if (followed.isEmpty()) {
                if (historyChecked) store.retainOnly(emptySet())
                Log.i(TAG, "no followed shows for profile=${profileId ?: "legacy"}")
                continue
            }
            // Forget shows that were dropped, so the snapshot can't grow forever
            // and a re-added show doesn't get compared against months-old state.
            // Only the history-owning profile can say what was dropped.
            if (historyChecked) store.retainOnly(followed.toSet())

            val owner = if (profileId == null) {
                ProfileManager.activeProfile.value
            } else {
                ProfileManager.profileFor(appContext, profileId)
            }
            val ceiling = owner?.kidsMaxAge
            var checked = 0
            var notified = 0

            // Every followed show is checked this round. There is deliberately
            // no 30-show serial cap: a profile with more armed reminders than
            // that used to leave alerts days late or never.
            for (showId in followed) {
                val detail = runCatchingCancellable {
                    tmdb.fetchEnrichedMeta(showId, "series")
                }.getOrNull() ?: continue
                // M9 (audit): a kids profile is only told about shows it may
                // watch, decided on the OWNING profile's ceiling. The alert
                // names the show AND the episode in the system shade, so it is
                // vetted before the baseline is recorded too.
                if (ceiling != null &&
                    // US-only, like every ceiling decision (spec 2026-11-30): a
                    // foreign rating must not decide whether this profile is told
                    // about an episode in the system shade.
                    !KidsMode.allowed(
                        ceiling,
                        detail.certificationUsOnly(
                            isMovie = false,
                            region = AppRegion.selected(appContext)
                        )
                    )
                ) {
                    continue
                }
                val last = detail.lastEpisodeToAir ?: continue
                val episodeKey = NewEpisodeRules.episodeKey(last.seasonNumber, last.episodeNumber)
                    ?: continue
                checked++

                val previous = store.lastSeen(showId)
                if (previous == null) {
                    // First time we ever see this show: record the baseline so a
                    // fresh install doesn't alert for the whole back catalog.
                    store.record(showId, episodeKey)
                    continue
                }

                val airDateMs = last.airDate?.let(::parseAirDateMs)
                if (!NewEpisodeRules.shouldNotify(previous, episodeKey, airDateMs, now)) continue

                val title = detail.name ?: detail.title ?: showId
                val posterUrl = detail.posterPath?.takeIf { it.isNotBlank() }
                    ?.let { "https://image.tmdb.org/t/p/w500$it" }
                if (NotificationCenter.newEpisode(
                        context = appContext,
                        showId = showId,
                        showTitle = title,
                        episodeKey = episodeKey,
                        episodeName = last.name,
                        posterUrl = posterUrl,
                        profileId = profileId,
                        profileName = owner?.name
                    )
                ) {
                    // Only recorded on a successful post: if the OS swallowed the
                    // alert, the next run should try again rather than assume the
                    // user was told. Written to the captured profile's own store.
                    store.record(showId, episodeKey)
                    notified++
                }
            }

            Log.i(
                TAG,
                "new episode check: profile=${profileId ?: "legacy"} followed=${followed.size} " +
                    "checked=$checked notified=$notified"
            )
        }
    }

    /**
     * Shows this profile follows, newest-activity first. Explicit flags always
     * survive a history database that will not open; watched shows are added
     * only for the profile that was active when the round started (its scoped
     * database is the one this round can open safely).
     */
    private suspend fun followedShowIds(
        appContext: Context,
        profileId: String?,
        profileFlagged: Set<String>,
        activeAtStart: String?
    ): List<String> {
        val ids = LinkedHashSet<String>()
        // Explicitly flagged air reminders first and always: they must survive a
        // history database that will not open, which is exactly the state a
        // fresh profile is in.
        ids.addAll(profileFlagged)

        val mayReadHistory = profileId == null || profileId == activeAtStart
        if (!mayReadHistory) return ids.toList()

        val db = runCatching {
            if (profileId == null) {
                WatchHistoryDatabase.getInstanceScoped(appContext)
            } else {
                WatchHistoryDatabase.getInstanceScoped(appContext, profileId)
            }
        }.getOrNull()
        if (db != null) {
            runCatchingCancellable { db.watchHistoryDao().getContinueWatchingParentsSnapshot() }
                .getOrNull()
                .orEmpty()
                .filter { it.parentId.isNotBlank() && NewEpisodeRules.isSeriesType(it.type) }
                .forEach { ids.add(it.parentId) }

            runCatchingCancellable { db.watchedStatusDao().getRefreshTargets() }
                .getOrNull()
                .orEmpty()
                .filter { it.imdbId.isNotBlank() && NewEpisodeRules.isSeriesType(it.mediaType) }
                .forEach { ids.add(it.imdbId) }
        }

        return ids.toList()
    }

    /** TMDB air dates are plain `yyyy-MM-dd`; unknown/unparsable dates stay null. */
    private fun parseAirDateMs(raw: String): Long? =
        runCatching {
            LocalDate.parse(raw.trim())
                .atStartOfDay(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        }.getOrNull()

    private companion object {
        const val TAG = "NEW_EPISODES"
    }
}
