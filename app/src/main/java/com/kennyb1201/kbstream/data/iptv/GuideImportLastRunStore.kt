package com.kennyb1201.kbstream.data.iptv

import android.content.Context
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage

/**
 * B5: count-only summary of the last guide import attempt for one source.
 * Used by diagnostics so a "too large" report can be split into bytes read,
 * parsed/kept rows, truncated fields and the outcome class. No URL, title,
 * credential or body text is stored here.
 */
data class GuideImportLastRun(
    val bytesRead: Long = 0L,
    val parsedPrograms: Int = 0,
    val keptPrograms: Int = 0,
    val truncatedFields: Int = 0,
    val outcome: String = "unknown",
    val dbBytes: Long? = null,
    val freeBytes: Long? = null
)

internal object GuideImportLastRunStore {

    private const val KEY_PREFIX = "epg_import_last_run_"

    private fun prefs(context: Context) =
        Prefs.file(context, ProfileStorage.prefsName(context, GuideFiles.PREFS))

    fun put(context: Context, url: String, run: GuideImportLastRun) {
        val encoded = listOf(
            run.bytesRead,
            run.parsedPrograms,
            run.keptPrograms,
            run.truncatedFields,
            run.outcome.replace('|', '_'),
            run.dbBytes ?: -1L,
            run.freeBytes ?: -1L
        ).joinToString("|")
        prefs(context).edit().putString(KEY_PREFIX + url, encoded).apply()
    }

    /** Drops [url]'s count-only line (a removed guide source). */
    fun clear(context: Context, url: String) {
        prefs(context).edit().remove(KEY_PREFIX + url).apply()
    }

    fun get(context: Context, url: String): GuideImportLastRun? {
        val raw = prefs(context).getString(KEY_PREFIX + url, null) ?: return null
        val fields = raw.split('|')
        if (fields.size < 5) return null
        return GuideImportLastRun(
            bytesRead = fields[0].toLongOrNull() ?: 0L,
            parsedPrograms = fields[1].toIntOrNull() ?: 0,
            keptPrograms = fields[2].toIntOrNull() ?: 0,
            truncatedFields = fields[3].toIntOrNull() ?: 0,
            outcome = fields[4],
            dbBytes = fields.getOrNull(5)?.toLongOrNull()?.takeIf { it >= 0L },
            freeBytes = fields.getOrNull(6)?.toLongOrNull()?.takeIf { it >= 0L }
        )
    }
}
