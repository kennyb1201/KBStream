package com.kennyb1201.kbstream.data.debrid

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage

/**
 * Where [TorBoxResolveMemo] lives: one profile-scoped preference file, one
 * string, no schema of its own.
 *
 * Profile-scoped because the TorBox key is per profile: the file name
 * ([ProfileStorage.prefsName]) is what keeps one person's ids out of another's
 * store even before the fingerprint inside the entries does.
 *
 * Every call is fail-soft. A memo that cannot be read is a spent lookup, and a
 * memo that cannot be written is a lookup the next cold start pays again -
 * neither is a failed play, so nothing here may reach the caller.
 */
internal object TorBoxResolveMemoStore {

    private const val TAG = "TORBOX"
    private const val PREFS_NAME = "torbox_resolve_memo"
    private const val KEY = "entries"

    private fun prefs(context: Context) =
        Prefs.file(context, ProfileStorage.prefsName(context, PREFS_NAME))

    /** Every remembered entry, or an empty map. */
    fun read(context: Context): Map<String, TorBoxResolveMemo.Entry> = runCatching {
        TorBoxResolveMemo.decode(prefs(context).getString(KEY, null).orEmpty())
    }.onFailure {
        Log.w(TAG, "resolve memo read failed: ${it.javaClass.simpleName}")
    }.getOrDefault(emptyMap())

    /** Replaces the store with [entries]. */
    fun write(context: Context, entries: Map<String, TorBoxResolveMemo.Entry>) {
        runCatching {
            prefs(context).edit().putString(KEY, TorBoxResolveMemo.encode(entries)).apply()
        }.onFailure {
            Log.w(TAG, "resolve memo write failed: ${it.javaClass.simpleName}")
        }
    }

    /** Drops every entry of one key+profile - used when the key changes. */
    fun clearScope(context: Context, apiKey: String, profileId: String?) {
        val scope = TorBoxResolveMemo.scopeKey(apiKey, profileId) + "|"
        val entries = read(context)
        val kept = entries.filterKeys { !it.startsWith(scope) }
        if (kept.size != entries.size) write(context, kept)
    }
}
