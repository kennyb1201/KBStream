package com.kennyb1201.kbstream.ui.actor

import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.settings.AppLanguage
import java.util.Locale

/**
 * Resource-backed Actor copy (Actor Batch E).
 *
 * Compose surfaces use `stringResource` directly for static labels. This
 * helper exists for the pure rules and the ViewModel, which have no Composable
 * but still need the profile's app language. When no Application context is
 * configured (JVM tests), the English fallback keeps the rules deterministic.
 */
internal object ActorText {

    private fun string(id: Int, fallback: String, vararg args: Any): String {
        val context = AppLanguage.configuredContext()
        if (context != null) {
            val localized = runCatching { AppLanguage.localizedContext(context) }
                .getOrDefault(context)
            val value = runCatching {
                if (args.isEmpty()) localized.getString(id)
                else localized.getString(id, *args)
            }.getOrNull()
            if (value != null) return value
        }
        return if (args.isEmpty()) {
            fallback
        } else {
            String.format(Locale.US, fallback, *args)
        }
    }

    fun viewMore(): String = string(R.string.actor_view_more, "VIEW MORE")

    fun viewLess(): String = string(R.string.actor_view_less, "VIEW LESS")

    fun topWork(): String = string(R.string.actor_top_work, "Top work")

    fun knownFor(title: String): String =
        string(R.string.actor_known_for, "Known for %1\$s", title)

    fun loadFailed(): String =
        string(R.string.actor_load_failed, "Couldn't load this person.")
}
