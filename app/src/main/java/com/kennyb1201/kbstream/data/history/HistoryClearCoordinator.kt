package com.kennyb1201.kbstream.data.history

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.bingecat.BingeCatRepository
import com.kennyb1201.kbstream.data.mdblist.MdbListClient
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.simkl.SimklRepository
import com.kennyb1201.kbstream.data.simkl.SimklStatusSuppression
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.data.trackers.PendingTrackerRemovesDrain
import com.kennyb1201.kbstream.data.trackers.TrackerRemoveOutcome
import com.kennyb1201.kbstream.data.tv.TvLauncherPublisher
import com.kennyb1201.kbstream.data.watched.ContinueWatchingRefreshBus
import com.kennyb1201.kbstream.data.watched.WatchedStatusRepository
import com.kennyb1201.kbstream.data.widget.CwWidgetPublisher
import com.kennyb1201.kbstream.ui.home.CwCardSnapshotStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Batch D coordinator for the one scoped clear door.
 *
 * Order is fixed:
 * 1. capture the active profile,
 * 2. enumerate + tombstone the cloud rows (failure ABORTS before any local
 *    delete, D4),
 * 3. delete exactly the scope's local rows/markers/overrides (D1/D2),
 * 4. invalidate caches and republish every off-app surface (D2/D5).
 *
 * Failure paints failure, never success (D3); a partial local failure reports
 * the cleared vs retained sets instead of throwing them away. Copy for the
 * scopes and tracker disclosure is carried as Batch G debt.
 */
class HistoryClearCoordinator(context: Context) {

    private val appContext = context.applicationContext
    private val tag = "HISTORY_CLEAR"

    suspend fun clear(
        scope: HistoryClearScope,
        profileId: String? = ProfileStorage.activeProfileId(appContext)
    ): HistoryClearResult = runClear(scope, profileId).also { result ->
        com.kennyb1201.kbstream.data.reporting.CwHistoryDiagnostics.recordClear(
            scope = result.scope.name,
            status = result.status.name,
            rows = result.clearedRows,
            markers = result.clearedMarkers,
            failures = result.retained.size
        )
    }

    private suspend fun runClear(
        scope: HistoryClearScope,
        profileId: String?
    ): HistoryClearResult = withContext(Dispatchers.IO) {
        val pid = profileId?.trim()?.takeIf { it.isNotBlank() }
            ?: return@withContext HistoryClearResult(
                scope = scope,
                status = HistoryClearStatus.FAILED,
                retained = HistoryClearRules.retainedSets(scope),
                message = "no active profile"
            )

        val cloudOk = runCatching {
            SupabaseSync.clearWatchStateForProfile(
                pid = pid,
                clearResume = scope.clearsResume,
                clearCompleted = scope.clearsCompleted,
                clearMarkers = scope.clearsMarkers
            )
        }.getOrElse { false }
        if (!cloudOk) {
            return@withContext HistoryClearResult(
                scope = scope,
                status = HistoryClearStatus.FAILED,
                retained = HistoryClearRules.retainedSets(scope),
                message = "cloud enumeration failed; nothing cleared"
            )
        }

        if (!stillActive(pid)) {
            return@withContext HistoryClearResult(
                scope = scope,
                status = HistoryClearStatus.FAILED,
                retained = HistoryClearRules.retainedSets(scope),
                message = "profile changed; nothing cleared"
            )
        }

        // D2/D6: collect the titles before deleting local rows; +trackers needs
        // them for the per-leg removes after the local wipe.
        val trackerTitles = if (scope.clearsTrackers) {
            runCatching { collectTrackedTitles(pid) }
                .onFailure { Log.w(tag, "tracker title collection failed: ${it.javaClass.simpleName}") }
                .getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val failures = LinkedHashSet<String>()
        var rows = 0
        var markers = 0
        var overrides = 0
        val cleaned = LinkedHashSet<String>()

        val db = WatchHistoryDatabase.getInstanceScoped(appContext, pid)
        val historyDao = db.watchHistoryDao()
        val watchedStatusDao = db.watchedStatusDao()

        if (scope.clearsEverything) {
            runCatching {
                val count = historyDao.count()
                historyDao.clearAll()
                count
            }.onSuccess { count ->
                rows += count
                cleaned += "resume"
                cleaned += "completed"
            }.onFailure {
                failures += "resume"
                failures += "completed"
            }
        } else {
            if (scope.clearsResume) {
                runCatching { historyDao.deleteInProgressRows() }
                    .onSuccess { count ->
                        rows += count
                        cleaned += "resume"
                    }
                    .onFailure { failures += "resume" }
            }
            if (scope.clearsCompleted) {
                runCatching { historyDao.deleteCompletedRows() }
                    .onSuccess { count ->
                        rows += count
                        cleaned += "completed"
                    }
                    .onFailure { failures += "completed" }
            }
        }

        if (scope.clearsMarkers) {
            runCatching {
                val count = watchedStatusDao.count()
                watchedStatusDao.clearAll()
                count
            }.onSuccess { count ->
                markers += count
                cleaned += "markers"
            }.onFailure { failures += "markers" }

            val watched = WatchedStatusRepository(appContext)
            runCatching {
                overrides = watched.clearAllManualOverrides()
            }.onFailure { failures += "markers" }
            runCatching { watched.invalidateRemoteWatchSets() }
            WatchedStatusRepository.invalidateAllCaches()
        } else if (scope.clearsResume) {
            // Clearing resume also retracts the partial-eye markers that point
            // at those rows; completed checkmarks stay and manual overrides are
            // untouched (D2).
            runCatching {
                watchedStatusDao.deletePartiallyWatched()
            }.onSuccess { count ->
                markers += count
            }.onFailure { failures += "partial-markers" }
        }

        if (scope.clearsEverything) {
            runCatching {
                val dismissals = Prefs.file(
                    appContext,
                    ProfileStorage.prefsName(pid, "continue_watching_dismissals")
                )
                dismissals.edit().clear().apply()
                SimklStatusSuppression.clearAll(appContext, pid)
                TitleProfileOwnership.removeProfile(appContext, pid)
            }.onSuccess { cleaned += "ownership" }
                .onFailure { failures += "ownership" }
        }

        val trackerOutcomes = ArrayList<String>()
        if (scope.clearsTrackers) {
            if (!stillActive(pid)) {
                failures += "trackers"
            } else if (trackerTitles.isEmpty()) {
                cleaned += "trackers"
            } else {
                val watched = WatchedStatusRepository(appContext)
                var trackerFailed = false
                for (title in trackerTitles) {
                    if (!stillActive(pid)) {
                        trackerFailed = true
                        break
                    }
                    val results = runCatching {
                        watched.clearTrackerMirrorsForTitle(title.first, title.second, pid)
                    }.onFailure {
                        Log.w(tag, "tracker clear failed: ${it.javaClass.simpleName}")
                    }.getOrDefault(emptyList())
                    if (results.isEmpty()) trackerFailed = true
                    results.forEach { result ->
                        trackerOutcomes += "${result.leg.name}:${result.outcome.name.lowercase()}"
                        if (result.outcome != TrackerRemoveOutcome.LANDED) {
                            trackerFailed = true
                        }
                    }
                }
                PendingTrackerRemovesDrain.requestDrain(appContext)
                if (trackerFailed) {
                    failures += "trackers"
                } else {
                    cleaned += "trackers"
                }
            }
        }

        // D2: BingeCat snapshot invalidated on EVERY scope; other local tracker
        // caches are refreshed too. Trackers themselves are untouched unless
        // +trackers was chosen.
        runCatching { BingeCatRepository.getInstance(appContext).invalidateHistorySnapshot() }
        runCatching { MdbListClient.invalidateWatchedSnapshot() }
        runCatching { SimklRepository.clearTransientCaches() }

        // D5: republish every off-app surface immediately.
        runCatching {
            CwCardSnapshotStore.invalidate(appContext, pid)
            CwWidgetPublisher.publish(
                appContext,
                emptyList(),
                emptyMap(),
                force = true,
                profileId = pid
            )
            com.kennyb1201.kbstream.data.tv.TvPreviewChannelPublisher
                .sync(appContext, emptyList())
            TvLauncherPublisher.clear(appContext)
            ContinueWatchingRefreshBus.requestRefresh()
        }.onFailure {
            Log.w(tag, "republish failed: ${it.javaClass.simpleName}")
            failures += "republish"
        }

        val clearedSets = HistoryClearRules.clearedSets(scope)
            .filterNot { it in failures }
        val retainedSets = (HistoryClearRules.retainedSets(scope) + failures).distinct()
        val anySuccess = cleaned.isNotEmpty() || rows > 0 || markers > 0 || overrides > 0
        val status = when {
            failures.isEmpty() -> HistoryClearStatus.CLEARED
            !anySuccess -> HistoryClearStatus.FAILED
            else -> HistoryClearStatus.PARTIAL
        }
        val trackerNote = if (trackerOutcomes.isEmpty()) {
            ""
        } else {
            " trackers=[" + trackerOutcomes.distinct().sorted().joinToString(",") + "]"
        }
        HistoryClearResult(
            scope = scope,
            status = status,
            clearedRows = rows,
            clearedMarkers = markers,
            clearedOverrides = overrides,
            cleared = clearedSets,
            retained = retainedSets,
            trackerOutcomes = trackerOutcomes.distinct().sorted(),
            message = if (status == HistoryClearStatus.CLEARED) {
                "cleared"
            } else {
                "cleared=${clearedSets.joinToString(",").ifEmpty { "none" }} " +
                    "retained=${retainedSets.joinToString(",").ifEmpty { "none" }}$trackerNote"
            }
        )
    }

    /**
     * Titles the +trackers scope must remove from trackers. Reads the pinned
     * profile's history, positive watched markers and manual overrides, paged.
     */
    private suspend fun collectTrackedTitles(pid: String): List<Pair<String, String>> {
        val found = LinkedHashMap<String, Pair<String, String>>()
        fun add(rawId: String?, rawType: String?) {
            val id = rawId?.trim().orEmpty()
            if (id.isBlank() || id.startsWith("mark:")) return
            val type = when (rawType?.trim()?.lowercase()) {
                "movie" -> "movie"
                else -> "series"
            }
            found.putIfAbsent("$type::$id", id to type)
        }

        val db = WatchHistoryDatabase.getInstanceScoped(appContext, pid)
        var offset = 0
        while (true) {
            val page = db.watchHistoryDao().getAllRowsPaged(
                com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE,
                offset
            )
            page.forEach { row -> add(row.parentId, row.type) }
            if (page.size < com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE) break
            offset += com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE
        }

        offset = 0
        while (true) {
            val page = db.watchedStatusDao().getAllPaged(
                com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE,
                offset
            )
            page.filter { it.isWatched || it.isPartiallyWatched }.forEach { row ->
                val keyType = row.key.substringBefore("::", "")
                val keyId = row.key.substringAfter("::", row.key)
                val id = row.imdbId.trim().ifBlank { keyId }
                val type = row.mediaType.trim().ifBlank { keyType }
                add(id, type)
            }
            if (page.size < com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE) break
            offset += com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE
        }

        WatchedStatusRepository(appContext).manualOverrideEntries().forEach { (id, type) ->
            add(id, type)
        }
        return found.values.toList()
    }

    private fun stillActive(profileId: String): Boolean {
        val active = ProfileStorage.activeProfileId(appContext) ?: return false
        return active == profileId
    }
}
