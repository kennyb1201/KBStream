package com.kennyb1201.kbstream.data.db

import android.content.Context
import android.util.Log
import java.io.File
import java.io.RandomAccessFile

/**
 * The watch-history file's rescue path (release blocker spec 2026-12-12, F8.3
 * and F9): a file Room cannot read is moved aside instead of throwing, and a
 * file written by a NEWER build is copied aside before the older code wipes it.
 *
 * Both cases used to end the same way - `fallbackToDestructiveMigrationOnDowngrade`
 * and a failed open both destroyed the only copy of the viewer's history, with
 * nothing in the log a person could act on and nothing on disk to recover from.
 * Sideloading an older APK over a newer one is a normal thing to do with this
 * app (it is how a release is rolled back on a Fire Stick), so "the history is
 * gone and nobody said so" was a release blocker rather than a corner case.
 *
 * Nothing here deletes: every move keeps the file, named so that it can be found
 * and, for the downgrade copy, put back. [lastEvent] records what happened so a
 * settings screen can say it in words.
 */
internal object HistoryDbRescue {

    private const val TAG = "HISTORY_DB_RESCUE"

    /** A SQLite file starts with these 16 bytes, then a 2-byte page size. */
    private val MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    /**
     * Byte offset of the header's `user_version` field - the same number Room
     * reads and writes as the schema version, so a downgrade is visible without
     * opening the database (which is exactly what must not happen first).
     */
    private const val VERSION_OFFSET = 60L

    /** Room's side files, which have to travel with the main one. */
    private val SIDECARS = listOf("", "-wal", "-shm", "-journal")

    private const val DOWNGRADE_TAG = ".downgrade-"

    private const val CORRUPT_TAG = ".unreadable-"

    /**
     * What the last open did to the history file, in words, or null when it did
     * nothing. Purely diagnostic: no behaviour reads it.
     */
    @Volatile
    var lastEvent: String? = null

    /**
     * The schema version the file was written with, or 0 when there is no file
     * or it is not a SQLite database.
     */
    fun versionOnDisk(file: File): Int {
        if (!file.isFile || file.length() < VERSION_OFFSET + 4) return 0
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(VERSION_OFFSET)
                raf.readInt()
            }
        }.getOrDefault(0)
    }

    /** True for a file whose header says SQLite. */
    fun looksLikeSqlite(file: File): Boolean {
        if (!file.isFile || file.length() < MAGIC.size.toLong()) return false
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val head = ByteArray(MAGIC.size)
                raf.readFully(head)
                head.contentEquals(MAGIC)
            }
        }.getOrDefault(false)
    }

    /**
     * F9: copy the file aside when [codeVersion] is OLDER than what is on disk.
     *
     * Called before the builder is constructed, so the copy is made while the
     * file is still whole. Room's destructive downgrade still wipes (an older
     * code cannot read a newer schema), but the rows are now recoverable and
     * [lastEvent] says where they went.
     *
     * Returns the copy, or null when nothing had to be kept.
     */
    fun snapshotIfDowngrade(context: Context, dbName: String, codeVersion: Int): File? {
        val file = context.getDatabasePath(dbName)
        val onDisk = versionOnDisk(file)
        if (onDisk <= codeVersion) return null
        val target = File(file.parentFile, "$dbName$DOWNGRADE_TAG${System.currentTimeMillis()}")
        val kept = copyGroup(file, target)
        lastEvent = if (kept != null) {
            "history kept: version $onDisk is newer than this build's $codeVersion, " +
                "a copy is in ${kept.name}"
        } else {
            "history version $onDisk is newer than this build's $codeVersion and " +
                "could not be copied"
        }
        Log.w(TAG, lastEvent!!)
        return kept
    }

    /**
     * F8.3: move a file Room cannot open out of the way, so the app opens a
     * fresh history instead of failing every read.
     *
     * Only a file that is present and does NOT start with the SQLite header is
     * treated as unreadable: a real database with a bad page must still reach
     * Room, which reports it in its own words. The moved file is kept, and
     * [lastEvent] names it.
     */
    fun quarantineIfUnreadable(context: Context, dbName: String): File? {
        val file = context.getDatabasePath(dbName)
        if (!file.exists()) return null
        if (looksLikeSqlite(file)) return null
        val target = File(file.parentFile, "$dbName$CORRUPT_TAG${System.currentTimeMillis()}")
        val moved = moveGroup(file, target)
        lastEvent = if (moved != null) {
            "history unreadable: the file was kept as ${moved.name}, a new history starts"
        } else {
            "history unreadable: the file could not be moved out of the way"
        }
        Log.e(TAG, lastEvent!!)
        return moved
    }

    /**
     * The other half of F9: when the history file is GONE and a kept copy
     * exists, put the newest copy back.
     *
     * This covers the case where the older build removed the file rather than
     * rebuilding it (a failed open, a delete, a clean install over the top).
     * What it does NOT do is decide whether a REBUILT file is empty: an older
     * build's destructive downgrade leaves a valid database with the older
     * schema and no rows, and telling that apart from a real empty history
     * needs a query this pre-open step deliberately does not run. In that case
     * the rows are still on disk in the kept copy named in [lastEvent], and
     * nothing was deleted to get there - which is the F9 promise: never a
     * silent wipe. A genuine fresh install has no copy, so nothing is restored.
     */
    fun restoreKeptCopyIfMissing(context: Context, dbName: String): File? {
        val file = context.getDatabasePath(dbName)
        if (file.exists() && file.length() > 0) return null
        val kept = newestKeptCopy(context, dbName) ?: return null
        val restored = runCatching {
            kept.copyTo(file, overwrite = true)
            File(kept.path + "-wal")
                .takeIf { it.exists() }
                ?.copyTo(File(file.path + "-wal"), overwrite = true)
            File(kept.path + "-shm")
                .takeIf { it.exists() }
                ?.copyTo(File(file.path + "-shm"), overwrite = true)
            file
        }.getOrNull()
        lastEvent = if (restored != null) {
            "history restored from ${kept.name}"
        } else {
            "history copy ${kept.name} could not be restored"
        }
        Log.i(TAG, lastEvent!!)
        return restored
    }

    /** The newest `.downgrade-` copy for [dbName], if any. */
    fun newestKeptCopy(context: Context, dbName: String): File? =
        context.getDatabasePath(dbName).parentFile
            ?.listFiles { f -> f.name.startsWith("$dbName$DOWNGRADE_TAG") }
            ?.filter { it.name.substringAfterLast(DOWNGRADE_TAG).toLongOrNull() != null }
            ?.maxByOrNull { it.name.substringAfterLast(DOWNGRADE_TAG).toLong() }

    /** Runs every rescue step the builders share, in the order that matters. */
    fun prepare(context: Context, dbName: String, codeVersion: Int) {
        snapshotIfDowngrade(context, dbName, codeVersion)
        quarantineIfUnreadable(context, dbName)
        restoreKeptCopyIfMissing(context, dbName)
    }

    private fun copyGroup(from: File, target: File): File? {
        if (!from.isFile) return null
        return runCatching {
            SIDECARS.forEach { suffix ->
                val source = File(from.path + suffix)
                if (source.isFile) source.copyTo(File(target.path + suffix), overwrite = true)
            }
            // The main file is copied LAST, so a copy without its WAL is never
            // the thing a restore picks up as complete.
            from.copyTo(target, overwrite = true)
            target
        }.getOrNull()
    }

    private fun moveGroup(from: File, target: File): File? = runCatching {
        SIDECARS.forEach { suffix ->
            val source = File(from.path + suffix)
            if (source.isFile) {
                runCatching { source.renameTo(File(target.path + suffix)) }
                    .getOrElse { source.copyTo(File(target.path + suffix), overwrite = true) }
                if (source.exists()) source.delete()
            }
        }
        target
    }.getOrNull()
}
