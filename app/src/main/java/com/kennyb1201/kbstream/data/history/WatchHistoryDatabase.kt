package com.kennyb1201.kbstream.data.history

import android.content.Context
import android.util.Log
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.kennyb1201.kbstream.data.db.HistoryDbRescue
import com.kennyb1201.kbstream.data.db.RoomBusyTimeout
import com.kennyb1201.kbstream.data.db.retryOnDatabaseSwap
import com.kennyb1201.kbstream.data.db.withDatabaseSwapRetry
import com.kennyb1201.kbstream.data.cache.ImdbResolutionDao
import com.kennyb1201.kbstream.data.cache.ImdbResolutionEntity
import com.kennyb1201.kbstream.data.cache.SyncOutboxDao
import com.kennyb1201.kbstream.data.cache.SyncOutboxEntity
import com.kennyb1201.kbstream.data.images.ImageOverrideDao
import com.kennyb1201.kbstream.data.images.ImageOverrideEntity
import com.kennyb1201.kbstream.data.cache.TmdbJsonCacheDao
import com.kennyb1201.kbstream.data.cache.TmdbJsonCacheEntity
import com.kennyb1201.kbstream.data.cache.WatchedStatusDao
import com.kennyb1201.kbstream.data.cache.WatchedStatusEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

/**
 * The watch-history schema version.
 *
 * A named constant rather than a literal in the annotation, because the
 * migration chain is only meaningful next to the version it has to reach: the
 * test in data/history reads this, [WatchHistoryDatabase.migrations] and
 * [WatchHistoryDatabase.legacyWipeVersions] together and fails if a version
 * bump arrives without the Migration that carries it — the mistake that would
 * otherwise only show up as a wipe on a user's device.
 */
internal const val WATCH_HISTORY_DB_VERSION = 17

@Database(
    entities = [
        WatchHistoryEntity::class,
        WatchedStatusEntity::class,
        ImdbResolutionEntity::class,
        TmdbJsonCacheEntity::class,
        SyncOutboxEntity::class,
        ImageOverrideEntity::class
    ],
    version = WATCH_HISTORY_DB_VERSION,
    // Was false, which is what made the migration list unverifiable after the
    // fact: nothing recorded what each version's tables actually looked like,
    // so there was no way to review a Migration (or to notice it was missing)
    // except by reading the entities at the time. The KSP argument in
    // app/build.gradle.kts now writes every released version's shape under
    // app/schemas/, which is committed alongside the Migration it belongs to.
    exportSchema = true
)
abstract class WatchHistoryDatabase : RoomDatabase() {
    abstract fun watchHistoryDao(): WatchHistoryDao
    abstract fun watchedStatusDao(): WatchedStatusDao
    abstract fun imdbResolutionDao(): ImdbResolutionDao
    abstract fun tmdbJsonCacheDao(): TmdbJsonCacheDao
    abstract fun syncOutboxDao(): SyncOutboxDao
    abstract fun imageOverrideDao(): ImageOverrideDao

    companion object {
        private const val TAG = "WATCH_HISTORY_DB"

        /**
         * The GLOBAL id-resolution cache's DAO - the one door every KOTLIN
         * reader of `imdb_resolution_cache` goes through.
         *
         * The table is a GLOBAL cache, owned and written by
         * [com.kennyb1201.kbstream.data.tmdb.TmdbRepository] through [getInstance]
         * (see the KDoc there): an IMDb id maps to a TMDB id the same way for
         * every profile, so resolving it once and sharing it is the point.
         *
         * Reading it from `getInstanceScoped(...)` was the bug (reported
         * 2026-12-02): that opens the ACTIVE PROFILE's file, whose copy of the
         * table is empty, so every profile-scoped reader - the poster badges'
         * twin resolution, the save path's superseded-resume cleanup, Detail's
         * history flavors - answered "no twin" while the writer kept filling
         * the global table. The badge then lit its eye from one id flavor while
         * the episode cards, reading the other, had nothing to tick. Keeping
         * the accessor here means the DB that owns the cache is named once.
         *
         * Not covered by this door: the three stats queries that fold id
         * flavors inside SQL (`finishedTitleCount`, `topShows`, the year-in-
         * review aggregate). A JOIN cannot cross databases, so those still read
         * the cache from the scoped file and fold nothing there - a separate,
         * stats-only follow-up ("Titles finished" counts a show twice on a
         * profiled install), not a badge or marker bug.
         */
        fun resolutionCacheDao(context: Context): ImdbResolutionDao =
            getInstance(context).imdbResolutionDao()

        /**
         * Every real migration, in one place.
         *
         * Both builders below used to spell the list out separately, so a
         * migration added to one and not the other was a silent divergence
         * between the global and the profile-scoped database: whichever path
         * the user happened to take met "A migration from N to N+1 was
         * required but not found".
         *
         * A getter rather than a val because the migration objects are
         * declared further down this companion: a property initializer here
         * would read them before they exist.
         */
        internal val migrations: List<Migration>
            get() = listOf(
                MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
                MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12,
                MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17
            )

        /**
         * The legacy versions that are still wiped once, on open.
         *
         * They predate the migration list — they are the versions from before
         * it existed — and wiping them is how those installs have always
         * behaved. Everything from the first real migration onwards has to
         * migrate instead. The guard test asserts that this range never
         * reaches the oldest migration, because widening it is the one change
         * that silently drops the user's watch history (resume points and
         * watched state) together with the durable sync_outbox.
         */
        internal val legacyWipeVersions: IntArray
            get() = intArrayOf(1, 2, 3, 4, 5)

        @Volatile
        private var instance: WatchHistoryDatabase? = null

        // Retired (to-be-closed) DBs are closed after a short grace period
        // instead of synchronously on profile switch: a query that is
        // mid-flight on the old instance (e.g. a large Continue-Watching
        // cursor waiting for a connection) gets its connection pool yanked
        // shut otherwise and crashes with "connection pool has been closed".
        private const val RETIRE_GRACE_MS = 5_000L
        private val closeExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor { r ->
                Thread(r, "room-db-retire").apply { isDaemon = true }
            }

        private val retireSequence = java.util.concurrent.atomic.AtomicLong(0L)

        /** A retired instance plus the retirement it belongs to. */
        private class Retirement(val db: WatchHistoryDatabase, val token: Long)

        /**
         * Instances retired but not yet closed, keyed by the file they belong
         * to — so that "one open instance per file" stays true.
         *
         * Before this, a name mismatch closed the previous instance
         * SYNCHRONOUSLY (`profileInstance?.close()`) while queries could still
         * be running on it ("connection pool has been closed"), and the
         * tombstone path from [closeScopedInstanceForSwitch] reopened the SAME
         * file after only a null check — two live connections to one file, the
         * same shape of failure the guide database hit as
         * "database is locked (code 5 SQLITE_BUSY)" followed by "attempt to
         * re-open an already-closed object".
         *
         * A file asked for again inside the grace window now gets its instance
         * back ([reviveIfPending]) and the pending close is canceled.
         */
        private val pendingClose = HashMap<String, Retirement>()

        /**
         * Retire [db] — the instance for the file [name] — closing it after the
         * grace period UNLESS that file is asked for again first, which cancels
         * the close (see [pendingClose]).
         */
        private fun retireGracefully(name: String?, db: WatchHistoryDatabase?) {
            if (db == null) return
            val token = retireSequence.incrementAndGet()
            if (name != null) {
                synchronized(this) { pendingClose[name] = Retirement(db, token) }
            }
            closeExecutor.execute {
                try {
                    Thread.sleep(RETIRE_GRACE_MS)
                } catch (_: InterruptedException) {
                    // Fall through and close promptly on interrupt.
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
        private fun reviveIfPending(name: String): WatchHistoryDatabase? =
            synchronized(this) { pendingClose.remove(name)?.db }

        // Profile-scoped instances: one open DB per active profile, closed
        // when the profile switches.
        @Volatile
        private var profileInstance: WatchHistoryDatabase? = null
        @Volatile
        private var profileInstanceName: String? = null

        fun getInstance(context: Context): WatchHistoryDatabase =
            instance ?: synchronized(this) {
                instance ?: rescueThenBuild(
                    context,
                    "kbstream_watch_history"
                ) { Room.databaseBuilder(
                    context.applicationContext,
                    WatchHistoryDatabase::class.java,
                    "kbstream_watch_history"
                )
                    .addMigrations(*migrations.toTypedArray())
                    // Destructive fallback is scoped to the LEGACY versions
                    // (see [legacyWipeVersions]): an install still on one of
                    // those is wiped once, which is how it has always behaved.
                    // Upgrades from 6+ MUST have a real Migration — a missing
                    // one now throws during open (loud, and caught before it
                    // ships by the chain test in data/history) instead of
                    // silently dropping every table, which would take the
                    // local watch history and the durable sync_outbox with it.
                    // Downgrades (an older APK installed over a newer DB) still
                    // wipe, as they must: the alternative is an exception on
                    // every open, i.e. an app that cannot show history at all,
                    // and the rows come back from the account's cloud copy
                    // (SupabaseSync) once the newer build is back.
                    // dropAllTables = true is exactly what the deprecated
                    // no-arg overloads did, so the wipe behaviour is unchanged -
                    // only the signature is the current one.
                    .fallbackToDestructiveMigrationFrom(true, *legacyWipeVersions)
                    .fallbackToDestructiveMigrationOnDowngrade(true)
                    // WAL lets readers and the sync writer proceed in
                    // parallel instead of failing with SQLITE_BUSY.
                    .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                    .addCallback(RoomBusyTimeout)
                    .build()
                }.also { instance = it }
            }

        /**
         * Profile-scoped DB: every profile gets its own isolated history.
         * Call sites that store per-user data use this; the un-scoped
         * [getInstance] remains for global caches (tmdb_json_cache).
         *
         * [profileId] names the profile when the caller already knows it
         * (2026-11-17, F1). That is the switch path: the drop, and the pull it
         * launches, run BEFORE the incoming profile is announced, so resolving
         * "the active profile" there answers with the profile being left - and
         * the pull would write the incoming profile's rows into the outgoing
         * profile's file. Null keeps the old meaning: whoever is active.
         */
        fun getInstanceScoped(
            context: Context,
            profileId: String? = null
        ): WatchHistoryDatabase {
            synchronized(this) {
                // Resolve the file INSIDE the monitor: reading it outside left a
                // window where a profile switch retargeted the open while the
                // caller still pinned the old file.
                val dbName = if (profileId != null) {
                    com.kennyb1201.kbstream.data.sync.ProfileStorage
                        .dbName(profileId, "kbstream_watch_history")
                } else {
                    activeFileName(context)
                }
                return instanceForNameLocked(context, dbName)
            }
        }

        /**
         * Opens the exact scoped DB file [dbName] (a name from
         * [activeFileName] or [ProfileStorage.dbName]), not whatever profile is
         * active now. Backup snapshot recovery uses this so a restore lands in
         * the same file the snapshot was captured from, even if preferences
         * were restored or the active profile changed before recovery ran.
         */
        internal fun getInstanceNamed(
            context: Context,
            dbName: String
        ): WatchHistoryDatabase = synchronized(this) {
            instanceForNameLocked(context, dbName)
        }

        private fun instanceForNameLocked(
            context: Context,
            dbName: String
        ): WatchHistoryDatabase {
            profileInstance?.let { if (profileInstanceName == dbName) return it }
            // Same file, retired moments ago and not closed yet: take that
            // instance back instead of opening a second connection to it.
            reviveIfPending(dbName)?.let { revived ->
                profileInstance = revived
                profileInstanceName = dbName
                return revived
            }
            retireGracefully(profileInstanceName, profileInstance)
            val db = buildScoped(context, dbName)
            profileInstance = db
            profileInstanceName = dbName
            return db
        }

        /**
         * A ONE-SHOT handle on a SPECIFIC profile's history file, for the case
         * where the row belongs to a profile that is no longer active (see
         * [PlaybackHistoryWriter.write]'s redirect branch).
         *
         * Deliberately outside the active-instance bookkeeping ([profileInstance]
         * / [pendingClose]): it is opened, used and closed by the caller, so the
         * same swap-guard shape as [withScopedDao] (pin the file, throw on a
         * mid-operation switch) is not needed and the active instance's
         * tombstone/revive logic is left untouched. [buildScoped] supplies the
         * same migrations, journal mode and busy-timeout callback as any other
         * scoped handle, so the file it opens is one the app could open itself.
         */
        internal fun openForProfile(
            context: Context,
            profileId: String
        ): WatchHistoryDatabase =
            buildScoped(
                context,
                com.kennyb1201.kbstream.data.sync.ProfileStorage
                    .dbName(profileId, "kbstream_watch_history")
            )

        /**
         * F8.3 + F9 (release blocker spec 2026-12-12): the rescue steps that
         * must run BEFORE either builder, on every path that opens a history
         * file - the global one, the active profile's, and the one-shot handles.
         *
         * A copy kept for a downgrade, a file moved aside because Room cannot
         * read it, and a copy put back after an older build wiped the file are
         * all decided from the file's header, so nothing has to open the
         * database to find out. See [HistoryDbRescue].
         */
        private inline fun rescueThenBuild(
            context: Context,
            dbName: String,
            build: () -> WatchHistoryDatabase
        ): WatchHistoryDatabase {
            HistoryDbRescue.prepare(context.applicationContext, dbName, WATCH_HISTORY_DB_VERSION)
            return build()
        }

        private fun buildScoped(
            context: Context,
            dbName: String
        ): WatchHistoryDatabase = rescueThenBuild(context, dbName) {
            Room.databaseBuilder(
                context.applicationContext,
                WatchHistoryDatabase::class.java,
                dbName
            )
                .addMigrations(*migrations.toTypedArray())
                // Same scoping as getInstance(): wipe only the legacy versions,
                // require a real migration from the first one onwards.
                .fallbackToDestructiveMigrationFrom(true, *legacyWipeVersions)
                .fallbackToDestructiveMigrationOnDowngrade(true)
                .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                .addCallback(RoomBusyTimeout)
                .build()
        }

        /**
         * Runs [block] against the image-override table of the file
         * [pinnedName] names - the profile that was active when a choice was
         * MADE, not whichever one is active now.
         *
         * The override writes publish to the mirror first and persist behind
         * it (see ImageOverrides), by which time the viewer may have switched
         * profiles. Resolving the DAO at persist time filed the choice in the
         * NEW profile's table (and queued it under that profile's scope), so
         * a backdrop chosen in one profile silently became the next one's.
         * While the pin still names the active file this goes through the one
         * live instance like any other scoped read; after a switch it takes a
         * one-shot handle on the pinned file, the same shape
         * [openForProfile] uses, so two connections are never made to the
         * active file.
         */
        internal suspend fun <T> withImageOverrideDao(
            context: Context,
            pinnedName: String,
            block: suspend (ImageOverrideDao) -> T
        ): T {
            val active = synchronized(this) {
                if (profileInstanceName == pinnedName) getInstanceScoped(context) else null
            }
            if (active != null) return block(active.imageOverrideDao())
            val oneShot = buildScoped(context, pinnedName)
            return try {
                block(oneShot.imageOverrideDao())
            } finally {
                runCatching { oneShot.close() }
            }
        }

        /**
         * The database FILE the ACTIVE profile's history lives in.
         *
         * A caller that holds a DAO across a long operation uses this to
         * notice that the active profile changed (mirrors
         * [com.kennyb1201.kbstream.data.iptv.db.IptvDatabase.activeFileName]).
         */
        fun activeFileName(context: Context): String =
            com.kennyb1201.kbstream.data.sync.ProfileStorage.dbNameForActive(
                context, "kbstream_watch_history"
            )

        /**
         * Runs [block] against the ACTIVE profile's history DAO, re-running it
         * while the failure is the scoped instance being retired underneath it
         * — Room's "connection pool has been closed" / "already-closed
         * object" / SQLITE_BUSY, which is what a profile switch looks like to
         * an operation that is already running (see
         * data/db/DatabaseSwapRetry.kt). The history twin of the guide
         * database's retry: without it the very same race reads as a real
         * failure — a dead Continue Watching rail, a resume point that never
         * loads, or a lost progress row.
         *
         * The active FILE is pinned before the first attempt. A retry after
         * the user switched profile would otherwise resolve the NEW profile's
         * DAO and file the departing profile's row under it — the "poisoned
         * row" PoisonSweep exists to clean up. A switch therefore rethrows
         * instead of retrying.
         */
        suspend fun <T> withScopedDao(
            context: Context,
            block: suspend (WatchHistoryDao) -> T
        ): T {
            val pinnedName = activeFileName(context)
            return withDatabaseSwapRetry(
                onRetry = { attempt, error ->
                    Log.w(TAG, "HISTORY DB RETRY $attempt after database swap", error)
                }
            ) {
                // Resolve-and-verify under the SAME monitor the profile switch
                // uses (closeScopedInstance). Pinning the file and then
                // resolving the DAO in two steps left a window where a switch
                // between them resolved the NEW profile's DAO while the
                // departing profile's row was still written to it - the
                // poisoned row this guard exists to prevent. The resolved
                // instance's own name is checked against the pin, so a switch
                // anywhere in the resolve still rethrows instead of retrying.
                val dao = synchronized(this) {
                    val resolved = getInstanceScoped(context)
                    if (profileInstanceName != pinnedName) {
                        throw IllegalStateException(
                            "profile changed during watch-history operation " +
                                "(was $pinnedName, now $profileInstanceName)"
                        )
                    }
                    resolved.watchHistoryDao()
                }
                block(dao)
            }
        }

        /**
         * The [Flow] form of [withScopedDao]. [build] is invoked on every
         * (re-)collection against a DAO resolved then, so a retry re-queries
         * the instance the database layer settled on instead of re-collecting
         * a flow still bound to the retired one.
         *
         * Reads are deliberately NOT pinned to a profile: a genuine switch
         * should re-target them at the new profile's history.
         */
        fun <T> observeScopedDao(
            context: Context,
            build: (WatchHistoryDao) -> Flow<T>
        ): Flow<T> = flow {
            emitAll(build(getInstanceScoped(context).watchHistoryDao()))
        }.retryOnDatabaseSwap { attempt, error ->
            Log.w(TAG, "HISTORY FLOW RETRY $attempt after database swap", error)
        }

        /**
         * Closes the CURRENT scoped DB but leaves a tombstone in
         * [profileInstanceName] so a caller that captured the old DB name
         * (e.g. an in-flight Continue Watching subscription from the
         * profile that was just left) cannot race in and rebuild/reopen
         * the closed profile's database after the switch. Any legitimate
         * caller - which resolved the NEW profile's name via
         * [getInstanceScoped] AFTER the switch - gets a fresh instance
         * because [profileInstance] is null.
         */
        fun closeScopedInstanceForSwitch() {
            synchronized(this) {
                retireGracefully(profileInstanceName, profileInstance)
                profileInstance = null
                // Keep profileInstanceName as the tombstone; do not clear it.
            }
        }

        /**
         * Closes the CURRENT scoped DB synchronously, for a caller that is
         * about to DELETE its file.
         *
         * [closeScopedInstanceForSwitch] only RETIRES the instance: the close
         * itself runs on the retire executor after [RETIRE_GRACE_MS]. That
         * grace is right for a switch - an in-flight Continue Watching cursor
         * must be allowed to finish - and wrong for a delete, because
         * deleteDatabase() on a still-open file silently fails. Profile delete
         * therefore left the deleted profile's history (the privacy-sensitive
         * case: a kids profile) on disk, and its retired instance usable for
         * the rest of the grace window. Nothing may legitimately query a
         * profile the caller has just deleted, so this closes now, outside the
         * monitor, and cancels any pending retirement of the same instance so
         * the executor cannot close it a second time.
         */
        fun closeScopedInstanceForDeletion() {
            val db: WatchHistoryDatabase?
            synchronized(this) {
                db = profileInstance
                profileInstance = null
                // No tombstone: the file is going away, so a later lookup must
                // not be answered from the old name either.
                profileInstanceName = null
                if (db != null) pendingClose.values.removeAll { it.db === db }
            }
            if (db != null) runCatching { db.close() }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_watch_history_parentId` " +
                        "ON `watch_history` (`parentId`)"
                )
            }
        }

        // v10: the TMDB detail JSON cached before the episode-title field
        // (TmdbEpisodeAirInfo.name) was added parses back without episode
        // titles, and its 30-day TTL would keep hiding them on the Upcoming
        // rail. Purge only the cache table; watch history stays intact and
        // rows re-enrich from the live API.
        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DELETE FROM `tmdb_json_cache`")
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tmdb_json_cache` (
                        `key` TEXT NOT NULL,
                        `json` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`key`)
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `watch_history` ADD COLUMN `backdropUrl` TEXT"
                )
            }
        }

        // v11: watched_status_cache gains the isPartiallyWatched flag (eye
        // badge for shows started but not finished). Existing rows default
        // to 0 and re-resolve on the next watched preload.
        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `watched_status_cache` ADD COLUMN `isPartiallyWatched` INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        // v12: the sync outbox becomes durable (sync_outbox) so an offline
        // write survives process death instead of relying on the in-memory
        // queue. Created empty; rows are re-enqueued by the normal write
        // paths on the next launch.
        /**
         * The viewer's own image choices (see [ImageOverrideEntity]). A new
         * table, so nothing existing is touched - a title with no choice keeps
         * drawing TMDB's art.
         */
        private val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `image_overrides` (
                        `key` TEXT NOT NULL,
                        `tmdbId` INTEGER NOT NULL,
                        `type` TEXT NOT NULL,
                        `screen` TEXT NOT NULL,
                        `imagePath` TEXT NOT NULL,
                        PRIMARY KEY(`key`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * v14: watch history learns which completed rows are MARKERS.
         *
         * A mark ("Mark as Watched", a season chip) writes a completed row with
         * `durationMs = 1` and `positionMs = 0`; the Viewing Stats reads counted
         * it as a real finished episode, so a bulk-marked show reported hundreds
         * of finished episodes at a couple of minutes each and stamped a
         * completion day for every mark.
         *
         * The column is added with the entity's own default, and the rows
         * ALREADY on disk are classified once from the sentinel - the only
         * place the sentinel is ever used for classification. From here on the
         * mark paths set the flag themselves, because a playback completion
         * with an unknown duration can produce exactly the same 1 ms / 0
         * position shape and must keep counting.
         */
        private val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `watch_history` ADD COLUMN `markedWatched` " +
                        "INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "UPDATE `watch_history` SET `markedWatched` = 1 " +
                        "WHERE `isCompleted` = 1 AND `durationMs` <= 1 AND `positionMs` = 0"
                )
            }
        }

        /**
         * v15: the query indexes the audit asked for (P3 + P9).
         *
         * Two classes of read were scanning, and there is one migration for
         * both because a second version bump for indexes alone would double the
         * upgrade path on every device for no benefit:
         *
         *  - Home's Continue Watching / completed-series reads: they filter on
         *    isCompleted and sort by updatedAt (CW, launcher rail) or
         *    completedAt (the local "next up" candidates). ~13k completed rows
         *    on a long-lived account, re-queried on every progress write.
         *  - the cache tables: `(imdbId, mediaType)` on the detail-resolution
         *    path and `updatedAt` for the prunes, neither of which had ANY
         *    secondary index.
         *
         * Indexes only: no table is written, so this migration cannot lose a
         * row, and it runs once per history file (the profile-scoped builder
         * applies the same list).
         */
        private val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_watch_history_isCompleted_updatedAt` " +
                        "ON `watch_history` (`isCompleted`, `updatedAt`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_watch_history_isCompleted_completedAt` " +
                        "ON `watch_history` (`isCompleted`, `completedAt`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_imdb_resolution_cache_imdbId_mediaType` " +
                        "ON `imdb_resolution_cache` (`imdbId`, `mediaType`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_imdb_resolution_cache_updatedAt` " +
                        "ON `imdb_resolution_cache` (`updatedAt`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_watched_status_cache_updatedAt` " +
                        "ON `watched_status_cache` (`updatedAt`)"
                )
            }
        }

        /**
         * v16: the index the v15 cache pass missed.
         *
         * `tmdb_json_cache` is the one cache table that got none - and it is the
         * one the trim and the expiry scan both filter by `updatedAt` on, so
         * those reads paid a full-table scan on every launch for a cache that
         * only ever grows. Indexes only: no table is written, so this cannot
         * lose a row.
         */
        private val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_tmdb_json_cache_updatedAt` " +
                        "ON `tmdb_json_cache` (`updatedAt`)"
                )
            }
        }

        private val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `image_overrides` ADD COLUMN `source` TEXT NOT NULL DEFAULT 'tmdb'"
                )
                db.execSQL(
                    "ALTER TABLE `image_overrides` ADD COLUMN `remoteUrl` TEXT"
                )
            }
        }

        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sync_outbox` (
                        `id` TEXT NOT NULL,
                        `tableName` TEXT NOT NULL,
                        `keyColumn` TEXT NOT NULL,
                        `itemKey` TEXT NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        `enqueuedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }
    }
}
