package com.kennyb1201.kbstream.data.debrid

import com.kennyb1201.kbstream.data.reporting.TorBoxDiagnostics
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TorBox cloud reads survive a large account, keep earlier pages, and name
 * the failed leg and reason in one diagnostics paste.
 */
class TorBoxCloudReadRecoveryTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    @Test
    fun `no guessed response byte ceiling remains in TorBox reads`() {
        val client = source("com/kennyb1201/kbstream/data/debrid/TorBoxClient.kt")
        assertFalse("TorBoxClient must not keep MAX_RESPONSE_BYTES", client.contains("MAX_RESPONSE_BYTES"))
        assertFalse("TorBoxClient must not fail on a guessed body cap", client.contains("body exceeded cap"))
        val resolve = source("com/kennyb1201/kbstream/data/debrid/TorBoxResolve.kt")
        assertTrue(
            "TorBoxResolve streams its small requestdl bodies through a live byte cap",
            resolve.contains("private fun readBodyCapped(") &&
                resolve.contains("MAX_RESPONSE_BYTES - total")
        )
        assertTrue(
            "the list walks keep accumulated pages and mark truncation on a later-page failure",
            client.contains("if (out.isNotEmpty()) truncated = true") &&
                client.contains("return result.copy(failure = failure, pagesRead = pages)")
        )
        assertTrue(
            "the cache records per-leg failure, and the dialog sends outcome plus age to diagnostics",
            source("com/kennyb1201/kbstream/data/debrid/TorBoxCloudPicker.kt")
                .contains("lastTorrentFailure = page?.failure ?: if (page == null)") &&
                source("com/kennyb1201/kbstream/ui/settings/TorBoxCloudListDialog.kt")
                    .contains("torrentRead = TorBoxCloudCache.torrentReadOutcome()") &&
                source("com/kennyb1201/kbstream/ui/settings/TorBoxCloudListDialog.kt")
                    .contains("webRead = TorBoxCloudCache.webReadOutcome()")
        )
    }

    @Test
    fun `adaptive page size shrinks the next page from the measured page bytes`() {
        // A pack-heavy 1000-row page measured above 8 MiB: the old cap failed
        // here; the adaptive walk targets half the measured page and derives
        // the next limit from the measured bytes per row.
        val firstPageBytes = 10L * 1024L * 1024L
        val firstTarget = (firstPageBytes / 2).coerceAtLeast(1L)
        assertEquals(
            500,
            TorBoxClient.nextCloudPageLimit(
                currentLimit = 1000,
                rawSize = 1000,
                pageBytes = firstPageBytes,
                targetBytes = firstTarget
            )
        )
        assertEquals(
            "a measured 500-row page keeps the 500-row limit",
            500,
            TorBoxClient.nextCloudPageLimit(
                currentLimit = 1000,
                rawSize = 500,
                pageBytes = firstPageBytes / 2,
                targetBytes = firstTarget
            )
        )
        assertEquals(
            "zero-sized measurements cannot divide by zero",
            1000,
            TorBoxClient.nextCloudPageLimit(1000, 1000, 0L, firstTarget)
        )
    }

    @Test
    fun `failure labels carry route page outcome pages and bytes only`() {
        val failure = TorBoxClient.CloudReadFailure(
            route = "mylist",
            page = 8,
            outcome = "http-500",
            httpCode = 500,
            pagesAccumulated = 7,
            bodyBytes = 1234L
        )
        val label = failure.label()
        assertTrue(label.contains("route=mylist"))
        assertTrue(label.contains("page=8"))
        assertTrue(label.contains("outcome=http-500"))
        assertTrue(label.contains("http=500"))
        assertTrue(label.contains("pages=7"))
        assertTrue(label.contains("bytes=1234"))
        assertFalse(label.contains("Bearer"))
        assertFalse(label.contains("token"))
        assertFalse(label.contains("key"))
    }

    @Test
    fun `cloud diagnostics line carries both leg outcomes and their ages`() {
        TorBoxDiagnostics.reset()
        try {
            val torrent = "fail(route=mylist page=8 outcome=http-500 http=500 pages=7 bytes=1234) " +
                "age=2s cache_age=15s"
            val web = "ok age=1s cache_age=1s"
            TorBoxDiagnostics.cloud(
                items = 23,
                torrents = 0,
                webdlCount = 23,
                bytes = 4096L,
                delete = "-",
                torrentRead = torrent,
                webRead = web
            )
            val line = TorBoxDiagnostics.lines().single { it.startsWith("torbox.cloud") }
            assertTrue(line.contains("items=23 torrents=0 webdl=23"))
            assertTrue(line.contains("torrent_read=$torrent"))
            assertTrue(line.contains("webdl_read=$web"))
        } finally {
            TorBoxDiagnostics.reset()
        }
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }
}
