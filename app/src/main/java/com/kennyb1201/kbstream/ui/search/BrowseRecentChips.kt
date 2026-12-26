package com.kennyb1201.kbstream.ui.search

import android.content.Context
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.tmdb.canonicalGenreId

/** One Browse chip the profile opened recently. */
data class RecentBrowseChip(
    val categoryKey: String,
    val id: Int,
    val name: String,
    val canonicalName: String = name
)

/**
 * Per-profile, ordered list of recently opened Browse chips, newest first.
 *
 * Stored on disk beside the hidden-chip set so the list survives restarts and
 * never leaks between profiles. The canonical name keeps a chip's identity
 * stable when the UI language changes.
 */
object BrowseRecentChips {
    private const val PREFS = "kbstream_recent_browse_chips"
    private const val KEY_RECENT = "recent"
    private const val FIELD = "\u0002"
    private const val RECORD = "\u0003"
    const val MAX = 12

    fun get(context: Context): List<RecentBrowseChip> {
        val raw = prefs(context).getString(KEY_RECENT, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split(RECORD).mapNotNull { record ->
            val fields = record.split(FIELD)
            if (fields.size < 3) return@mapNotNull null
            val category = fields[0].trim()
            val storedId = fields[1].toIntOrNull() ?: return@mapNotNull null
            val name = fields[2]
            if (category.isEmpty() || name.isBlank()) return@mapNotNull null
            RecentBrowseChip(
                categoryKey = category,
                id = if (category == "genres") canonicalGenreId(storedId) else storedId,
                name = name,
                canonicalName = fields.getOrNull(3)?.takeIf { it.isNotBlank() } ?: name
            )
        }
    }

    fun record(context: Context, categoryKey: String, entry: BrowseEntry): List<RecentBrowseChip> {
        val canonical = entry.canonicalName.ifBlank { entry.name }.trim()
        val entryId = if (categoryKey == "genres") canonicalGenreId(entry.id) else entry.id
        val next = buildList {
            add(
                RecentBrowseChip(
                    categoryKey = categoryKey,
                    id = entryId,
                    name = entry.name,
                    canonicalName = canonical
                )
            )
            get(context).forEach { old ->
                val same = old.categoryKey == categoryKey &&
                    (old.id == entryId || old.name == entry.name || old.canonicalName == canonical)
                if (!same) add(old)
            }
        }.take(MAX)
        persist(context, next)
        return next
    }

    fun clear(context: Context) {
        prefs(context).edit().remove(KEY_RECENT).apply()
    }

    private fun persist(context: Context, list: List<RecentBrowseChip>) {
        val encoded = list.joinToString(RECORD) { chip ->
            listOf(
                chip.categoryKey,
                chip.id.toString(),
                chip.name,
                chip.canonicalName
            ).joinToString(FIELD)
        }
        prefs(context).edit().putString(KEY_RECENT, encoded).apply()
    }

    private fun prefs(context: Context) = Prefs.file(context, ProfileStorage.prefsName(context, PREFS))
}
