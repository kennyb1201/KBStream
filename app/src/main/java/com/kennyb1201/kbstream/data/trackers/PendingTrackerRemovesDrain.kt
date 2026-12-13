package com.kennyb1201.kbstream.data.trackers

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.BackgroundWork
import com.kennyb1201.kbstream.data.bingecat.BingeCatRepository
import com.kennyb1201.kbstream.data.mdblist.MdbListClient
import com.kennyb1201.kbstream.data.simkl.SimklRepository
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.trakt.TraktRepository
import kotlinx.coroutines.sync.Mutex

/**
 * Delivers the tracker removes a parked queue still owes.
 *
 * Layer 2 of the CW unmark spec, closed: the store ([PendingTrackerRemovesStore])
 * is what survives a session, and this is what empties it. Each leg's own remove
 * is called - the same function the live path calls - and the entry is dropped
 * only when that leg answers true.
 *
 * Three answers are told apart, because they mean different things:
 *  - **landed** - the entry goes;
 *  - **failed** - one attempt spent, retried on the queue's backoff;
 *  - **unresolved** (BingeCat's selector, or a leg that is not configured at
 *    all) - nothing was attempted, so nothing is spent; the entry waits on the
 *    slow schedule instead. That is the case the 0.9.888 paste shows
 *    (`last_write deleted=0 unresolved=1`), and it used to leave no record.
 *
 * Triggers: app start, and every enqueue (see [requestDrain]). Re-entrant-safe
 * with one drain at a time.
 */
object PendingTrackerRemovesDrain {

    private const val TAG = "TRACKER_REMOVE_DRAIN"

    /** How long a leg that is not configured is left alone between looks. */
    private const val UNCONFIGURED_RETRY_MS = 60L * 60_000L

    private val drainMutex = Mutex()

    /** Ask for a drain because a remove was parked or a leg may be open again. */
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
            if (PendingTrackerRemoveRules.isSpent(entry)) {
                Log.w(
                    TAG,
                    "giving up on ${entry.leg} for ${entry.title ?: entry.showId} after " +
                        "${entry.attempts} attempts (${entry.lastError ?: "no detail"})"
                )
                PendingTrackerRemovesStore.removeEntry(app, entry)
                continue
            }
            if (!PendingTrackerRemoveRules.isDue(entry, now)) continue

            when (send(app, entry)) {
                SendOutcome.LANDED -> {
                    PendingTrackerRemovesStore.removeEntry(app, entry)
                    Log.i(
                        TAG,
                        "${entry.leg} remove landed for ${entry.title ?: entry.showId} " +
                            "s=${entry.season} eps=${entry.episodes.size}"
                    )
                }

                SendOutcome.FAILED -> PendingTrackerRemovesStore.markAttempt(
                    app,
                    entry,
                    now,
                    "leg answered false"
                )

                SendOutcome.UNRESOLVED -> PendingTrackerRemovesStore.markUnresolved(
                    app,
                    entry,
                    now
                )

                SendOutcome.NOT_CONFIGURED -> PendingTrackerRemovesStore.holdUntil(
                    app,
                    entry,
                    now + UNCONFIGURED_RETRY_MS
                )
            }
        }
    }

    /** What one leg's remove answered. */
    private enum class SendOutcome { LANDED, FAILED, UNRESOLVED, NOT_CONFIGURED }

    private suspend fun send(app: Context, entry: PendingTrackerRemove): SendOutcome =
        when (entry.legOrNull) {
            TrackerRemoveLeg.SIMKL -> {
                val repo = SimklRepository.getInstance(app)
                if (!repo.isConfigured() || !repo.hasToken()) {
                    SendOutcome.NOT_CONFIGURED
                } else {
                    val landed = runCatching {
                        repo.removeWatchedSeason(
                            showImdbId = entry.showId,
                            season = entry.season,
                            episodes = entry.episodes,
                            title = entry.title,
                            tmdbId = entry.tmdbId
                        )
                    }.getOrElse { e ->
                        Log.e(TAG, "simkl remove threw", e)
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
                        MdbListClient.removeWatchedEpisodes(
                            context = app,
                            imdbId = entry.showId.takeIf { it.startsWith("tt") },
                            tmdbId = entry.tmdbId,
                            season = entry.season,
                            episodes = entry.episodes
                        )
                    }.getOrElse { e ->
                        Log.e(TAG, "mdblist remove threw", e)
                        false
                    }
                    // An unmark that cannot name an id is the unresolved case,
                    // not a failed request: MDBList never saw it.
                    if (landed) SendOutcome.LANDED else SendOutcome.FAILED
                }
            }

            TrackerRemoveLeg.TRAKT -> {
                val repo = TraktRepository.getInstance(app)
                if (!repo.isConfigured() || !repo.hasToken()) {
                    SendOutcome.NOT_CONFIGURED
                } else {
                    var anyLanded = false
                    var anyFailed = false
                    entry.episodes.forEach { episode ->
                        val landed = runCatching {
                            repo.removeWatchedEpisode(
                                showId = entry.showId,
                                season = entry.season,
                                episode = episode,
                                tmdbId = entry.tmdbId
                            )
                        }.getOrElse { e ->
                            Log.e(TAG, "trakt remove threw", e)
                            false
                        }
                        if (landed) anyLanded = true else anyFailed = true
                    }
                    when {
                        anyFailed -> SendOutcome.FAILED
                        anyLanded || entry.episodes.isEmpty() -> SendOutcome.LANDED
                        else -> SendOutcome.NOT_CONFIGURED
                    }
                }
            }

            TrackerRemoveLeg.BINGECAT -> {
                val repo = BingeCatRepository.getInstance(app)
                val landed = runCatching {
                    repo.removeWatchedEpisodes(
                        showImdbId = entry.showId,
                        season = entry.season,
                        episodes = entry.episodes,
                        tmdbId = entry.tmdbId
                    )
                }.getOrElse { e ->
                    Log.e(TAG, "bingecat remove threw", e)
                    false
                }
                if (landed) {
                    SendOutcome.LANDED
                } else {
                    // BingeCat's own write contract says a selector it cannot
                    // map is a park, not a refusal - the 0.9.888 paste reads
                    // `deleted=0 unresolved=1`. It is asked again later without
                    // spending the attempts a real failure spends.
                    SendOutcome.UNRESOLVED
                }
            }

            null -> SendOutcome.FAILED
        }
}
