package com.kennyb1201.kbstream.ui.player

import android.content.Context
import android.content.SharedPreferences
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import org.json.JSONObject

/**
 * The ticket a Because-You-Watched press leaves behind, made to outlive the
 * shell that reads it.
 *
 * A BYW DETAILS or PLAY press is a player result: the player sets extras and
 * finishes. MainActivity turns those extras into Detail or the existing
 * autoplay/source-list path. The ticket used to exist only in that result
 * Intent - and a shell recreated under the player never runs the result
 * callback, so the explicit intent was lost and the stale next-episode ticket
 * recovered over it as the finished show.
 *
 * This store mirrors [ActorHandoff]: same SharedPreferences + volatile
 * in-memory shape, same one-shot consume/restore, `commit()` before finish.
 * The persisted copy is the truth when both it and result extras exist, and
 * its identity feeds the same destination-building code the extras path uses.
 * It carries only what the player already writes into those extras; nothing
 * makes a launch stale, and any other player result clears it.
 */
object BywHandoff {
    private const val PREFS_NAME = "kbstream_byw_handoff"
    private const val KEY_PENDING = "pending_byw_json"
    private const val KEY_PENDING_AT = "pending_byw_at"
    private const val ACTION_DETAILS = "go_details"
    private const val ACTION_PLAY = "play_now"

    @Volatile
    private var pendingByw: PendingByw? = null

    @Volatile
    private var pendingBywAt: Long = 0L

    /**
     * One explicit BYW press: the action, the picked title and the artwork the
     * panel's featured strip showed. The field names are the result extras'
     * names so the callback can feed either copy into the same branch.
     */
    data class PendingByw(
        val action: String,
        val type: String,
        val id: String,
        val name: String,
        val posterUrl: String? = null,
        val backdropUrl: String? = null,
        val clearLogoUrl: String? = null
    )

    fun persist(context: Context, pending: PendingByw) {
        val now = System.currentTimeMillis()
        pendingByw = pending
        pendingBywAt = now
        // commit(), not apply(): the player finishes immediately after this
        // call, and a phone can kill the process before an async write lands.
        prefs(context).edit()
            .putString(KEY_PENDING, encode(pending))
            .putLong(KEY_PENDING_AT, now)
            .commit()
    }

    /** When the currently pending BYW ticket was written (0 when unknown). */
    fun pendingAt(context: Context): Long = synchronized(this) {
        if (pendingByw != null) pendingBywAt
        else prefs(context).getLong(KEY_PENDING_AT, 0L)
    }

    /**
     * Called from the player-result callback. Returns the ticket, from memory
     * when this shell still has it, otherwise from prefs (it was recreated),
     * and clears both stores either way so a ticket can be used once.
     */
    fun consumePersisted(context: Context): PendingByw? = synchronized(this) {
        val fromMemory = pendingByw
        pendingByw = null
        pendingBywAt = 0L
        if (fromMemory != null) {
            clearPrefs(context)
            return@synchronized fromMemory
        }
        val raw = prefs(context).getString(KEY_PENDING, null)
        val stored = decode(raw)
        if (raw != null) clearPrefs(context)
        stored
    }

    /**
     * Read-only look at whether a ticket is waiting, without consuming it.
     * Used by the resume watchdog before its decision is taken.
     */
    fun peekPersisted(context: Context): PendingByw? = synchronized(this) {
        pendingByw ?: decode(prefs(context).getString(KEY_PENDING, null))
    }

    /**
     * Startup safety net, the same one [ActorHandoff.restoreIfDropped] is:
     * when the shell was rebuilt while the player was up, the result callback
     * lives in the composition that no longer exists, so nothing consumes the
     * ticket. This resurfaces it so the pick the viewer pressed still opens.
     *
     * Clears both stores, like the consume path - a recovered ticket must not
     * be offered a second time by a later exit.
     */
    fun restoreIfDropped(context: Context): PendingByw? = synchronized(this) {
        val raw = prefs(context).getString(KEY_PENDING, null)
        val pending = decode(raw)
        if (raw != null) {
            pendingByw = null
            pendingBywAt = 0L
            clearPrefs(context)
        }
        pending
    }

    fun clear(context: Context) {
        pendingByw = null
        pendingBywAt = 0L
        clearPrefs(context)
    }

    private fun clearPrefs(context: Context) {
        // Nothing stored means nothing to write: a player exit is the common
        // case, and a synchronous disk write on every one of them is a cost the
        // ticket does not need to charge.
        val prefs = prefs(context)
        if (!prefs.contains(KEY_PENDING)) return
        // commit() for the reason NextEpisodeResult's clear gives: a consumed
        // ticket must not survive a process kill and replay on the next launch.
        prefs.edit().clear().commit()
    }

    private fun prefs(context: Context): SharedPreferences =
        Prefs.file(context, PREFS_NAME)

    /** Internal so the wire format is unit-testable without a Context. */
    internal fun encode(p: PendingByw): String = JSONObject().apply {
        put("action", p.action)
        put("type", p.type)
        put("id", p.id)
        put("name", p.name)
        p.posterUrl?.let { put("posterUrl", it) }
        p.backdropUrl?.let { put("backdropUrl", it) }
        p.clearLogoUrl?.let { put("clearLogoUrl", it) }
    }.toString()

    /** The [encode] counterpart, tolerant of a truncated or corrupt copy. */
    internal fun decode(raw: String?): PendingByw? {
        if (raw.isNullOrBlank()) return null
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val action = json.optString("action", "")
        if (action != ACTION_DETAILS && action != ACTION_PLAY) return null
        val id = json.optString("id", "")
        if (id.isBlank()) return null
        return PendingByw(
            action = action,
            type = json.optString("type", "movie").ifBlank { "movie" },
            id = id,
            name = json.optString("name", ""),
            posterUrl = json.optNullableString("posterUrl"),
            backdropUrl = json.optNullableString("backdropUrl"),
            clearLogoUrl = json.optNullableString("clearLogoUrl")
        )
    }

    private fun JSONObject.optNullableString(key: String): String? =
        if (has(key) && !isNull(key)) optString(key) else null
}
