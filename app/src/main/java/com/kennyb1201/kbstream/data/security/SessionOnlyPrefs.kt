package com.kennyb1201.kbstream.data.security

import android.content.SharedPreferences

/**
 * A token store that lives only in this process (release blocker spec
 * 2026-12-11, F9).
 *
 * Returned by [SecureTokenStore] when a credential store CANNOT be encrypted
 * and writing it to disk would put a live session in the clear. The alternative
 * - the plaintext fallback file - is what this stops being the answer for a
 * release build: a stranger's refresh token must not end up readable on a box
 * whose keystore is damaged, and the honest cost of refusing is one sign-in per
 * launch, not a leak.
 *
 * Everything a caller needs still works: reads, writes, `commit`, and change
 * listeners that never fire (nothing else can write this store, so there is no
 * change to report). A restart drops the values, which is the whole point.
 */
internal class SessionOnlyPrefs : SharedPreferences {

    private val values = mutableMapOf<String, Any>()

    override fun getAll(): Map<String, *> = synchronized(values) { values.toMap() }

    override fun getString(key: String?, defValue: String?): String? =
        synchronized(values) { values[key] as? String } ?: defValue

    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        synchronized(values) {
            @Suppress("UNCHECKED_CAST")
            (values[key] as? Set<String>)?.toMutableSet()
        } ?: defValues

    override fun getInt(key: String?, defValue: Int): Int =
        synchronized(values) { values[key] as? Int } ?: defValue

    override fun getLong(key: String?, defValue: Long): Long =
        synchronized(values) { values[key] as? Long } ?: defValue

    override fun getFloat(key: String?, defValue: Float): Float =
        synchronized(values) { values[key] as? Float } ?: defValue

    override fun getBoolean(key: String?, defValue: Boolean): Boolean =
        synchronized(values) { values[key] as? Boolean } ?: defValue

    override fun contains(key: String?): Boolean = synchronized(values) { values.containsKey(key) }

    override fun edit(): SharedPreferences.Editor = Editor()

    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?
    ) = Unit

    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?
    ) = Unit

    private inner class Editor : SharedPreferences.Editor {

        private val staged = mutableMapOf<String, Any?>()
        private var clearFirst = false

        override fun putString(key: String?, value: String?): SharedPreferences.Editor =
            stage(key, value)

        override fun putStringSet(
            key: String?,
            values: MutableSet<String>?
        ): SharedPreferences.Editor = stage(key, values?.toSet())

        override fun putInt(key: String?, value: Int): SharedPreferences.Editor =
            stage(key, value)

        override fun putLong(key: String?, value: Long): SharedPreferences.Editor =
            stage(key, value)

        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor =
            stage(key, value)

        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor =
            stage(key, value)

        override fun remove(key: String?): SharedPreferences.Editor = stage(key, null)

        override fun clear(): SharedPreferences.Editor {
            clearFirst = true
            staged.clear()
            return this
        }

        override fun commit(): Boolean {
            applyNow()
            return true
        }

        override fun apply() {
            applyNow()
        }

        private fun stage(key: String?, value: Any?): SharedPreferences.Editor {
            if (key != null) staged[key] = value
            return this
        }

        private fun applyNow() {
            synchronized(values) {
                if (clearFirst) values.clear()
                staged.forEach { (key, value) ->
                    if (value == null) values.remove(key) else values[key] = value
                }
            }
            staged.clear()
            clearFirst = false
        }
    }
}
