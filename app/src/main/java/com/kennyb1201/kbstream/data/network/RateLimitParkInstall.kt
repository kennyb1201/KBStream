package com.kennyb1201.kbstream.data.network

import android.content.Context
import android.content.SharedPreferences
import com.kennyb1201.kbstream.data.anime.AniListClient
import com.kennyb1201.kbstream.data.anime.kitsuReadPark
import com.kennyb1201.kbstream.data.bingecat.bingeCatParkAccountProvider
import com.kennyb1201.kbstream.data.bingecat.bingeCatReadGuard
import com.kennyb1201.kbstream.data.bingecat.bingeCatWriteGuard
import com.kennyb1201.kbstream.data.kitsu.KitsuLibrary
import com.kennyb1201.kbstream.data.mal.malRateGuard
import com.kennyb1201.kbstream.data.tmdb.tmdbReadGuard
import com.kennyb1201.kbstream.data.trakt.TraktRepository
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * Installs the park that survives process death for every rate-limited leg but
 * Simkl (which has had its own since 2026-11-19).
 *
 * Called once at app start. One prefs file, one key per leg: the guards are
 * deliberately separate per service and per read/write leg, and the KEYS are
 * separate for the same reason - a park on BingeCat's read bucket must never be
 * written over by a Trakt write, which is what a shared key would do.
 *
 * A SharedPreferences read is cheap and the only write is one per 429.
 *
 * Trakt's repository is passed in rather than fetched through its accessor
 * (spec 2026-11-22, item 3): the application already holds it from the graph,
 * and the guard this attaches belongs to that one instance.
 */
internal fun installRateLimitParkStores(
    context: Context,
    traktRepository: TraktRepository
) {
    val prefs = Prefs.file(context.applicationContext, RATE_LIMIT_PARK_PREFS)

    // BingeCat's two legs are keyed per ACCOUNT (2026-12-03): every profile can
    // hold its own connection, so one profile's 429 must not silence another's
    // reads or writes. The provider is the active profile - resolved on each
    // call, cheap, and no token decryption on a read path.
    bingeCatParkAccountProvider = {
        com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.id
            ?: com.kennyb1201.kbstream.data.bingecat.BingeCatWalkGate.NO_ACCOUNT
    }

    bingeCatReadGuard.attachParkStore(prefsParkUntilStore(prefs, KEY_BINGECAT_READ))
    bingeCatWriteGuard.attachParkStore(prefsParkUntilStore(prefs, KEY_BINGECAT_WRITE))
    kitsuReadPark.attachParkStore(prefsParkUntilStore(prefs, KEY_KITSU_READ))
    KitsuLibrary.attachParkStore(prefsParkUntilStore(prefs, KEY_KITSU_WRITE))
    AniListClient.attachParkStore(prefsParkUntilStore(prefs, KEY_ANILIST))
    malRateGuard.attachParkStore(prefsParkUntilStore(prefs, KEY_MAL))
    traktRepository.guard
        .attachParkStore(prefsParkUntilStore(prefs, KEY_TRAKT))
    // TMDB's read bucket (spec 2026-11-30, F1.4): its own key, like every other
    // leg. Before this TMDB had no park at all, so a restart during a 429 came
    // back and fired the whole fan-out that earned it - the exact re-pay loop
    // the 2026-11-20 install exists to stop for the other legs.
    tmdbReadGuard.attachParkStore(prefsParkUntilStore(prefs, KEY_TMDB_READ))
}

/** One precedence key as a [ParkUntilStore]. */
internal fun prefsParkUntilStore(prefs: SharedPreferences, key: String): ParkUntilStore =
    object : ParkUntilStore {
        override fun readParkUntilMs(): Long = prefs.getLong(key, 0L)

        // apply(), not commit(): a 429 lands on a loader thread and nothing waits
        // on this value - the next read is the next process's.
        override fun writeParkUntilMs(untilMs: Long) {
            prefs.edit().putLong(key, untilMs).apply()
        }

        // One entry per account under the leg's own key (2026-12-03), so a
        // deadline earned by one profile's connection is not handed to the
        // next profile that opens the app.
        override fun readParkUntilMs(account: String): Long =
            if (account.isEmpty()) readParkUntilMs() else prefs.getLong("$key.$account", 0L)

        override fun writeParkUntilMs(untilMs: Long, account: String) {
            if (account.isEmpty()) {
                writeParkUntilMs(untilMs)
            } else {
                prefs.edit().putLong("$key.$account", untilMs).apply()
            }
        }
    }

internal const val RATE_LIMIT_PARK_PREFS = "kbstream_rate_limit_parks"

private const val KEY_BINGECAT_READ = "bingecat_read_until"
private const val KEY_BINGECAT_WRITE = "bingecat_write_until"
private const val KEY_KITSU_READ = "kitsu_read_until"
private const val KEY_KITSU_WRITE = "kitsu_write_until"
private const val KEY_ANILIST = "anilist_until"
private const val KEY_MAL = "mal_until"
private const val KEY_TRAKT = "trakt_until"
private const val KEY_TMDB_READ = "tmdb_read_until"
