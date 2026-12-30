package com.kennyb1201.kbstream.ui.home

import android.content.Context
import android.content.SharedPreferences
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage

/**
 * Batch A2: rows whose persisted pair is structurally impossible and cannot be
 * repaired from positive evidence are quarantined ONCE, per profile.
 *
 * Quarantine is a read-side flag, not a delete: the viewer's stop point stays
 * in history, but the row id never becomes a Continue Watching card again on a
 * cold cache. A fresh play writes a different row id and is unaffected.
 */
internal object CwRowQuarantine {

    const val PREFS_BASE = "cw_row_quarantine"
    private const val KEY_ROW_IDS = "quarantined_row_ids"

    private fun prefs(context: Context, profileId: String?): SharedPreferences {
        val app = context.applicationContext
        val name = if (!profileId.isNullOrBlank()) {
            ProfileStorage.prefsName(profileId, PREFS_BASE)
        } else {
            ProfileStorage.prefsName(app, PREFS_BASE)
        }
        return Prefs.file(app, name)
    }

    fun quarantinedRowIds(
        context: Context,
        profileId: String? = null
    ): Set<String> =
        runCatching {
            prefs(context, profileId)
                .getStringSet(KEY_ROW_IDS, emptySet())
                ?.toSet()
                .orEmpty()
        }.getOrDefault(emptySet())

    fun isQuarantined(
        context: Context,
        profileId: String?,
        rowId: String?
    ): Boolean {
        val id = rowId?.takeIf { it.isNotBlank() } ?: return false
        return id in quarantinedRowIds(context, profileId)
    }

    /** Returns true only the first time this row id is flagged. */
    fun quarantine(
        context: Context,
        profileId: String?,
        rowId: String?
    ): Boolean {
        val id = rowId?.takeIf { it.isNotBlank() } ?: return false
        return runCatching {
            val prefs = prefs(context, profileId)
            val before = prefs.getStringSet(KEY_ROW_IDS, emptySet())?.toSet().orEmpty()
            if (id in before) return@runCatching false
            prefs.edit()
                .putStringSet(KEY_ROW_IDS, before + id)
                .apply()
            true
        }.getOrDefault(false)
    }

    /** The history row id a card came from (`historyRowId`, else its id). */
    fun rowIdOf(card: UpNextItem): String? {
        card.historyRowId?.takeIf { it.isNotBlank() }?.let { return it }
        if (!card.id.startsWith("history:", ignoreCase = true)) return null
        val raw = card.id.substringAfter("history:")
        val pairAt = raw.indexOf(":s")
        return (if (pairAt > 0) raw.substring(0, pairAt) else raw)
            .takeIf { it.isNotBlank() }
    }
}
