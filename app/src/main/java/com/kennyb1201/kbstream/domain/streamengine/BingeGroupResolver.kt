package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.settings.AppPreferences

/**
 * Applies the binge-group playback preferences to a freshly resolved source
 * list for the NEXT episode of a show that is mid-binge.
 *
 * Stremio addons tag their streams with behaviorHints.bingeGroup: streams in
 * the same group are the "same link" across consecutive episodes (same
 * provider/quality). When a group-tagged episode finishes and the next one
 * resolves, three user toggles decide what happens (all default ON):
 *
 *  - Prefer Binge Group: any honest stream whose bingeGroup matches the
 *    finished stream's group is promoted within its own tier, preserving
 *    ranker order within the tier.
 *  - Reuse Binge Group: if NO honest stream carries the previous group, try to
 *    reuse the same addon's stream anyway. Identity comes from the row's
 *    add-on callback / stored add-on name, never the first token of the
 *    add-on-controlled stream.name.
 *  - Fallback: if neither produced anything playable, keep the ranked order
 *    (autoplay never dead-ends); when OFF, autoplay stops and the picker is
 *    shown instead - WITH its rows (SourcePicker Batch A5).
 *
 * Promotion never crosses episode, language, debrid, playability or known-bad
 * tiers: only the matching rows inside a tier move ahead of the non-matches in
 * that same tier. A whole-world `matches + rest` reorder is what lifted a
 * wrong-episode or foreign-language group row over a tier-correct one.
 */
object BingeGroupResolver {

    /**
     * Reorders [streams] for the next episode.
     *
     * Batch A5 ruling: a no-match fallback-OFF result returns the FULL ranked
     * list for manual paint; [autoplayMayStart] carries the "stop autoplay"
     * answer separately so a picker is never emptied.
     */
    fun orderedForNextEpisode(
        context: android.content.Context,
        streams: List<Stream>,
        previousBingeGroup: String?,
        previousAddonName: String? = null,
        addonOf: ((Stream) -> String?)? = null,
        episode: Pair<Int, Int>? = null,
        episodeContext: EpisodeMatch.Context = EpisodeMatch.Context(),
        debridAddons: Set<String> = DebridAddons.forDevice(context),
        cachedHashes: Set<String> = emptySet()
    ): List<Stream> = resolve(
        context = context,
        streams = streams,
        previousBingeGroup = previousBingeGroup,
        previousAddonName = previousAddonName,
        addonOf = addonOf,
        episode = episode,
        episodeContext = episodeContext,
        debridAddons = debridAddons,
        cachedHashes = cachedHashes
    ).ordered

    /**
     * Whether autoplay may start a row for this next episode.
     *
     * False only when the fallback toggle is OFF and neither the previous
     * binge group nor the previous add-on matched an honest, tier-correct row.
     * The picker still paints the full ranked list (Batch A5).
     */
    fun autoplayMayStart(
        context: android.content.Context,
        streams: List<Stream>,
        previousBingeGroup: String?,
        previousAddonName: String? = null,
        addonOf: ((Stream) -> String?)? = null,
        episode: Pair<Int, Int>? = null,
        episodeContext: EpisodeMatch.Context = EpisodeMatch.Context(),
        debridAddons: Set<String> = DebridAddons.forDevice(context),
        cachedHashes: Set<String> = emptySet()
    ): Boolean = resolve(
        context = context,
        streams = streams,
        previousBingeGroup = previousBingeGroup,
        previousAddonName = previousAddonName,
        addonOf = addonOf,
        episode = episode,
        episodeContext = episodeContext,
        debridAddons = debridAddons,
        cachedHashes = cachedHashes
    ).autoplayAllowed

    private data class Resolution(
        val ordered: List<Stream>,
        val autoplayAllowed: Boolean
    )

    private fun resolve(
        context: android.content.Context,
        streams: List<Stream>,
        previousBingeGroup: String?,
        previousAddonName: String?,
        addonOf: ((Stream) -> String?)?,
        episode: Pair<Int, Int>?,
        episodeContext: EpisodeMatch.Context,
        debridAddons: Set<String>,
        cachedHashes: Set<String>
    ): Resolution {
        if (streams.isEmpty()) return Resolution(streams, autoplayAllowed = true)

        val preferredLanguage = AppLanguage.preferredContentLanguage(context)
        val prefer = AppPreferences.getBingeGroupPrefer(context)
        val reuse = AppPreferences.getBingeGroupReuse(context)
        val fallback = AppPreferences.getBingeGroupFallback(context)

        // Every toggle off: user wants stock behavior regardless of context.
        if (!prefer && !reuse && !fallback) return Resolution(streams, autoplayAllowed = true)

        val group = previousBingeGroup?.trim().orEmpty()
        val addon = normalizeAddon(previousAddonName)
        val rowAddonOf: (Stream) -> String? = { stream ->
            addonOf?.invoke(stream)?.takeIf { it.isNotBlank() } ?: stream.addonName
        }
        val addonIdentityOf: (Stream) -> String = { stream ->
            normalizeAddon(rowAddonOf(stream))
        }

        // Neither a group nor an addon: no context, so the normal ranker order
        // is the answer (unchanged).
        if (group.isEmpty() && addon.isEmpty()) return Resolution(streams, autoplayAllowed = true)

        fun honestAndOnEpisode(stream: Stream): Boolean {
            if (StreamRanker.isKnownBadStream(stream, preferredLanguage)) return false
            val (season, ep) = episode ?: return true
            return !EpisodeMatch.isOtherEpisode(stream, season, ep, episodeContext)
        }

        val groupMatch =
            if (prefer && group.isNotEmpty()) {
                streams.filter { stream ->
                    !stream.bingeGroup.isNullOrBlank() &&
                        stream.bingeGroup.equals(group, ignoreCase = true) &&
                        honestAndOnEpisode(stream)
                }
            } else {
                emptyList()
            }

        val reuseMatch =
            if (groupMatch.isEmpty() && reuse && addon.isNotEmpty()) {
                streams.filter { stream ->
                    addonIdentityOf(stream) == addon && honestAndOnEpisode(stream)
                }
            } else {
                emptyList()
            }

        val promoted = groupMatch.ifEmpty { reuseMatch }
        val ordered = promoteWithinTiers(
            streams = streams,
            promoted = promoted.toSet(),
            addonOf = rowAddonOf,
            debridAddons = debridAddons,
            cachedHashes = cachedHashes,
            preferredLanguage = preferredLanguage,
            episode = episode,
            episodeContext = episodeContext
        )
        if (promoted.isEmpty()) {
            // Batch A5: fallback OFF stops autoplay, never empties the picker.
            // Tier order is still enforced, so an unranked wrong-episode or
            // foreign row cannot sit above a tier-correct one.
            return Resolution(ordered, autoplayAllowed = fallback)
        }

        return Resolution(ordered = ordered, autoplayAllowed = true)
    }

    /**
     * Stable promotion inside each tier cell: known-bad, episode, playability,
     * language and debrid class are never crossed. Within one cell the matching
     * rows move ahead of the rest, preserving their ranker order.
     */
    private fun promoteWithinTiers(
        streams: List<Stream>,
        promoted: Set<Stream>,
        addonOf: (Stream) -> String?,
        debridAddons: Set<String>,
        cachedHashes: Set<String>,
        preferredLanguage: String,
        episode: Pair<Int, Int>?,
        episodeContext: EpisodeMatch.Context
    ): List<Stream> {
        val prepared = streams.map { stream ->
            val knownBad = if (StreamRanker.isKnownBadStream(stream, preferredLanguage)) 1 else 0
            val wrongEpisode = episode?.let { (season, ep) ->
                if (EpisodeMatch.isOtherEpisode(stream, season, ep, episodeContext)) 1 else 0
            } ?: 0
            val playable = if (isStartable(stream, cachedHashes)) 0 else 1
            val language = StreamRanker.languageClass(stream, preferredLanguage)
            val debrid = if (isDebridClass(stream, addonOf, debridAddons, cachedHashes)) 1 else 0
            val match = if (stream in promoted) 0 else 1
            PromotionRow(
                stream = stream,
                knownBad = knownBad,
                wrongEpisode = wrongEpisode,
                playable = playable,
                language = language,
                debrid = debrid,
                match = match
            )
        }
        return prepared
            .sortedWith(
                compareBy<PromotionRow>(
                    // Same tier order as StreamRanker.rankOrder, so an already
                    // ranked list is unchanged and promotion only moves matches
                    // inside their own tier.
                    { it.playable },
                    { it.knownBad },
                    { it.wrongEpisode },
                    { -it.language },
                    { -it.debrid },
                    { it.match }
                )
            )
            .map { it.stream }
    }

    private data class PromotionRow(
        val stream: Stream,
        val knownBad: Int,
        val wrongEpisode: Int,
        val playable: Int,
        val language: Int,
        val debrid: Int,
        val match: Int
    )

    private fun isStartable(stream: Stream, cachedHashes: Set<String>): Boolean {
        if (!stream.url.isNullOrBlank()) return true
        val hash = StreamKey.normalizeHash(stream.infoHash)
        return hash.isNotEmpty() && hash in cachedHashes
    }

    private fun isDebridClass(
        stream: Stream,
        addonOf: (Stream) -> String?,
        debridAddons: Set<String>,
        cachedHashes: Set<String>
    ): Boolean {
        if (StreamRanker.isDebridServed(stream)) return true
        if (StreamRanker.isDebridBackedByStream(stream, addonOf, debridAddons)) return true
        val hash = StreamDedup.normalizeHash(stream.infoHash) ?: return false
        return cachedHashes.any { raw ->
            (StreamDedup.normalizeHash(raw) ?: raw.trim().lowercase()) == hash
        }
    }

    /** Lowercase, punctuation-stripped identity for addon-name comparison. */
    private fun normalizeAddon(raw: String?): String =
        raw?.trim()
            ?.lowercase()
            ?.replace(Regex("[^a-z0-9]"), "")
            .orEmpty()
}
