package com.kennyb1201.kbstream.data.tmdb

import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.settings.AppLanguage
import java.util.Locale

/**
 * Resource-backed born/age templates for the Actor meta line (Actor Batch E).
 *
 * Dates come from the App Language locale, not the device locale. The English
 * fallback keeps the pure JVM helpers deterministic when no Application
 * context is configured.
 */
internal object PersonMetaText {

    private fun string(
        id: Int,
        fallback: String,
        locale: Locale,
        vararg args: Any
    ): String {
        val context = AppLanguage.configuredContext()
        if (context != null && locale == AppLanguage.currentDisplayLocale()) {
            val localized = runCatching { AppLanguage.localizedContext(context) }
                .getOrDefault(context)
            val value = runCatching {
                localized.getString(id, *args)
            }.getOrNull()
            if (value != null) return value
        }
        return String.format(locale, fallback, *args)
    }

    fun born(date: String, age: Int, locale: Locale): String =
        string(R.string.actor_born, "Born %1\$s (age %2\$d)", locale, date, age)

    fun lifetime(born: String, died: String, age: Int, locale: Locale): String =
        string(
            R.string.actor_lifetime,
            "%1\$s – %2\$s (age %3\$d)",
            locale,
            born,
            died,
            age
        )
}
