package com.kennyb1201.kbstream.data.history

import android.content.Context
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.data.tv.TvLauncherPublisher
import com.kennyb1201.kbstream.data.watched.ContinueWatchingRefreshBus
import com.kennyb1201.kbstream.data.widget.CwWidgetPublisher
import kotlinx.coroutines.flow.Flow

/**
 * The app-facing watch-history access layer, over the profile-scoped
 * [WatchHistoryDatabase].
 *
 * Every call goes through [WatchHistoryDatabase.withScopedDao] /
 * [WatchHistoryDatabase.observeScopedDao]: the history database is a
 * per-profile FILE whose Room instance is retired when the active profile
 * changes, and an operation caught mid-flight by that retirement fails with
 * Room's "connection pool has been closed" rather than a real error - the
 * history twin of the guide-database race (see data/db/DatabaseSwapRetry.kt).
 * Retrying re-resolves the DAO against the instance the database layer settled
 * on instead of surfacing the swap as a failure.
 *
 * That matters most for [continueWatchingParentsFlow], which Home subscribes to
 * for as long as it is on screen: one unretried failure used to take the whole
 * subscription down and leave Continue Watching dead until Home was rebuilt.
 *
 * The DAO itself is resolved per access (never captured): the scoped Room
 * instance is bound to the ACTIVE profile's file, so a repository built before
 * a switch would otherwise keep reading the closed previous profile's DB.
 */
class WatchHistoryRepository(private val appContext: Context) {

    // 2. Continue Watching parents as a FLOW FACTORY, not a captured StateFlow:
    //    Room flows are bound to the DAO (and thus to the DB file) that created
    //    them. A captured StateFlow kept the Home pipeline subscribed to the
    //    previous profile's DB after a profile switch or first-profile creation
    //    (which closes the scoped instance) - continue watching then went
    //    stale/local-only until a full rebuild. Each call re-resolves the active
    //    profile's DAO, and the caller flatMapLatest's on the profile-change
    //    signal so a switch re-subscribes.
    fun continueWatchingParentsFlow(): Flow<List<WatchHistoryEntity>> =
        WatchHistoryDatabase.observeScopedDao(appContext) { it.observeContinueWatchingParents() }

    fun completedStampFlow(): Flow<CompletedStamp> =
        WatchHistoryDatabase.observeScopedDao(appContext) { it.observeCompletedStamp() }

    /** Batch H2/H3: write to the profile captured at press time, never the incoming one. */
    private suspend fun <T> withProfileDao(
        profileId: String?,
        block: suspend (WatchHistoryDao) -> T
    ): T {
        val pid = profileId?.trim()?.takeIf { it.isNotBlank() }
        if (pid == null || pid == ProfileStorage.activeProfileId(appContext)) {
            return WatchHistoryDatabase.withScopedDao(appContext, block)
        }
        val db = WatchHistoryDatabase.openForProfile(appContext, pid)
        return try {
            block(db.watchHistoryDao())
        } finally {
            runCatching { db.close() }
        }
    }

    suspend fun upsert(entry: WatchHistoryEntity, profileId: String? = null) {
        // The LOCAL write runs first: this used to enqueue the outbox row before
        // the DB write, so a write that then failed (a swap, an unavailable
        // profile DB) left a queued cloud copy of a row that does not exist
        // locally - a ghost resume card on the next pull. With the order
        // reversed, a failed local write enqueues nothing. The outbox is keyed
        // by row id, so a re-enqueue would still be harmless.
        withProfileDao(profileId) { it.upsert(entry) }
        val pid = profileId?.trim()?.takeIf { it.isNotBlank() }
        if (pid != null) SupabaseSync.enqueueHistory(entry, pid) else SupabaseSync.enqueueHistory(entry)
    }

    suspend fun getById(id: String, profileId: String? = null): WatchHistoryEntity? =
        withProfileDao(profileId) { it.getById(id) }

    /**
     * One-shot suspend read of the Continue Watching parent rows. Backs
     * HomeViewModel's instant Continue Watching seed (cold-start fast path)
     * so the rail can render before the enriched pipeline finishes.
     */
    suspend fun getContinueWatchingParentsSnapshot(): List<WatchHistoryEntity> =
        WatchHistoryDatabase.withScopedDao(appContext) {
            it.getContinueWatchingParentsSnapshot()
        }

    /**
     * Conditional resume-row delete (Batch A5): returns 1 when an unfinished
     * resume row was removed, 0 when the row completed in the meantime.
     */
    suspend fun deleteById(id: String): Int =
        WatchHistoryDatabase.withScopedDao(appContext) { it.deleteById(id) }

    /**
     * Removes every in-progress (resume) row for a parent show/movie so it
     * disappears from Continue Watching, while preserving completed-episode
     * history used for watched badges and episode counts.
     *
     * Returns the ids it removed, for the reason [deleteById] does not need to:
     * these are the rows of a card the viewer asked to be rid of, and a cloud
     * copy of one that is deleted only locally is re-inserted by the next sync
     * pull (the remote row is "newer" than a local row that is not there at
     * all). The caller removes the cloud copies with those ids — see
     * [com.kennyb1201.kbstream.data.sync.SupabaseSync.deleteHistoryRows].
     */
    suspend fun deleteResumeRowsForParent(parentId: String): List<String> =
        WatchHistoryDatabase.withScopedDao(appContext) { dao ->
            // One transaction, so a completion landing between the read and the
            // delete cannot be removed and tombstoned (see the DAO method).
            dao.removeResumeRowsForParentReturningIds(parentId)
        }

    /**
     * Batch A5: removes in-progress rows for every id flavor of one title
     * ("tt..." and "tmdb:<n>" twins), returning the ids actually removed.
     */
    suspend fun deleteResumeRowsForParentFlavors(parentId: String): List<String> {
        val flavors = runCatching {
            WatchHistoryDatabase.resolutionCacheDao(appContext).parentIdFlavors(parentId)
        }.getOrDefault(listOf(parentId))
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .ifEmpty { listOf(parentId) }
        return WatchHistoryDatabase.withScopedDao(appContext) { dao ->
            dao.removeResumeRowsForParentsReturningIds(flavors)
        }
    }

    /** Batch B4: snapshot every in-progress row of one title (all id flavors). */
    suspend fun getInProgressRowsForParentFlavors(parentId: String): List<WatchHistoryEntity> {
        val flavors = runCatching {
            WatchHistoryDatabase.resolutionCacheDao(appContext).parentIdFlavors(parentId)
        }.getOrDefault(listOf(parentId))
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .ifEmpty { listOf(parentId) }
        return WatchHistoryDatabase.withScopedDao(appContext) { dao ->
            dao.getInProgressForParents(flavors)
        }
    }

    /** Batch B4: restore resume rows removed by an undoable management press. */
    suspend fun restoreRowsLegacy(rows: List<WatchHistoryEntity>) {
        rows.forEach { row -> upsert(row) }
    }

    /**
     * Streams every resume row page by page to [onPage]. The page is delivered
     * and processed before the next page is requested; callers keep only the
     * working set their algorithm needs.
     */
    suspend fun forEachResumePage(onPage: suspend (List<WatchHistoryEntity>) -> Unit) =
        WatchHistoryDatabase.withScopedDao(appContext) { dao ->
            var offset = 0
            while (true) {
                val page = dao.getAllPaged(com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE, offset)
                onPage(page)
                if (page.size < com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE) break
                offset += com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE
            }
        }

    /**
     * The bounded resume window the TV launcher drawer reads (Batch G, fifth
     * sweep): in-progress rows only, newest first, capped so a long-lived
     * profile does not pull the whole resume table onto the launcher path.
     */
    suspend fun getResumeRowsForLauncher(): List<WatchHistoryEntity> =
        WatchHistoryDatabase.withScopedDao(appContext) { it.getResumeRowsForLauncher() }

    /** Batch H1: chronological history page for the History screen. */
    suspend fun getHistoryPage(
        limit: Int = 100,
        offset: Int = 0,
        profileId: String? = null
    ): List<WatchHistoryEntity> =
        withProfileDao(profileId) { it.getHistoryPaged(limit, offset) }

    /** Batch H3: set an explicit resume point for one history row. */
    suspend fun setResumePoint(
        id: String,
        positionMs: Long,
        durationMs: Long? = null,
        now: Long = System.currentTimeMillis(),
        profileId: String? = null
    ): Boolean {
        if (positionMs < 0L) return false
        val existing = getById(id, profileId) ?: return false
        val effectiveDuration = durationMs?.takeIf { it > 0L } ?: existing.durationMs
        val clamped = if (effectiveDuration > 0L) positionMs.coerceAtMost(effectiveDuration) else positionMs
        // Stats A3 (mark never erases watch): editing a resume point on a
        // completed row keeps its completion stamp; on an in-progress row it
        // simply moves the position. A completed row is never rewritten into
        // an unfinished one just because its resume point was edited.
        val updated = existing.copy(
            positionMs = clamped,
            durationMs = effectiveDuration,
            updatedAt = now
        )
        upsert(updated, profileId)
        republishSurfaces(profileId)
        return true
    }

    /** Batch H2: remove one history entry (resume or completed) and tombstone it. */
    suspend fun deleteAnyEntry(id: String, profileId: String? = null): Boolean {
        val existed = getById(id, profileId) != null
        if (!existed) return false
        withProfileDao(profileId) { it.deleteAnyById(id) }
        val pid = profileId?.trim()?.takeIf { it.isNotBlank() }
        if (pid != null) SupabaseSync.deleteHistoryRows(listOf(id), pid)
        else SupabaseSync.deleteHistoryRows(listOf(id))
        republishSurfaces(profileId)
        return true
    }

    /** Batch H3: clear one row's resume point, keeping completed markers. */
    suspend fun clearResumePoint(id: String, profileId: String? = null): Boolean {
        val existing = getById(id, profileId) ?: return false
        val pid = profileId?.trim()?.takeIf { it.isNotBlank() }
        if (existing.isCompleted) {
            if (existing.positionMs == 0L) return false
            upsert(existing.copy(positionMs = 0L, updatedAt = System.currentTimeMillis()), profileId)
            republishSurfaces(profileId)
            return true
        }
        val removed = withProfileDao(profileId) { it.deleteAnyById(id); existing.id.isNotBlank() }
        if (removed) {
            if (pid != null) SupabaseSync.deleteHistoryRows(listOf(id), pid)
            else SupabaseSync.deleteHistoryRows(listOf(id))
        }
        republishSurfaces(profileId)
        return removed
    }

    /**
     * Batch H3: restart a title from the beginning while keeping every
     * completed marker/episode history row. Returns the resume row ids removed.
     */
    suspend fun restartKeepingCompletions(parentId: String, profileId: String? = null): List<String> {
        val flavors = runCatching {
            WatchHistoryDatabase.resolutionCacheDao(appContext).parentIdFlavors(parentId)
        }.getOrDefault(listOf(parentId))
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .ifEmpty { listOf(parentId) }
        val removed = withProfileDao(profileId) { dao ->
            dao.removeResumeRowsForParentsReturningIds(flavors)
        }
        val pid = profileId?.trim()?.takeIf { it.isNotBlank() }
        if (removed.isNotEmpty()) {
            if (pid != null) SupabaseSync.deleteHistoryRows(removed, pid)
            else SupabaseSync.deleteHistoryRows(removed)
        }
        republishSurfaces(profileId)
        return removed
    }

    /** Batch H2: every row of a title (all id flavors), for undo snapshots. */
    suspend fun getRowsForParentFlavors(parentId: String, profileId: String? = null): List<WatchHistoryEntity> {
        val flavors = runCatching {
            WatchHistoryDatabase.resolutionCacheDao(appContext).parentIdFlavors(parentId)
        }.getOrDefault(listOf(parentId))
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .ifEmpty { listOf(parentId) }
        return withProfileDao(profileId) { dao -> dao.getAllForParents(flavors) }
    }

    /** Batch H2: restore a snapshot (undo) into the captured profile. */
    suspend fun restoreRows(
        rows: List<WatchHistoryEntity>,
        profileId: String? = null,
        republish: Boolean = true
    ) {
        rows.forEach { row -> upsert(row, profileId) }
        if (republish) republishSurfaces(profileId)
    }

    /**
     * Batch H3: republish Continue Watching, the TV launcher and the phone
     * widget after a resume/entry edit. Skipped when the view has moved to a
     * different profile, so the edit never repaints the incoming profile's
     * off-app surfaces.
     */
    suspend fun republishSurfaces(profileId: String? = null) {
        val pid = profileId?.trim()?.takeIf { it.isNotBlank() }
        val active = ProfileManager.activeProfile.value?.id.orEmpty()
        if (pid != null && active.isNotBlank() && active != pid) return
        runCatching {
            ContinueWatchingRefreshBus.requestRefresh()
            val rows = WatchHistoryDatabase.withScopedDao(appContext) { dao ->
                dao.getResumeRowsForLauncher()
            }
            TvLauncherPublisher.sync(appContext, rows)
            if (rows.isEmpty()) {
                CwWidgetPublisher.publish(
                    appContext,
                    emptyList(),
                    emptyMap(),
                    force = true,
                    profileId = active.takeIf { it.isNotBlank() }
                )
            } else {
                CwWidgetPublisher.rebuild(appContext)
            }
        }.onFailure { e ->
            android.util.Log.w("WatchHistoryRepository", "republish after history edit failed: ${e.message}")
        }
    }

    /**
     * Wipes this profile's history, and its CLAIM on every title with it.
     *
     * Ownership is derived from history (see [TitleProfileOwnership]), so a
     * cleared history that left its owners behind would keep hiding titles from
     * the other profiles long after this one stopped watching them (spec §5.3).
     */
    suspend fun clearAll() {
        WatchHistoryDatabase.withScopedDao(appContext) { it.clearAll() }
        TitleProfileOwnership.removeProfile(
            appContext,
            com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.id
        )
    }
}
