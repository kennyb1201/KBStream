package com.kennyb1201.kbstream.data.iptv

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.data.iptv.db.IptvDao
import com.kennyb1201.kbstream.data.iptv.db.IptvDatabase
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A6: generated streaming XMLTV fixtures larger than the old 150 MiB ceiling
 * import and promote, plain and raw gzip, without materializing the document in
 * memory.
 */
@RunWith(AndroidJUnit4::class)
class GuideLargeImportTest {

    private val guideUrl = "https://large-guide.example/epg.xml"

    private lateinit var db: IptvDatabase
    private lateinit var dao: IptvDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, IptvDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.iptvDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `plain and raw gzip guides past 150 MiB import and promote`() = runBlocking {
        val now = System.currentTimeMillis()
        val windowStart = now - 15 * 60_000L
        val windowEnd = now + 45 * 60_000L
        val start = xmltvDate(windowStart)
        val end = xmltvDate(windowEnd)
        val prefix =
            ("<?xml version=\"1.0\" encoding=\"UTF-8\"?><tv>" +
                "<channel id=\"skip\"><display-name>Unmatched</display-name></channel>").toByteArray()
        val padding = ("x".repeat(2000))
        val block =
            ("<programme channel=\"skip\" pad=\"$padding\"><title>x</title></programme>")
                .toByteArray()
        val tail =
            ("<channel id=\"ch0\"><display-name>Channel 0</display-name></channel>" +
                "<programme channel=\"ch0\" start=\"$start\" stop=\"$end\">" +
                "<title>Kept</title></programme></tv>").toByteArray()
        val target = 150L * 1024 * 1024 + 64 * 1024
        val repeats = ((target / block.size) + 1).toInt()

        listOf(false, true).forEach { gzip ->
            val input: InputStream = if (gzip) {
                val compressed = ByteArrayOutputStream()
                GZIPOutputStream(compressed, 64 * 1024).use { out ->
                    out.write(prefix)
                    repeat(repeats) { out.write(block) }
                    out.write(tail)
                }
                ByteArrayInputStream(compressed.toByteArray())
            } else {
                repeatingXml(prefix, block, repeats, tail)
            }
            val importer = XmltvImporter(
                daoProvider = { dao },
                playlistMatchKeys = setOf(epgLookupKey("ch0"))
            )
            val stats = importer.import(
                sourceUrl = guideUrl,
                input = input,
                windowStartMs = windowStart,
                windowEndMs = windowEnd,
                resume = null,
                checkpoint = null
            )

            assertFalse("gzip=$gzip must not be refused as empty", stats.emptyFeedKeptLive)
            assertFalse("gzip=$gzip must not be refused as shrink", stats.shrinkGuardKeptLive)
            assertTrue(
                "gzip=$gzip decompressed bytes ${stats.bytesRead} must exceed 150 MiB",
                stats.bytesRead > 150L * 1024 * 1024
            )
            assertTrue("gzip=$gzip kept its programme", stats.keptPrograms >= 1)
            assertEquals(
                "gzip=$gzip promoted rows",
                stats.keptPrograms,
                dao.countProgramsForSourceInWindow(guideUrl, windowStart, windowEnd)
            )
        }
    }

    @Test
    fun `low storage fails typed and keeps the live guide`() = runBlocking {
        val now = System.currentTimeMillis()
        val windowStart = now - 15 * 60_000L
        val windowEnd = now + 45 * 60_000L
        val start = xmltvDate(windowStart)
        val end = xmltvDate(windowEnd)
        fun xml(title: String) =
            ("<?xml version=\"1.0\" encoding=\"UTF-8\"?><tv>" +
                "<channel id=\"ch0\"><display-name>Channel 0</display-name></channel>" +
                "<programme channel=\"ch0\" start=\"$start\" stop=\"$end\">" +
                "<title>$title</title></programme></tv>").byteInputStream()

        val normal = XmltvImporter(daoProvider = { dao })
        val first = normal.import(
            sourceUrl = guideUrl,
            input = xml("Live"),
            windowStartMs = windowStart,
            windowEndMs = windowEnd,
            resume = null,
            checkpoint = null
        )
        assertEquals(1, first.keptPrograms)

        val lowStorage = XmltvImporter(
            daoProvider = { dao },
            usableSpaceBytes = { 1L },
            storageReserveBytes = GUIDE_STORAGE_RESERVE_BYTES
        )
        val failed = runCatching {
            lowStorage.import(
                sourceUrl = guideUrl,
                input = xml("Replacement"),
                windowStartMs = windowStart,
                windowEndMs = windowEnd,
                resume = null,
                checkpoint = null
            )
        }.exceptionOrNull()

        assertTrue("low storage is a typed storage failure", failed is GuideStorageException)
        assertEquals(
            "the live guide is untouched",
            1,
            dao.countProgramsForSourceInWindow(guideUrl, windowStart, windowEnd)
        )
        assertEquals(
            "staged rows were swept",
            0,
            dao.countChannelsForSource("$guideUrl@importing")
        )
    }

    private fun repeatingXml(
        prefix: ByteArray,
        block: ByteArray,
        repeats: Int,
        tail: ByteArray
    ): InputStream = object : InputStream() {
        private var phase = 0
        private var repeatsLeft = repeats
        private var current: ByteArray = prefix
        private var offset = 0

        override fun read(): Int {
            val byte = ByteArray(1)
            val n = read(byte, 0, 1)
            return if (n < 0) -1 else byte[0].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (offset >= current.size) {
                when (phase) {
                    0 -> {
                        phase = 1
                        current = block
                    }
                    1 -> {
                        repeatsLeft--
                        current = if (repeatsLeft <= 0) {
                            phase = 2
                            tail
                        } else {
                            block
                        }
                    }
                    else -> return -1
                }
                offset = 0
            }
            val count = minOf(len, current.size - offset)
            System.arraycopy(current, offset, b, off, count)
            offset += count
            return count
        }
    }

    private fun xmltvDate(atMs: Long): String =
        XMLTV_UTC.format(Instant.ofEpochMilli(atMs))

    private companion object {
        val XMLTV_UTC: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC)
    }
}
