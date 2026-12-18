package com.kennyb1201.kbstream.data.reporting

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch A (fifth sweep): process-start truth and first-foreground gate. */
class BatchAFifthSweepContractTest {

    private fun read(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                val candidate = File(dir, "${prefix}src/main/java/$path")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $path")
    }

    @Test
    fun `process start line and foreground latch are wired`() {
        val trace = read("com/kennyb1201/kbstream/data/reporting/ProcessStartTrace.kt")
        val app = read("com/kennyb1201/kbstream/MainApplication.kt")
        val activity = read("com/kennyb1201/kbstream/MainActivity.kt")
        val diagnostics = read("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")
        assertTrue(trace.contains("procstart: reason="))
        assertTrue(trace.contains("workerWakes="))
        assertTrue(trace.contains("suspend fun awaitFirstForeground()"))
        assertTrue(app.contains("ProcessStartTrace.markForeground()"))
        assertTrue(app.contains("ProcessStartTrace.awaitFirstForeground()"))
        assertTrue(app.contains("ProcessStartTrace.noteWarm(\"catalog\")"))
        assertTrue(activity.contains("ProcessStartTrace.markReason(\"activity\")"))
        assertTrue(diagnostics.contains("ProcessStartTrace.line(app)"))
    }

    @Test
    fun `network calls and worker wakes are counted`() {
        val interceptor = read("com/kennyb1201/kbstream/data/network/ApiCallInterceptor.kt")
        val worker = read("com/kennyb1201/kbstream/work/OutboxFlushWorker.kt")
        val epg = read("com/kennyb1201/kbstream/data/iptv/EpgRefreshWorker.kt")
        assertTrue(interceptor.contains("ProcessStartTrace.noteNetworkCall()"))
        assertTrue(worker.contains("noteWorkerWake(applicationContext, \"OutboxFlushWorker\")"))
        assertTrue(epg.contains("noteWorkerWake(applicationContext, \"EpgRefreshWorker\")"))
    }
}
