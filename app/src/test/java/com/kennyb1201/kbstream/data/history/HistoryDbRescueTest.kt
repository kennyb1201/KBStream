package com.kennyb1201.kbstream.data.history

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.data.db.HistoryDbRescue
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * F8.3 and F9 (release blocker spec 2026-12-12) against real files.
 *
 * Two ways the watch history used to disappear with nothing said:
 *
 *  - F8.3, an open failure. A file Room cannot read (a half-written download, a
 *    file the device filled up mid-write) threw on every read for the rest of the
 *    install's life, and nothing moved it out of the way.
 *  - F9, a downgrade. Installing an older APK over a newer one - how a release is
 *    rolled back on a Fire Stick - made Room wipe the file, because the older
 *    code cannot read the newer schema. Reasonable, but the only copy of the
 *    viewer's history went with it.
 *
 * The pin here is the promise: nothing is deleted, and the file a newer build
 * wrote comes back when that build returns. The bytes are read from the SQLite
 * header (offset 60), so the decision is made without opening the database.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = HistoryDbRescueTest.NoopApplication::class)
class HistoryDbRescueTest {

    /** Keeps MainApplication (and its keystore work) out of a file test. */
    class NoopApplication : Application()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val dbName = "kbstream_watch_history"

    private val dbFile: File get() = context.getDatabasePath(dbName)

    @Before
    fun clean() {
        HistoryDbRescue.lastEvent = null
        dbFile.parentFile?.listFiles()?.forEach { runCatching { it.delete() } }
    }

    // ── F9: the downgrade copy ─────────────────────────────────────────

    @Test
    fun `a file from a newer build is copied before the older code opens it`() {
        writeSqliteFile(dbFile, version = 99)

        val kept = HistoryDbRescue.snapshotIfDowngrade(context, dbName, codeVersion = 16)

        assertNotNull("a newer file must be kept, never wiped in silence", kept)
        val copy = kept!!
        assertTrue("the copy is on disk", copy.isFile)
        assertEquals("the copy is the file that was there", 99, HistoryDbRescue.versionOnDisk(copy))
        assertTrue("the original is still where Room will look", dbFile.isFile)
        assertTrue(
            "the record says which version it was: ${HistoryDbRescue.lastEvent}",
            HistoryDbRescue.lastEvent.orEmpty().contains("99")
        )
    }

    @Test
    fun `a file from the same or an older build needs no copy`() {
        writeSqliteFile(dbFile, version = 16)
        assertNull(
            "an upgrade is the migration list's job, not a copy",
            HistoryDbRescue.snapshotIfDowngrade(context, dbName, codeVersion = 16)
        )

        writeSqliteFile(dbFile, version = 12)
        assertNull(HistoryDbRescue.snapshotIfDowngrade(context, dbName, codeVersion = 16))
        assertNull("nothing was written beside it", HistoryDbRescue.newestKeptCopy(context, dbName))
    }

    @Test
    fun `an install with no history file keeps nothing`() {
        assertNull(HistoryDbRescue.snapshotIfDowngrade(context, dbName, codeVersion = 16))
        assertNull(HistoryDbRescue.lastEvent)
    }

    // ── F9: the round trip back ────────────────────────────────────────

    @Test
    fun `the kept copy comes back when an older build has left an empty file`() {
        // The older build's wipe: a database with nothing in it.
        writeSqliteFile(dbFile, version = 16)
        // The copy the newer build left behind before it was replaced.
        val kept = File(dbFile.parentFile, "$dbName.downgrade-1000")
        writeSqliteFile(kept, version = 16)
        dbFile.delete()

        val restored = HistoryDbRescue.restoreKeptCopyIfMissing(context, dbName)

        assertNotNull("a missing history must be put back from the copy", restored)
        assertTrue("the history file is on disk again", dbFile.isFile)
        assertEquals(
            "and it is the copy, not a fresh file",
            kept.readBytes().toList(),
            dbFile.readBytes().toList()
        )
    }

    @Test
    fun `a real history with rows is never overwritten by an old copy`() {
        writeSqliteFile(dbFile, version = 16)
        val original = dbFile.readBytes()
        writeSqliteFile(File(dbFile.parentFile, "$dbName.downgrade-1000"), version = 15)

        assertNull(HistoryDbRescue.restoreKeptCopyIfMissing(context, dbName))
        assertEquals("the live file stands", original.toList(), dbFile.readBytes().toList())
    }

    @Test
    fun `a fresh install restores nothing`() {
        assertNull(HistoryDbRescue.restoreKeptCopyIfMissing(context, dbName))
        assertFalse("and creates no file of its own", dbFile.exists())
    }

    // ── F8.3: the open-failure escape ──────────────────────────────────

    @Test
    fun `a file Room cannot read is moved aside, never deleted`() {
        dbFile.parentFile?.mkdirs()
        val garbage = "this is not a database".toByteArray()
        dbFile.writeBytes(garbage)

        val moved = HistoryDbRescue.quarantineIfUnreadable(context, dbName)

        assertNotNull("a file that is not SQLite must be moved out of the way", moved)
        val keptFile = moved!!
        assertFalse("Room must not be handed it again", dbFile.exists())
        assertTrue("but it is kept, not deleted", keptFile.isFile)
        assertEquals("with its bytes intact", garbage.toList(), keptFile.readBytes().toList())
        assertTrue(
            "and the record names it: ${HistoryDbRescue.lastEvent}",
            HistoryDbRescue.lastEvent.orEmpty().contains(keptFile.name)
        )
    }

    @Test
    fun `a real database is left alone`() {
        writeSqliteFile(dbFile, version = 16)
        assertNull(
            "a readable file is Room's to report, not ours to move",
            HistoryDbRescue.quarantineIfUnreadable(context, dbName)
        )
        assertTrue(dbFile.isFile)
    }

    @Test
    fun `a missing file is not an error`() {
        assertNull(HistoryDbRescue.quarantineIfUnreadable(context, dbName))
        assertNull(HistoryDbRescue.lastEvent)
    }

    /**
     * The escape through the real builder: the profile handle opens a fresh
     * history over a file Room could not read, and the row it writes is there.
     */
    @Test
    fun `the profile database still opens when its file is unreadable`() = runBlocking {
        // openForProfile files a profile's history as "<profileId>.<base>".
        val scoped = context.getDatabasePath("kid.kbstream_watch_history")
        scoped.parentFile?.mkdirs()
        scoped.writeBytes("truncated".toByteArray())

        val db = WatchHistoryDatabase.openForProfile(context, "kid")
        try {
            db.watchHistoryDao().upsertRaw(
                WatchHistoryEntity(
                    id = "tt1:1:1",
                    parentId = "tt1",
                    type = "episode",
                    name = "Pilot",
                    poster = null,
                    streamUrl = null,
                    positionMs = 60_000L,
                    durationMs = 1_200_000L,
                    updatedAt = 5L
                )
            )
            assertEquals(
                "the row lands in the fresh history",
                1,
                db.watchHistoryDao().getAllRowsPaged(10000, 0).size
            )
        } finally {
            db.close()
        }
        assertTrue(
            "the unreadable file is kept beside the new one: ${HistoryDbRescue.lastEvent}",
            scoped.parentFile!!.listFiles()!!
                .any { it.name.startsWith("kid.kbstream_watch_history.unreadable-") }
        )
    }

    private fun writeSqliteFile(file: File, version: Int) {
        file.parentFile?.mkdirs()
        val bytes = ByteArray(100)
        "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII).copyInto(bytes)
        bytes[60] = (version ushr 24).toByte()
        bytes[61] = (version ushr 16).toByte()
        bytes[62] = (version ushr 8).toByte()
        bytes[63] = version.toByte()
        file.writeBytes(bytes)
    }
}
