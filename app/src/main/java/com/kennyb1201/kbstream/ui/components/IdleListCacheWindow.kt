package com.kennyb1201.kbstream.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Density

/**
 * The lazy lists' idle pre-composition window, in one place (spec 2026-11-16,
 * scrolling round three F5; extended to the rest of the app by dig four, which
 * found no beyond-bounds window anywhere but Home).
 *
 * A press or a flick into a new row used to pay that row's FIRST composition on
 * the frame it landed - on top of its decode and its metadata lookup. Compose's
 * lazy layouts keep an out-of-viewport window of items prepared in advance; by
 * default that window keeps nothing behind, only a narrow slice ahead, and it
 * does not refill while the list is idle.
 *
 * Half a viewport each way is about one row / one screenful, which is what a walk
 * or a flick actually steps into.
 *
 * Applied where the STATE is made, not where the list is drawn: in the Compose
 * Foundation this app resolves, a lazy layout reads its window from the state it
 * was handed ([rememberLazyListState] / [rememberLazyGridState] take a
 * `cacheWindow`), and a `cacheWindow` argument on `LazyColumn` / `LazyRow` /
 * `LazyVerticalGrid` does not exist yet. [rememberIdleLazyListState] and
 * [rememberIdleLazyGridState] are that decision in one place, so a surface gets
 * the window by taking its state from here.
 *
 * Deliberately NOT applied to the Guide grid: one of its rows composes the whole
 * six-hour span (see `ProgramRow`), so pre-composing a row there is the opposite
 * of cheap.
 */
@OptIn(ExperimentalFoundationApi::class)
object IdleListCacheWindow : LazyLayoutCacheWindow {
    override fun Density.calculateAheadWindow(viewport: Int): Int = viewport / 2
    override fun Density.calculateBehindWindow(viewport: Int): Int = viewport / 2
}

/**
 * A list state that carries [IdleListCacheWindow].
 *
 * The opt-in lives here rather than at every call site: the cache-window
 * overloads are experimental foundation API, and a screen should not have to
 * annotate itself to get the app's one pre-composition rule.
 */
@Composable
@OptIn(ExperimentalFoundationApi::class)
fun rememberIdleLazyListState(
    initialFirstVisibleItemIndex: Int = 0,
    initialFirstVisibleItemScrollOffset: Int = 0
): LazyListState = rememberLazyListState(
    cacheWindow = IdleListCacheWindow,
    initialFirstVisibleItemIndex = initialFirstVisibleItemIndex,
    initialFirstVisibleItemScrollOffset = initialFirstVisibleItemScrollOffset
)

/**
 * The window Home's RAILS column pre-composes (spec 2026-12-11, F2).
 *
 * [IdleListCacheWindow]'s half-viewport is enough for a walk into the next row,
 * but Home's first screenful is the hero plus only a rail or two: Continue
 * Watching can sit one item below the viewport on a cold start and then wait
 * for a scroll to compose at all. Build 6898's paste is that shape - published
 * 48 cards at +3.8 s, composed at +44 s - and the viewer's own walk down the
 * column is what finally handed the rail to Compose.
 *
 * One viewport ahead and half a viewport behind composes the rails a viewer
 * reaches with one step from the top, while the frame budget is idle. Two
 * viewports ahead composed 70-120 cards at once and flooded the decoder; this
 * keeps the next screenful prepared without warming the rest of the column. It
 * never forces a rail far below the fold, and it never reorders anything: a rail
 * the arrangement put below the window still composes when it is reached, and
 * the trace says `belowFold=true` for it.
 */
@OptIn(ExperimentalFoundationApi::class)
object HomeRailsCacheWindow : LazyLayoutCacheWindow {
    override fun Density.calculateAheadWindow(viewport: Int): Int = viewport
    override fun Density.calculateBehindWindow(viewport: Int): Int = viewport / 2
}

/** Home's rails column state: [HomeRailsCacheWindow] in one place. */
@Composable
@OptIn(ExperimentalFoundationApi::class)
fun rememberHomeRailsListState(
    initialFirstVisibleItemIndex: Int = 0,
    initialFirstVisibleItemScrollOffset: Int = 0
): LazyListState = rememberLazyListState(
    cacheWindow = HomeRailsCacheWindow,
    initialFirstVisibleItemIndex = initialFirstVisibleItemIndex,
    initialFirstVisibleItemScrollOffset = initialFirstVisibleItemScrollOffset
)

/** A grid state that carries [IdleListCacheWindow]; see [rememberIdleLazyListState]. */
@Composable
@OptIn(ExperimentalFoundationApi::class)
fun rememberIdleLazyGridState(): LazyGridState =
    rememberLazyGridState(cacheWindow = IdleListCacheWindow)

/**
 * Round 2 C4: the horizontal half of the same rule, shrunk for rails.
 *
 * Home's column pre-composes a screenful of rails; with the half-viewport row
 * window each of those rails ALSO pre-composed half a screen of cards, which is
 * how the composed set reached ~50-70 cards. A quarter viewport ahead keeps the
 * next card row warm without flooding the decoder; the behind edge keeps a
 * little history for a reverse step.
 */
@OptIn(ExperimentalFoundationApi::class)
object RailRowCacheWindow : LazyLayoutCacheWindow {
    override fun Density.calculateAheadWindow(viewport: Int): Int = viewport / 4
    override fun Density.calculateBehindWindow(viewport: Int): Int = viewport / 8
}

/** A rail row state that carries [RailRowCacheWindow]. */
@Composable
@OptIn(ExperimentalFoundationApi::class)
fun rememberRailRowListState(
    initialFirstVisibleItemIndex: Int = 0,
    initialFirstVisibleItemScrollOffset: Int = 0
): LazyListState = rememberLazyListState(
    cacheWindow = RailRowCacheWindow,
    initialFirstVisibleItemIndex = initialFirstVisibleItemIndex,
    initialFirstVisibleItemScrollOffset = initialFirstVisibleItemScrollOffset
)

/** A seeded grid state for the Sports hub, carrying the idle window. */
@Composable
@OptIn(ExperimentalFoundationApi::class)
fun rememberSeededIdleLazyGridState(
    initialFirstVisibleItemIndex: Int = 0,
    initialFirstVisibleItemScrollOffset: Int = 0
): LazyGridState = rememberLazyGridState(
    cacheWindow = IdleListCacheWindow,
    initialFirstVisibleItemIndex = initialFirstVisibleItemIndex,
    initialFirstVisibleItemScrollOffset = initialFirstVisibleItemScrollOffset
)
