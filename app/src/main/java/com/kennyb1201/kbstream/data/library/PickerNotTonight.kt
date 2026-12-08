package com.kennyb1201.kbstream.data.library

import android.content.Context
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.ui.search.NOT_TONIGHT_MS
import com.kennyb1201.kbstream.ui.search.stillHidden
import org.json.JSONObject

/**
 * The picker's "Not tonight" list (spec 2026-12-08, picker).
 *
 * One record per title the viewer turned down in the shuffle dialogue, holding
 * the wall-clock millisecond the dismissal LAPSES at. Seven days later the
 * title is simply gone from this store - there is no separate unhide, because
 * "not tonight" is a statement about tonight and a permanent ban is what
 * Settings → Hidden titles is for. The store never touches the library, the
 * watchlist or Continue Watching: a title dismissed here is still everywhere it
 * was, it is only not offered by the picker.
 *
 * Profile-scoped like every other per-viewer store ([ProfileStorage] names the
 * file), and synced device to device through the same preferences payload the
 * other dismissals ride: which titles a profile said "not tonight" about is a
 * property of that profile, and a dismissal made on the television has to reach
 * the phone's picker for the same profile.
 *
 * The merge is per key and takes the LATER lapse time ([mergeFromSync]): two
 * devices dismissing the same title is not a conflict, and a sibling's later
 * dismissal must not be shortened by an older copy. A lapsed entry is never
 * published and is dropped on read, so an expired dismissal cannot outlive its
 * week by being carried around in the cloud.
 */
object PickerNotTonight {

    private const val PREFS_BASE = "kbstream_picker_not_tonight"
    private const val KEY_ENTRIES = "entries_v1"

    /** The lapse time for [key], or null when it was never dismissed / lapsed. */
    fun hiddenUntil(
        context: Context,
        key: String,
        nowMs: Long = System.currentTimeMillis()
    ): Long? = entries(context)[key]?.takeIf { stillHidden(it, nowMs) }

    /** True while [key] is hidden; the picker's filter asks this per candidate. */
    fun hides(context: Context, key: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        hiddenUntil(context, key, nowMs) != null

    /**
     * Every live dismissal for this profile, pruned of the ones that lapsed.
     *
     * The prune is written back only when something actually expired, so a
     * picker open reads the store and usually writes nothing.
     */
    fun live(
        context: Context,
        nowMs: Long = System.currentTimeMillis()
    ): Map<String, Long> {
        val all = entries(context)
        val live = all.filterValues { stillHidden(it, nowMs) }
        if (live.size != all.size) write(context, live)
        return live
    }

    /** Hides [key] for seven days. Committed: a death must not shorten it. */
    fun hide(
        context: Context,
        key: String,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (key.isBlank()) return
        val all = entries(context)
        val until = nowMs + NOT_TONIGHT_MS
        // Never shortens an existing dismissal: a second "not tonight" on the
        // same title extends the week rather than restarting a shorter one.
        if ((all[key] ?: 0L) >= until) return
        write(context, all + (key to until), commit = true)
    }

    /**
     * The live entries as the store's own encoded text, or null when there is
     * nothing to publish.
     *
     * Null is the push path's skip: a device that never dismissed anything must
     * not publish an empty map over an account that has some (the same rule the
     * hidden-titles blob keeps).
     */
    fun encodedForSync(
        context: Context,
        profileId: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): String? {
        val store = storeName(context.applicationContext, profileId)
        val live = entries(context, store).filterValues { stillHidden(it, nowMs) }
        if (live.isEmpty()) return null
        return encode(live)
    }

    /**
     * Merges a sibling's blob, keeping the later lapse time per key.
     *
     * Returns how many entries this profile did not already hold at least that
     * long, so the caller can log or bump a revision. A blob that will not parse
     * is refused rather than adopted: a corrupt sibling must not clear the local
     * week.
     */
    fun mergeFromSync(
        context: Context,
        raw: String,
        profileId: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        if (raw.isBlank()) return 0
        val remote = decode(raw) ?: return 0
        val store = storeName(context.applicationContext, profileId)
        val merged = entries(context, store).toMutableMap()
        var changed = 0
        remote.forEach { (key, until) ->
            if (key.isBlank() || !stillHidden(until, nowMs)) return@forEach
            if ((merged[key] ?: 0L) < until) {
                merged[key] = until
                changed++
            }
        }
        if (changed > 0) write(context, merged, store = store)
        return changed
    }

    // ── storage ────────────────────────────────────────────────────────────

    /** `profileId.base`, or the legacy/global name when there is no profile yet. */
    private fun storeName(context: Context, profileId: String?): String =
        if (profileId == null) {
            ProfileStorage.prefsName(context, PREFS_BASE)
        } else {
            ProfileStorage.prefsName(profileId, PREFS_BASE)
        }

    private fun prefs(context: Context, store: String) =
        Prefs.file(context.applicationContext, store)

    private fun entries(
        context: Context,
        store: String = storeName(context.applicationContext, null)
    ): Map<String, Long> {
        val raw = runCatching { prefs(context, store).getString(KEY_ENTRIES, null) }.getOrNull()
        return decode(raw).orEmpty()
    }

    private fun write(
        context: Context,
        entries: Map<String, Long>,
        commit: Boolean = false,
        store: String = storeName(context.applicationContext, null)
    ) {
        runCatching {
            val editor = prefs(context, store).edit().putString(KEY_ENTRIES, encode(entries))
            if (commit) editor.commit() else editor.apply()
        }
    }

    private fun encode(entries: Map<String, Long>): String {
        val json = JSONObject()
        entries.forEach { (key, until) -> json.put(key, until) }
        return json.toString()
    }

    /** Null when [raw] is not a blob this build can read; never an empty wipe. */
    private fun decode(raw: String?): Map<String, Long>? {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val json = JSONObject(raw)
            buildMap {
                json.keys().forEach { key ->
                    val until = json.optLong(key, 0L)
                    if (until > 0L) put(key, until)
                }
            }
        }.getOrNull()
    }
}
