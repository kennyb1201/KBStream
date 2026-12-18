package com.kennyb1201.kbstream.data.iptv

import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Batch G (spec 2026-12-18): measure-only EPG database footprint split.
 *
 * Reports tables / indexes / other bytes from `dbstat` when SQLite provides
 * it, and always reports total / freelist bytes from PRAGMA. No tuning here:
 * the split is evidence for a later decision gate, never a schema change.
 */
internal object EpgDbStat {

    fun line(db: SupportSQLiteDatabase): String {
        val pageSize = queryLong(db, "PRAGMA page_size")
        val pageCount = queryLong(db, "PRAGMA page_count")
        val freeCount = queryLong(db, "PRAGMA freelist_count")
        val total = if (pageSize != null && pageCount != null) pageSize * pageCount else null
        val free = if (pageSize != null && freeCount != null) pageSize * freeCount else null
        val split = runCatching { statSplit(db) }.getOrNull()
        return buildString {
            append("dbstat=")
            if (split != null) {
                append("tables=${split.first} indexes=${split.second} other=${split.third} ")
            } else {
                append("split=unavailable ")
            }
            append("total=").append(total ?: -1L)
            append(" free=").append(free ?: -1L)
        }
    }

    /** Returns (tables, indexes, other) bytes from the `dbstat` virtual table. */
    private fun statSplit(db: SupportSQLiteDatabase): Triple<Long, Long, Long> {
        val types = HashMap<String, String>()
        db.query(
            "SELECT name, type FROM sqlite_master WHERE type IN ('table','index')"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                cursor.getString(0)?.let { name -> types[name] = cursor.getString(1).orEmpty() }
            }
        }
        var tables = 0L
        var indexes = 0L
        var other = 0L
        db.query("SELECT name, SUM(pgsize) FROM dbstat GROUP BY name").use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(0).orEmpty()
                val bytes = cursor.getLong(1)
                when (types[name]) {
                    "table" -> tables += bytes
                    "index" -> indexes += bytes
                    else -> other += bytes
                }
            }
        }
        return Triple(tables, indexes, other)
    }

    private fun queryLong(db: SupportSQLiteDatabase, sql: String): Long? = runCatching {
        db.query(sql).use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null }
    }.getOrNull()
}
