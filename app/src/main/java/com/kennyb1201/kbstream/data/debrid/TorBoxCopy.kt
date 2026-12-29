package com.kennyb1201.kbstream.data.debrid

import com.kennyb1201.kbstream.data.settings.AppLanguage

/**
 * Batch H1: TorBox copy helper.
 *
 * Pure rules keep their English fallback for JVM tests and non-UI callers, while
 * a configured device locale paints the matching string resource. The fallback
 * is already formatted so JVM tests see exactly the pinned English text.
 */
internal object TorBoxCopy {

    fun text(resId: Int, fallback: String, vararg args: Any?): String {
        val configured = runCatching { AppLanguage.configuredContext() }.getOrNull()
            ?: return fallback
        val context = runCatching { AppLanguage.localizedContext(configured) }
            .getOrDefault(configured)
        return runCatching {
            if (args.isEmpty()) {
                context.getString(resId)
            } else {
                val formatArgs: Array<Any> = Array(args.size) { index -> args[index] ?: "" }
                context.getString(resId, *formatArgs)
            }
        }.getOrDefault(fallback)
    }
}
