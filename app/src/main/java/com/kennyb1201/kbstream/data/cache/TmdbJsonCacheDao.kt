package com.kennyb1201.kbstream.data.cache

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/**
 * One row of the cache-size index: what a row costs on disk, and when it was
 * last written.
 *
 * `LENGTH(CAST(json AS BLOB))`, not `LENGTH(json)`: SQLite's LENGTH counts
 * CHARACTERS for TEXT, and this JSON is not pure ASCII (titles, overviews and
 * cast names are not), so the character count would under-report exactly the
 * rows that are largest. The BLOB cast makes the figure bytes, which is what
 * a byte budget is measured in.
 */
data class TmdbJsonCacheSizeRow(
    val key: String,
    val bytes: Long,
    val updatedAt: Long
)

@Dao
interface TmdbJsonCacheDao {
    @Query("SELECT * FROM tmdb_json_cache WHERE key = :key LIMIT 1")
    suspend fun getByKey(key: String): TmdbJsonCacheEntity?

    /** B6: batched verdict/cache reads, one IN query per chunk. */
    @Query("SELECT * FROM tmdb_json_cache WHERE key IN (:keys)")
    suspend fun getByKeys(keys: List<String>): List<TmdbJsonCacheEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: TmdbJsonCacheEntity)

    /** Batched write used by the async cache queue (spec 2026-12-18, A3). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<TmdbJsonCacheEntity>)

    /** Returns the number of rows deleted; the maintenance pass reports it. */
    @Query("DELETE FROM tmdb_json_cache WHERE updatedAt < :minUpdatedAt")
    suspend fun deleteOlderThan(minUpdatedAt: Long): Int

    @Query("DELETE FROM tmdb_json_cache WHERE key IN (:keys)")
    suspend fun deleteByKeys(keys: List<String>)

    /**
     * Every row's key, on-disk size and write time — what
     * [jsonCacheEvictions] needs to decide who has to go.
     *
     * Deliberately unbounded: the budget is a byte total, so the decision
     * needs the whole set. It stays affordable because the columns are two
     * short ones and never the JSON itself, and because
     * [TmdbJsonCacheMaintenance.MAX_ROWS] keeps the row count from running
     * away — which matters, since this runs from a write path.
     */
    @Query("SELECT key, LENGTH(CAST(json AS BLOB)) AS bytes, updatedAt FROM tmdb_json_cache")
    suspend fun sizeIndex(): List<TmdbJsonCacheSizeRow>

    @Query("SELECT COUNT(*) FROM tmdb_json_cache")
    suspend fun count(): Int

    /**
     * How many rows a key PREFIX owns (2026-12-07).
     *
     * The storage line reports the table's total rows and bytes, and on the Fire
     * TV paste of 2026-12-07 that pair read `jsonCache=26MB/4038row` while the
     * RAM half of the same report read `seasonSrc mem:12228 disk:0 net:7208` -
     * not one season list had ever come back off this table. A total cannot say
     * why: rows never written, rows written and evicted, or rows present under
     * keys a later session does not look up are three different bugs. This count
     * for one prefix separates them - see the `season=` figure on the storage
     * line in Diagnostics.
     */
    @Query("SELECT COUNT(*) FROM tmdb_json_cache WHERE key LIKE :pattern")
    suspend fun countByPattern(pattern: String): Int

    /** Total payload bytes, or null when the table is empty (SUM over no rows). */
    @Query("SELECT SUM(LENGTH(CAST(json AS BLOB))) FROM tmdb_json_cache")
    suspend fun totalBytes(): Long?
}
