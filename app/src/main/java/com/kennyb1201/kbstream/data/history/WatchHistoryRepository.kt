package com.kennyb1201.kbstream.data.history

import android.content.Context
import com.kennyb1201.kbstream.data.sync.SupabaseSync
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

    suspend fun upsert(entry: WatchHistoryEntity) {
        // The LOCAL write runs first: this used to enqueue the outbox row before
        // the DB write, so a write that then failed (a swap, an unavailable
        // profile DB) left a queued cloud copy of a row that does not exist
        // locally - a ghost resume card on the next pull. With the order
        // reversed, a failed local write enqueues nothing. The outbox is keyed
        // by row id, so a re-enqueue would still be harmless.
        WatchHistoryDatabase.withScopedDao(appContext) { it.upsert(entry) }
        SupabaseSync.enqueueHistory(entry)
    }

    suspend fun getById(id: String): WatchHistoryEntity? =
        WatchHistoryDatabase.withScopedDao(appContext) { it.getById(id) }

    /**
     * One-shot suspend read of the Continue Watching parent rows. Backs
     * HomeViewModel's instant Continue Watching seed (cold-start fast path)
     * so the rail can render before the enriched pipeline finishes.
     */
    suspend fun getContinueWatchingParentsSnapshot(): List<WatchHistoryEntity> =
        WatchHistoryDatabase.withScopedDao(appContext) {
            it.getContinueWatchingParentsSnapshot()
        }

    suspend fun deleteById(id: String) {
        WatchHistoryDatabase.withScopedDao(appContext) { it.deleteById(id) }
    }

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
