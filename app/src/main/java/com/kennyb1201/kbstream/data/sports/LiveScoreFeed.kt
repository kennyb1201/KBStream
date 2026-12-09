package com.kennyb1201.kbstream.data.sports

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.reporting.PollerRegistry
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.update.AppPresence
import com.kennyb1201.kbstream.data.update.PlaybackPresence
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The live scores the guide grid draws (round-2 F9 / F3, F3m).
 *
 * It deliberately owns no data path of its own. The scoreboard is the SAME
 * [EspnSportsRepository] the sports hub polls - one shared instance with its
 * own 60s live cache, so a grid and a hub open at the same moment cost one
 * download, not two - and the leagues are the same enabled set the hub reads.
 * Only what the hub would poll is polled here: a league the viewer turned off
 * has no scores to draw on any screen.
 *
 * Attach/detach is ref-counted rather than tied to a screen, because the grid
 * is a view inside two different screens (the TV guide and the phone guide).
 * Opening the grid attaches; leaving it detaches; the loop exists only while
 * something is watching, so a viewer browsing the list never pays for a poll
 * they cannot see.
 *
 * "Never blanks" (F3c's stale-poll rule) is the repository's job - it answers
 * its cache on a failed fetch - plus one guard here: a poll that comes back
 * empty while the grid already holds games is treated as an answer about the
 * poll, not about the slate, and the last good scores stay on screen.
 */
internal object LiveScoreFeed {

    private const val TAG = "LIVE_SCORES"

    /**
     * The hub's own beat, kept in step with it by hand: a score does not move
     * between two 30-second ticks, and the two loops share the repository's
     * cache anyway (see the class note). Deliberately not a read of the hub's
     * constant - the data layer does not import from the UI layer.
     */
    private const val POLL_INTERVAL_MS = 30_000L

    /** The poller's name in the diagnostics paste (see [PollerRegistry]). */
    private const val POLLER = "live-scores"

    /** How often a parked loop looks up to see whether the grid is visible again. */
    private const val PARKED_RECHECK_MS = 5_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _games = MutableStateFlow<List<SportsGame>>(emptyList())

    /**
     * Every game the grid may draw: the ones in play, and the finished ones the
     * cells may still be showing ("Final 3 - 2" until the program ends).
     * Upcoming games are dropped here rather than at the cell, so the match pass
     * never runs for a fixture that has no score.
     */
    val games: StateFlow<List<SportsGame>> = _games.asStateFlow()

    private var consumers = 0
    private var loop: Job? = null

    /** Starts the shared poll for the caller, or joins the one already running. */
    @Synchronized
    fun attach(context: Context) {
        consumers++
        if (loop != null) return
        val app = context.applicationContext
        PollerRegistry.start(POLLER)
        loop = scope.launch {
            while (isActive) {
                // Nobody can see the grid's scores - the app is in the
                // background, or a film is playing - so this pass is not spent
                // (spec 2026-12-08: a score poll never competes with playback,
                // and a hidden surface does not poll). The loop itself stays
                // parked so a return is free; the registry says "stopped" while
                // it is parked, because nothing is being asked for.
                if (!AppPresence.isForeground || PlaybackPresence.isActive) {
                    PollerRegistry.stop(POLLER)
                    // A short park, not the beat: coming back to the guide must
                    // not wait half a minute for a score, and the check itself
                    // is two atomics, not a request.
                    delay(PARKED_RECHECK_MS)
                    continue
                }
                PollerRegistry.start(POLLER)
                val slate = pollOnce(app)
                PollerRegistry.fire(POLLER)
                // The beat is the slate's to set (spec 2026-12-08): a final
                // score does not move, so a guide left on one polls far less
                // often than a guide with a game in play. A failed pass keeps
                // the beat - a dead network must not become a long sleep.
                delay(
                    if (slate == null) {
                        POLL_INTERVAL_MS
                    } else {
                        LiveScorePollWindow.nextDelayMs(
                            games = slate,
                            nowMs = System.currentTimeMillis(),
                            intervalMs = POLL_INTERVAL_MS
                        )
                    }
                )
            }
        }
    }

    /** Releases the caller's interest; the last one out stops the poll. */
    @Synchronized
    fun detach() {
        consumers = (consumers - 1).coerceAtLeast(0)
        if (consumers > 0) return
        PollerRegistry.stop(POLLER)
        loop?.cancel()
        loop = null
    }

    /**
     * One pass over the hub-polled leagues.
     *
     * `scoreboard` is the hub's own call and answers its cache when a fetch
     * fails, so a dropped network keeps the scores that were already on screen.
     * A league that is not an ESPN head-to-head league (a golf round, a race)
     * has nothing a per-channel cell could show, so it is not asked at all.
     *
     * Returns the slate it answered with (or null when it answered nothing) so
     * the caller can set the next beat from it (spec 2026-12-08).
     */
    private suspend fun pollOnce(context: Context): List<SportsGame>? {
        val enabled = AppPreferences.getSportsEnabledLeagues(context)
        // ESPN head-to-head leagues only. A `tsdb:` league is head-to-head too,
        // but its free source has no livescore leg (spec 2026-11-13 §5), so asking
        // it here would spend its 30/minute budget on a grid cell it can never
        // fill - and asking ESPN for a `tsdb:` path would just 400.
        val leagues = SportsLeagues.enabled(enabled).filter {
            it.kind == SportsKind.HEAD_TO_HEAD && !it.isTheSportsDb
        }
        if (leagues.isEmpty()) return null

        // One async per league, joined once: the leagues share nothing, and the
        // repository answers a repeat from its per-league cache, so the pass is
        // bound by its SLOWEST feed rather than by the SUM of every league - the
        // shape the hub's own section fetch and live tick already use (audit
        // finding 14, 2026-12-01). Sequential, one hung league held every league
        // behind it for up to its 15s read timeout, so a cold grid left the
        // cells late in the enabled list a cycle or two behind.
        //
        // The guard stays INSIDE the async deliberately: `awaitAll` rethrows the
        // first failed child, so a guard outside it would abort the whole pass
        // and lose every league's scores on one failure - the failure the
        // sequential version could not have. Inside, a failed league contributes
        // an empty list and the others still land.
        val fresh = withContext(Dispatchers.IO) {
            leagues.map { league ->
                async {
                    runCatchingCancellable {
                        EspnSportsRepository.shared().scoreboard(league.path)
                    }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten()
        }

        if (fresh.isEmpty()) {
            // Nothing cached anywhere and the fetch answered nothing: keep
            // drawing the last good scores instead of blanking them.
            if (_games.value.isNotEmpty()) {
                Log.i(TAG, "scores poll answered nothing; keeping ${_games.value.size} last-good")
            }
            return null
        }
        _games.value = fresh.filter { it.state != GameState.UPCOMING }
        return fresh
    }
}
