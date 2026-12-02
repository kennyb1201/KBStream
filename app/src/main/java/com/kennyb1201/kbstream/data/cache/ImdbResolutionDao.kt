package com.kennyb1201.kbstream.data.cache

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface ImdbResolutionDao {
    @Query("SELECT * FROM imdb_resolution_cache WHERE key = :key LIMIT 1")
    suspend fun getByKey(key: String): ImdbResolutionEntity?

    /**
     * Reverse of [getByKey]: the cached TMDB id for an IMDB id. Lets callers
     * that only hold the IMDB form name the same title's TMDB id without a
     * network lookup (see WatchedStatusRepository's flavor twins).
     */
    @Query(
        "SELECT * FROM imdb_resolution_cache WHERE imdbId = :imdbId AND mediaType = :mediaType LIMIT 1"
    )
    suspend fun getByImdbId(imdbId: String, mediaType: String): ImdbResolutionEntity?

    @Query("SELECT * FROM imdb_resolution_cache WHERE key IN (:keys)")
    suspend fun getByKeys(keys: List<String>): List<ImdbResolutionEntity>

    /**
     * The id flavors [parentId] is stored under: the id itself, plus its
     * resolved flavor twin from this cache ("tt..." vs "tmdb:<n>"), for a
     * caller that has to read or clean up across BOTH.
     *
     * Offline by construction - it never issues a request, because its callers
     * are save, badge and Detail paths. When the twin is not cached the raw id
     * is all it answers, exactly as before.
     *
     * It lives on THIS DAO, not on `WatchHistoryDao` (2026-12-02): the table is
     * a GLOBAL cache (see `WatchHistoryDatabase.resolutionCacheDao`), and a
     * query declared on the history DAO silently ran against the ACTIVE
     * PROFILE's empty copy of it - a dead twin resolution on every profiled
     * install.
     */
    @Query(
        """
        SELECT :parentId AS parentId
        UNION
        SELECT 'tmdb:' || tmdbId FROM imdb_resolution_cache
          WHERE imdbId = :parentId AND tmdbId > 0
        UNION
        SELECT imdbId FROM imdb_resolution_cache
          WHERE key IN ('series::' || :parentId, 'series::' || REPLACE(:parentId, 'tmdb:', ''))
            AND imdbId LIKE 'tt%'
        """
    )
    suspend fun parentIdFlavors(parentId: String): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ImdbResolutionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ImdbResolutionEntity>)

    @Query("DELETE FROM imdb_resolution_cache WHERE updatedAt < :minUpdatedAt")
    suspend fun deleteOlderThan(minUpdatedAt: Long)
}
