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
 * Three answers are told apart, because they mean different things:
 *  - **landed** - the entry goes, and when that show has no parked removes
 *    left its explicit-unmark stamp expires;
 *  - **failed** - one attempt spent, retried on the queue's backoff;
 *  - **unresolved** (BingeCat's selector) or **not configured** (an
 *    unconfigured or unmapped leg) - nothing was attempted, so nothing is
 *    spent; the entry is held and delivered after a later connect.
 *
 * Every outcome class is logged, and the queue is visible in COPY DIAGNOSTICS
 * through [PendingTrackerRemovesStore.statusLines].
 *
 * Triggers: app start, every enqueue ([requestDrain]), and the BingeCat walk.
 */
object PendingTrackerRemovesDrain {

    private const val TAG = "TRACKER_REMOVE_DRAIN"

    /** How long a leg that is not configured is left alone between looks. */
    private const val UNCONFIGURED_RETRY_MS = 60L * 60_000L

    private val drainMutex = Mutex()

    /** Ask for a drain because a write was parked or a leg may be open again. */
    fun requestDrain(context: Context) {
        val app = context.applicationContext
        if (PendingTrackerRemovesStore.depth(app) == 0) return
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

            val now = System.currentTimeMillis()
            val label = "${entry.leg} ${if (entry.isReadd) "readd" else "remove"} " +
                "for ${entry.title ?: entry.showId} s=${entry.season} eps=${entry.episodes.size} " +
                "whole=${entry.isWholeTitle}"
            if (PendingTrackerRemoveRules.isSpent(entry)) {
                Log.w(TAG, "giving up on $label after ${entry.attempts} attempts (${entry.lastError ?: "no detail"})")
                PendingTrackerRemovesStore.removeEntry(app, entry)
                continue
            }
            if (!PendingTrackerRemoveRules.isDue(entry, now)) continue

            when (send(app, entry)) {
                SendOutcome.LANDED -> {
                    PendingTrackerRemovesStore.removeEntry(app, entry)
                    Log.i(TAG, "landed: $label")
                    clearStampIfSettled(app, entry)
                }

                SendOutcome.FAILED -> {
                    PendingTrackerRemovesStore.markAttempt(app, entry, now, "leg answered false")
                    Log.w(TAG, "failed: $label attempts=${entry.attempts + 1}")
                }

                SendOutcome.UNRESOLVED -> {
                    PendingTrackerRemovesStore.markUnresolved(app, entry, now)
                    Log.i(TAG, "unresolved (held): $label")
                }

                SendOutcome.NOT_CONFIGURED -> {
                    PendingTrackerRemovesStore.holdUntil(app, entry, now + UNCONFIGURED_RETRY_MS)
                    Log.i(TAG, "not configured (held 1h): $label")
                }
            }
        }
    }

    /**
     * Stamp expiry: once no leg still owes a remove for this show, the
     * explicit-unmark stamp has served its purpose and tracker tallies are
     * trusted again. Re-adds do not count - they are not removes.
     */
    private fun clearStampIfSettled(app: Context, entry: PendingTrackerRemove) {
        if (entry.isReadd) return
        val stillOwed = PendingTrackerRemovesStore.entries(app).any { other ->
            !other.isReadd && other.allShowIds.any { id -> id in entry.allShowIds }
        }
        if (stillOwed) return
        WatchedStatusRepository.clearExplicitUnmarkStamps(
            context = app,
            forms = entry.allShowIds,
            type = entry.mediaType.ifBlank { if (entry.season <= 0) "series" else "series" }
        )
    }

    /** What one leg's write answered. */
    private enum class SendOutcome { LANDED, FAILED, UNRESOLVED, NOT_CONFIGURED }

    private suspend fun send(app: Context, entry: PendingTrackerRemove): SendOutcome {
        val imdbId = entry.showId.takeIf { it.startsWith("tt") }
            ?: entry.altIds.firstOrNull { it.startsWith("tt") }
        val isMovie = entry.mediaType.equals("movie", ignoreCase = true)
        val title = entry.title?.takeIf { it.isNotBlank() }
        return when (entry.legOrNull) {
            TrackerRemoveLeg.SIMKL -> {
                val repo = SimklRepository.getInstance(app)
                if (!repo.isConfigured() || !repo.hasToken()) {
                    SendOutcome.NOT_CONFIGURED
                } else {
                    val landed = runCatching {
                        when {
                            entry.isReadd -> repo.pushWatchedSeason(
                                showImdbId = imdbId ?: entry.showId,
                                season = entry.season,
                                episodes = entry.episodes,
                                title = title,
                                tmdbId = entry.tmdbId
                            )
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
                    }.getOrElse { e ->
                        Log.e(TAG, "simkl write threw", e)
                        false
                    }
                    if (landed) SendOutcome.LANDED else SendOutcome.FAILED
                }
            }

            TrackerRemoveLeg.MDBLIST -> {
                if (!MdbListClient.isConfigured(app)) {
                    SendOutcome.NOT_CONFIGURED
                } else {
                    val landed = runCatching {
                        when {
                            entry.isReadd -> MdbListClient.pushWatchedEpisodes(
                                context = app,
                                imdbId = imdbId,
                                tmdbId = entry.tmdbId,
                                season = entry.season,
                                episodes = entry.episodes
                            )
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
                    }.getOrElse { e ->
                        Log.e(TAG, "mdblist write threw", e)
                        false
                    }
                    if (landed) SendOutcome.LANDED else SendOutcome.FAILED
                }
            }

            TrackerRemoveLeg.TRAKT -> {
                val repo = TraktRepository.getInstance(app)
                if (!repo.isConfigured() || !repo.hasToken()) {
                    SendOutcome.NOT_CONFIGURED
                } else {
                    runCatching {
                        when {
                            entry.isReadd -> {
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
                                all
                            }
                            entry.isWholeTitle && isMovie -> repo.removeWatchedMovie(
                                parentId = entry.showId,
                                tmdbId = entry.tmdbId
                            )
                            entry.isWholeTitle -> repo.removeWatchedShow(
                                showId = entry.showId,
                                tmdbId = entry.tmdbId
                            )
                            entry.episodes.isEmpty() -> false
                            else -> {
                                var all = true
                                entry.episodes.forEach { episode ->
                                    val ok = repo.removeWatchedEpisode(
                                        showId = imdbId ?: entry.showId,
                                        season = entry.season,
                                        episode = episode,
                                        tmdbId = entry.tmdbId
                                    )
                                    if (!ok) all = false
                                }
                                all
                            }
                        }
                    }.fold(
                        onSuccess = { if (it) SendOutcome.LANDED else SendOutcome.FAILED },
                        onFailure = { e ->
                            Log.e(TAG, "trakt write threw", e)
                            SendOutcome.FAILED
                        }
                    )
                }
            }

            TrackerRemoveLeg.BINGECAT -> {
                val repo = BingeCatRepository.getInstance(app)
                if (!repo.isConfigured() || !repo.hasToken() || repo.mappedProfileId() == null) {
                    SendOutcome.NOT_CONFIGURED
                } else {
                    runCatching {
                        when {
                            entry.isReadd -> repo.pushWatchedEpisodes(
                                showImdbId = imdbId ?: entry.showId,
                                season = entry.season,
                                episodes = entry.episodes,
                                title = title,
                                tmdbId = entry.tmdbId
                            )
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
                    }.fold(
                        onSuccess = { if (it) SendOutcome.LANDED else SendOutcome.UNRESOLVED },
                        onFailure = { e ->
                            Log.e(TAG, "bingecat write threw", e)
                            SendOutcome.UNRESOLVED
                        }
                    )
                }
            }

            null -> SendOutcome.FAILED
        }
    }
}
