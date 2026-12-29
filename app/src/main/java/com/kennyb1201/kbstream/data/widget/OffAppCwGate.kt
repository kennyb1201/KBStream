package com.kennyb1201.kbstream.data.widget

import android.content.Context
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.simkl.SimklStatusSuppression
import com.kennyb1201.kbstream.data.spoiler.SpoilerFree
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.ui.home.upNextCanonicalMediaType
import com.kennyb1201.kbstream.ui.home.upNextIdentifier
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONObject

/**
 * Batch E: the shared gate set every off-app Continue Watching surface reads -
 * widget rebuild/carry-forward, Watch Next, preview channel and shortcuts.
 *
 * One place decides the identity keys, the hold/drop + dismissal verdict, the
 * kids-ceiling filter and the spoiler-free mask, so the launcher cannot show a
 * title the rail would hide (Widgets A/F consumed, never forked).
 */
internal data class OffAppGateState(
    val hidden: Set<String>,
    val suppressed: Map<String, String>,
    val dismissed: Set<String>
)

internal object OffAppCwGate {

    fun state(context: Context): OffAppGateState {
        val app = context.applicationContext
        val hidden = runCatching { HiddenTitles.keys(app) }.getOrDefault(emptySet())
        val suppressed = runCatching { SimklStatusSuppression.load(app) }.getOrDefault(emptyMap())
        val dismissed = dismissedKeys(app)
        return OffAppGateState(hidden, suppressed, dismissed)
    }

    /** Dismissal keys from the profile's persisted store (active minus removed). */
    fun dismissedKeys(
        context: Context,
        profileId: String? = ProfileStorage.activeProfileId(context)
    ): Set<String> {
        val pid = profileId ?: return emptySet()
        val prefs = runCatching {
            Prefs.file(context.applicationContext, ProfileStorage.prefsName(pid, "continue_watching_dismissals"))
        }.getOrNull() ?: return emptySet()
        fun parse(key: String): Map<String, Long> {
            val raw = prefs.getString(key, null) ?: return emptyMap()
            return runCatching {
                val json = JSONObject(raw)
                buildMap {
                    val keys = json.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        put(k, json.optLong(k))
                    }
                }
            }.getOrDefault(emptyMap())
        }
        val active = parse("continue_watching_dismissals")
        val removed = parse("continue_watching_dismissals_removed")
        return active.filter { (key, at) -> (removed[key] ?: 0L) < at }.keys
    }

    /** The same identity keys a dismissal/suppression uses (Batch A2/A3). */
    fun identityKeys(row: CwWidgetRow): Set<String> {
        val mediaType = upNextCanonicalMediaType(row.parentType, row.season, row.episode)
        return buildSet {
            upNextIdentifier(row.parentId)?.let { add("parent:$mediaType:$it") }
            row.tmdbId?.takeIf { it > 0 }?.let { add("parent:$mediaType:tmdb:$it") }
        }
    }

    fun heldOrDismissed(
        row: CwWidgetRow,
        suppressed: Map<String, String>,
        dismissed: Set<String>
    ): Boolean {
        val keys = identityKeys(row)
        if (keys.any { key -> suppressed[key] == "hold" || suppressed[key] == "dropped" }) return true
        return keys.any { it in dismissed }
    }

    fun spoilerEnabled(context: Context): Boolean =
        runCatching { AppPreferences.getSpoilerFree(context.applicationContext) }
            .getOrDefault(false)

    fun hidesEpisode(context: Context, started: Boolean): Boolean =
        SpoilerFree.hidesIdentity(
            enabled = spoilerEnabled(context),
            watched = false,
            started = started
        )

    /**
     * The non-kids part of the off-app gate: hidden + unaired, hold/drop,
     * dismissal, and (when asked) the spoiler-free mask. Local only - no network.
     */
    fun gateRowsLocal(
        context: Context,
        rows: List<CwWidgetRow>,
        gates: OffAppGateState = state(context),
        includeSpoiler: Boolean = true
    ): List<CwWidgetRow> {
        if (rows.isEmpty()) return rows
        val todayEpochDay = LocalDate.now(ZoneId.systemDefault()).toEpochDay()
        val filtered = rows.filter { row ->
            !row.droppedFromRail(gates.hidden, emptyMap(), todayEpochDay) &&
                !heldOrDismissed(row, gates.suppressed, gates.dismissed)
        }
        if (!includeSpoiler) return filtered
        val spoilerFree = runCatching {
            AppPreferences.getSpoilerFree(context.applicationContext)
        }.getOrDefault(false)
        if (!spoilerFree) return filtered
        return filtered.map { row ->
            val hides = SpoilerFree.hidesIdentity(
                enabled = true,
                watched = false,
                started = row.isResume
            )
            if (hides && row.episodeTitle != null) {
                row.copy(episodeTitle = null, posterUrl = null)
            } else {
                row
            }
        }
    }

    /**
     * Batch E2: kids-ceiling gate for off-app rows. Uses the same repository
     * verdict as the rail; failures fail closed so an unresolved title never
     * slips above a kids ceiling.
     */
    suspend fun kidsFilter(context: Context, rows: List<CwWidgetRow>): List<CwWidgetRow> {
        if (rows.isEmpty()) return rows
        val app = context.applicationContext
        val tmdb = TmdbRepository.getInstance(app)
        if (runCatching { tmdb.kidsMaxAge() }.getOrNull() == null) return rows
        val verdicts = HashMap<String, Boolean>()
        return rows.filter { row ->
            val mediaType = upNextCanonicalMediaType(row.parentType, row.season, row.episode)
            val key = row.parentId.trim() + "\u0000" + mediaType
            val allowed = verdicts[key] ?: runCatching {
                tmdb.kidsAllowedById(row.parentId.trim(), mediaType)
            }.getOrDefault(false).also { verdicts[key] = it }
            allowed
        }
    }

    /** Full off-app gate: local (hidden/hold/dismiss/spoiler) + kids ceiling. */
    suspend fun gateRows(
        context: Context,
        rows: List<CwWidgetRow>,
        gates: OffAppGateState = state(context),
        includeSpoiler: Boolean = true
    ): List<CwWidgetRow> =
        kidsFilter(
            context,
            gateRowsLocal(context, rows, gates, includeSpoiler)
        )
}
