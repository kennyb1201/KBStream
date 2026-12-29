package com.kennyb1201.kbstream.data.iptv

import java.io.File
import java.io.IOException
import java.io.StringReader
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.xmlpull.v1.XmlPullParserException

/**
 * Spec kbstream-guide-import-wedge-fix: a manual recovery press displaces a
 * wedged import instead of joining it, bounded join + cancellation make the
 * corpse harmless, progress and the watchdog heartbeat move on real work, and
 * permanent failures fail once with an honest last-run disposition.
 */
class GuideImportWedgeFixContractTest {

    private val vm by lazy { source(VM) }
    private val repository by lazy { source(REPOSITORY) }
    private val importer by lazy { source(IMPORTER) }
    private val progress by lazy { source(PROGRESS) }
    private val watchdog by lazy { source(WATCHDOG) }
    private val worker by lazy { source(WORKER) }
    private val http by lazy { source(HTTP) }
    private val bounded by lazy { source(BOUNDED) }
    private val sanitizer by lazy { source(SANITIZER) }

    @Test
    fun `manual recovery displaces while automatic refresh still joins`() {
        assertTrue(
            "the repository has a dedicated displacement flag",
            repository.contains("displaceActive: Boolean = false") &&
                repository.contains("if (displaceActive) {") &&
                repository.contains("displaced = activeImportJobs.remove(requestKey)")
        )
        assertTrue(
            "ordinary callers still join",
            repository.contains("joinActiveImport: Boolean = true") &&
                repository.contains("if (joinActiveImport) {") &&
                repository.contains("GUIDE IMPORT JOIN")
        )
        assertTrue(
            "the ViewModel threads the recovery displacement flag",
            vm.contains("displaceActive = forceFresh") &&
                vm.contains("displaceActive = displaceActive") &&
                vm.contains("launchGuideImport(forceFresh = true)")
        )
        val button = vm.substringAfter("fun importGuide() {")
            .substringBefore("private fun launchGuideImport")
        assertTrue(
            "the button still launches through the shared recovery path",
            button.contains("launchGuideImport(forceFresh = true)")
        )
    }

    @Test
    fun `the previous pass join is bounded and opens progress plus watchdog first`() {
        val launcher = vm.substringAfter("private fun launchGuideImport(forceFresh: Boolean = false) {")
            .substringBefore("private suspend fun importGuideSource")
        assertTrue(launcher.contains("previous?.cancel()"))
        assertTrue(launcher.contains("withTimeoutOrNull(GUIDE_PREVIOUS_JOIN_TIMEOUT_MS)"))
        assertTrue(launcher.contains("previous?.join()"))
        assertTrue(
            "the join timeout is seconds, not minutes",
            vm.contains("GUIDE_PREVIOUS_JOIN_TIMEOUT_MS = 5_000L")
        )
        val begin = launcher.indexOf("GuideImportProgress.begin(")
        val watchdogCall = launcher.indexOf("epgImportWatchdog.runWithStallRetry(")
        val wait = launcher.indexOf("withTimeoutOrNull(GUIDE_PREVIOUS_JOIN_TIMEOUT_MS)")
        val join = launcher.indexOf("previous?.join()")
        assertTrue("pass opens before the join wait", begin in 0 until wait)
        assertTrue("watchdog opens before the join wait", watchdogCall in 0 until wait)
        assertTrue("the join is the bounded wait", wait in 0 until join)
        assertTrue(
            "the replacement pass is marked as replacing and says so",
            launcher.contains("GuideImportProgress.replacingStuckImport()") &&
                progress.contains("fun replacingStuckImport()") &&
                progress.contains("IptvText.importReplacingStuck()") &&
                IptvText.importReplacingStuck() == "replacing stuck import"
        )
    }

    @Test
    fun `a replacing pass labels itself instead of sitting at zero`() {
        try {
            GuideImportProgress.begin(sourceCount = 1, startedAtMs = 1_000L)
            GuideImportProgress.replacingStuckImport()
            val text = GuideImportProgress.label(
                GuideImportProgress.state.value,
                nowMs = 2_000L,
                use24Hour = false
            )
            assertTrue("label names the replacement: $text", text.contains("replacing stuck import"))
            GuideImportProgress.startSource(1)
            assertFalse(
                "the normal reading label returns once the source starts",
                GuideImportProgress.label(
                    GuideImportProgress.state.value,
                    nowMs = 3_000L,
                    use24Hour = false
                ).contains("replacing stuck import")
            )
        } finally {
            GuideImportProgress.finish()
        }
    }

    @Test
    fun `blocking parse loops check cancellation`() {
        val readChannel = importer.substringAfter("private fun readChannel(")
            .substringBefore("private fun readProgram(")
        val readProgram = importer.substringAfter("private fun readProgram(")
            .substringBefore("private fun boundedNextText(")
        val boundedNext = importer.substringAfter("private fun boundedNextText(")
            .substringBefore("private fun clippedAttribute(")
        val skip = importer.substringAfter("private fun skip(")
            .substringBefore("private fun detectXmltvCharset(")
        listOf(
            "readChannel" to readChannel,
            "readProgram" to readProgram,
            "boundedNextText" to boundedNext,
            "skip" to skip
        ).forEach { (name, body) ->
            assertTrue("$name loop must check cancellation", body.contains("ensureActive()"))
        }
        assertTrue(
            "the pre-swap fence stays before promotion",
            importer.indexOf("currentCoroutineContext().ensureActive()") in
                0 until importer.indexOf("dao.swapStagedGuideIntoLive(")
        )
        assertTrue(repository.contains("displaced?.cancel()"))
    }

    @Test
    fun `bytes and rows publish at usable granularity while raw heartbeat moves per read`() {
        assertTrue(importer.contains("BYTE_REPORT_INTERVAL = 131_072L"))
        assertTrue(importer.contains("onRawBytes(total)"))
        assertTrue(importer.contains("GuideImportProgress.rows(parsedPrograms)"))
        assertTrue(importer.contains("GuideImportProgress.bytes(total)"))
        val flush = importer.substringAfter("suspend fun flushProgramBatch()")
            .substringBefore("var eventType = parser.eventType")
        assertTrue("rows publish on batch flush", flush.contains("GuideImportProgress.rows(parsedPrograms)"))
        assertTrue(
            "live raw rows are updated as programmes parse",
            importer.contains("live.rowsParsed = parsedPrograms")
        )
    }

    @Test
    fun `watchdog and worker read the importer's raw counters`() {
        assertTrue(watchdog.contains("XmltvImporter.liveCut("))
        val cut = worker.substringAfter("private fun guideCutDetail(")
            .substringBefore("private fun activeGuideName(")
        assertTrue("worker cut reads importer live counters", cut.contains("XmltvImporter.liveCut(sourceUrl)"))
        assertTrue("worker cut falls back to checkpoint", cut.contains("checkpointFor"))
        assertFalse("worker cut no longer reads ViewModel pass state", cut.contains("GuideImportProgress.state"))
        assertTrue(
            "stopped progress agrees with live rows/bytes",
            worker.contains("XmltvImporter.liveCut(url)") &&
                worker.contains("staged || live")
        )
    }

    @Test
    fun `permanent storage and parse failures fail once while transient errors retry`() {
        assertTrue(IptvHttpClient.isPermanentGuideFailure(GuideStorageException("low")))
        assertTrue(IptvHttpClient.isPermanentGuideFailure(XmlPullParserException("malformed")))
        assertTrue(IptvHttpClient.isPermanentGuideFailure(IptvHttpClient.PermanentHttpException("HTTP 404")))
        assertFalse(IptvHttpClient.isPermanentGuideFailure(IllegalStateException("HTTP 503")))
        assertFalse(IptvHttpClient.isPermanentGuideFailure(IOException("timeout")))

        val client = echoClient()
        var storageAttempts = 0
        val storageFailure = runCatching {
            runBlocking {
                IptvHttpClient.streamXmltvWithRetry(
                    client,
                    "http://127.0.0.1/guide.xml",
                    maxAttempts = 3,
                    initialDelayMs = 1,
                    maxDelayMs = 1
                ) { _, _ ->
                    storageAttempts++
                    throw GuideStorageException("low")
                }
            }
        }.exceptionOrNull()
        assertTrue("storage failure is surfaced", storageFailure is GuideStorageException)
        assertEquals("storage failure is not retried", 1, storageAttempts)

        var parseAttempts = 0
        val parseFailure = runCatching {
            runBlocking {
                IptvHttpClient.streamXmltvWithRetry(
                    client,
                    "http://127.0.0.1/guide.xml",
                    maxAttempts = 3,
                    initialDelayMs = 1,
                    maxDelayMs = 1
                ) { _, _ ->
                    parseAttempts++
                    throw XmlPullParserException("malformed")
                }
            }
        }.exceptionOrNull()
        assertTrue("malformed XML is surfaced", parseFailure is XmlPullParserException)
        assertEquals("malformed XML is not retried", 1, parseAttempts)

        var transientAttempts = 0
        val transientFailure = runCatching {
            runBlocking {
                IptvHttpClient.streamXmltvWithRetry(
                    client,
                    "http://127.0.0.1/guide.xml",
                    maxAttempts = 3,
                    initialDelayMs = 1,
                    maxDelayMs = 1
                ) { _, _ ->
                    transientAttempts++
                    throw IllegalStateException("HTTP 503 Service Unavailable")
                }
            }
        }.exceptionOrNull()
        assertTrue("transient 5xx is still an error", transientFailure != null)
        assertEquals("transient 5xx keeps its retries", 3, transientAttempts)
    }

    @Test
    fun `last-run outcome names fresh joined and displaced-wedged`() {
        assertTrue(repository.contains("activeImport !== waiter -> \"joined\""))
        assertTrue(repository.contains("displaced != null -> \"displaced-wedged\""))
        assertTrue(repository.contains("else -> \"fresh\""))
        assertTrue(repository.contains("GUIDE IMPORT DISPOSITION"))
        assertTrue(repository.contains("joined:\$joinedBase"))
        assertTrue(repository.contains("\"\$disposition:failed-storage:\${storageFailure.reasonToken}\""))
        assertTrue(
            "diagnostics still print the stored outcome",
            source("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")
                .contains("append(\" lastOutcome=\${run.outcome}\")")
        )
    }

    @Test
    fun `readers keep truncation and entity handling identical across chunk sizes`() {
        val caps = mapOf(
            "id" to 512,
            "display-name" to 1024,
            "title" to 1024,
            "category" to 1024,
            "desc" to 8192
        )
        val description = "x".repeat(9_000)
        val input =
            "<?xml version=\"1.0\"?><tv>" +
                "<channel id=\"ch0\"><display-name>Q&A</display-name></channel>" +
                "<programme channel=\"ch0\"><title>Guns &amp; Ammo</title>" +
                "<desc>start $description &amp; tail</desc></programme></tv>"
        val baseline = runPipeline(input, caps, 8192)
        listOf(1, 3, 17, 4096).forEach { chunk ->
            val result = runPipeline(input, caps, chunk)
            assertEquals("chunk=$chunk output must match", baseline.first, result.first)
            assertEquals("chunk=$chunk truncation count must match", baseline.second, result.second)
        }
        val (output, truncated) = baseline
        assertTrue("the bare & is escaped", output.contains("Q&amp;A"))
        assertTrue("valid entity passes through", output.contains("Guns &amp; Ammo"))
        assertTrue("ordinary markup passes through", output.startsWith("<?xml version=\"1.0\"?><tv>"))
        assertTrue("the over-cap description is truncated", truncated >= 1)
        assertTrue("the ordinary prefix of the field survives", output.contains("start "))
        assertFalse("the part beyond the cap is dropped", output.contains("&amp; tail"))
        assertTrue("the document tail survives truncation", output.endsWith("</programme></tv>"))
        assertTrue(bounded.contains("System.arraycopy("))
        assertTrue(sanitizer.contains("System.arraycopy("))
        assertFalse("no per-tag tagName string allocation", bounded.contains("tagName.toString()"))
        assertFalse("sanitizer no longer front-deletes pending output", sanitizer.contains("pending.delete(0"))
    }

    private fun runPipeline(
        input: String,
        caps: Map<String, Int>,
        chunkSize: Int
    ): Pair<String, Int> {
        var truncated = 0
        val reader = BoundedXmltvFieldReader(
            delegate = XmltvEntitySanitizingReader(StringReader(input)),
            caps = caps,
            onTruncated = { truncated++ }
        )
        val out = StringBuilder()
        val buffer = CharArray(chunkSize)
        while (true) {
            val read = reader.read(buffer, 0, buffer.size)
            if (read < 0) break
            out.append(buffer, 0, read)
        }
        return out.toString() to truncated
    }

    private fun echoClient(): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("<tv></tv>".toResponseBody("application/xml".toMediaType()))
                .build()
        }
        .build()

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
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

    private companion object {
        const val VM = "com/kennyb1201/kbstream/ui/iptv/IptvViewModel.kt"
        const val REPOSITORY = "com/kennyb1201/kbstream/data/iptv/IptvRepository.kt"
        const val IMPORTER = "com/kennyb1201/kbstream/data/iptv/XmltvImporter.kt"
        const val PROGRESS = "com/kennyb1201/kbstream/data/iptv/GuideImportProgress.kt"
        const val WATCHDOG = "com/kennyb1201/kbstream/data/iptv/EpgImportWatchdog.kt"
        const val WORKER = "com/kennyb1201/kbstream/data/iptv/EpgRefreshWorker.kt"
        const val HTTP = "com/kennyb1201/kbstream/data/iptv/IptvHttpClient.kt"
        const val BOUNDED = "com/kennyb1201/kbstream/data/iptv/BoundedXmltvFieldReader.kt"
        const val SANITIZER = "com/kennyb1201/kbstream/data/iptv/XmltvEntitySanitizingReader.kt"
    }
}
