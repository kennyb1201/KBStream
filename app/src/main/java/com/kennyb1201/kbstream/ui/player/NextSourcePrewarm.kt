package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.addon.AddonManager
import com.kennyb1201.kbstream.data.addon.AddonRepository
import com.kennyb1201.kbstream.data.player.WarmLanding
import com.kennyb1201.kbstream.data.runCatchingCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Asks every stream add-on for the NEXT episode's sources while the current one
 * is still playing (2026-12-06, the optional preload).
 *
 * The handoff to the next episode leaves this activity, and the new session
 * resolves its sources from scratch - one network round trip per add-on, on the
 * critical path to the first frame. Warming the add-on cache at the episode's
 * end point moves that work into the last minutes, where nobody is waiting: the
 * handoff's own resolve finds the answers already in hand (see
 * [AddonRepository.prewarmStreams]) and only the walk to a playable link is
 * left.
 *
 * That point is the END OF THE EPISODE, not the Up Next card (2026-12-06): the
 * warm used to live inside `showNextUpPanel`, so switching the popup off also
 * switched the preload off, and the head start with it. Both engines now warm
 * from the end-panel decision, which the card is only one outcome of.
 *
 * Best-effort by construction. A failure, a timeout or an add-on that answers
 * with nothing leaves the handoff exactly as it was before this existed, so
 * there is nothing here for the viewer to see and nothing to report. The gate is
 * [shouldWarm], kept pure and unit-tested, because "warm the cache for a target
 * that is not going to be played" is the only real cost of the feature.
 *
 * One engine's end-panel decision is the trigger for both engines' handoffs:
 * it runs in shared code in each activity (see `showEndPanels`), and the session
 * that follows uses MainActivity's resolve whatever engine drew the preceding
 * episode.
 */
internal object NextSourcePrewarm {

    /**
     * One add-on's own ceiling. Shorter than the picker's 15 s because this runs
     * beside playback: an add-on that has not answered by now is not going to
     * make the handoff faster, and the card's own countdown is already running.
     */
    const val ADDON_TIMEOUT_MS = 12_000L

    /**
     * Whether this end-of-episode point should warm the next episode at all.
     *
     * [enabled] is the viewer's switch, [alreadyWarmed] is this session's one
     * shot, and the id/type pair is what an add-on request needs. A live channel
     * has no next episode and no add-on to ask, so it is refused here rather than
     * at the call site.
     */
    fun shouldWarm(
        enabled: Boolean,
        alreadyWarmed: Boolean,
        contentType: String?,
        streamId: String?
    ): Boolean {
        if (!enabled || alreadyWarmed) return false
        if (contentType.isNullOrBlank() || streamId.isNullOrBlank()) return false
        return PlaybackContentKind.isVod(contentType)
    }

    /**
     * Warms every enabled stream add-on for [streamId], all at once.
     *
     * All at once on purpose: the handoff resolves them in parallel too, and a
     * serial warm would take longer than the resolve it is trying to save.
     * Failures are per add-on - one dead add-on must not stop the others' warm,
     * which is what [supervisorScope] plus a per-call `runCatching` buys.
     *
     * Returns each add-on's answer with the URL it came from, for the head start
     * that reads it (see [com.kennyb1201.kbstream.data.player.NextEpisodeHeadStart]).
     * An add-on that answered with nothing is left out.
     */
    suspend fun warm(
        addonManager: AddonManager,
        repository: AddonRepository,
        contentType: String,
        streamId: String
    ): List<WarmLanding> {
        // Batch C item 5: prewarm asks only autoplay-eligible add-ons, in the
        // same pool the autoplay picker uses.
        val streamAddons = runCatching {
            val all = addonManager.getEnabledAddons().filter { addon ->
                com.kennyb1201.kbstream.data.addon.AddonStreamDeclaration
                    .shouldQuery(addon, contentType, streamId)
            }
            val context = com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext
            val selection = if (context != null) {
                com.kennyb1201.kbstream.data.settings.AppPreferences
                    .autoplayAddonSelection(context)
            } else {
                com.kennyb1201.kbstream.data.addon.AutoplayAddonPool.ALL
            }
            com.kennyb1201.kbstream.data.addon.AutoplayAddonPool.pool(
                addons = all,
                selection = selection,
                keyOf = { addon ->
                    com.kennyb1201.kbstream.data.addon.AutoplayAddonPool
                        .keyOf(addon.manifestUrl)
                }
            )
        }.getOrElse { return emptyList() }
        if (streamAddons.isEmpty()) return emptyList()
        return supervisorScope {
            streamAddons
                .map { addon ->
                    async {
                        val baseUrl = addon.manifestUrl.removeSuffix("/manifest.json")
                        val landed = withTimeoutOrNull(ADDON_TIMEOUT_MS) {
                            runCatchingCancellable {
                                repository.prewarmStreams(baseUrl, contentType, streamId)
                            }.getOrElse { emptyList() }
                        } ?: emptyList()
                        // An add-on that answered with nothing is left out: there
                        // is no URL to start reading, and the handoff will ask it
                        // again on its own.
                        if (landed.isEmpty()) null else WarmLanding(baseUrl, landed)
                    }
                }
                .awaitAll()
                .filterNotNull()
                }
    }
}


