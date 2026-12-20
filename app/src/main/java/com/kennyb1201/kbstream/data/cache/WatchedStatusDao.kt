package com.kennyb1201.kbstream.data.cache

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface WatchedStatusDao {
    /**
     * Batch lookup, chunked to SQLite's bind-variable ceiling.
     *
     * The sync pull hands this every key a page of the CLOUD table returned, so
     * the list is as long as the account is large; over the limit the statement
     * throws and the pull reports the table unsynced, which is a silent
     * never-syncs for that device rather than a visible error.
     */
    suspend fun getByKeys(keys: List<String>): List<WatchedStatusEntity> =
        keys.chunked(com.kennyb1201.kbstream.data.db.SQLITE_MAX_QUERY_VARIABLES)
            .flatMap { getByKeysPage(it) }

    @Query("SELECT * FROM watched_status_cache WHERE key IN (:keys)")
    suspend fun getByKeysPage(keys: List<String>): List<WatchedStatusEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<WatchedStatusEntity>)

    @Query(
        """
        SELECT imdbId, mediaType
        FROM watched_status_cache
        WHERE imdbId IS NOT NULL
          AND imdbId != ''
        GROUP BY imdbId, mediaType
        ORDER BY updatedAt DESC
        """
    )
    suspend fun getRefreshTargets(): List<WatchedRefreshTarget>

    /**
     * Unbounded compatibility read for tests only. Production callers use
     * [getAllPaged] (Batch G paging contract).
     */
    @Query("SELECT * FROM watched_status_cache")
    suspend fun getAll(): List<WatchedStatusEntity>

    /** Paged read for backup/sync/clear readers (Batch G). */
    @Query("SELECT * FROM watched_status_cache ORDER BY key ASC LIMIT :limit OFFSET :offset")
    suspend fun getAllPaged(limit: Int, offset: Int): List<WatchedStatusEntity>

    /** For diagnostics counts: the rows are 26k+ and none of them are needed. */
    @Query("SELECT COUNT(*) FROM watched_status_cache")
    suspend fun count(): Int

    @Query("DELETE FROM watched_status_cache WHERE key = :key")
    suspend fun deleteByKey(key: String)

    /**
     * Clears every partial-only marker in one statement (Batch G, fifth sweep):
     * the in-progress reset used to pull the whole 26k-row cache just to filter
     * and loop-delete these. Returns the number of markers cleared.
     */
    @Query("DELETE FROM watched_status_cache WHERE isWatched = 0 AND isPartiallyWatched = 1")
    suspend fun deletePartiallyWatched(): Int

    // F2 (spec 2026-12-16): the 14-day prune never deletes a positive proof.
    // A positive row is lowered only by an answered clear (which overwrites it
    // with a negative) or an explicit unmark; age alone cannot blank a badge.
    @Query(
        "DELETE FROM watched_status_cache " +
            "WHERE updatedAt < :minUpdatedAt " +
            "AND isWatched = 0 AND isPartiallyWatched = 0"
    )
    suspend fun deleteOlderThan(minUpdatedAt: Long)

    @Query("DELETE FROM watched_status_cache")
    suspend fun clearAll()
}
