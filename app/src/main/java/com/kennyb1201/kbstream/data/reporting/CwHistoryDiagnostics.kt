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

    private const val MAX_CARD_LINES = 24

    /** B1: how many cards in one leg actually carry each count/display field. */
    data class CountPresence(
        val cards: Int = 0,
        val remaining: Int = 0,
        val watched: Int = 0,
        val total: Int = 0,
        val title: Int = 0,
        val remainingZero: Int = 0,
        val guardNulled: Int = 0
    )

    private val legCounts = ConcurrentHashMap<String, Int>()
    private val countPresence = ConcurrentHashMap<String, CountPresence>()
    private val cardLines = ArrayDeque<String>()
    @Volatile private var seedLine: String =
        "cwseed: served=0 painted=0 dropped=0 caught-up=0 foreign-profile=0 " +
            "impossible-pair=0 remaining-0=0"
    @Volatile private var clearLine: String = "history-clear: scope=none status=none"
    @Volatile private var editLine: String = "history-edit: action=none outcome=none"
    @Volatile private var historyRows: Int = -1

    fun recordLegCounts(counts: Map<String, Int>) {
        legCounts.clear()
        counts.forEach { (key, value) -> legCounts[key] = value }
    }

    /**
     * B1: one aggregate per leg naming how many cards carry remaining, watched,
     * total and title, plus the remaining-0 and guard-nulled counts. One paste
     * then tells remaining-0 from all-null from donor-excluded.
     */
    fun recordCountPresence(counts: Map<String, CountPresence>) {
        countPresence.clear()
        counts.forEach { (key, value) -> countPresence[key] = value }
    }

    fun recordSeedGate(
        served: Int,
        painted: Int,
        dropped: Int,
        reasons: Map<String, Int> = emptyMap()
    ) {
        val caughtUp = reasons["caught-up"] ?: 0
        val foreign = reasons["foreign-profile"] ?: 0
        val impossible = reasons["impossible-pair"] ?: 0
        val remainingZero = reasons["remaining-0"] ?: 0
        seedLine = "cwseed: served=$served painted=$painted dropped=$dropped " +
            "caught-up=$caughtUp foreign-profile=$foreign " +
            "impossible-pair=$impossible remaining-0=$remainingZero"
    }

    fun clearCards() {
        synchronized(cardLines) { cardLines.clear() }
    }

    /**
     * B1: one bounded line per printed or held card. It carries the leg, card
     * id, printed pair, pair source and frontier verdict, so one paste tells a
     * splice from a paused session, a raw row and a snapshot seed. No title or
     * episode name is written.
     */
    fun recordCard(
        leg: String,
        cardId: String,
        season: Int?,
        episode: Int?,
        pairSource: String,
        frontier: String,
        watched: Int? = null,
        total: Int? = null,
        cwVerdict: String = "kept",
        incompleteLegs: Set<String> = emptySet(),
        veto: String? = null,
        countsAbsentReason: String? = null
    ) {
        val pair = when {
            season != null && episode != null -> "S${season}E$episode"
            season != null -> "S$season"
            episode != null -> "E$episode"
            else -> "none"
        }
        val safeId = cardId.replace(Regex("\\s+"), "_").take(80)
        val incomplete =
            if (incompleteLegs.isEmpty()) "none" else incompleteLegs.sorted().joinToString("+")
        val counts = when {
            watched != null || total != null -> "present"
            else -> countsAbsentReason ?: "unknown"
        }
        val line = "cw-card: leg=$leg id=$safeId pair=$pair source=$pairSource " +
            "frontier=$frontier watched=${watched ?: "?"} total=${total ?: "?"} " +
            "counts=$counts " +
            "verdict=$cwVerdict incomplete=$incomplete veto=${veto ?: "none"}"
        synchronized(cardLines) {
            if (cardLines.size >= MAX_CARD_LINES) cardLines.removeFirst()
            cardLines.addLast(line)
        }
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
        listOf("total", "local", "simkl", "mdblist", "trakt", "bingecat", "anime")
            .forEach { leg ->
                val p = countPresence[leg] ?: CountPresence()
                out += "cwcounts: leg=$leg cards=${p.cards} " +
                    "remaining=${p.remaining} watched=${p.watched} total=${p.total} " +
                    "title=${p.title} remainingZero=${p.remainingZero} " +
                    "guardNulled=${p.guardNulled}"
            }
        out += seedLine
        synchronized(cardLines) { out += cardLines.toList() }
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
