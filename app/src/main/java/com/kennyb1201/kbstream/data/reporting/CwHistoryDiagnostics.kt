package com.kennyb1201.kbstream.data.reporting

import android.content.Context
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.simkl.SimklStatusSuppression
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import java.util.concurrent.ConcurrentHashMap

/**
 * Batch I6: counts-only field lines for Continue Watching / History.
 *
 * Every line is numbers and enum words. No title, episode name or raw id is
 * written here, so a pasted report can carry them without leaking what the
 * viewer watched.
 */
object CwHistoryDiagnostics {

    private val legCounts = ConcurrentHashMap<String, Int>()
    @Volatile private var seedLine: String = "cwseed: served=0 painted=0 dropped=0"
    @Volatile private var clearLine: String = "history-clear: scope=none status=none"
    @Volatile private var editLine: String = "history-edit: action=none outcome=none"
    @Volatile private var historyRows: Int = -1

    fun recordLegCounts(counts: Map<String, Int>) {
        legCounts.clear()
        counts.forEach { (key, value) -> legCounts[key] = value }
    }

    fun recordSeedGate(served: Int, painted: Int, dropped: Int) {
        seedLine = "cwseed: served=$served painted=$painted dropped=$dropped"
    }

    fun recordClear(
        scope: String,
        status: String,
        rows: Int = 0,
        markers: Int = 0,
        failures: Int = 0
    ) {
        clearLine = "history-clear: scope=${scope.lowercase()} status=${status.lowercase()} " +
            "rows=$rows markers=$markers failures=$failures"
    }

    fun recordHistoryEdit(action: String, ok: Boolean) {
        editLine = "history-edit: action=${action.lowercase()} outcome=${if (ok) "ok" else "failed"}"
    }

    fun recordHistoryRows(count: Int) {
        historyRows = count.coerceAtLeast(0)
    }

    /** Counts-only lines for the main diagnostics report. */
    fun lines(context: Context? = null): List<String> {
        val out = ArrayList<String>()
        val local = legCounts["local"] ?: 0
        val simkl = legCounts["simkl"] ?: 0
        val mdblist = legCounts["mdblist"] ?: 0
        val trakt = legCounts["trakt"] ?: 0
        val bingecat = legCounts["bingecat"] ?: 0
        val anime = legCounts["anime"] ?: 0
        val total = legCounts["total"] ?: (local + simkl + mdblist + trakt + bingecat + anime)
        out += "cwlegs: total=$total local=$local simkl=$simkl mdblist=$mdblist " +
            "trakt=$trakt bingecat=$bingecat anime=$anime"
        out += seedLine
        out += editLine
        out += clearLine
        val app = context?.applicationContext
        if (app != null) {
            val pid = ProfileStorage.activeProfileId(app)
            val prefs = Prefs.file(
                app,
                ProfileStorage.prefsName(app, "continue_watching_dismissals")
            )
            val active = parseCount(prefs.getString("continue_watching_dismissals", null))
            val removed = parseCount(prefs.getString("continue_watching_dismissals_removed", null))
            val suppression = runCatching {
                SimklStatusSuppression.loadRecords(app, pid)
            }.getOrDefault(emptyMap())
            val activeSuppressions = suppression.values.count { it.isActive }
            val removedSuppressions = suppression.values.count { it.removed }
            out += "history-state: rows=${if (historyRows >= 0) historyRows else "?"} " +
                "dismissalsActive=$active dismissalsRemoved=$removed " +
                "suppressionsActive=$activeSuppressions suppressionsRemoved=$removedSuppressions"
        } else if (historyRows >= 0) {
            out += "history-state: rows=$historyRows"
        }
        return out
    }

    /** Cheap COUNT read for the active profile; called from History, never in a paint loop. */
    suspend fun refreshHistoryRowCount(context: Context): Int {
        val count = runCatching {
            WatchHistoryDatabase.withScopedDao(context.applicationContext) { dao -> dao.count() }
        }.getOrDefault(-1)
        if (count >= 0) recordHistoryRows(count)
        return count
    }

    private fun parseCount(raw: String?): Int {
        if (raw.isNullOrBlank()) return 0
        return runCatching { org.json.JSONObject(raw).length() }.getOrDefault(0)
    }
}
