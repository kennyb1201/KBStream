package com.kennyb1201.kbstream.data.reporting

import android.content.Context
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * The viewer's own answer to "may this device send crash reports?" (release
 * blocker spec 2026-12-11, F5).
 *
 * Until now the only way to stop the app reporting was to use a build with no
 * DSN baked in, which a public user cannot do. PRIVACY.md §6 said so, honestly,
 * and that is not good enough for a stranger.
 *
 * Device-local on purpose, not synced: consent belongs to the person holding
 * the remote, and a household's TV and a guest's phone should be able to answer
 * differently. The value is read once per process, before Sentry is set up, and
 * the store is a plain preference file - it holds one boolean and no secret.
 */
internal object CrashReportPrefs {

    private const val STORE = "kbstream_reporting"

    private const val KEY_ENABLED = "send_crash_reports"

    /** Decodes the one-boolean store off the main thread; the opt-out read stays synchronous. */
    fun warm(context: Context) {
        runCatching { Prefs.warm(context.applicationContext, STORE) }
    }

    /** Default ON: a build with a DSN exists to receive them, and most people never look. */
    fun enabled(context: Context): Boolean = runCatching {
        Prefs.file(context.applicationContext, STORE).getBoolean(KEY_ENABLED, true)
    }.getOrDefault(true)

    /**
     * Writes the choice. Takes effect on the NEXT process start: Sentry is
     * initialised once as the Application starts, and tearing it down inside a
     * live process would leave whatever it already captured in flight.
     */
    fun setEnabled(context: Context, enabled: Boolean) {
        runCatching {
            Prefs.file(context.applicationContext, STORE).edit()
                .putBoolean(KEY_ENABLED, enabled)
                .apply()
        }
    }
}
