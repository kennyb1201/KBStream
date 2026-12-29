package com.kennyb1201.kbstream.ui.home

import android.content.Context
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.anime.AniListWrites
import com.kennyb1201.kbstream.data.bingecat.BingeCatRepository
import com.kennyb1201.kbstream.data.kitsu.KitsuWrites
import com.kennyb1201.kbstream.data.library.LibraryMirror
import com.kennyb1201.kbstream.data.mal.MalWrites
import com.kennyb1201.kbstream.data.settings.AppLanguage

/**
 * Batch C4/G6: name what a Continue Watching dismissal does (and does not do)
 * on each connected tracker. Trakt/Simkl/MDBList open playback sessions are
 * swept; BingeCat/AniList/Kitsu/MAL have no dismissal mirror, so their lists
 * are named as unchanged instead of staying silent. Labels are localized; the
 * brand names stay brand names.
 */
internal fun connectedDismissalMirrorLabels(
    simkl: Boolean,
    trakt: Boolean,
    mdbList: Boolean,
    bingeCat: Boolean,
    aniList: Boolean,
    kitsu: Boolean,
    mal: Boolean,
    context: Context? = AppLanguage.configuredContext()
): String? {
    val swept = buildList {
        if (simkl) add("Simkl")
        if (trakt) add("Trakt")
        if (mdbList) add("MDBList")
    }
    val unchanged = buildList {
        if (bingeCat) add("BingeCat")
        if (aniList) add("AniList")
        if (kitsu) add("Kitsu")
        if (mal) add("MyAnimeList")
    }
    if (swept.isEmpty() && unchanged.isEmpty()) return null
    val localized = context?.let { app ->
        runCatching { AppLanguage.localizedContext(app.applicationContext) }.getOrDefault(app)
    }
    return buildList {
        if (swept.isNotEmpty()) {
            val names = swept.joinToString(", ")
            add(
                if (localized != null) {
                    runCatching {
                        localized.getString(R.string.history_mirror_sessions, names)
                    }.getOrDefault(names)
                } else {
                    names
                }
            )
        }
        if (unchanged.isNotEmpty()) {
            val names = unchanged.joinToString(", ")
            add(
                if (localized != null) {
                    runCatching {
                        localized.getString(R.string.history_mirror_lists_unchanged, names)
                    }.getOrDefault(names)
                } else {
                    names
                }
            )
        }
    }.joinToString(" · ")
}

internal fun dismissalMirrorScopeSummary(context: Context): String? =
    connectedDismissalMirrorLabels(
        simkl = LibraryMirror.simklConnected(context),
        trakt = LibraryMirror.traktConnected(context),
        mdbList = LibraryMirror.mdbListConnected(context),
        bingeCat = runCatching {
            BingeCatRepository.getInstance(context).isReady()
        }.getOrDefault(false),
        aniList = runCatching { AniListWrites.connected(context) }.getOrDefault(false),
        kitsu = runCatching { KitsuWrites.connected(context) }.getOrDefault(false),
        mal = runCatching { MalWrites.connected(context) }.getOrDefault(false),
        context = context
    )
