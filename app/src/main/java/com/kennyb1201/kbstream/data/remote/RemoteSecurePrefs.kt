package com.kennyb1201.kbstream.data.remote

import android.content.Context
import android.content.SharedPreferences
import com.kennyb1201.kbstream.data.security.SecureTokenStore
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * Opens a remote credential store through [SecureTokenStore] and moves any
 * values from the old plain DataStore file once. Remote bearer tokens must not
 * stay in a plaintext preference file.
 */
internal object RemoteSecurePrefs {

    private const val KEY_MIGRATED = "__remote_legacy_migrated"

    fun open(context: Context, name: String): SharedPreferences {
        val app = context.applicationContext
        val target = SecureTokenStore.prefs(app, name, legacyPlaintext = true)
        if (target.getBoolean(KEY_MIGRATED, false)) return target
        runCatching {
            if (Prefs.names(app).contains(name)) {
                val legacy = Prefs.file(app, name)
                val entries = legacy.all
                if (entries.isNotEmpty()) {
                    val editor = target.edit()
                    entries.forEach { (key, value) ->
                        when (value) {
                            is String -> editor.putString(key, value)
                            is Boolean -> editor.putBoolean(key, value)
                            is Int -> editor.putInt(key, value)
                            is Long -> editor.putLong(key, value)
                            is Float -> editor.putFloat(key, value)
                            is Set<*> -> {
                                val strings = value.filterIsInstance<String>().toSet()
                                editor.putStringSet(key, strings)
                            }
                        }
                    }
                    editor.apply()
                }
                Prefs.delete(app, name)
            }
            target.edit().putBoolean(KEY_MIGRATED, true).apply()
        }
        return target
    }
}
