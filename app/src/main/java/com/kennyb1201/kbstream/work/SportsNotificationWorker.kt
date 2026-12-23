package com.kennyb1201.kbstream.work

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.kennyb1201.kbstream.data.notifications.NotificationCenter
import com.kennyb1201.kbstream.data.notifications.SportsGameReminderRules
import com.kennyb1201.kbstream.data.notifications.SportsReminderStore
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.sports.EspnSportsRepository
import com.kennyb1201.kbstream.data.sports.SportsGame
import com.kennyb1201.kbstream.data.sports.SportsKind
import com.kennyb1201.kbstream.data.sports.SportsLeagues
import com.kennyb1201.kbstream.data.sports.TheSportsDbClient
import com.kennyb1201.kbstream.data.sync.ProfileManager
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * "Yankees @ Red Sox starts in 15 minutes" for the teams the profile follows.
 *
 * A periodic round rather than a job armed per game: a game's start time is
 * known the moment its league is fetched, but follows change, games get
 * postponed and scoreboards arrive late, so the cheap, self-healing thing is to
 * re-ask every half hour which followed games are imminent. Half an hour is
 * also the lead window - a reminder is a heads-up, not a live ticker - and the
 * rules ignore anything further out than that.
 *
 * The round deliberately touches no player and no playlist: it posts a
 * notification whose tap opens the sports hub, where the channel is matched and
 * the game is played by the hub's own existing path. The only state it writes
 * is the set of games it has already announced ([SportsReminderStore]).
 */
class SportsNotificationWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    /**
     * The followed TSDB leagues' upcoming fixtures (spec audit 2026-11-18, Sports
     * H1). Parallel like the ESPN half, and each failure is an empty list: one
     * league's endpoint being down must not cancel the rest of the round.
     */
    private suspend fun theSportsDbFixtures(
        leagues: List<com.kennyb1201.kbstream.data.sports.SportsLeague>
    ): List<SportsGame> {
        if (leagues.isEmpty()) return emptyList()
        val key = TheSportsDbClient.keyFor(applicationContext)
        if (key.isBlank()) return emptyList()
        val client = TheSportsDbClient.shared()
        return coroutineScope {
            leagues.mapNotNull { league ->
                league.theSportsDbId?.takeIf { it.isNotBlank() }?.let { leagueId ->
                    async {
                        runCatchingCancellable { client.fixtures(key, leagueId) }
                            .getOrDefault(emptyList())
                    }
                }
            }.awaitAll()
        }.flatten()
    }

    override suspend fun doWork(): Result = try {
        run()
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // A failed round is not worth a retry storm (the next periodic run
        // covers it), but it is worth a log line.
        Log.e(TAG, "game reminder round failed: ${e.message}", e)
        Result.success()
    }

    private suspend fun run() {
        // Cover EVERY profile, not only the active one: a followed team's
        // reminder must fire after a profile switch or while another profile is
        // in use.
        val profiles = runCatching { ProfileManager.profileIds(applicationContext) }
            .getOrDefault(emptyList())
            .ifEmpty {
                listOf(ProfileManager.resolveActiveId(applicationContext) ?: "legacy")
            }
        val repository = EspnSportsRepository.shared()
        profiles.forEach { profileId ->
            runCatchingCancellable { runForProfile(profileId, repository) }
        }
    }

    private suspend fun runForProfile(profileId: String, repository: EspnSportsRepository) {
        if (!AppPreferences.getSportsGameRemindersForProfile(applicationContext, profileId)) return
        val favorites = AppPreferences.getSportsFavoriteTeamsForProfile(applicationContext, profileId)
        // Following a team OR asking for one game is the opt-in (audit: sports
        // F3). This is the belt to the scheduler's braces: a stale request that
        // outlived an unfollow must do nothing rather than buzz about teams
        // nobody follows.
        val prefs = SportsReminderStore.prefsForProfile(applicationContext, profileId)
        val requested = SportsReminderStore.loadRequested(prefs)
        if (!SportsGameReminderRules.shouldSchedule(favorites, requested.keys)) return

        val enabled = SportsLeagues.enabled(
            AppPreferences.getSportsEnabledLeaguesForProfile(applicationContext, profileId)
        )
        if (enabled.isEmpty()) return
        val leagues = enabled.filterNot { it.isTheSportsDb }
        val fixtureLeagues = enabled.filter { it.isTheSportsDb }

        val games = coroutineScope {
            leagues.map { league ->
                async {
                    runCatchingCancellable { repository.scoreboard(league.path) }
                        .getOrDefault(emptyList())
                }
            }.awaitAll()
        }.flatten() + theSportsDbFixtures(fixtureLeagues)

        val tournamentLeagues = enabled.filter { it.kind == SportsKind.TOURNAMENT }
        val tournaments = coroutineScope {
            tournamentLeagues.map { league ->
                async {
                    runCatchingCancellable { repository.tournamentEvents(league.path) }
                        .getOrDefault(emptyList())
                }
            }.awaitAll()
        }.flatten()
        if (games.isEmpty() && tournaments.isEmpty()) return

        val now = System.currentTimeMillis()
        val due = SportsGameReminderRules.dueGames(games, favorites, now, requested.keys)
        val dueTournaments = SportsGameReminderRules.dueTournaments(tournaments, requested.keys, now)
        if (due.isEmpty() && dueTournaments.isEmpty()) {
            SportsReminderStore.pruneRequested(prefs, now)
            return
        }

        val notified = SportsReminderStore.load(prefs).toMutableMap()
        due.forEach { game ->
            if (!SportsGameReminderRules.shouldNotify(game.id, notified[game.id], now)) {
                return@forEach
            }
            if (NotificationCenter.gameReminder(applicationContext, game)) {
                SportsReminderStore.markNotified(prefs, game.id, now)
                notified[game.id] = now
                Log.i(TAG, "SPORTS REMINDER posted game=${game.id}")
            }
        }
        dueTournaments.forEach { event ->
            if (!SportsGameReminderRules.shouldNotify(event.id, notified[event.id], now)) {
                return@forEach
            }
            if (NotificationCenter.tournamentReminder(applicationContext, event)) {
                SportsReminderStore.markNotified(prefs, event.id, now)
                notified[event.id] = now
                Log.i(TAG, "SPORTS REMINDER posted tournament=${event.id}")
            }
        }
        SportsReminderStore.prune(prefs, now)
        SportsReminderStore.pruneRequested(prefs, now)
    }

    companion object {
        private const val TAG = "SPORTS_REMINDER_WORKER"

        /** Unique periodic work name, owned here so the toggle and startup agree. */
        const val PERIODIC_WORK_NAME = "sports_game_reminders"

        /**
         * The cadence. Fifteen minutes is strictly finer than the thirty-minute
         * lead window, so a due reminder fires on the next tick.
         */
        private const val INTERVAL_MINUTES = 15L

        /**
         * Arms the round when ANY profile has reminders on and something to
         * remind about. The worker itself walks every profile, so switching to
         * a profile with nothing armed must not cancel another profile's round.
         */
        fun syncScheduleForPrefs(context: Context) {
            val profiles = runCatching { ProfileManager.profileIds(context) }
                .getOrDefault(emptyList())
                .ifEmpty {
                    listOf(ProfileManager.resolveActiveId(context) ?: "legacy")
                }
            val enabled = profiles.any { profileId ->
                val prefs = SportsReminderStore.prefsForProfile(context, profileId)
                val requested = SportsReminderStore.loadRequested(prefs)
                AppPreferences.getSportsGameRemindersForProfile(context, profileId) &&
                    SportsGameReminderRules.shouldSchedule(
                        AppPreferences.getSportsFavoriteTeamsForProfile(context, profileId),
                        requested.keys
                    )
            }
            syncSchedule(context, enabled)
        }

        /**
         * Runs one round now, as a one-shot.
         *
         * Used when a viewer arms an INDIVIDUAL game reminder: the periodic
         * round may be up to half an hour away, and a game asked for ten minutes
         * out would otherwise be announced after it started - or not at all.
         * The round reads the same store the toggle writes, so this cannot
         * announce anything the periodic run would not have.
         */
        fun enqueueImmediate(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "${PERIODIC_WORK_NAME}_now",
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SportsNotificationWorker>()
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .build()
                    )
                    .addTag(TAG)
                    .build()
            )
        }

        fun syncSchedule(context: Context, enabled: Boolean) {
            val workManager = WorkManager.getInstance(context)
            if (!enabled) {
                workManager.cancelAllWorkByTag(TAG)
                return
            }
            workManager.enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                // UPDATE, not KEEP: the interval below has to be able to change
                // on an install that already holds a request.
                // Deliberately no flex: live sport start reminders are
                // timeliness-sensitive (spec 2026-12-16, F8).
                ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<SportsNotificationWorker>(
                    INTERVAL_MINUTES,
                    TimeUnit.MINUTES
                )
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .build()
                    )
                    .addTag(TAG)
                    .build()
            )
        }
    }
}
