package com.kennyb1201.kbstream.data.reporting

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import java.util.UUID
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * The playback attempt that was running when the process died.
 *
 * Why this exists: every other record this app keeps dies with the process.
 * [CrashReporter]'s ring, [PlaybackSessionTrace] and [PlaybackEngineTrace] are
 * all in memory, and Sentry only sees what a handler got to run for - a Java
 * exception, a native abort, an ANR. A process that is *killed* runs nothing:
 * the viewer is simply back on the launcher, mid-episode, and the next launch
 * has no idea a session was ever open. That is the report this answers ("after
 * clicking play it kicks me back to the launcher, with no Sentry error
 * recorded") - and the answer it needs is not another in-memory line.
 *
 * So the attempt is written to disk when an engine starts, moved along at two
 * checkpoints (a picture, or the screen being left), and DELETED on a clean
 * exit. A marker that is still there on the next launch is therefore proof the
 * previous session never got to finish - and it carries the engine, the
 * episode, how far it had got, and whether it ever had a picture.
 *
 * Deliberately not a crash handler: a death that Sentry *does* capture already
 * arrives with a stack. This is for the deaths that leave nothing at all, and it
 * is the stage that separates the interesting ones (still loading) from the
 * ordinary ones (a backgrounded player reclaimed by the system).
 *
 * Durable by construction: [arm] and [clear] commit, because losing either one
 * turns into a false report - a missing arm hides a death, a missing clear
 * invents one. [noteStage] applies, because it is a checkpoint whose absence
 * still leaves a usable record behind.
 */
internal object PlaybackDeathMarker {

    private const val PREFS = "playback_death_marker"
    private const val KEY_TOKEN = "token"
    private const val KEY_ENGINE = "engine"
    private const val KEY_PHASE = "phase"
    private const val KEY_LABEL = "label"
    private const val KEY_STAGE = "stage"
    private const val KEY_POSITION_MS = "position_ms"
    private const val KEY_OPEN_FOR_MS = "open_for_ms"
    private const val KEY_ARMED_ELAPSED_MS = "armed_elapsed_ms"
    private const val KEY_SOURCE_HOST = "source_host"

    /** Engine names, as the report reads them. */
    const val ENGINE_EXO = "exo"
    const val ENGINE_MPV = "mpv"
    const val ENGINE_EXTERNAL = "external"

    /**
     * The pre-playback hand-off: MainActivity's "Finding sources" splash, which
     * resolves a launch before any player activity exists.
     *
     * The attempt begins here, not in the engine, and on the boxes this ships
     * to it can also END here (field 2026-12-07: "it was on loading splash
     * screen than sent me to launcher", twice on a Fire TV, with nothing in
     * Sentry to look at). Until this name existed the marker was armed only by
     * the engines, so a process the box killed while the splash resolved was
     * indistinguishable from a clean exit - and a kill leaves no stack for the
     * crash feed either.
     */
    const val ENGINE_SPLASH = "splash"

    /**
     * Which wait of a splash attempt it was, for the three phases that share
     * [ENGINE_SPLASH].
     *
     * The phases are not interchangeable: a Continue Watching press spends most
     * of its wait resolving the title ([PHASE_TITLE]), an ordinary press spends
     * it walking the add-ons ([PHASE_SOURCES]), and a picker pick spends it starting the
     * activity ([PHASE_PLAYER_LAUNCH]). Before these, all three reported as
     * "splash playback ... still loading", so a death could not be read back to
     * the wait that caused it (Sentry ANDROID-1S, 2026-12-08).
     */
    const val PHASE_TITLE = "resolving the title"

    /** The add-on walk behind "Finding sources…". */
    const val PHASE_SOURCES = "finding sources"

    /** The player Activity's own start, before it exists to arm a marker. */
    const val PHASE_PLAYER_LAUNCH = "the player launch"

    /** No picture yet: the death happened on the way in. */
    const val STAGE_LOADING = "loading"

    /** A picture was up: the death happened under a running session. */
    const val STAGE_PLAYING = "playing"

    /** The screen was left behind (paused, or the external app in front). */
    const val STAGE_BACKGROUND = "background"

    /**
     * A session the process died under.
     *
     * [openForMs] is how long the player had been open at the LAST checkpoint,
     * not at the death: the death leaves nothing to time it with. It is enough
     * to tell "died four seconds in" from "died forty minutes in".
     */
    data class Death(
        val engine: String,
        val label: String,
        val stage: String,
        val positionMs: Long,
        val openForMs: Long,
        val sourceHost: String,
        /**
         * Which wait of a splash attempt it was, or blank for a playback one.
         *
         * Blank by default so every attempt that predates the field, and every
         * engine's own arm, reads exactly as it did before.
         */
        val phase: String = ""
    ) {
        /**
         * Whether the player was on screen when the process died.
         *
         * False only for [STAGE_BACKGROUND], which is the ordinary case of the
         * system reclaiming a paused or handed-off player - the external engine
         * is backgrounded for the whole of the film by design - so it is worth a
         * line in the diagnostics export but not an event in Sentry.
         */
        val wasOnScreen: Boolean
            get() = stage != PlaybackDeathMarker.STAGE_BACKGROUND

        /**
         * The one sentence every consumer reports.
         *
         * [exit] is the OS's account of how the process ended, when the
         * platform kept one (see [ProcessExitRecord]). It is appended rather
         * than woven in so a launch with no record reads exactly as it did
         * before - the facts in this sentence are the marker's own, and the
         * cause is an addition, not a replacement.
         */
        fun sentence(exit: ProcessExit? = null): String =
            PlaybackDeathMarker.describe(this, exit)
    }

    /**
     * The report as a Throwable, for [CrashReporter.recordNonFatal].
     *
     * A type of its own so the dashboard groups "playback process died" apart
     * from a caught exception, and no stack: there is no call site to show -
     * the process was killed, which is the whole point. The message carries
     * every fact the report has.
     */
    class DeathReport(message: String) : RuntimeException(message) {
        override fun fillInStackTrace(): Throwable = this
    }

    /**
     * Records the start of an attempt and returns its token.
     *
     * The token is what makes two sessions in one process safe: a handoff or a
     * next-episode launch starts the successor activity before the predecessor
     * is destroyed, so both an arm and a clear can arrive out of order. Every
     * later write (and the clear) is ignored unless it carries the token that
     * is currently stored, so the newest session always owns the marker.
     *
     * [title], [season] and [episode] are the session's own fields, and
     * [sourceUrl] is reduced to its host here rather than at the call site: a
     * stream URL can carry a token in its query, and only the host answers the
     * question this asks ("was it one add-on's links").
     *
     * [phase] names which wait of a splash attempt this is (see [PHASE_TITLE])
     * and is blank for an engine's own arm, which has a single wait to report.
     */
    fun arm(
        context: Context,
        engine: String,
        title: String,
        season: Int?,
        episode: Int?,
        sourceUrl: String?,
        phase: String = ""
    ): String {
        val token = UUID.randomUUID().toString().take(8)
        // A new session owns its own cadence; the previous session's checkpoint
        // time must not delay this one's first position write.
        lastProgressAtMs = 0L
        runCatching {
            prefs(context).edit()
                .putString(KEY_TOKEN, token)
                .putString(KEY_ENGINE, engine)
                .putString(KEY_LABEL, label(title, season, episode))
                .putString(KEY_STAGE, STAGE_LOADING)
                .putLong(KEY_POSITION_MS, 0L)
                .putLong(KEY_OPEN_FOR_MS, 0L)
                .putLong(KEY_ARMED_ELAPSED_MS, SystemClock.elapsedRealtime())
                .putString(KEY_SOURCE_HOST, hostOf(sourceUrl))
                .putString(KEY_PHASE, phase)
                .commit()
        }
        return token
    }

    /**
     * Moves the attempt along. Ignored unless [token] still owns the marker, and
     * never throws: these are called from a first-frame callback and from
     * `onStop`, neither of which may fail over bookkeeping.
     */
    fun noteStage(context: Context, token: String, stage: String, positionMs: Long) {
        if (token.isEmpty()) return
        runCatching {
            val store = prefs(context)
            if (store.getString(KEY_TOKEN, null) != token) return
            val armedElapsed = store.getLong(KEY_ARMED_ELAPSED_MS, 0L)
            // The stage that leaves the screen is written SYNCHRONOUSLY, the
            // first-frame one is not. That asymmetry is the fix for a report the
            // field produced (Sentry ANDROID-1F): pressing HOME and being killed
            // in the next few hundred milliseconds is the ordinary background
            // reclaim, but an `apply()` that had not reached disk yet left the
            // marker reading PLAYING - so the ordinary reclaim was reported as
            // "the process died with the player playing" and turned up on the
            // crash feed as a fault. This write happens at most once per session,
            // on the way out, so committing it costs nothing worth measuring.
            val editor = store.edit()
                .putString(KEY_STAGE, stage)
                .putLong(KEY_POSITION_MS, positionMs.coerceAtLeast(0L))
                .putLong(
                    KEY_OPEN_FOR_MS,
                    (SystemClock.elapsedRealtime() - armedElapsed).coerceAtLeast(0L)
                )
            if (stage == STAGE_BACKGROUND) editor.commit() else editor.apply()
        }
    }

    /**
     * Where the playhead had got to, refreshed while the session runs.
     *
     * The two stage checkpoints alone left every mid-session death reading
     * `at 0:00` - the first-frame checkpoint is at zero by definition and the
     * next one is the exit - which is exactly the number that made Sentry
     * ANDROID-1F un-actionable (a 23-minute session reported at 0:00). This is
     * throttled here rather than at the call sites, so a player may hand it its
     * own progress tick as often as it likes.
     *
     * The stage is NEVER written here: a late progress callback must not turn a
     * background reclaim back into an on-screen death. Written with `apply()`
     * because a death loses at most the last half-minute, and a kill during
     * playback cannot be scheduled around.
     */
    fun noteProgress(context: Context, token: String, positionMs: Long) {
        if (token.isEmpty()) return
        val now = SystemClock.elapsedRealtime()
        if (!progressCheckpointDue(lastProgressAtMs, now)) return
        runCatching {
            val store = prefs(context)
            if (store.getString(KEY_TOKEN, null) != token) return
            lastProgressAtMs = now
            val armedElapsed = store.getLong(KEY_ARMED_ELAPSED_MS, 0L)
            store.edit()
                .putLong(KEY_POSITION_MS, positionMs.coerceAtLeast(0L))
                .putLong(KEY_OPEN_FOR_MS, (now - armedElapsed).coerceAtLeast(0L))
                .apply()
        }
    }

    /** When [noteProgress] last wrote, for the throttle below. */
    @Volatile
    private var lastProgressAtMs = 0L

    /**
     * True when a position checkpoint at [nowMs] is due.
     *
     * Pure so the cadence is a test rather than a claim, and zero-tolerant: a
     * process that has written none yet takes the first tick it is handed.
     */
    internal fun progressCheckpointDue(lastMs: Long, nowMs: Long): Boolean =
        lastMs <= 0L || nowMs - lastMs >= PROGRESS_CHECKPOINT_MS

    /** How often a running session's position is allowed to be written. */
    const val PROGRESS_CHECKPOINT_MS = 30_000L

    /**
     * The attempt ended normally: forget it.
     *
     * Called from `onDestroy`, and only for the session that still owns the
     * marker - a successor that has already armed itself must not be cleared by
     * the activity it replaced.
     */
    fun clear(context: Context, token: String) {
        if (token.isEmpty()) return
        runCatching {
            val store = prefs(context)
            if (store.getString(KEY_TOKEN, null) != token) return
            store.edit().clear().commit()
        }
    }

    /**
     * Reads and removes a surviving attempt, or null when the last session ended
     * cleanly (which is every launch that is not the one after a death).
     *
     * Read-once on purpose: the same death must not be re-reported on every
     * launch, and the marker has to be gone before the next session arms.
     */
    fun consume(context: Context): Death? {
        val store = prefs(context)
        if (store.getString(KEY_TOKEN, null).isNullOrEmpty()) return null
        val death = Death(
            engine = store.getString(KEY_ENGINE, null).orEmpty().ifBlank { "unknown" },
            label = store.getString(KEY_LABEL, null).orEmpty().ifBlank { "unknown title" },
            stage = store.getString(KEY_STAGE, null).orEmpty().ifBlank { STAGE_LOADING },
            positionMs = store.getLong(KEY_POSITION_MS, 0L),
            openForMs = store.getLong(KEY_OPEN_FOR_MS, 0L),
            sourceHost = store.getString(KEY_SOURCE_HOST, null).orEmpty(),
            phase = store.getString(KEY_PHASE, null).orEmpty()
        )
        runCatching { store.edit().clear().commit() }
        lastProgressAtMs = 0L
        return death
    }

    /**
     * The sentence both the Sentry event and the diagnostics export carry.
     *
     * One line, because it is read on a TV-sized diagnostics screen and inside a
     * Sentry event title: engine, what the player was doing, the episode, and
     * the two clocks that say whether it died on the way in or deep into a
     * session - plus, when the platform recorded one, the cause [exit].
     */
    internal fun describe(death: Death, exit: ProcessExit? = null): String {
        val doing = when (death.stage) {
            STAGE_LOADING -> "still loading (no picture yet)"
            STAGE_PLAYING -> "playing"
            STAGE_BACKGROUND -> "in the background"
            else -> death.stage
        }
        val source = death.sourceHost.ifBlank { "unknown" }
        val cause = exit?.let { " — exit: ${it.label}" }.orEmpty()
        // The phase rides the engine's own name: a splash has three waits, and
        // "died on the splash" alone was as un-actionable as the 0:00 playhead
        // [noteProgress] exists for (Sentry ANDROID-1S, 2026-12-08).
        val engine = if (death.phase.isBlank()) {
            death.engine
        } else {
            "${death.engine} (${death.phase})"
        }
        return "$engine playback: the process died with the player $doing — " +
            "\"${death.label}\" at ${clock(death.positionMs)}, " +
            "open ${clock(death.openForMs)}, source $source$cause"
    }

    /** `mm:ss`, or `h:mm:ss` past an hour. Negative reads as zero. */
    internal fun clock(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        fun two(value: Long) = if (value < 10L) "0$value" else "$value"
        return if (hours > 0L) {
            "$hours:${two(minutes)}:${two(seconds)}"
        } else {
            "${minutes}:${two(seconds)}"
        }
    }

    /**
     * `Show S2E5`, `Show`, or just the season when the number is missing.
     *
     * Capped: this sentence goes into a Sentry event title and a diagnostics
     * line, and a title that ran to the width of the file name would push the
     * stage - the part that says whether the death was interesting - out of view.
     */
    private fun label(title: String, season: Int?, episode: Int?): String {
        val name = title.trim().ifBlank { "unknown title" }.take(60)
        return when {
            season != null && episode != null -> "$name S${season}E$episode"
            season != null -> "$name S$season"
            else -> name
        }
    }

    private fun hostOf(sourceUrl: String?): String {
        if (sourceUrl.isNullOrBlank()) return ""
        return runCatching { Uri.parse(sourceUrl).host }.getOrNull().orEmpty()
    }

    private fun prefs(context: Context) = Prefs.file(context.applicationContext, PREFS)
}
