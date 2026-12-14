package com.kennyb1201.kbstream.ui.player

import android.os.SystemClock
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.badges.OverlayBadgeRules
import com.kennyb1201.kbstream.data.badges.StreamBadge
import com.kennyb1201.kbstream.data.reporting.BadgeTrace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The overlay's badge catch-up, shared by both engines (spec 2026-12-11,
 * overlay badges, F2).
 *
 * The press-of-Play resolve does not await the badge pack - that is the 6898
 * spec's invariant - so an autoplay pick can reach the player with only the
 * built-in Cached chip. This resolves the PLAYED row alone after the source is
 * adopted and hands the result back so the overlay can repaint in place. It
 * never blocks playback, never clears existing chips, and never puts matching
 * on Main (the engine's own hop does that).
 *
 * One instance per activity. Every site that adopts or switches a source calls
 * [sourceChanged]; the generation it bumps is what stops a late result for a
 * source the viewer has already left from painting the new one's row.
 */
internal class PlayerBadgeCatchUp(
    private val scope: CoroutineScope,
    private val resolve: suspend (Stream) -> List<StreamBadge>,
    private val currentUrl: () -> String?,
    private val note: (String) -> Unit = BadgeTrace::note,
    private val now: () -> Long = { SystemClock.elapsedRealtime() }
) {
    /** Main-thread only: bumped by every adopt, switch and recovery. */
    private var generation = 0

    /**
     * Call once per adopt/switch, AFTER the incoming list is on screen.
     *
     * A list that already carries a pack chip skips the work (it arrived with
     * badges); the generation still moves, so an earlier catch-up cannot paint
     * over this source. An empty resolve leaves the row exactly as it is.
     *
     * A row with no link is NOT skipped (spec 2026-12-14, F2): a TorBox Instant
     * row is a hash with a Cached chip, and it bailed out here before, silently -
     * no trace line, no chips, whatever the pack could have matched. The URL is
     * now only the staleness test's second half, and a hash row leaves that half
     * empty on purpose (see [OverlayBadgeRules.stillCurrent]).
     */
    fun sourceChanged(stream: Stream, apply: (List<StreamBadge>) -> Unit) {
        val ticket = ++generation
        val url = stream.url?.takeIf { it.isNotBlank() }
        if (OverlayBadgeRules.hasPackBadges(stream.badges)) {
            note("overlay.badges skipped=1 reason=incoming")
            return
        }
        val started = now()
        scope.launch {
            val resolved = try {
                resolve(stream)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            val elapsed = (now() - started).coerceAtLeast(0L)
            if (!OverlayBadgeRules.stillCurrent(ticket, generation, url, currentUrl())) {
                note("overlay.badges dropped=1 ms=$elapsed reason=superseded")
                return@launch
            }
            if (resolved.isNullOrEmpty()) {
                // Nothing matched, or no pack is configured: the Cached-only
                // row stays exactly as it is. Never clear what is there.
                note(
                    "overlay.badges resolved=0 ms=$elapsed " +
                        "keptCached=${stream.badges.any(OverlayBadgeRules::isCached)}"
                )
                return@launch
            }
            apply(resolved)
            note(
                "overlay.badges resolved=${resolved.size} ms=$elapsed " +
                    "keptCached=${resolved.any(OverlayBadgeRules::isCached)}"
            )
        }
    }

}
