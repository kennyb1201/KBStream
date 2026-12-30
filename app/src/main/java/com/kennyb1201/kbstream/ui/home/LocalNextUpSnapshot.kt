package com.kennyb1201.kbstream.ui.home

import android.content.Context
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.tmdb.TmdbEpisodeAirInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The last local next-up walk's cards, so a cold Home paints them instead of
 * waiting for the walk (spec 2026-12-02).
 *
 * The 13:10 field paste: `cwload: build=3 t=+971ms publish cards=12` and then
 * nothing until `t=+15423ms localNextUp … walk=+12646ms` - a rail that was
 * visibly incomplete for thirteen seconds on every launch. The walk resolves one
 * TMDB target per finished show (92 candidates, `buildMs=10665`, five permits),
 * which is real work and not cheap to make faster; what IS cheap is not making
 * the rail wait for it twice. The cards it produced on the last launch are still
 * the right cards unless the viewer watched something since, and the walk itself
 * replaces them wholesale a few seconds later either way.
 *
 * So: [save] the answer when the walk lands, [load] it at the next launch, seed
 * the rail's advance slot with it, and let the walk refresh behind the paint.
 * The slot already behaves this way inside one process (`nextupSlot
 * seeded=…/replaced=…`); this is the same carry across the process death that a
 * cold start is.
 *
 * Two limits keep the stale window honest, both in [LocalNextUpSnapshotFormat]:
 * a week's age, and 60 cards. The scope is the PROFILE, not the device: these
 * are that profile's own history-derived cards, and a switch must not paint
 * another profile's shows.
 *
 * Never a timeline and never a verdict: the cards are only ever a paint-first
 * seed. Dismissals and locally-finished filtering still run on every publish,
 * and an empty walk answer CLEARS the stored set rather than storing emptiness.
 */
internal object LocalNextUpSnapshot {

    private const val PREFS = "kbstream_local_nextup_snapshot"

    private fun key(profileId: String, kind: String): String =
        SnapshotScope.keyOf(profileId, kind)

    /**
     * The cards last written for [profileId], or empty when there is none.
     *
     * Suspend, and on IO: the Continue Watching pass runs on the main
     * dispatcher, and this file's first read in a process is a disk read. A
     * paint-first seed that costs the frame it is meant to save is not a seed.
     */
    suspend fun load(
        context: Context,
        profileId: String,
        nowMs: Long = System.currentTimeMillis(),
        /** [SnapshotScope.NEXT_UP] by default: the rail this store was built for. */
        kind: String = SnapshotScope.NEXT_UP
    ): List<UpNextItem> = withContext(Dispatchers.IO) {
        val blob = runCatching {
            Prefs.file(context, PREFS).getString(key(profileId, kind), null)
        }.getOrNull()
        LocalNextUpSnapshotFormat.decode(blob, nowMs).mapNotNull(::cardOf)
    }

    /**
     * Writes [cards] as [profileId]'s paint-first set.
     *
     * An empty answer removes the key: "every finished show is caught up" is a
     * completed walk, and repainting the previous cards next launch would put
     * back exactly what the walk just dropped. Silent on any failure - a cache
     * write never fails a Home load.
     */
    suspend fun save(
        context: Context,
        profileId: String,
        cards: List<UpNextItem>,
        nowMs: Long = System.currentTimeMillis(),
        /** [SnapshotScope.NEXT_UP] by default: the rail this store was built for. */
        kind: String = SnapshotScope.NEXT_UP
    ) {
        withContext(Dispatchers.IO) {
            runCatching {
                val editor = Prefs.file(context, PREFS).edit()
                val blob = LocalNextUpSnapshotFormat.encode(cards.map(::columnsOf), nowMs)
                if (blob.isEmpty()) {
                    editor.remove(key(profileId, kind))
                } else {
                    editor.putString(key(profileId, kind), blob)
                }
                editor.apply()
            }
        }
    }

    /** B2: drops every profile/feed seed after the one-time seed-version bump. */
    fun invalidateAll(context: Context) {
        runCatching {
            Prefs.file(context.applicationContext, PREFS).edit().clear().apply()
        }
    }

    // ── UpNextItem <-> one column row ──────────────────────────────────────
    // Order is the format's contract (LocalNextUpSnapshotFormat.COLUMNS); append
    // new fields, never insert, so a blob from an older build still decodes.

    private fun columnsOf(card: UpNextItem): List<String> =
        listOf(
            card.id,
            card.title,
            card.poster.orEmpty(),
            card.badge.name,
            card.showTitle.orEmpty(),
            card.episodeTitle.orEmpty(),
            card.episodeDescription.orEmpty(),
            card.tmdbRating?.toString().orEmpty(),
            card.imdbRating?.toString().orEmpty(),
            card.runtimeMinutes?.toString().orEmpty(),
            card.remainingMinutes?.toString().orEmpty(),
            card.episodesRemaining?.toString().orEmpty(),
            card.episodesWatched?.toString().orEmpty(),
            card.episodesTotal?.toString().orEmpty(),
            card.episodeThumbnail.orEmpty(),
            card.backdrop.orEmpty(),
            card.clearLogo.orEmpty(),
            card.airDateLabel.orEmpty(),
            card.airDateFull.orEmpty(),
            card.subtitle.orEmpty(),
            card.progressPercent?.toString().orEmpty(),
            card.streamUrl.orEmpty(),
            card.parentId.orEmpty(),
            card.parentType.orEmpty(),
            card.season?.toString().orEmpty(),
            card.episode?.toString().orEmpty(),
            card.episodeStreamId.orEmpty(),
            card.startPositionMs.toString(),
            card.recencyTimestamp.toString(),
            card.historyRowId.orEmpty(),
            card.resumeSource.name,
            card.playbackId?.toString().orEmpty(),
            card.isSeasonFinale.toString(),
            card.isSeriesFinale.toString(),
            card.nextEpisodeAir?.seasonNumber?.toString().orEmpty(),
            card.nextEpisodeAir?.episodeNumber?.toString().orEmpty(),
            card.nextEpisodeAir?.airDate.orEmpty(),
            card.nextEpisodeAir?.name.orEmpty(),
            card.tmdbId?.toString().orEmpty(),
            // Batch D: append enum + ISO date; older blobs pad blank.
            card.airDateKind?.name.orEmpty(),
            card.airDateIso.orEmpty()
        )

    /** One stored row as the card it was, or null when it cannot be one. */
    private fun cardOf(parts: List<String>): UpNextItem? {
        val id = parts[0]
        if (id.isBlank()) return null
        val badge = UpNextBadge.entries.firstOrNull { it.name == parts[3] } ?: return null
        val source =
            ResumeSource.entries.firstOrNull { it.name == parts[30] } ?: ResumeSource.LOCAL
        val nextSeason = parts[34].toIntOrNull()
        val nextEpisode = parts[35].toIntOrNull()
        val nextAirDate = parts[36].ifBlank { null }
        val nextName = parts[37].ifBlank { null }
        val airKind = parts.getOrNull(39)
            .orEmpty()
            .ifBlank { null }
            ?.let { raw -> AirDateLabelKind.entries.firstOrNull { it.name == raw } }
        val airIso = parts.getOrNull(40).orEmpty().ifBlank { null }
        return UpNextItem(
            id = id,
            title = parts[1],
            poster = parts[2].ifBlank { null },
            badge = badge,
            showTitle = parts[4].ifBlank { null },
            episodeTitle = parts[5].ifBlank { null },
            episodeDescription = parts[6].ifBlank { null },
            tmdbRating = parts[7].toDoubleOrNull(),
            imdbRating = parts[8].toDoubleOrNull(),
            runtimeMinutes = parts[9].toIntOrNull(),
            remainingMinutes = parts[10].toIntOrNull(),
            episodesRemaining = parts[11].toIntOrNull(),
            episodesWatched = parts[12].toIntOrNull(),
            episodesTotal = parts[13].toIntOrNull(),
            episodeThumbnail = parts[14].ifBlank { null },
            backdrop = parts[15].ifBlank { null },
            clearLogo = parts[16].ifBlank { null },
            airDateLabel = parts[17].ifBlank { null },
            airDateFull = parts[18].ifBlank { null },
            airDateKind = airKind,
            airDateIso = airIso,
            subtitle = parts[19].ifBlank { null },
            progressPercent = parts[20].toFloatOrNull(),
            streamUrl = parts[21].ifBlank { null },
            parentId = parts[22].ifBlank { null },
            parentType = parts[23].ifBlank { null },
            season = parts[24].toIntOrNull(),
            episode = parts[25].toIntOrNull(),
            episodeStreamId = parts[26].ifBlank { null },
            startPositionMs = parts[27].toLongOrNull() ?: 0L,
            recencyTimestamp = parts[28].toLongOrNull() ?: 0L,
            historyRowId = parts[29].ifBlank { null },
            resumeSource = source,
            playbackId = parts[31].toIntOrNull(),
            isSeasonFinale = parts[32].toBooleanStrictOrNull() ?: false,
            isSeriesFinale = parts[33].toBooleanStrictOrNull() ?: false,
            nextEpisodeAir =
                if (
                    nextSeason != null || nextEpisode != null ||
                    nextAirDate != null || nextName != null
                ) {
                    TmdbEpisodeAirInfo(
                        seasonNumber = nextSeason,
                        episodeNumber = nextEpisode,
                        airDate = nextAirDate,
                        name = nextName
                    )
                } else {
                    null
                },
            tmdbId = parts[38].toIntOrNull()
        )
    }
}
