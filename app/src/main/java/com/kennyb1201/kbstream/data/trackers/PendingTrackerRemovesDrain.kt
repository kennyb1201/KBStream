package com.kennyb1201.kbstream.data.trackers

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.BackgroundWork
import com.kennyb1201.kbstream.data.bingecat.BingeCatRepository
import com.kennyb1201.kbstream.data.mdblist.MdbListClient
import com.kennyb1201.kbstream.data.simkl.SimklRepository
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.trakt.TraktRepository
import com.kennyb1201.kbstream.data.watched.WatchedStatusRepository
import kotlinx.coroutines.sync.Mutex

/**
 * Delivers the tracker writes a parked queue still owes: episode removes,
 * whole-title removes, and the re-add half of a whole-show rewrite.
 *
 * The shared [TrackerRemoveOutcome] tells the truth about every answer:
 *  - **landed** - the entry goes, and when that show has no parked removes
 *    left for the same profile its explicit-unmark stamp expires;
 *  - **unresolved** - the leg answered but could not resolve/delete every
 *    selector; the entry stays on the slow schedule and spends no attempt;
 *  - **refused** / **not configured** - held without dropping until a reconnect;
 *  - **failed** - one attempt spent, retried on the queue's backoff.
 *
 * Every outcome class is logged, and the queue is visible in COPY DIAGNOSTICS
 * through [PendingTrackerRemovesStore.statusLines].
 *
 * Triggers: app start, every enqueue ([requestDrain]), and the BingeCat walk.
 */
object PendingTrackerRemovesDrain {

    private const val TAG = "TRACKER_REMOVE_DRAIN"

    /** How long a leg that is not configured or refused is left alone between looks. */
    private const val UNCONFIGURED_RETRY_MS = 60L * 60_000L

    private val drainMutex = Mutex()

    /** Ask for a drain because a write was parked or a leg may be open again. */
    fun requestDrain(context: Context) {
        val app = context.applicationContext
        if (PendingTrackerRemovesStore.depth(app) == 0) return
        // A fresh door (app start, write trigger, BingeCat walk/reconnect) is
        // allowed to retry an entry held for not-configured/refused right away;
        // failed backoffs and other profiles keep their holds.
        PendingTrackerRemovesStore.clearTransientHolds(
            app,
            ProfileManager.activeProfile.value?.id.orEmpty()
        )
        BackgroundWork.launch { drain(app) }
    }

    /** One pass, oldest first. */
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
        val entries = PendingTrackerRemovesStore.entries(app)
        if (entries.isEmpty()) return
        val profileAtStart = ProfileManager.activeProfile.value?.id.orEmpty()

        for (entry in entries) {
            if (ProfileManager.activeProfile.value?.id.orEmpty() != profileAtStart) return
            // A remove parked under another profile belongs to that profile:
            // leave it parked, unattempted and with its attempts unspent.
            if (entry.profileId != profileAtStart) continue

            val now = System.currentTimeMillis()
            val label = "${entry.leg} ${if (entry.isReadd) "readd" else "remove"} " +
                "for ${entry.title ?: entry.showId} s=${entry.season} eps=${entry.episodes.size} " +
                "whole=${entry.isWholeTitle}"
            if (PendingTrackerRemoveRules.isSpent(entry)) {
                Log.w(TAG, "giving up on $label after ${entry.attempts} attempts (${entry.lastError ?: "no detail"})")
                PendingTrackerRemovesStore.giveUp(app, entry, now, entry.lastDetail)
                continue
            }
            val transientHold = entry.holdUntil > now && (
                entry.lastOutcome == TrackerRemoveOutcome.NOT_CONFIGURED.label ||
                    entry.lastOutcome == TrackerRemoveOutcome.REFUSED.label
                )
            // A not-configured/refused hold yields to a fresh drain: a reconnect
            // with scope must be able to land the remove without waiting an hour.
            // Failed backoffs and unresolved slow retries still wait.
            if (!transientHold && !PendingTrackerRemoveRules.isDue(entry, now)) continue

            val result = send(app, entry)
            when (result.outcome) {
                TrackerRemoveOutcome.LANDED -> {
                    PendingTrackerRemovesStore.removeEntry(app, entry)
                    Log.i(TAG, "landed: $label ${result.detail.orEmpty()}".trim())
                    clearStampIfSettled(app, entry)
                }

                TrackerRemoveOutcome.FAILED -> {
                    PendingTrackerRemovesStore.markAttempt(
                        app,
                        entry,
                        now,
                        result.detail ?: "leg answered failed",
                        result.detail
                    )
                    Log.w(TAG, "failed: $label attempts=${entry.attempts + 1}")
                }

                TrackerRemoveOutcome.UNRESOLVED -> {
                    PendingTrackerRemovesStore.markUnresolved(app, entry, now, result.detail)
                    Log.i(TAG, "unresolved (held): $label ${result.detail.orEmpty()}".trim())
                }

                TrackerRemoveOutcome.NOT_CONFIGURED -> {
                    PendingTrackerRemovesStore.holdUntil(
                        app,
                        entry,
                        now + UNCONFIGURED_RETRY_MS,
                        TrackerRemoveOutcome.NOT_CONFIGURED,
                        result.detail
                    )
                    Log.i(TAG, "not configured (held 1h): $label")
                }

                TrackerRemoveOutcome.REFUSED -> {
                    PendingTrackerRemovesStore.holdUntil(
                        app,
                        entry,
                        now + UNCONFIGURED_RETRY_MS,
                        TrackerRemoveOutcome.REFUSED,
                        result.detail
                    )
                    Log.i(TAG, "refused (held 1h): $label")
                }
            }
        }
    }

    /**
     * Stamp expiry: once no leg still owes a remove for this show in this
     * profile, the explicit-unmark stamp has served its purpose and tracker
     * tallies are trusted again. Another profile's owed remove neither blocks
     * nor clears this profile's stamp. Re-adds do not count - they are not
     * removes.
     */
    private fun clearStampIfSettled(app: Context, entry: PendingTrackerRemove) {
        if (entry.isReadd) return
        val stillOwed = PendingTrackerRemovesStore.entries(app).any { other ->
            !other.isReadd &&
                other.profileId == entry.profileId &&
                other.allShowIds.any { id -> id in entry.allShowIds }
        }
        if (stillOwed) return
        WatchedStatusRepository.clearExplicitUnmarkStamps(
            context = app,
            forms = entry.allShowIds,
            type = entry.mediaType.ifBlank { if (entry.season <= 0) "series" else "series" }
        )
    }

    private suspend fun send(app: Context, entry: PendingTrackerRemove): TrackerRemoveResult {
        val imdbId = entry.showId.takeIf { it.startsWith("tt") }
            ?: entry.altIds.firstOrNull { it.startsWith("tt") }
        val isMovie = entry.mediaType.equals("movie", ignoreCase = true)
        val title = entry.title?.takeIf { it.isNotBlank() }
        return when (entry.legOrNull) {
            TrackerRemoveLeg.SIMKL -> {
                val repo = SimklRepository.getInstance(app)
                if (!repo.isConfigured() || !repo.hasToken()) {
                    TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
                } else {
                    runCatching {
                        if (entry.isReadd) {
                            val ok = repo.pushWatchedSeason(
                                showImdbId = imdbId ?: entry.showId,
                                season = entry.season,
                                episodes = entry.episodes,
                                title = title,
                                tmdbId = entry.tmdbId
                            )
                            if (ok) {
                                TrackerRemoveResult(TrackerRemoveOutcome.LANDED)
                            } else {
                                TrackerRemoveResult(TrackerRemoveOutcome.FAILED)
                            }
                        } else {
                            when {
                                entry.isWholeTitle && isMovie -> repo.removeWatchedMovie(
                                    imdbId = entry.showId,
                                    title = title,
                                    tmdbId = entry.tmdbId
                                )
                                entry.isWholeTitle -> repo.removeWatchedShow(
                                    showImdbId = entry.showId,
                                    title = title,
                                    tmdbId = entry.tmdbId
                                )
                                else -> repo.removeWatchedSeason(
                                    showImdbId = imdbId ?: entry.showId,
                                    season = entry.season,
                                    episodes = entry.episodes,
                                    title = title,
                                    tmdbId = entry.tmdbId
                                )
                            }
                        }
                    }.getOrElse { e ->
                        Log.e(TAG, "simkl write threw", e)
                        TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw")
                    }
                }
            }

            TrackerRemoveLeg.MDBLIST -> {
                if (!MdbListClient.isConfigured(app)) {
                    TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
                } else {
                    runCatching {
                        if (entry.isReadd) {
                            val ok = MdbListClient.pushWatchedEpisodes(
                                context = app,
                                imdbId = imdbId,
                                tmdbId = entry.tmdbId,
                                season = entry.season,
                                episodes = entry.episodes
                            )
                            if (ok) {
                                TrackerRemoveResult(TrackerRemoveOutcome.LANDED)
                            } else {
                                TrackerRemoveResult(TrackerRemoveOutcome.FAILED)
                            }
                        } else {
                            when {
                                entry.isWholeTitle && isMovie -> MdbListClient.removeWatched(
                                    context = app,
                                    mediaType = "movie",
                                    imdbId = imdbId,
                                    tmdbId = entry.tmdbId
                                )
                                entry.isWholeTitle -> MdbListClient.removeWatchedShow(
                                    context = app,
                                    imdbId = imdbId,
                                    tmdbId = entry.tmdbId
                                )
                                else -> MdbListClient.removeWatchedEpisodes(
                                    context = app,
                                    imdbId = imdbId,
                                    tmdbId = entry.tmdbId,
                                    season = entry.season,
                                    episodes = entry.episodes
                                )
                            }
                        }
                    }.getOrElse { e ->
                        Log.e(TAG, "mdblist write threw", e)
                        TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw")
                    }
                }
            }

            TrackerRemoveLeg.TRAKT -> {
                val repo = TraktRepository.getInstance(app)
                if (!repo.isConfigured() || !repo.hasToken()) {
                    TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
                } else {
                    runCatching {
                        if (entry.isReadd) {
                            var all = entry.episodes.isNotEmpty()
                            entry.episodes.forEach { episode ->
                                val ok = repo.pushWatchedEpisode(
                                    showId = imdbId ?: entry.showId,
                                    season = entry.season,
                                    episode = episode,
                                    tmdbId = entry.tmdbId
                                )
                                if (!ok) all = false
                            }
                            if (all) {
                                TrackerRemoveResult(TrackerRemoveOutcome.LANDED)
                            } else {
                                TrackerRemoveResult(TrackerRemoveOutcome.FAILED)
                            }
                        } else {
                            when {
                                entry.isWholeTitle && isMovie -> repo.removeWatchedMovie(
                                    parentId = entry.showId,
                                    tmdbId = entry.tmdbId
                                )
                                entry.isWholeTitle -> repo.removeWatchedShow(
                                    showId = entry.showId,
                                    tmdbId = entry.tmdbId
                                )
                                entry.episodes.isEmpty() -> TrackerRemoveResult(
                                    TrackerRemoveOutcome.FAILED,
                                    "no episodes"
                                )
                                else -> {
                                    var worst: TrackerRemoveResult? = null
                                    entry.episodes.forEach { episode ->
                                        val result = repo.removeWatchedEpisode(
                                            showId = imdbId ?: entry.showId,
                                            season = entry.season,
                                            episode = episode,
                                            tmdbId = entry.tmdbId
                                        )
                                        if (!result.isLanded && worst == null) worst = result
                                    }
                                    worst ?: TrackerRemoveResult(TrackerRemoveOutcome.LANDED)
                                }
                            }
                        }
                    }.getOrElse { e ->
                        Log.e(TAG, "trakt write threw", e)
                        TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw")
                    }
                }
            }

            TrackerRemoveLeg.BINGECAT -> {
                val repo = BingeCatRepository.getInstance(app)
                if (!repo.isConfigured() || !repo.hasToken() || repo.mappedProfileId() == null) {
                    TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
                } else {
                    runCatching {
                        if (entry.isReadd) {
                            val ok = repo.pushWatchedEpisodes(
                                showImdbId = imdbId ?: entry.showId,
                                season = entry.season,
                                episodes = entry.episodes,
                                title = title,
                                tmdbId = entry.tmdbId
                            )
                            if (ok) {
                                TrackerRemoveResult(TrackerRemoveOutcome.LANDED)
                            } else {
                                TrackerRemoveResult(TrackerRemoveOutcome.FAILED)
                            }
                        } else {
                            when {
                                entry.isWholeTitle && isMovie -> repo.removeWatchedMovie(
                                    imdbId = entry.showId,
                                    tmdbId = entry.tmdbId
                                )
                                entry.isWholeTitle -> repo.removeWatchedShow(
                                    showImdbId = entry.showId,
                                    tmdbId = entry.tmdbId
                                )
                                else -> repo.removeWatchedEpisodes(
                                    showImdbId = imdbId ?: entry.showId,
                                    season = entry.season,
                                    episodes = entry.episodes,
                                    tmdbId = entry.tmdbId
                                )
                            }
                        }
                    }.getOrElse { e ->
                        Log.e(TAG, "bingecat write threw", e)
                        TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw")
                    }
                }
            }

            null -> TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "unknown leg")
        }
    }
}
