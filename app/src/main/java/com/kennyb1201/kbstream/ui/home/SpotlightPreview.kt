package com.kennyb1201.kbstream.ui.home

import androidx.compose.foundation.border
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.addon.Meta
import com.kennyb1201.kbstream.data.reporting.SpotlightDiagTrace
import com.kennyb1201.kbstream.data.settings.BillboardTrailerMode
import com.kennyb1201.kbstream.ui.components.KB_SCREEN_TRANSITION_MS
import com.kennyb1201.kbstream.ui.components.posterEdgeShape
import com.kennyb1201.kbstream.ui.components.rememberMotionMs
import com.kennyb1201.kbstream.ui.detail.isEpisodeUnavailable
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBPlateSurface
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo

/**
 * One focused rail card, as the Spotlight preview needs it.
 *
 * [bounds] are the card's own bounds in the window, captured while it has focus -
 * the preview is drawn AT the card and grows out of it, so the position is the
 * whole point. The rest is what a [com.kennyb1201.kbstream.ui.components.PosterCard]
 * already knows about itself; the meta line comes from the hero META resolve
 * (see [SpotlightPreviewPanel]), which keeps running here for exactly this.
 *
 * [airDate] is the card's own release/air date when the rail carries one (an
 * Upcoming card's `releaseInfo` is a full date): an unaired card offers no PLAY,
 * the rule Detail's episode cards keep.
 */
internal data class SpotlightCardSnapshot(
    val title: String?,
    /**
     * The card's own Detail identity (audit A4).
     *
     * The panel's PLAY and DETAILS act on THIS, not on the resolved hero meta:
     * the enrichment is debounced and can fail, and a pill that needs it was a
     * silent dead press until it landed. Null only for a card that was handed no
     * id (nothing on a Home rail is).
     */
    val id: String? = null,
    val type: String? = null,
    val stillUrl: String?,
    val isWatched: Boolean,
    val isPartiallyWatched: Boolean,
    val airDate: String? = null,
    val bounds: Rect
) {
    /** True for a card whose date is still in the future (see [isEpisodeUnavailable]). */
    val isUnaired: Boolean get() = isEpisodeUnavailable(airDate)
}

/**
 * The Spotlight focus tracker: which rail card has focus.
 *
 * A rail card reports itself here through [com.kennyb1201.kbstream.ui.components.PosterCard],
 * so no rail has to know about Spotlight: the cards already draw themselves
 * through one component, and this is the one place they tell it that they are
 * the focused one.
 *
 * Only a CATALOG card reports (spec 2026-11-12, F1): CW and Upcoming cards are
 * handed `spotlightExpandable = false` at their own call sites, so they never
 * set a snapshot and never arm the dwell. Their focus ring, their click and
 * their resume/progress behaviour are the ones they always had.
 */
internal class SpotlightCardFocus {

    var snapshot by mutableStateOf<SpotlightCardSnapshot?>(null)
        private set

    /**
     * Bumped every time a card TAKES focus - the dwell's key (F6b).
     *
     * The panel's effect keys on this rather than on [snapshot], because
     * [updateBounds] copies the snapshot whenever the card's bounds change (a
     * scroll, the hero landing, a feed re-resolve). Keyed on the object, every
     * one of those copies RESTARTED the two-second delay: a card under a settling
     * list never reached its dwell at all - the field report's "no card expands".
     * A bounds change now only moves the panel; a focus change to a different
     * (or the same, re-entered) card still arms a fresh dwell.
     */
    var focusToken by mutableIntStateOf(0)
        private set

    /**
     * True while a rail card holds focus.
     *
     * Separate from [snapshot] since the 2026-11-12 dwell spec: the snapshot is
     * the card the viewer last held - kept across a blur, because a
     * recomposition can blur and re-focus the same card inside a frame - while
     * this is the honest "is anything focused" bit the Home's debounce reads. A
     * blur that clears the snapshot outright is what cancelled a two-second
     * dwell mid-hold and left the panel unopened.
     */
    var cardFocused by mutableStateOf(false)
        private set

    /**
     * The card NODE that last reported focus (spec 2026-11-12, F5).
     *
     * The snapshot's `type:id` is not a card identity: the same show appears on
     * Continue Watching, on Upcoming and on a catalog rail, and it appears on two
     * different catalog rails as well. Keyed on the title, moving between those
     * cards read as "still the same card", so the panel followed the new bounds
     * and never collapsed - the field report's stuck panel. This is the node, so
     * "another card" means another card.
     */
    var focusedNode: Any? = null
        private set

    /** The focused card's own node, so BACK can hand focus back to it. */
    var cardRequester: FocusRequester? = null

    /** Bounds-only update, so a scroll under a still-focused card repositions it. */
    fun updateBounds(bounds: Rect) {
        val current = snapshot ?: return
        if (current.bounds == bounds) return
        snapshot = current.copy(bounds = bounds)
    }

    fun onCardFocus(
        focused: Boolean,
        /**
         * The card NODE that is reporting - the card's own `FocusRequester`.
         *
         * Passed rather than read off [cardRequester] because the blur path
         * needs the reporting card's identity, not the last one that took
         * focus: those differ exactly when a blur arrives late (2026-12-05).
         */
        node: Any?,
        card: () -> SpotlightCardSnapshot
    ) {
        if (focused) {
            // The card set `cardRequester` before it reported (BACK returns
            // there); [node] is that same requester.
            focusedNode = node
            focusToken++
            val next = card()
            snapshot = next
            cardFocused = true
            // The paste is taken from Settings, so by then this card has
            // blurred - the trace keeps THIS one as its last (spec 2026-11-12,
            // F5), which is what answers "did the tracker ever get a snapshot
            // for the card I held".
            SpotlightDiagTrace.spotlightFocused(
                token = focusToken,
                key = next.id?.let { id -> "${next.type.orEmpty()}:$id" },
                title = next.title
            )
        } else if (node == null || node === focusedNode) {
            if (snapshot != null) SpotlightDiagTrace.spotlightBlurred()
            // The SNAPSHOT IS KEPT (2026-11-12): focus has left, the card has
            // not gone anywhere. The panel's host debounces this bit and decides,
            // after SPOTLIGHT_BLUR_GRACE_MS with no card taking focus back, that
            // the viewer really has moved on. Clearing it here is what made a
            // one-frame blur look like the viewer leaving.
            cardFocused = false
        } else {
            // ── A blur from a card that is NOT the focused one (2026-12-05) ──
            //
            // A move's two focus events do not always arrive blur-then-focus: a
            // card disposed by a rail re-deal can report its blur after its
            // replacement has taken focus. The late blur then used to clear this
            // one global bit while the new card was still focused - so the Home
            // read "nothing is focused", the dwell's grace emptied `heldNode`,
            // the focusLeft branch spent every card's clock, and that card could
            // not expand however long the viewer held it.
            // Field 0.9.671, the "not every item" report, and the paste shows
            // it: `focus card='Cars 3'`, `collapse guard=cardChanged`, then
            // `blur (last snapshot kept) +1501ms after expand` for the card just
            // left. The line above is that report: the blur is named as ignored
            // rather than counted as the viewer leaving, and only the card that
            // is actually held may clear the bit.
            SpotlightDiagTrace.spotlightStaleBlur()
        }
    }
}

/**
 * Provided by the Spotlight Home only, so the Modern layout pays nothing for
 * this feature: a null tracker is what [com.kennyb1201.kbstream.ui.components.PosterCard]
 * checks before it does any reporting at all.
 */
internal val LocalSpotlightCardFocus = staticCompositionLocalOf<SpotlightCardFocus?> { null }

/**
 * The expanded card: drawn OVER the rail at the focused card's own bounds.
 *
 * The expansion overlays rather than reflows - the rail's other cards never
 * move, which is the point of the layout - so this is a panel anchored to the
 * card, not a change to the card's slot. It renders the still, the title, the
 * meta line and the overview (two lines), plus the watched mark, and it is
 * CLAMPED to the viewport (see [spotlightPanelBox]).
 *
 * THERE ARE NO ACTIONS IN IT (spec 2026-11-12, F2). It used to end in a row of
 * PLAY / DETAILS / TRAILER pills drawn at the card's own width, where they were
 * clipped and truncated - the panel is as wide as a poster, and two pills do not
 * fit. The row is gone rather than shrunk: the card itself is the action now.
 * OK on the expanded card opens Details (the card's own click, unchanged), and
 * DOWN moves to the next rail, which collapses the panel (F3).
 *
 * The trailer is the card's own, mounted by [SpotlightPanelTrailer] with the
 * hero's ladder (F4), and it obeys the single-surface mode: the viewer's
 * autoplay pref decides, and OFF is the only mode that shows nothing.
 */
@Composable
internal fun SpotlightPreviewPanel(
    snapshot: SpotlightCardSnapshot,
    meta: Meta?,
    trailerKey: String?,
    imdbId: String?,
    tmdbId: Int?,
    trailerMode: BillboardTrailerMode,
    trailerMuted: Boolean,
    heroTrailerAutoplay: Boolean,
    trailerDelayMs: Long,
    /** The overlay's own size, in the same pixels `boundsInRoot` reports. */
    viewport: IntSize,
    /**
     * The BACKDROP for this card's own title - the resolved w1280 picture - or
     * null when there is none yet or none at all (F1, 2026-11-13).
     *
     * Not a preference order any more. The panel used to draw
     * `meta.background ?: snapshot.stillUrl ?: meta.poster`, and every rung below
     * the first is a small image: the rail card's still, or a w780 poster, blown
     * up to 62% of the viewport. That is exactly the blur the field reported
     * twice, and a preference order is not a guarantee - when the preferred rung
     * was empty the panel silently drew a thumbnail at panel size. The caller
     * hands in the resolve for THIS title (or null), and null means the text
     * tile, never a bigger version of a small picture.
     */
    backdropUrl: String?,
    /**
     * Whether THIS card's title has finished resolving (true) or is still in
     * flight (false) - the difference between the tile as a WAIT and the tile as
     * the honest answer (F1/F3).
     *
     * [metaLoading] cannot say this on its own: the hero's meta belongs to the
     * last title that settled, so while the panel's own title resolves, the
     * object can be non-null and about a different card entirely.
     */
    backdropSettled: Boolean = true,
    /**
     * The SETTLED title's season/episode counts, as the Detail screen's length
     * line words them ("8 Seasons • 164 Episodes"), or null (spec 2026-11-15).
     *
     * Already gated by the caller: the host hands these over only when the
     * panel's own title is the title whose resolve settled - the same rule the
     * backdrop follows, for the same reason. This draws whatever it is given; it
     * never decides whose counts they are, and it never fetches anything: the
     * counts ride the hero detail the resolve already produced.
     *
     * Null is three answers this panel treats as one - a movie (TMDB has no
     * counts), a series TMDB has no counts for, and a resolve that has not
     * landed - and in all three the meta line is exactly today's line.
     */
    seasonEpisodeCount: String? = null,
    /** The settled title's formatted year/range and status (spec 2026-12-17). */
    yearRange: String? = null,
    statusLabel: String? = null,
    /**
     * The SETTLED title's TMDB English clearlogo, or null (spec 2026-11-15).
     *
     * Gated by the caller exactly as the backdrop and the counts are: the logo, the
     * backdrop, the detail and the trailer key all publish under the hero's ONE
     * settle marker, so the panel can never hold a new title with an old logo. Null
     * draws the text title, exactly as before - which is also what happens when
     * the title has no TMDB wordmark at all (the hero's rule: TMDB's English mark
     * and nothing else, never an add-on's or fanart's).
     */
    logoUrl: String? = null,
    /** The hero meta has not landed yet, and has not failed: show placeholders. */
    metaLoading: Boolean = false,
    /** The hero meta resolve FAILED: say so and offer the retry (audit A4). */
    metaFailed: Boolean = false,
    onTrailerPlayingChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val marginPx = with(density) { SPOTLIGHT_PANEL_MARGIN.toPx() }
    // Growth stays 1.9x (the expansion's own shape) but the panel may not
    // exceed the viewport: a first-rail portrait card grew past the bottom edge
    // and put the pills row - the part a viewer presses - off screen.
    val box = spotlightPanelBox(
        cardLeftPx = snapshot.bounds.left,
        cardTopPx = snapshot.bounds.top,
        cardRightPx = snapshot.bounds.right,
        cardBottomPx = snapshot.bounds.bottom,
        growth = PANEL_GROWTH,
        viewportWidthPx = viewport.width,
        viewportHeightPx = viewport.height,
        marginPx = marginPx
    )
    val width = animateDpAsState(
        targetValue = with(density) { box.width.toDp() },
        animationSpec = tween(rememberMotionMs(KB_SCREEN_TRANSITION_MS)),
        label = "spotlightWidth"
    )
    val height = animateDpAsState(
        targetValue = with(density) { box.height.toDp() },
        animationSpec = tween(rememberMotionMs(KB_SCREEN_TRANSITION_MS)),
        label = "spotlightHeight"
    )

    // The panel is a poster surface, so it draws the Poster Edge the viewer
    // chose - the same shared shape the rail cards use, live (spec 2026-11-13).
    //
    // ONE clip on the container, not a shape on each layer: the backdrop, the
    // trailer surface, the scrims and the pills are all painted inside this
    // Column, so a single clip is what guarantees the artwork's square corners
    // cannot poke past the curve. The shape object is the whole contract - no
    // radius is copied here and no edge is special-cased.
    val panelShape = posterEdgeShape()
    val watchedGlyph = "\u2713"

    // ── Which picture draws, and at what size (F1/F2/F3, 2026-11-13) ───────
    //
    // One value: the title's own resolved backdrop, or nothing. `snapshot`
    // still carries the rail's small still and `meta` still carries a poster,
    // and neither is a panel picture - the chain below the backdrop is GONE,
    // not reordered, because reordering it is what left the blur in place on
    // 0.9.296 while the paste could not say which rung had drawn.
    val stillNow = backdropUrl?.takeIf { it.isNotBlank() }
    val stillRung = when {
        stillNow != null -> "background"
        // The resolve for this card's title failed: the tile is the answer.
        metaFailed -> "none"
        // Not landed yet: the tile is a wait, and the paste says so.
        !backdropSettled || metaLoading -> "loading"
        else -> "none"
    }
    LaunchedEffect(stillRung, stillNow, snapshot.title) {
        SpotlightDiagTrace.spotlightPanelBackdrop(stillRung, stillNow)
    }
    // The SETTLED picture box: the panel's width less its 20 dp of horizontal
    // padding, at 16:9 - the constraints the image gets once the expand
    // animation has finished. Taken from `box` (the target) rather than from the
    // animating `width.value`, so a load started mid-expand is still requested at
    // the size it will be drawn at (F2).
    val stillDecodeSize = box.width
        .toFloat()
        .let { widthPx -> (widthPx - with(density) { 20.dp.toPx() }).toInt().coerceAtLeast(1) }
        .let { widthPx -> IntSize(widthPx, (widthPx * 9 / 16).coerceAtLeast(1)) }

    Column(
        modifier = modifier
            .offset { IntOffset(box.left, box.top) }
            .width(width.value)
            .height(height.value)
            .clip(panelShape)
            .background(KBPlateSurface)
            .border(1.dp, KBHairline, panelShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // The backdrop is the panel's own shape now (16:9 at the panel's
        // width), not a share of a card-height panel: that is what makes the
        // still and the trailer read as a picture instead of a thumbnail
        // (spec 2026-11-12, F1).
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            // A title with no backdrop used to leave this half of the panel an
            // empty KBVoid box, or - worse - fill it with the rail card's small
            // still (audit a5, then the two blur reports). The tile's own
            // fallback says what the title is, so the panel uses the same
            // words: the app has no generic empty-art image (ic_cast_placeholder
            // is the cast silhouette, not a title), and the card's fallback has
            // always been text.
            //
            // The picture is the resolved backdrop for THIS title, or nothing
            // (F1, 2026-11-13). `snapshot.stillUrl` is the rail's own image and
            // `meta.poster` is at most a w780 poster: both are correct at card
            // size and both are the reported blur at this one, so neither is in
            // the chain any more. There is no picture rung below the backdrop.
            if (stillNow == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(KBSurface),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = snapshot.title.orEmpty(),
                        color = KBTextLo,
                        style = androidx.tv.material3.MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                }
            }
            SpotlightPanelTrailer(
                trailerKey = trailerKey,
                imdbId = imdbId,
                tmdbId = tmdbId,
                type = meta?.type,
                muted = trailerMuted,
                mode = trailerMode,
                heroTrailerAutoplay = heroTrailerAutoplay,
                delayMs = trailerDelayMs,
                // THE SAME PICTURE the empty-state check above chose (spec
                // 2026-11-13, F1 follow-up). F3 fixed `stillNow` but left this
                // argument on the old order, and this is the one that DRAWS:
                // [SpotlightPanelTrailer] paints it under the surface until the
                // trailer's first frame, and keeps painting it whenever no
                // trailer plays. Handing it the rail's small image first is what
                // kept the expanded panel fuzzy on 0.9.285. Passing the single
                // computed value rather than repeating the chain is what stops
                // the two from drifting apart a third time.
                stillUrl = stillNow,
                // F2: the decode size is the SETTLED picture box, not whatever
                // the layout is reporting while the panel grows out of the
                // card's bounds over the screen-transition clock. A w1280 backdrop decoded at card
                // size and then stretched to panel size is soft for exactly the
                // reason the small still was, so the request states the size it
                // will be drawn at.
                stillDecodeSize = stillDecodeSize,
                title = snapshot.title,
                onPlayingChange = onTrailerPlayingChange
            )
            if (snapshot.isWatched) {
                Text(
                    text = watchedGlyph,
                    color = KBAccent,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                )
            } else if (snapshot.isPartiallyWatched) {
                // The card's own started-not-finished mark, mirrored here (audit
                // a3): a half-watched title looked untouched in the panel while
                // its card carried the eye.
                Icon(
                    imageVector = Icons.Filled.Visibility,
                    contentDescription = stringResource(R.string.badge_started),
                    tint = KBAccent,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                )
            }
        }
        // ── The title box: the wordmark over the title text ──
        //
        // The wordmark gets its OWN fixed box (spec 2026-11-16, B1/B2), the same
        // one the hero uses: the panel's width, [HeroLogoHeight] tall, aligned
        // bottom-start. It used to fill a two-line `titleSmall` Text - a ~44dp
        // slot - so a wordmark was fitted into two lines of small type and then
        // centred in the panel's full width: tiny and floating in the middle,
        // exactly the field photo. The fixed box is also what keeps the copy
        // under it still when the art lands late (B3), because the box's height
        // never depended on the logo to begin with.
        //
        // The title Text stays composed inside that box: it is the fallback when
        // the mark is missing or fails (B3), and it is only made invisible - never
        // removed - once the logo has actually PAINTED, so the wordmark never has
        // a title bleeding through it and the panel never shows a blank title
        // area.
        val titleText = meta?.name ?: snapshot.title.orEmpty()
        val settledLogo = logoUrl?.takeIf { it.isNotBlank() }
        var logoPainted by remember(settledLogo) { mutableStateOf(false) }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(HeroLogoHeight),
            contentAlignment = Alignment.BottomStart
        ) {
            Text(
                text = titleText,
                // Transparent, not absent: the text still occupies its space, so
                // nothing about this box changes when the logo lands.
                color = if (logoPainted) Color.Transparent else KBTextHi,
                style = androidx.tv.material3.MaterialTheme.typography.headlineSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart)
            )
            if (settledLogo != null) {
                // The hero's own drawer in the hero's own box, left-aligned with
                // the meta line under it rather than centred in the panel: a
                // wordmark keeps its `Fit` rule (never cropped, B3) and reads at
                // the size it reads at on the hero (B1).
                HeroClearLogo(
                    url = settledLogo,
                    name = titleText,
                    // The panel's own title id, so its draw lands in the same
                    // trace as the hero's (spec 2026-11-24, F1).
                    tmdbId = tmdbId,
                    showPlaceholder = false,
                    onPainted = { logoPainted = it },
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .width(HeroLogoWidth)
                        .fillMaxHeight()
                )
            }
        }
        // Silence while the meta resolves was the other half of audit A4: the
        // panel opened blank rather than saying it was still working. Each line
        // has a placeholder, and a failed resolve says so.
        Text(
            text = when {
                metaFailed -> stringResource(R.string.spotlight_details_unavailable)
                metaLoading -> stringResource(R.string.spotlight_loading_details)
                else -> spotlightMetaLine(meta, seasonEpisodeCount, yearRange, statusLabel)
            },
            // Meta ranks above the synopsis: its own role, not the synopsis
            // labelSmall it used to share (U1).
            color = KBTextHi,
            style = com.kennyb1201.kbstream.ui.theme.KBType.heroMetaSecondary,
            // Two lines is the whole meta line, not an ellipsis'd start of it.
            maxLines = 2,
            overflow = TextOverflow.Clip
        )
        val overview = meta?.description?.trim().orEmpty()
        val overviewLine = when {
            // The RETRY pill went with the rest of the row (F2): the panel says
            // what failed and the card's own OK opens Details regardless -
            // Details fetches its own metadata.
            metaFailed -> stringResource(R.string.spotlight_details_failed)
            metaLoading -> stringResource(R.string.spotlight_fetching_synopsis)
            else -> overview
        }
        if (overviewLine.isNotEmpty()) {
            Text(
                text = overviewLine,
                color = KBTextLo,
                style = androidx.tv.material3.MaterialTheme.typography.labelSmall,
                // The synopsis gets the panel's own line limit - several lines
                // - rather than the two a card-width panel could show. A long
                // description still ellipsizes, but at the panel's limit (F2).
                maxLines = 5,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
    }
}

/**
 * The meta line the expanded card prints: year, length, runtime, rating, genres.
 *
 * [seasonEpisodeCount] is the settled title's "8 Seasons • 164 Episodes" (spec
 * 2026-11-15), and it sits in the LENGTH slot - right after the year, before the
 * runtime - because that is the order the Detail page's own line uses
 * (`displayLengthLabel`: seasons • episodes • runtime). A series panel reads
 * `2014 • 8 Seasons • 164 Episodes • 1h 12min • ★ 8.3 • Drama`.
 *
 * Null - a movie, a series TMDB has no counts for, or a resolve that has not
 * landed - leaves exactly today's line. Nothing is added, nothing is reordered,
 * and no `isMovie` branch is invented here: the counts are present or they are
 * not, and their absence is the gate.
 */
internal fun spotlightMetaLine(
    meta: Meta?,
    seasonEpisodeCount: String? = null,
    yearRange: String? = null,
    statusLabel: String? = null
): String {
    if (meta == null) return ""
    // The assembly itself is [spotlightMetaLineParts]: pure strings, so the
    // order and the blank-part rule are pinned without a Composable. Year range
    // and status come from the same resolved TMDB detail as billboard/hero.
    return spotlightMetaLineParts(
        year = yearRange?.trim()?.takeIf { it.isNotEmpty() }
            ?: sanitizedYear(meta.releaseInfo),
        status = statusLabel,
        length = seasonEpisodeCount,
        runtime = meta.runtime,
        rating = meta.imdbRating,
        genre = meta.genres?.firstOrNull(),
        type = meta.type
    )
}

/** How much bigger than its card the preview panel asks to draw. */
private const val PANEL_GROWTH = 1.9f

/** The expansion's own animation, matching the focus scale's feel. */

/** The panel never touches the screen edge (or the rail's own landing inset). */
internal val SPOTLIGHT_PANEL_MARGIN = 16.dp

/** Where the panel is drawn: the clamped, flipped box from [spotlightPanelBox]. */
internal fun spotlightPanelOffset(box: SpotlightPanelBox): IntOffset =
    IntOffset(box.left, box.top)
