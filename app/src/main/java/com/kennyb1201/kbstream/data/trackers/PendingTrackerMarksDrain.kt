package com.kennyb1201.kbstream.data.trackers

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.BackgroundWork
import com.kennyb1201.kbstream.data.anime.AniListWrites
import com.kennyb1201.kbstream.data.anime.AnimeProgressFanout
import com.kennyb1201.kbstream.data.bingecat.BingeCatRepository
import com.kennyb1201.kbstream.data.kitsu.KitsuWrites
import com.kennyb1201.kbstream.data.mal.MalWrites
import com.kennyb1201.kbstream.data.mdblist.MdbListClient
import com.kennyb1201.kbstream.data.simkl.SimklRepository
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.trakt.TraktRepository
import kotlinx.coroutines.sync.Mutex

/**
 * Batch H6: delivers parked whole-title marks to every connected tracker leg
 * (Simkl, MDBList, Trakt, BingeCat, plus AniList/Kitsu/MyAnimeList for anime),
 * with the same outcome truth the unmark queue uses.
 *
 * A mark made before a tracker is connected is parked as NOT_CONFIGURED, not
 * dropped; a fresh drain (app start, Home resume, or the next mark) clears
 * that transient hold and retries. A failed push spends an attempt and stays
 * parked with its outcome visible in diagnostics and in the returned
 * [TrackerRemoveResult] list so the UI can paint it.
 */
object PendingTrackerMarksDrain {

    private const val TAG = "TRACKER_MARK_DRAIN"
    private const val UNCONFIGURED_RETRY_MS = 60L * 60_000L
    private val drainMutex = Mutex()

    /** A parked mark's outcome for the UI: leg label and the shared truth. */
    data class MarkLegOutcome(
        val leg: TrackerMarkLeg,
        val outcome: TrackerRemoveOutcome,
        val detail: String? = null
    )

    fun requestDrain(context: Context) {
        val app = context.applicationContext
        if (PendingTrackerMarksStore.depth(app) == 0) return
        PendingTrackerMarksStore.clearTransientHolds(
            app,
            ProfileManager.activeProfile.value?.id.orEmpty()
        )
        BackgroundWork.launch { drain(app) }
    }

    suspend fun drain(context: Context) {
        val app = context.applicationContext
        if (!drainMutex.tryLock()) return
        try {
            drainOnce(app)
        } catch (e: Exception) {
            Log.e(TAG, "drain failed", e)
        } finally {
            drainMutex.unlock()
        }
    }

    private suspend fun drainOnce(app: Context) {
        val entries = PendingTrackerMarksStore.entries(app)
        if (entries.isEmpty()) return
        val profileAtStart = ProfileManager.activeProfile.value?.id.orEmpty()
        for (entry in entries) {
            if (ProfileManager.activeProfile.value?.id.orEmpty() != profileAtStart) return
            if (entry.profileId != profileAtStart) continue
            val now = System.currentTimeMillis()
            if (PendingTrackerMarkRules.isSpent(entry)) {
                Log.w(TAG, "giving up on mark ${entry.leg} ${entry.parentId} after ${entry.attempts} attempts")
                PendingTrackerMarksStore.giveUp(app, entry, now, entry.lastDetail)
                continue
            }
            val transientHold = entry.holdUntil > now && (
                entry.lastOutcome == TrackerRemoveOutcome.NOT_CONFIGURED.label ||
                    entry.lastOutcome == TrackerRemoveOutcome.REFUSED.label
                )
            if (!transientHold && !PendingTrackerMarkRules.isDue(entry, now)) continue
            deliverNow(app, entry)
        }
    }

    /**
     * Parks [entry], then tries it once when its profile is active. If the
     * profile switched mid-flight the write stays parked for that profile and
     * never touches the incoming profile's tracker account.
     */
    suspend fun parkAndDeliver(context: Context, entry: PendingTrackerMark): TrackerRemoveResult {
        val app = context.applicationContext
        PendingTrackerMarksStore.enqueue(app, entry)
        val active = ProfileManager.activeProfile.value?.id.orEmpty()
        if (entry.profileId.isNotBlank() && active != entry.profileId) {
            PendingTrackerMarksStore.holdUntil(
                app,
                entry,
                System.currentTimeMillis() + UNCONFIGURED_RETRY_MS,
                TrackerRemoveOutcome.NOT_CONFIGURED,
                "profile-inactive"
            )
            return TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED, "profile-inactive")
        }
        return deliverNow(app, entry)
    }

    suspend fun deliverNow(context: Context, entry: PendingTrackerMark): TrackerRemoveResult {
        val app = context.applicationContext
        val result = send(app, entry)
        val now = System.currentTimeMillis()
        when (result.outcome) {
            TrackerRemoveOutcome.LANDED -> {
                PendingTrackerMarksStore.removeEntry(app, entry)
                Log.i(TAG, "landed: ${entry.leg} mark for ${entry.parentId}")
            }
            TrackerRemoveOutcome.FAILED -> {
                PendingTrackerMarksStore.markAttempt(
                    app,
                    entry,
                    now,
                    result.detail ?: "mark failed",
                    result.detail
                )
                Log.w(TAG, "failed: ${entry.leg} mark for ${entry.parentId} attempts=${entry.attempts + 1}")
            }
            TrackerRemoveOutcome.UNRESOLVED -> {
                PendingTrackerMarksStore.recordOutcome(app, entry, result.outcome, result.detail)
                Log.i(TAG, "unresolved (held): ${entry.leg} mark for ${entry.parentId}")
            }
            TrackerRemoveOutcome.NOT_CONFIGURED,
            TrackerRemoveOutcome.REFUSED -> {
                PendingTrackerMarksStore.holdUntil(
                    app,
                    entry,
                    now + UNCONFIGURED_RETRY_MS,
                    result.outcome,
                    result.detail
                )
                Log.i(TAG, "${result.outcome.label} (held 1h): ${entry.leg} mark for ${entry.parentId}")
            }
        }
        return result
    }

    private suspend fun send(app: Context, entry: PendingTrackerMark): TrackerRemoveResult {
        val leg = entry.legOrNull
            ?: return TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED, "unknown leg")
        val title = entry.title?.takeIf { it.isNotBlank() }
        val isMovie = entry.mediaType.equals("movie", ignoreCase = true)
        val imdbId = entry.altIds.firstOrNull { it.startsWith("tt") } ?: entry.parentId
        val tmdbId = entry.tmdbId ?: entry.parentId.removePrefix("tmdb:").toIntOrNull()
            ?.takeIf { entry.parentId.startsWith("tmdb:") }
        val tmdb = tmdbId ?: entry.altIds.firstNotNullOfOrNull { id ->
            id.removePrefix("tmdb:").toIntOrNull()?.takeIf { id.startsWith("tmdb:") }
        }

        return when (leg) {
            TrackerMarkLeg.SIMKL -> {
                val repo = SimklRepository.getInstance(app)
                if (!repo.isConfigured() || !repo.hasToken()) {
                    TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
                } else {
                    runCatching {
                        val ok = if (isMovie) {
                            repo.pushWatchedMovie(imdbId = imdbId, title = title, tmdbId = tmdb)
                        } else {
                            repo.pushWatchedShow(showImdbId = imdbId, title = title, tmdbId = tmdb)
                        }
                        if (ok) TrackerRemoveResult(TrackerRemoveOutcome.LANDED)
                        else TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "push answered false")
                    }.getOrElse { e ->
                        Log.e(TAG, "simkl mark threw", e)
                        TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw")
                    }
                }
            }

            TrackerMarkLeg.MDBLIST -> {
                if (!MdbListClient.isConfigured(app)) {
                    TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
                } else {
                    runCatching {
                        val ok = if (isMovie) {
                            MdbListClient.pushWatched(
                                context = app,
                                mediaType = "movie",
                                imdbId = imdbId.takeIf { it.startsWith("tt") },
                                tmdbId = tmdb,
                                queueWhenRetryable = false
                            )
                        } else {
                            MdbListClient.pushWatchedShow(
                                context = app,
                                imdbId = imdbId.takeIf { it.startsWith("tt") },
                                tmdbId = tmdb,
                                queueWhenRetryable = false
                            )
                        }
                        if (ok) TrackerRemoveResult(TrackerRemoveOutcome.LANDED)
                        else TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "push answered false")
                    }.getOrElse { e ->
                        Log.e(TAG, "mdblist mark threw", e)
                        TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw")
                    }
                }
            }

            TrackerMarkLeg.TRAKT -> {
                val repo = TraktRepository.getInstance(app)
                if (!repo.isConfigured() || !repo.hasToken()) {
                    TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
                } else {
                    runCatching {
                        val ok = if (isMovie) {
                            repo.pushWatchedMovie(
                                parentId = imdbId,
                                tmdbId = tmdb,
                                queueWhenRetryable = false
                            )
                        } else {
                            repo.pushWatchedShow(
                                showId = imdbId,
                                tmdbId = tmdb,
                                queueWhenRetryable = false
                            )
                        }
                        if (ok) TrackerRemoveResult(TrackerRemoveOutcome.LANDED)
                        else TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "push answered false")
                    }.getOrElse { e ->
                        Log.e(TAG, "trakt mark threw", e)
                        TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw")
                    }
                }
            }

            TrackerMarkLeg.BINGECAT -> {
                val repo = BingeCatRepository.getInstance(app)
                if (!repo.isConfigured() || !repo.hasToken() || repo.mappedProfileId() == null) {
                    TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
                } else {
                    runCatching {
                        val ok = if (isMovie) {
                            repo.pushWatchedMovie(imdbId = imdbId, title = title, tmdbId = tmdb)
                        } else {
                            repo.pushWatchedShow(showImdbId = imdbId, title = title, tmdbId = tmdb)
                        }
                        if (ok) TrackerRemoveResult(TrackerRemoveOutcome.LANDED)
                        else TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "push answered false")
                    }.getOrElse { e ->
                        Log.e(TAG, "bingecat mark threw", e)
                        TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw")
                    }
                }
            }

            TrackerMarkLeg.ANILIST -> animeLeg(app, entry, leg, title)
            TrackerMarkLeg.KITSU -> animeLeg(app, entry, leg, title)
            TrackerMarkLeg.MAL -> animeLeg(app, entry, leg, title)
        }
    }

    private suspend fun animeLeg(
        app: Context,
        entry: PendingTrackerMark,
        leg: TrackerMarkLeg,
        title: String?
    ): TrackerRemoveResult {
        val connected = when (leg) {
            TrackerMarkLeg.ANILIST -> AniListWrites.connected(app)
            TrackerMarkLeg.KITSU -> KitsuWrites.connected(app)
            TrackerMarkLeg.MAL -> MalWrites.connected(app)
            else -> false
        }
        if (!connected) return TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
        if (title.isNullOrBlank()) {
            return TrackerRemoveResult(TrackerRemoveOutcome.UNRESOLVED, "no title")
        }
        val ok = runCatching {
            AnimeProgressFanout.recordWholeTitleLeg(
                context = app,
                leg = leg.name,
                showTitle = title,
                season = entry.season.coerceAtLeast(1),
                totalEpisodes = entry.totalEpisodes,
                sessionProfileId = entry.profileId.takeIf { it.isNotBlank() }
            )
        }.getOrElse { e ->
            Log.e(TAG, "${leg.name} mark threw", e)
            false
        }
        return if (ok) {
            TrackerRemoveResult(TrackerRemoveOutcome.LANDED, "queued")
        } else {
            TrackerRemoveResult(TrackerRemoveOutcome.UNRESOLVED, "unresolved identity")
        }
    }
}
