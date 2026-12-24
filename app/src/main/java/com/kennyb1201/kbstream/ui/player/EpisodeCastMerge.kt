package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.player.PlayerPanelData
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository

/**
 * Practical tile limit for the cast band once episode guests join it.
 *
 * The band scrolls sideways, so the cap is not a layout limit: it keeps a very
 * long guest list from burying the series regulars and keeps the payload near
 * the size it had. Guests are never the ones cut; regulars are truncated from
 * the tail.
 */
internal const val EPISODE_CAST_BAND_CAP = 20

private fun PlayerCastMember.castKey(): String =
    if (id > 0) "id:$id" else "name:${name.trim().lowercase()}"

/**
 * Merges this episode's TMDB guest stars ahead of the series regulars.
 *
 * Guests keep TMDB order and come first. A regular who also guest-credits this
 * episode appears ONCE, in the guest position, with the guest row's character
 * name. Dedupe is by person id (name fallback for an id-less row). With no
 * guest data the regular list is returned untouched, so a cold launch paints
 * exactly what it always painted.
 */
internal fun mergeEpisodeCast(
    guests: List<PlayerCastMember>,
    regulars: List<PlayerCastMember>,
    cap: Int = EPISODE_CAST_BAND_CAP
): List<PlayerCastMember> {
    if (guests.isEmpty()) return regulars
    val merged = ArrayList<PlayerCastMember>(minOf(cap.coerceAtLeast(0), guests.size + regulars.size))
    val seen = HashSet<String>()
    guests.forEach { guest ->
        if (seen.add(guest.castKey())) merged += guest
    }
    val room = cap.coerceAtLeast(0) - merged.size
    if (room > 0) {
        var added = 0
        regulars.forEach { regular ->
            if (added < room && seen.add(regular.castKey())) {
                merged += regular
                added++
            }
        }
    }
    return merged
}

/** Converts one stored episode's TMDB guest stars to band tiles, photo URL included. */
internal fun episodeGuestCast(episode: ResolvedEpisode?): List<PlayerCastMember> =
    episode?.guestCast.orEmpty().map { member ->
        PlayerCastMember(
            id = member.id,
            name = member.name,
            character = member.character,
            profilePath = member.profilePath?.let { TmdbRepository.PROFILE_BASE + it },
            isGuest = true
        )
    }

/** The cast band for one stored episode: guests first, then regulars, deduped and capped. */
internal fun episodeBandCast(
    episode: ResolvedEpisode?,
    regulars: List<PlayerCastMember>
): List<PlayerCastMember> = mergeEpisodeCast(episodeGuestCast(episode), regulars)

/**
 * A10: the cast band rebuilt from panel fill data (guests first, labeled).
 * Returns [existing] byte-for-byte when the panel carries no cast so a warm
 * launch is untouched.
 */
internal fun panelBandCast(
    panel: PlayerPanelData,
    existing: List<PlayerCastMember>
): List<PlayerCastMember> {
    val full = panel.fullCast
    if (full.isEmpty()) return existing
    val mapped = full.mapNotNull { member ->
        val name = member.name.trim().takeIf { it.isNotBlank() } ?: return@mapNotNull null
        PlayerCastMember(
            id = member.id,
            name = name,
            character = member.character,
            profilePath = member.profilePath,
            isGuest = member.isGuest
        )
    }
    if (mapped.isEmpty()) return existing
    val guests = mapped.filter { it.isGuest }
    val regulars = mapped.filterNot { it.isGuest }
        .ifEmpty { existing.filterNot { it.isGuest } }
    return mergeEpisodeCast(guests, regulars)
}
