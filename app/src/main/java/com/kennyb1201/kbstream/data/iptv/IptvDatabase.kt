package com.kennyb1201.kbstream.data.iptv.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.kennyb1201.kbstream.data.db.RoomBusyTimeout
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/*
 * Schema history, for whoever is reading a diff:
 *
 *  v8 stores each guide's source URL ONCE, in `epg_sources`, and references it
 *     from `epg_channels`/`epg_programs` by integer id. Those two tables used
 *     to carry the URL as a column (and, for programs, as the leading column of
 *     the composite index), which cost tens of megabytes per guide file on a
 *     large playlist — see EpgSourceEntity. No migration is written for v7→v8
 *     on purpose: this database is a cache of a provider's playlist and guide,
 *     both re-imported from scratch, and `fallbackToDestructiveMigration`
 *     already drops and recreates it. The one thing the drop must not leave
 *     behind is the full-text index, which lives outside Room's schema —
 *     EpgSearchIndexCallback.onDestructiveMigration removes it.
 *
 *  v9 adds `(sourceId, endUtcMillis)` on `epg_programs`: diagnostics' newest
 *     program end and the recent-programs read filter on the end time, while
 *     the v8 composite leads with start time. Unlike the v7→v8 change, this is
 *     an additive index on a 129MB guide users already have, so it ships as a
 *     real migration and keeps every imported program: rebuilding it costs a
 *     full provider download and parse, and the index is a few MB.
 *
 * v11 adds `epg_channel_aliases`: normalized guide-channel keys, written with
 *     each import and backfilled off the entry path after upgrade, so entry
 *     matching is indexed lookups instead of an 18k-row snapshot build.
 */
@Database(
    entities = [
        EpgSourceEntity::class,
        EpgChannelEntity::class,
        EpgProgramEntity::class,
        CachedPlaylistChannelEntity::class,
        PlaylistEpgMatchEntity::class,
        EpgChannelAliasEntity::class
    ],
    version = 11,
    exportSchema = false
)
abstract class IptvDatabase : RoomDatabase() {
    abstract fun iptvDao(): IptvDao

    companion object {
        @Volatile
        private var INSTANCE: IptvDatabase? = null

        // Retired DBs close after a grace period: a big EPG import or guide
        // query mid-flight on the old instance must finish (or hit SQLite's
        // busy timeout) instead of getting its connection pool closed
        // underneath it ("connection pool has been closed" — Sentry 7736349317).
        private const val RETIRE_GRACE_MS = 5_000L
        private val closeExecutor =
            Executors.newSingleThreadExecutor { r ->
                Thread(r, "iptv-db-retire").apply { isDaemon = true }
            }

        private val retireSequence = AtomicLong(0L)

        /** A retired instance plus the retirement it belongs to. */
        private class Retirement(val db: IptvDatabase, val token: Long)

        /**
         * Instances retired but not yet closed, keyed by the database FILE they
         * belong to.
         *
         * This is what makes "at most one open instance per file" true, and it
         * is the difference between a working guide import and this crash:
         *
         *   IllegalStateException: attempt to re-open an already-closed object:
         *     SQLiteDatabase: /data/.../<profile>.iptv_epg.db
         *   SQLiteDatabaseLockedException: database is locked (code 5 SQLITE_BUSY)
         *
         * The guard used to be `scopedName != dbName`, and a retirement left
         * `scopedInstance = null` with the name as a tombstone. Asking for the
         * same file again inside the grace window therefore REBUILT it, so two
         * Room instances were open on one file: the second open's DDL
         * ([EpgSearchIndexCallback]) needs the schema lock the first instance's
         * in-flight writer holds, which is the SQLITE_BUSY — and when the grace
         * expired the new instance's caller was fine while anyone still holding
         * the old one got "already-closed object". A long import holds one for
         * minutes, so an EPG import on a profile whose instance had just been
         * retired was the case that died.
         *
         * Now a file asked for again inside the grace window gets its instance
         * BACK ([reviveIfPending]) and the pending close is canceled.
         */
        private val pendingClose = HashMap<String, Retirement>()

        /** v8→v9: add the end-time index without dropping the cached guide. */
        internal val MIGRATION_8_9: Migration = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS " +
                        "`index_epg_programs_sourceId_endUtcMillis` " +
                        "ON `epg_programs` (`sourceId`, `endUtcMillis`)"
                )
            }
        }

        /** v9→v10: composite cached-match index (spec 2026-12-17, F1.3). */
        internal val MIGRATION_9_10: Migration = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS " +
                        "`index_playlist_epg_matches_playlistUrl_epgUrl_playlistChannelId` " +
                        "ON `playlist_epg_matches` " +
                        "(`playlistUrl`, `epgUrl`, `playlistChannelId`)"
                )
            }
        }

        /** v10→v11: persisted guide-channel alias index (Guide instant load, Batch B). */
        internal val MIGRATION_10_11: Migration = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `epg_channel_aliases` (" +
                        "`aliasId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`sourceId` INTEGER NOT NULL, " +
                        "`channelId` TEXT NOT NULL, " +
                        "`aliasKey` TEXT NOT NULL, " +
                        "`kind` TEXT NOT NULL)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS " +
                        "`index_epg_channel_aliases_lookup` " +
                        "ON `epg_channel_aliases` (`sourceId`, `aliasKey`, `kind`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS " +
                        "`index_epg_channel_aliases_channel` " +
                        "ON `epg_channel_aliases` (`sourceId`, `channelId`)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS " +
                        "`index_epg_channel_aliases_unique` " +
                        "ON `epg_channel_aliases` (`sourceId`, `aliasKey`, `kind`, `channelId`)"
                )
            }
        }

        private fun build(context: Context, dbName: String): IptvDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                IptvDatabase::class.java,
                dbName
            ).addMigrations(MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                .addCallback(RoomBusyTimeout)
                .addCallback(EpgSearchIndexCallback)
                .build()

        /**
         * Retire [db] — the instance for the file [name] — closing it after the
         * grace period UNLESS that file is asked for again first, which cancels
         * the close (see [pendingClose]).
         */
        private fun retireGracefully(name: String?, db: IptvDatabase?) {
            if (db == null) return
            val token = retireSequence.incrementAndGet()
            if (name != null) {
                synchronized(this) { pendingClose[name] = Retirement(db, token) }
            }
            closeExecutor.execute {
                try {
                    Thread.sleep(RETIRE_GRACE_MS)
                } catch (_: InterruptedException) {
                    // Close promptly on interrupt.
                }
                // Close only if THIS retirement is still the current one for
                // that file: a revival removes the entry, and a later
                // retirement of the same file replaces it with its own token.
                val closeIt = if (name == null) {
                    true
                } else {
                    synchronized(this) {
                        val current = pendingClose[name]
                        if (current == null || current.token != token || current.db !== db) {
                            false
                        } else {
                            pendingClose.remove(name)
                            true
                        }
                    }
                }
                if (closeIt) runCatching { db.close() }
            }
        }

        /**
         * The retired-but-still-open instance for [name], if there is one,
         * taking it out of retirement (i.e. canceling its close).
         */
        private fun reviveIfPending(name: String): IptvDatabase? =
            synchronized(this) { pendingClose.remove(name)?.db }

        fun getInstance(context: Context): IptvDatabase {
            val dbName = activeFileName(context)
            if (dbName == "iptv_epg.db") {
                // No active profile yet → legacy/global instance.
                return INSTANCE ?: synchronized(this) {
                    INSTANCE ?: build(context, "iptv_epg.db").also { INSTANCE = it }
                }
            }
            synchronized(this) {
                scopedInstance?.let { if (scopedName == dbName) return it }
                // Same file, retired moments ago and not closed yet: take that
                // instance back instead of opening a second connection to it.
                reviveIfPending(dbName)?.let { revived ->
                    scopedInstance = revived
                    scopedName = dbName
                    return revived
                }
                retireGracefully(scopedName, scopedInstance)
                val fresh = build(context, dbName)
                scopedInstance = fresh
                scopedName = dbName
                return fresh
            }
        }

        @Volatile private var scopedInstance: IptvDatabase? = null
        @Volatile private var scopedName: String? = null

        /**
         * Closes the CURRENT scoped DB but leaves a tombstone in
         * [scopedName] so a caller that resolved the old profile's name
         * cannot race in and rebuild/reopen the closed profile's EPG
         * database after the switch (mirrors WatchHistoryDatabase).
         *
         * The close is deferred and cancellable: returning to this same profile
         * inside the grace window revives the instance instead of reopening the
         * file, so a guide import that is still running keeps its connection.
         */
        fun closeScopedInstanceForSwitch() {
            synchronized(this) {
                retireGracefully(scopedName, scopedInstance)
                scopedInstance = null
                // Keep scopedName as the tombstone; do not clear it.
            }
        }

        /**
         * Closes the CURRENT scoped guide DB synchronously, for a caller that
         * is about to delete the file (a profile delete).
         *
         * The switch variant defers the close by [RETIRE_GRACE_MS] so a running
         * import keeps its connection, and that grace is exactly what made
         * deleteDatabase() fail silently on a deleted profile's guide: the file
         * stayed on disk, and the retired instance stayed open for the rest of
         * the window. A profile the caller has just deleted has nothing left to
         * import into.
         */
        fun closeScopedInstanceForDeletion() {
            val db: IptvDatabase?
            synchronized(this) {
                db = scopedInstance
                scopedInstance = null
                scopedName = null
                if (db != null) pendingClose.values.removeAll { it.db === db }
            }
            if (db != null) runCatching { db.close() }
        }

        /**
         * The database file the ACTIVE profile's guide lives in.
         *
         * A caller that holds a DAO across a long operation (the XMLTV import)
         * uses this to notice that the active profile changed and abort, rather
         * than promoting one profile's guide into another profile's file.
         *
         * Named after the profile's PLAYLIST when another profile is on the same
         * playlist, and after the profile otherwise - see
         * [com.kennyb1201.kbstream.data.iptv.GuideFiles], which is also where
         * the one-time cost of that naming is written down. It is why the switch
         * above is detected by the NAME: switching between two profiles that
         * share a guide must NOT abort an import, because the file those rows
         * belong to is the one already being written.
         */
        fun activeFileName(context: Context): String =
            com.kennyb1201.kbstream.data.iptv.GuideFiles.activeName(context)

        /**
         * Batch H2: runs [block] against [profileId]'s guide database without
         * changing the active profile.
         *
         * When the target file is the active one, the shared instance is used
         * (one connection per file stays true). Any other profile's file gets a
         * temporary instance that is retired through the same grace window as a
         * switch, so a quick return to that profile revives it rather than
         * opening a second connection.
         */
        internal suspend fun <T> withProfileDatabase(
            context: Context,
            profileId: String,
            block: suspend (IptvDatabase) -> T
        ): T {
            val name = com.kennyb1201.kbstream.data.iptv.GuideFiles
                .expectedNameByProfile(context)[profileId]
                ?: activeFileName(context)
            if (name == activeFileName(context)) {
                return block(getInstance(context))
            }
            val db = synchronized(this) {
                reviveIfPending(name) ?: build(context, name)
            }
            try {
                return block(db)
            } finally {
                retireGracefully(name, db)
            }
        }

        /**
         * Whether the PRE-PROFILE guide file is still open in this process.
         *
         * [com.kennyb1201.kbstream.data.iptv.GuideStorage] deletes that file
         * once a profile-scoped guide exists, and it has to know first: an open
         * connection keeps the inode — and with it every byte of a
         * multi-hundred-megabyte guide — alive for the rest of the session, so
         * the delete would free nothing at all. Reporting it lets the sweep
         * skip the file and take it on a later pass, when a profile was known
         * before the guide was ever touched (the ordinary case).
         */
        fun legacyInstanceOpen(): Boolean = INSTANCE != null
    }
}
