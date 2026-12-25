package com.kennyb1201.kbstream.data.iptv

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.data.iptv.db.IptvDatabase
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** B1/C2 runtime: live progress and importer counters move during a real import. */
@RunWith(AndroidJUnit4::class)
class GuideImportWedgeRuntimeTest {

    private val guideUrl = "https://wedge.example/epg.xml"

    private lateinit var db: IptvDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, IptvDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        GuideImportProgress.finish()
        XmltvImporter.resetLiveCut(guideUrl)
        db.close()
    }

    @Test
    fun `bytes and rows publish during an import and the live cut is not stale zeros`() = runBlocking {
        val now = System.currentTimeMillis()
        val windowStart = now - 15 * 60_000L
        val windowEnd = now + 45 * 60_000L
        val xml = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><tv>")
            append("<channel id=\"ch0\"><display-name>Channel 0</display-name></channel>")
            repeat(1_500) { index ->
                // Distinct channel/start pairs so the importer's dedupe keeps
                // every row, and every programme stays inside the window.
                val progStart = windowStart + index * 2_000L
                val progEnd = progStart + 2_000L
                val start = XMLTV_UTC.format(Instant.ofEpochMilli(progStart))
                val end = XMLTV_UTC.format(Instant.ofEpochMilli(progEnd))
                append("<programme channel=\"ch0\" start=\"$start\" stop=\"$end\">")
                append("<title>Programme $index</title></programme>")
            }
            append("</tv>")
        }
        assertTrue("fixture must pass at least one 128 KiB publish window", xml.length > 131_072)

        GuideImportProgress.begin(sourceCount = 1, startedAtMs = now)
        XmltvImporter.resetLiveCut(guideUrl)
        val importer = XmltvImporter(daoProvider = { db.iptvDao() })
        val stats = importer.import(
            sourceUrl = guideUrl,
            input = xml.byteInputStream(),
            windowStartMs = windowStart,
            windowEndMs = windowEnd,
            resume = null,
            checkpoint = null
        )
        assertEquals(1_500, stats.keptPrograms)
        assertEquals(1_500, stats.parsedPrograms)

        val state = GuideImportProgress.state.value
        assertTrue("progress bytes moved past zero", (state?.bytesRead ?: 0L) > 0L)
        assertEquals("rows publish on batch flush", 1_500, state?.rowsParsed)

        val live = XmltvImporter.liveCut(guideUrl)
        assertTrue("live cut exists even outside pass state", live != null)
        assertEquals("live raw rows match the parse", 1_500, live?.rowsParsed)
        assertTrue("live raw bytes are not stale zeros", (live?.bytesRead ?: 0L) > 131_072L)
    }

    private companion object {
        val XMLTV_UTC: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC)
    }
}
