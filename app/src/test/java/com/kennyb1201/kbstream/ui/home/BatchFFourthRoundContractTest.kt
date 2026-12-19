package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch F of the fourth-round spec (P5: launch reconcile, publish churn, startup, image diagnostics). */
class BatchFFourthRoundContractTest {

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
    fun `reconcile signature and timestamp persist across processes`() {
        val plan = read("com/kennyb1201/kbstream/data/library/RailReconcilePlan.kt")
        val reconcile = read("com/kennyb1201/kbstream/data/library/LibraryHomeRailReconcile.kt")
        assertTrue(plan.contains("fun shouldSkip(context: Context, pinsKey: String, nowMs: Long)"))
        assertTrue(plan.contains("fun markClean(context: Context, pinsKey: String, nowMs: Long)"))
        assertTrue(plan.contains("private const val PREFS = \"rail_reconcile_cache\""))
        assertTrue(reconcile.contains("RailReconcileCache.shouldSkip(\n                appContext,"))
        assertTrue(reconcile.contains("RailReconcileCache.markClean(\n                appContext,"))
    }

    @Test
    fun `upNext model is immutable for Compose`() {
        val model = read("com/kennyb1201/kbstream/ui/home/HomeUpNext.kt")
        assertTrue(model.contains("@Immutable\ndata class UpNextItem("))
    }

    @Test
    fun `startup bookkeeping leaves the launch path`() {
        val app = read("com/kennyb1201/kbstream/MainApplication.kt")
        assertTrue(
            app.contains("startupScope.launch {") &&
                app.contains(
                    "ProcessStartTrace.awaitFirstForeground()\n" +
                        "            runCatching { com.kennyb1201.kbstream.data.sync.SupabaseSync.init(this@MainApplication) }"
                )
        )
        assertTrue(
            "realtime is marked after the signed-in socket gate, not before it",
            !app.contains("ProcessStartTrace.noteRealtime()")
        )
    }

    @Test
    fun `image trace reports decode percentiles and disk hit rate`() {
        val trace = read("com/kennyb1201/kbstream/data/reporting/ImageLoadTrace.kt")
        assertTrue(trace.contains("decodePcts: "))
        assertTrue(trace.contains("imageRate: diskHit="))
        assertTrue(trace.contains("private const val MAX_DECODE_SAMPLES = 256"))
    }
}
