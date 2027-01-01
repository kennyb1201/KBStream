package com.kennyb1201.kbstream.ui.player

import android.content.Context
import android.content.SharedPreferences
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * Shared state used to communicate "next episode" navigation from
 * NativePlayerActivity back to MainActivity without relying on
 * activity results (which can be unreliable when onStop blocks).
 *
 * On Fire TV devices under memory pressure the OS frequently destroys the
 * backgrounded MainActivity while the player is up (4K HEVC playback makes
 * this much more likely). A purely in-memory handoff is lost in that case:
 * the player's result callback then runs on a RECREATED activity that has no
 * saved result, falls through to the "normal back exit" branch, and the user
 * lands on the restored screen — which feels like "Next Episode sends me
 * Home". Persisting the pending handoff to SharedPreferences makes it
 * survive process death; the pending result marker additionally lets the
 * callback recover the intent extras it saved before finishing.
 */
object NextEpisodeResult {
    private const val PREFS_NAME = "kbstream_next_episode"
    private const val KEY_PENDING = "pending_next_episode_json"
    private const val KEY_HANDOFF_AT = "pending_handoff_at"
    private const val KEY_COUNTDOWN_FIRED = "pending_countdown_fired"

    /**
     * Trailing marker on the encoded handoff while random mode is on. A
     * non-numeric tail keeps the format backward compatible: the decoder reads
     * the fixed fields from the END, so it drops this marker first and the
     * older five/six/seven-field layout still parses.
     */
    private const val RANDOM_MARKER = "#rnd"

    @Volatile var pendingNextEpisode: PendingNext? = null

    /**
     * Last stream id this process's cold/resume recovery already routed. A late
     * player-result callback with the same next_episode extras must not advance
     * it a second time (callback/recovery race acceptance).
     */
    @Volatile var lastRecoveryRoutedStreamId: String? = null

    data class PendingNext(
        val season: Int,
        val episode: Int,
        val title: String,
        val streamId: String,
        val runtimeMinutes: Int? = null,
        /**
         * Binge-watching group of the stream that just finished (Stremio
         * behaviorHints.bingeGroup). Carried across the episode handoff so
         * the next episode's stream resolver can prefer/reuse the same
         * group — see the binge-group settings in AppPreferences.
         */
        val bingeGroup: String? = null,
        /**
         * Best-effort addon identity of the stream that just finished
         * (parsed from the stream title line). Used by the "Reuse Binge
         * Group" tier when the next episode's streams no longer carry the
         * previous group tag.
         */
        val addonName: String? = null,
        /**
         * Synopsis of the episode being handed TO, taken from the same cached
         * TMDB season lookup the Up Next panel already performs. Null when
         * that lookup had not answered (or the source never resolved one), in
         * which case the caller falls back to the overview it already had.
         *
         * The handoff has always carried the next episode's NUMBER and title,
         * but the screen that built the intent only ever held the FINISHED
         * episode's synopsis - so the new session's overlay read
         * "S02E11" over S02E10's text.
         */
        val overview: String? = null,
        /**
         * The episode that just finished was started from the Random button:
         * the chain keeps picking random aired episodes instead of the
         * arithmetic next one.
         */
        val randomEpisodes: Boolean = false,
        /**
         * B1: the show's own name as the player held it (`itemName`). Trailing
         * and optional so every older persisted handoff still decodes: when the
         * launch was nameless this can be the placeholder/raw id, and the shell
         * heals it by parentId before building the next target.
         */
        val showName: String? = null
    )

    // -- In-memory handoff (same process) -----------------------------------

    fun consume(): PendingNext? = synchronized(this) {
        val p = pendingNextEpisode
        pendingNextEpisode = null
        p
    }

    // -- Persisted handoff (survives process death) --------------------------

    fun persist(
        context: Context,
        pending: PendingNext,
        countdownFired: Boolean = false
    ) {
        pendingNextEpisode = pending
        lastRecoveryRoutedStreamId = null
        // commit(), not apply(): the player finishes immediately after
        // persisting, so this write has to be on disk before the process may
        // die - an unflushed apply() loses the handoff across process death, and
        // the in-memory copy only covers same-process recreation. clearPrefs in
        // this same file and ActorHandoff.persist both use commit() for exactly
        // this reason.
        prefs(context).edit()
            .putString(KEY_PENDING, encode(pending))
            .putLong(KEY_HANDOFF_AT, System.currentTimeMillis())
            .putBoolean(KEY_COUNTDOWN_FIRED, countdownFired)
            .commit()
    }

    /** When the currently persisted handoff was written (0 when unknown). */
    fun handoffAt(context: Context): Long =
        prefs(context).getLong(KEY_HANDOFF_AT, 0L)

    /** Whether the currently persisted handoff was started by a countdown. */
    fun lastHandoffWasCountdown(context: Context): Boolean =
        prefs(context).getBoolean(KEY_COUNTDOWN_FIRED, false)

    /**
     * A consumed handoff plus which store answered: "memory" or "prefs".
     * The player-result callback traces this so a paste can name where a
     * handoff came from without guessing.
     */
    data class Consumed(val pending: PendingNext, val source: String)

    /**
     * Called from the player-result callback. Returns the pending handoff,
     * first from memory, then from prefs (process was recreated) and clears
     * whichever store it consumed from, so no stale handoff can replay later.
     * The result also reports which store answered.
     */
    fun consumePersisted(context: Context): Consumed? = synchronized(this) {
        // Prefs must be cleared in BOTH branches: when the in-memory handoff
        // wins, the persisted copy still holds KEY_PENDING, and the next cold
        // launch's restoreIfDropped() would replay this stale episode.
        val fromMemory = consume()
        if (fromMemory != null) {
            clearPrefs(context)
            return Consumed(fromMemory, "memory")
        }
        val fromPrefs = decode(prefs(context).getString(KEY_PENDING, null))
        if (fromPrefs != null) {
            clearPrefs(context)
            return Consumed(fromPrefs, "prefs")
        }
        null
    }

    /**
     * Read-only look at whether a handoff is waiting, without consuming it.
     * Used by the resume watchdog before it decides to route through
     * [restoreIfDropped], which stays the single consumption point.
     */
    fun peekPersisted(context: Context): PendingNext? = synchronized(this) {
        pendingNextEpisode ?: decode(prefs(context).getString(KEY_PENDING, null))
    }

    /**
     * Startup safety net: if the app was killed while a handoff was pending
     * and the result callback never ran, this resurfaces it so the user still
     * gets the next episode instead of silently landing on Home.
     */
    fun restoreIfDropped(context: Context): PendingNext? = synchronized(this) {
        val pending = decode(prefs(context).getString(KEY_PENDING, null))
        if (pending != null) {
            // Clear BOTH stores, not just prefs. The in-memory copy used to
            // survive this recovery, so the player-result callback (or a later
            // consumePersisted) picked the SAME handoff up again on top of the
            // recovery and started the episode a second time - which reads as
            // "autoplay played the same episode twice". Fire TV recreating the
            // backgrounded MainActivity mid-handoff is exactly the case this
            // recovery exists for, so the two paths overlap in practice.
            pendingNextEpisode = null
            clearPrefs(context)
        }
        pending
    }

    /**
     * A1: consume only at the recovery's route decision. If a callback or a
     * sibling recovery already spent this exact ticket, return false and write
     * nothing; one advance still happens, owned by the first claimer.
     */
    fun consumeIfStillPending(context: Context, expected: PendingNext): Boolean =
        synchronized(this) {
            val current = pendingNextEpisode ?:
                decode(prefs(context).getString(KEY_PENDING, null))
            if (current == null || current != expected) return@synchronized false
            pendingNextEpisode = null
            clearPrefs(context)
            true
        }

    /** Marks a recovery route so a late duplicate callback cannot advance twice. */
    fun markRecoveryRouted(streamId: String) {
        lastRecoveryRoutedStreamId = streamId
    }

    /** True when this stream id was already routed by recovery in this process. */
    fun wasRecoveryRouted(streamId: String?): Boolean =
        !streamId.isNullOrBlank() && lastRecoveryRoutedStreamId == streamId

    fun clear(context: Context) {
        pendingNextEpisode = null
        clearPrefs(context)
        prefs(context).edit()
            .remove(KEY_HANDOFF_AT)
            .remove(KEY_COUNTDOWN_FIRED)
            .commit()
    }

    private fun clearPrefs(context: Context) {
        // commit(), not apply(): a handoff that was consumed from the in-memory
        // cache must not survive a process kill on disk, or the next launch's
        // restoreIfDropped() replays an episode the viewer has since watched -
        // which reads as the binge restarting from the episode it began on.
        // A tiny prefs file, so the synchronous write is cheap. Metadata for
        // this handoff (timestamp, countdown flag) stays until the next persist
        // or clear so recovery can inspect it after consuming the ticket.
        prefs(context).edit().remove(KEY_PENDING).commit()
    }

    private fun prefs(context: Context): SharedPreferences =
        Prefs.file(context, PREFS_NAME)

    /**
     * Serializes a handoff for the SharedPreferences copy. Internal (rather
     * than private) so the wire format itself is unit-testable without an
     * Android Context - see NextEpisodeResultOverviewContractTest.
     */
    internal fun encode(p: PendingNext): String =
        "${p.season}|${p.episode}|${p.title}|${p.streamId}|${p.runtimeMinutes ?: -1}" +
            "|${p.bingeGroup?.replace("|", "") ?: ""}" +
            "|${p.addonName?.replace("|", "") ?: ""}" +
            "|${p.overview?.replace("|", "") ?: ""}" +
            // B1: trailing optional field. Omitted when blank so the wire
            // string stays byte-identical to the pre-showName format.
            (p.showName?.replace("|", "")?.takeIf { it.isNotBlank() }?.let { "|$it" } ?: "") +
            if (p.randomEpisodes) "|$RANDOM_MARKER" else ""

    /** The [encode] counterpart. Internal for the same reason. */
    internal fun decode(raw: String?): PendingNext? {
        if (raw.isNullOrBlank()) return null
        // Titles can contain '|'; streamId and the trailing runtime/binge/
        // addon-name/overview fields never do (a pipe in the overview is
        // stripped by encode), so the fixed fields are taken from the END and
        // everything in between is the title. Nine fields = current format with
        // the trailing showName; eight = pre-showName (showName stays null,
        // overview still present); seven = pre-overview format (overview stays
        // null, and the caller's fallback covers it); six = pre-addon-name
        // (that stays null too); five = pre-binge-group.
        val rawParts = raw.split("|")
        val randomEpisodes = rawParts.lastOrNull() == RANDOM_MARKER
        val parts = if (randomEpisodes) rawParts.dropLast(1) else rawParts
        if (parts.size < 5) return null
        val season = parts[0].toIntOrNull() ?: return null
        val episode = parts[1].toIntOrNull() ?: return null
        // Only take the showName layout when the runtime slot is where that
        // layout puts it. An older eight-field record whose TITLE contains a
        // pipe splits into nine+ parts; the runtime slot then holds the stream
        // id, so it falls through to the eight-field branch and the title is
        // rejoined exactly as before.
        if (parts.size >= 9 && parts[parts.size - 5].toIntOrNull() != null) {
            val showName = parts[parts.size - 1].takeIf { it.isNotBlank() }
            val overview = parts[parts.size - 2].takeIf { it.isNotBlank() }
            val addonName = parts[parts.size - 3].takeIf { it.isNotBlank() }
            val bingeGroup = parts[parts.size - 4].takeIf { it.isNotBlank() }
            val runtime = parts[parts.size - 5].toIntOrNull()?.takeIf { it >= 0 }
            val streamId = parts[parts.size - 6]
            val title = parts.subList(2, parts.size - 6).joinToString("|")
            return PendingNext(
                season = season,
                episode = episode,
                title = title,
                streamId = streamId,
                runtimeMinutes = runtime,
                bingeGroup = bingeGroup,
                addonName = addonName,
                overview = overview,
                randomEpisodes = randomEpisodes,
                showName = showName
            )
        }
        if (parts.size >= 8) {
            val overview = parts[parts.size - 1].takeIf { it.isNotBlank() }
            val addonName = parts[parts.size - 2].takeIf { it.isNotBlank() }
            val bingeGroup = parts[parts.size - 3].takeIf { it.isNotBlank() }
            val runtime = parts[parts.size - 4].toIntOrNull()?.takeIf { it >= 0 }
            val streamId = parts[parts.size - 5]
            val title = parts.subList(2, parts.size - 5).joinToString("|")
            return PendingNext(
                season = season,
                episode = episode,
                title = title,
                streamId = streamId,
                runtimeMinutes = runtime,
                bingeGroup = bingeGroup,
                addonName = addonName,
                overview = overview,
                randomEpisodes = randomEpisodes
            )
        }
        if (parts.size >= 7) {
            val runtime = parts[parts.size - 3].toIntOrNull()?.takeIf { it >= 0 }
            val streamId = parts[parts.size - 4]
            val title = parts.subList(2, parts.size - 4).joinToString("|")
            val bingeGroup = parts[parts.size - 2].takeIf { it.isNotBlank() }
            val addonName = parts.last().takeIf { it.isNotBlank() }
            return PendingNext(
                season = season,
                episode = episode,
                title = title,
                streamId = streamId,
                runtimeMinutes = runtime,
                bingeGroup = bingeGroup,
                addonName = addonName,
                randomEpisodes = randomEpisodes
            )
        }
        if (parts.size >= 6) {
            val runtime = parts[parts.size - 2].toIntOrNull()?.takeIf { it >= 0 }
            val streamId = parts[parts.size - 3]
            val title = parts.subList(2, parts.size - 3).joinToString("|")
            val bingeGroup = parts.last().takeIf { it.isNotBlank() }
            return PendingNext(
                season = season,
                episode = episode,
                title = title,
                streamId = streamId,
                runtimeMinutes = runtime,
                bingeGroup = bingeGroup,
                randomEpisodes = randomEpisodes
            )
        }
        val runtime = parts.last().toIntOrNull()?.takeIf { it >= 0 }
        val streamId = parts[parts.size - 2]
        val title = parts.subList(2, parts.size - 2).joinToString("|")
        return PendingNext(
            season = season,
            episode = episode,
            title = title,
            streamId = streamId,
            runtimeMinutes = runtime,
            randomEpisodes = randomEpisodes
        )
    }
}
