package com.kennyb1201.kbstream.data.iptv

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Spec kbstream-guide-size-fix: the streamed XMLTV path has no total
 * decompressed-byte ceiling, playlists stream line by line, and the importer
 * bounds fields/storage instead.
 */
class GuideSizeFixContractTest {

    @Test
    fun `xmltv path has no decompressed byte ceiling`() {
        val http = source("com/kennyb1201/kbstream/data/iptv/IptvHttpClient.kt")
        assertFalse("no guide byte cap constant", http.contains("MAX_GUIDE_BYTES"))
        assertFalse("no capped stream wrapper", http.contains("CappedInputStream"))
        assertFalse("no playlist total-byte cap", http.contains("MAX_PLAYLIST_BYTES"))
        assertTrue("Xumo page keeps a real page cap", http.contains("MAX_XUMO_PAGE_BYTES"))
        assertFalse(
            "XMLTV block passes the stream directly",
            http.substringAfter("internal suspend fun <T> streamXmltvWithRetry(")
                .substringBefore("private suspend fun <T> withCancellableCall(")
                .contains("CappedInputStream")
        )
        val repo = source("com/kennyb1201/kbstream/data/iptv/IptvRepository.kt")
        assertFalse("stale 10-100 MB guide claim is gone", repo.contains("10-100 MB guide"))
        assertTrue("playlist load streams", repo.contains("streamPlaylistWithRetry("))
    }

    @Test
    fun `importer bounds fields stats and storage`() {
        val importer = source("com/kennyb1201/kbstream/data/iptv/XmltvImporter.kt")
        assertTrue(importer.contains("GUIDE_STORAGE_RESERVE_BYTES"))
        assertTrue(importer.contains("GuideStorageException"))
        assertTrue(importer.contains("MAX_ID_CHARS = 512"))
        assertTrue(importer.contains("MAX_DISPLAY_NAME_CHARS = 1024"))
        assertTrue(importer.contains("MAX_TITLE_CHARS = 1024"))
        assertTrue(importer.contains("MAX_CATEGORY_CHARS = 1024"))
        assertTrue(importer.contains("MAX_ICON_URL_CHARS = 4096"))
        assertTrue(importer.contains("MAX_DESCRIPTION_READ_CHARS = 8192"))
        assertTrue(importer.contains("val bytesRead: Long = 0L"))
        assertTrue(importer.contains("val truncatedFields: Int = 0"))
        assertTrue(importer.contains("decompressedBytes="))
        assertTrue(importer.contains("truncatedFields="))
        assertTrue(importer.contains("checkStorageGuard(\"promotion\")"))
        val reader = source("com/kennyb1201/kbstream/data/iptv/BoundedXmltvFieldReader.kt")
        assertTrue("fields are bounded before parser materializes them", reader.contains("class BoundedXmltvFieldReader"))
    }

    @Test
    fun `streaming playlist parser reads over 32 MiB plain and gzip without materializing it`() {
        val targetBytes = 33L * 1024 * 1024
        val chunk = ("# comment " + "x".repeat(60_000) + "\n").toByteArray()
        val tail =
            ("#EXTINF:-1 tvg-id=\"ch1\",Channel One\n" +
                "https://stream.example/ch1.m3u8\n").toByteArray()
        val repeatCount = ((targetBytes / chunk.size) + 1).toInt()

        val parser = M3uParser()
        val plain = parser.parse(generatedStream(chunk, repeatCount, tail))
        assertTrue("plain playlist streamed past 32 MiB", parser.sawM3uMarker)
        assertTrue(plain.channels.any { it.name == "Channel One" })

        val gzipBytes = run {
            val out = ByteArrayOutputStream()
            GZIPOutputStream(out, 64 * 1024).use { gzip ->
                gzip.write("#EXTM3U\n".toByteArray())
                repeat(repeatCount) { gzip.write(chunk) }
                gzip.write(tail)
            }
            out.toByteArray()
        }
        val gzipParser = M3uParser()
        val gzipped = GZIPInputStream(ByteArrayInputStream(gzipBytes), 64 * 1024).use { input ->
            gzipParser.parse(input)
        }
        assertTrue("gzip playlist streamed past 32 MiB", gzipParser.sawM3uMarker)
        assertTrue(gzipped.channels.any { it.name == "Channel One" })
    }

    @Test
    fun `guide stream reaches past 150 MiB plain and raw gzip without a permanent exception`() {
        val target = 151L * 1024 * 1024
        listOf(false, true).forEach { gzip ->
            val payload =
                ("<tv><!-- " + "x".repeat(60_000) + " -->").toByteArray()
            val total = runCatching {
                runBlocking {
                    fetchGeneratedGuide(
                        totalBytes = target,
                        chunk = payload,
                        gzip = gzip
                    )
                }
            }.getOrThrow()
            assertTrue("gzip=$gzip read $total bytes past 150 MiB", total > target)
        }
    }

    private suspend fun fetchGeneratedGuide(
        totalBytes: Long,
        chunk: ByteArray,
        gzip: Boolean
    ): Long {
        // The wire is synthetic: a real loopback socket carrying 150 MiB timed
        // out on CI before the first byte arrived. The interceptor still hands
        // streamXmltvWithRetry a real ResponseBody, so the no-ceiling path and
        // the raw-gzip magic sniff run unchanged.
        val client = syntheticGuideClient(totalBytes, chunk, gzip)
        var read = 0L
        val result = IptvHttpClient.streamXmltvWithRetry(
            client,
            "http://127.0.0.1/guide.xml"
        ) { stream, _ ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                read += count
            }
            read
        }
        return (result as IptvHttpClient.XmltvFetch.Streamed<Long>).value
    }

    private fun syntheticGuideClient(
        totalBytes: Long,
        chunk: ByteArray,
        gzip: Boolean
    ): OkHttpClient {
        val body: ResponseBody = if (gzip) {
            val compressed = ByteArrayOutputStream()
            GZIPOutputStream(compressed, 64 * 1024).use { gz ->
                var written = 0L
                while (written <= totalBytes) {
                    gz.write(chunk)
                    written += chunk.size
                }
            }
            compressed.toByteArray().toResponseBody("application/xml".toMediaType())
        } else {
            val bodyBytes = totalBytes + chunk.size
            object : ResponseBody() {
                override fun contentType() = "application/xml".toMediaType()

                override fun contentLength(): Long = -1L

                override fun source(): BufferedSource = object : Source {
                    private var remaining = bodyBytes
                    private var offset = 0

                    override fun read(sink: Buffer, byteCount: Long): Long {
                        if (remaining <= 0L) return -1L
                        val count = minOf(
                            byteCount,
                            remaining,
                            (chunk.size - offset).toLong()
                        ).toInt()
                        if (count <= 0) return 0L
                        sink.write(chunk, offset, count)
                        offset += count
                        remaining -= count
                        if (offset == chunk.size) offset = 0
                        return count.toLong()
                    }

                    override fun timeout(): Timeout = Timeout.NONE

                    override fun close() = Unit
                }.buffer()
            }
        }
        return IptvHttpClient.create().newBuilder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body)
                    .build()
            }
            .build()
    }

    private fun generatedStream(
        chunk: ByteArray,
        repeatCount: Int,
        tail: ByteArray
    ): InputStream = object : InputStream() {
        private val prefix = "#EXTM3U\n".toByteArray()
        private var phase = 0
        private var repeatsLeft = repeatCount
        private var offset = 0
        private var current: ByteArray = prefix

        override fun read(): Int {
            val byte = ByteArray(1)
            val count = read(byte, 0, 1)
            return if (count < 0) -1 else byte[0].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            advance()
            if (current.isEmpty()) return -1
            val count = minOf(len, current.size - offset)
            System.arraycopy(current, offset, b, off, count)
            offset += count
            if (offset >= current.size) {
                offset = 0
                when (phase) {
                    0 -> {
                        phase = 1
                        current = chunk
                    }
                    1 -> {
                        if (repeatsLeft > 0) {
                            repeatsLeft--
                            if (repeatsLeft == 0) {
                                phase = 2
                                current = tail
                            }
                        }
                    }
                    2 -> {
                        phase = 3
                        current = ByteArray(0)
                    }
                }
            }
            return count
        }

        private fun advance() {
            if (offset < current.size) return
            if (phase == 0 && current === prefix) {
                offset = 0
                phase = 1
                current = chunk
            }
        }
    }

    private fun source(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, path)
                    assertTrue("source missing: $file", file.isFile)
                    return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }
}
