package com.kennyb1201.kbstream.data.iptv

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B4 benchmark fixture at the field guide's scale: >150 MiB decompressed,
 * ~16k channels, hundreds of thousands of programmes, raw gzip. The char-at-a-
 * time reader stack misses this budget; the bulk-copy fast path must pass it.
 */
class GuideImportThroughputTest {

    @Test
    fun `keeps-scale gzip guide parses within the fast-path budget`() {
        val channels = 16_000
        val programmes = 220_000
        val pad = "x".repeat(800)
        val padBytes = pad.toByteArray(Charsets.US_ASCII)
        val prefix = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><tv>"
        val start = "20261225120000 +0000"
        val stop = "20261225130000 +0000"

        val compressed = ByteArrayOutputStream()
        var decompressedBytes = 0L
        GZIPOutputStream(compressed, 64 * 1024).use { gzip ->
            fun writeText(text: String) {
                val bytes = text.toByteArray(Charsets.US_ASCII)
                gzip.write(bytes)
                decompressedBytes += bytes.size
            }
            writeText(prefix)
            for (i in 0 until channels) {
                writeText(
                    "<channel id=\"ch$i\"><display-name>Channel $i</display-name></channel>"
                )
            }
            for (i in 0 until programmes) {
                writeText(
                    "<programme channel=\"ch${i % channels}\" start=\"$start\" " +
                        "stop=\"$stop\" pad=\""
                )
                gzip.write(padBytes)
                decompressedBytes += padBytes.size
                writeText("\"><title>Programme $i</title></programme>")
            }
            writeText("</tv>")
        }
        assertTrue(
            "fixture is larger than 150 MiB decompressed: $decompressedBytes",
            decompressedBytes > 150L * 1024 * 1024
        )

        val caps = mapOf(
            "id" to 512,
            "display-name" to 1024,
            "title" to 1024,
            "category" to 1024,
            "desc" to 8192
        )
        val gzipBytes = compressed.toByteArray()
        val startedNs = System.nanoTime()
        var charsRead = 0L
        GZIPInputStream(ByteArrayInputStream(gzipBytes), 64 * 1024).use { raw ->
            BoundedXmltvFieldReader(
                delegate = XmltvEntitySanitizingReader(InputStreamReader(raw, Charsets.UTF_8)),
                caps = caps,
                onTruncated = {}
            ).use { reader ->
                val buffer = CharArray(64 * 1024)
                while (true) {
                    val read = reader.read(buffer, 0, buffer.size)
                    if (read < 0) break
                    charsRead += read
                }
            }
        }
        val elapsedMs = (System.nanoTime() - startedNs) / 1_000_000L
        assertTrue("all decompressed chars were parsed: $charsRead", charsRead > 150L * 1024 * 1024)
        assertTrue(
            "parse took ${elapsedMs}ms (budget 20000ms) for $charsRead chars",
            elapsedMs < 20_000L
        )
    }
}
