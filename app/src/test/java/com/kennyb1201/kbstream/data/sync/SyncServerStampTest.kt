package com.kennyb1201.kbstream.data.sync

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F1 (release blocker spec 2026-12-11): the server stamps `updated_at`, and a
 * client clock can no longer gate a pull.
 *
 * Two failures came from the old shape. The flush sent `updated_at` from the
 * OUTBOX's enqueue time, i.e. the device clock - so a phone running fast stamped
 * rows into the future that every sibling's watermark then passed and never read
 * again - and an offline write could flush behind a sibling row that had already
 * moved the watermark past it. The fix has three halves, all pinned here:
 *
 *  1. the flush stops sending the column (the server trigger owns it);
 *  2. the SQL migration exists in the repo for Kenny to apply;
 *  3. the upgrade clears this device's pull watermarks exactly once, so rows
 *     already stranded behind an old cursor are read again.
 */
class SyncServerStampTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("not found walking up from user.dir: $relative")
    }

    @Test
    fun `the flush never sends updated_at`() {
        val source = repoFile("app/src/main/java/com/kennyb1201/kbstream/data/sync/SupabaseSync.kt")
            .readText()
        val start = source.indexOf("val bodies = ArrayList<JsonObject>(")
        assertTrue("flush body builder not found", start >= 0)
        val stop = source.indexOf("c.from(table).upsert", start)
        assertTrue("upsert after the body builder not found", stop > start)
        val body = source.substring(start, stop)
        assertFalse(
            "the client must not stamp updated_at - the server trigger owns it",
            body.contains("\"updated_at\"")
        )
        // The local enqueue time is still the outbox's own ordering key.
        assertTrue(
            "enqueuedAtMs stays local for ordering/coalescing",
            source.contains("enqueuedAtMs")
        )
    }

    @Test
    fun `the SQL migration forces the server stamp on every sync table`() {
        val sql = repoFile("docs/supabase_sync_server_stamp.sql").readText()
        assertTrue(
            "a BEFORE INSERT OR UPDATE trigger is what forces the column",
            sql.contains("before insert or update")
        )
        listOf(
            "sync_watch_history",
            "sync_watched_status",
            "sync_image_overrides",
            "sync_prefs"
        ).forEach { table ->
            assertTrue("$table needs the trigger", sql.contains("on public.$table"))
        }
        assertTrue("the trigger assigns the server clock", sql.contains("new.updated_at := now()"))
    }

    @Test
    fun `the one-time reset runs exactly once per version`() {
        assertTrue("an install with no marker resets", SyncWatermarkReset.shouldReset(0))
        assertTrue(
            "a pre-F1 device resets",
            SyncWatermarkReset.shouldReset(SyncWatermarkReset.VERSION - 1)
        )
        assertFalse(
            "a device that already reset never does it again",
            SyncWatermarkReset.shouldReset(SyncWatermarkReset.VERSION)
        )
        assertFalse(
            "and a newer marker is still a no-op",
            SyncWatermarkReset.shouldReset(SyncWatermarkReset.VERSION + 1)
        )
    }

    @Test
    fun `the wiring resets before the first pull and reports who stamps`() {
        val source = repoFile("app/src/main/java/com/kennyb1201/kbstream/data/sync/SupabaseSync.kt")
            .readText()
        assertTrue(
            "the upgrade step must exist",
            source.contains("private fun applyWatermarkStampUpgrade")
        )
        val resetCall = source.indexOf("applyWatermarkStampUpgrade(context)")
        val clientCall = source.indexOf("startClient(context)")
        // The definition's own line is checked first, so start the search at the
        // launch block that calls both (1-based text, `init` contains it).
        val launch = source.indexOf("hydrateOutbox()")
        assertTrue("startup launch not found", launch >= 0)
        assertTrue(
            "it has to run before the client (and therefore the first pull)",
            resetCall in (launch + 1) until clientCall
        )
        assertTrue("it clears the watermarks", source.contains("clearPullWatermarks(context)"))
        assertTrue(
            "the version marker is written",
            source.contains("SyncWatermarkReset.PREF_KEY, SyncWatermarkReset.VERSION")
        )
        assertTrue(
            "and the diagnostics line is buildable",
            SyncWatermarkReset.line(reset = true) ==
                "sync.watermark reset=true serverStamp=trigger"
        )
    }

    @Test
    fun `diagnostics print the watermark line`() {
        val diagnostics = repoFile("app/src/main/java/com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")
            .readText()
        assertTrue(
            "a paste must say whether the repair ran",
            diagnostics.contains("SupabaseSync.watermarkDiagnostic(context)")
        )
    }
}
