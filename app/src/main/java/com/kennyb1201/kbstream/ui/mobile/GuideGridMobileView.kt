package com.kennyb1201.kbstream.ui.mobile

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.iptv.ChannelLogos
import com.kennyb1201.kbstream.data.iptv.IptvChannelWithEpg
import com.kennyb1201.kbstream.data.iptv.KidsLiveTvFilter
import com.kennyb1201.kbstream.data.notifications.ReminderRules
import com.kennyb1201.kbstream.ui.iptv.GridCell
import com.kennyb1201.kbstream.ui.iptv.GridCellScore
import com.kennyb1201.kbstream.ui.iptv.GridProgram
import com.kennyb1201.kbstream.data.format.DateFormats
import com.kennyb1201.kbstream.data.reporting.GuideAxisTrace
import com.kennyb1201.kbstream.data.reporting.GuideGeometryTrace
import com.kennyb1201.kbstream.ui.iptv.GridWindow
import com.kennyb1201.kbstream.ui.iptv.GuideGrid
import com.kennyb1201.kbstream.ui.components.WarmRowAhead
import com.kennyb1201.kbstream.ui.components.kbCustomActions
import com.kennyb1201.kbstream.ui.iptv.GuideRowCellMemo
import com.kennyb1201.kbstream.ui.iptv.GuideRowGuideState
import com.kennyb1201.kbstream.ui.iptv.GuideScore
import com.kennyb1201.kbstream.ui.iptv.GRID_RULER_MARK_MINUTES
import com.kennyb1201.kbstream.ui.iptv.GRID_SCALE_DP_PER_MIN
import com.kennyb1201.kbstream.ui.iptv.GRID_SPAN_HOURS
import com.kennyb1201.kbstream.ui.iptv.autoFollowWindow
import com.kennyb1201.kbstream.ui.iptv.cellTitleMaxLines
import com.kennyb1201.kbstream.ui.iptv.guideGeometryLine
import com.kennyb1201.kbstream.ui.iptv.halfHourBoundaryTicks
import com.kennyb1201.kbstream.ui.iptv.halfHourStripeEven
import com.kennyb1201.kbstream.ui.iptv.guideRowGuideState
import com.kennyb1201.kbstream.ui.iptv.cellWidthDp
import com.kennyb1201.kbstream.ui.iptv.formatTimeRange
import com.kennyb1201.kbstream.ui.iptv.guideGridRowHeightDp
import com.kennyb1201.kbstream.ui.iptv.gridCellTitle
import com.kennyb1201.kbstream.ui.iptv.gridContentWidthDp
import com.kennyb1201.kbstream.ui.iptv.hourMarks
import com.kennyb1201.kbstream.ui.iptv.hourRolloverWindow
import com.kennyb1201.kbstream.ui.iptv.isGapOnlyRow
import com.kennyb1201.kbstream.ui.iptv.scoreFor
import com.kennyb1201.kbstream.ui.iptv.liveFillFraction
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import com.kennyb1201.kbstream.ui.components.rememberLogoRequest
import com.kennyb1201.kbstream.ui.components.rememberUse24HourClock
import kotlin.math.roundToInt
import com.kennyb1201.kbstream.ui.iptv.guideRowSlice

/**
 * The phone's timeline grid (spec F5a).
 *
 * The same data, the same six-hour window, the same cell widths and the same
 * detail strip as the TV grid - and none of the TV focus machinery: on a phone
 * the axis is dragged with a finger and a cell is tapped, so every D-pad rule in
 * §3 is replaced by "the row scrolls sideways". Keeping it in its own tv-free
 * file is the Phase-2 split's rule, and it is what stops `FocusRequester` maps
 * leaking into the touch path.
 */
@Composable
internal fun GuideGridMobileView(
    items: List<IptvChannelWithEpg>,
    programsByChannel: Map<String, List<GridProgram>>,
    /**
     * A stamp for [programsByChannel], from the ViewModel's merge - see the TV
     * grid's copy of this parameter. Keying the row `remember` on the map made
     * every merge structurally compare the whole lineup on the main thread.
     */
    programsVersion: Int,
    resolvedGuideIds: Set<String>,
    loadingGuideIds: Set<String>,
    reminderKeys: Set<String>,
    /**
     * The live/finished games the cells may show a score for (F3m-b): the same
     * list the TV grid is handed, resolved once in the ViewModel by the hub's
     * matcher. Empty is the ordinary case and draws the reminder line as before.
     */
    scores: List<GuideScore> = emptyList(),
    nowMs: Long,
    /**
     * The guide's hard right edge (F1a): the end of the newest program it has
     * imported, from the same `guideScheduleEndUtcMillis` read the TV grid is
     * handed. Null when the guide holds none - no pin to apply, which is the TV's
     * answer too.
     */
    scheduleEndMs: Long?,
    onPlay: (IptvChannelWithEpg) -> Unit,
    onToggleReminder: (IptvChannelWithEpg, GridCell) -> Unit,
    onCatchup: ((IptvChannelWithEpg, GridCell) -> Unit)?,
    onRequestWindow: (List<String>, Long, Long) -> Unit,
    favorites: Set<String> = emptySet(),
    onShowActions: ((IptvChannelWithEpg) -> Unit)? = null,
    landingChannelKey: String? = null,
    modifier: Modifier = Modifier,
) {
    // F1a: one fixed scale, the same 8dp a minute the three-hour window drew at
    // - the span grew, the cells did not shrink. Every width below reads THIS
    // value, so the hour marks, the cells and the now-line cannot drift apart.
    val pxPerMin = GRID_SCALE_DP_PER_MIN
    val rowHeight = guideGridRowHeightDp(LocalDensity.current.fontScale, baseDp = 58).dp
    val guideRootComposed = remember {
        java.util.concurrent.atomic.AtomicBoolean(false)
    }
    androidx.compose.runtime.SideEffect {
        com.kennyb1201.kbstream.data.reporting.RecompositionTrace.noteItem(
            com.kennyb1201.kbstream.data.reporting.RecompositionTrace.SURFACE_GUIDE_ROOT,
            android.os.SystemClock.elapsedRealtime(),
            firstComposition = !guideRootComposed.getAndSet(true)
        )
    }

    // The window opens at now and then stays put until the clock leaves it
    // (F1b). It used to re-open on the hour, which moved the axis whether the
    // viewer had browsed away or not - a viewer scrolled right to tonight's games
    // was yanked forward at the top of the hour. Nothing moves the axis now
    // except the auto-follow below.
    var window by remember { mutableStateOf(GridWindow.opening(nowMs)) }

    val timeScroll = rememberScrollState()
    val listState = rememberLazyListState()
    // B4: group switch inside the phone in-player guide lands on the playing
    // channel's row when the new category contains it.
    LaunchedEffect(items, landingChannelKey) {
        val wanted = landingChannelKey ?: return@LaunchedEffect
        val index = items.indexOfFirst { guideChannelKey(it) == wanted }
        if (index >= 0) listState.scrollToItem(index)
    }
    // G4: only an untouched timeline follows the clock. A drag marks it
    // touched until the viewer returns to the live edge.
    var timelineTouched by remember { mutableStateOf(false) }
    LaunchedEffect(timeScroll.isScrollInProgress) {
        if (timeScroll.isScrollInProgress && timeScroll.value > 0) {
            timelineTouched = true
        } else if (!timeScroll.isScrollInProgress && timeScroll.value == 0) {
            timelineTouched = false
        }
    }
    var selected by remember { mutableStateOf<Pair<IptvChannelWithEpg, GridCell>?>(null) }

    // Entry is a fresh anchor on the phone too (spec 2026-12-16, F1): the
    // window goes to the live hour and the viewport returns to its left edge.
    LaunchedEffect(Unit) {
        val now = System.currentTimeMillis()
        window = GridWindow.opening(now)
        timeScroll.scrollTo(0)
        GuideAxisTrace.note(
            "guide.axis why=entry now=${DateFormats.time(now, DateFormats.CLOCK_24H)} " +
                "window=${DateFormats.time(window.startUtcMillis, DateFormats.CLOCK_24H)} " +
                "paged=false scroll=${timeScroll.value} landed=live"
        )
    }

    // F1a/F2a: the TV grid's follow, on this screen's own 30s tick - the SAME
    // [autoFollowWindow] rule, not a mobile fork of it. Only a window the clock
    // has just left follows, so a viewer paged forward is never yanked back and
    // one who has been away for an hour is not dragged forward; the move is one
    // page at the fixed span, and the guide's schedule end still stops the
    // axis (F1c/F1d).
    //
    // F2a: the scroll reset is this file's half of the TV's focus re-anchor
    // (`focusLiveOnNextWindow`). The window and the viewport move together, so
    // the now-line is on screen after a follow instead of the axis sliding
    // underneath a viewport that kept its pixel offset. It happens ONLY here - an
    // ordinary drag is never undone (F2b).
    var autoFollowedEdgeMs by remember { mutableStateOf(0L) }
    LaunchedEffect(nowMs, window.endUtcMillis, scheduleEndMs) {
        if (autoFollowedEdgeMs == window.endUtcMillis) return@LaunchedEffect
        val next = autoFollowWindow(
            window = window,
            nowUtcMillis = nowMs,
            windowHours = GRID_SPAN_HOURS,
            scheduleEndMs = scheduleEndMs,
        ) ?: return@LaunchedEffect
        autoFollowedEdgeMs = window.endUtcMillis
        if (timelineTouched) return@LaunchedEffect
        Log.d(TAG, "follow window ${window.startUtcMillis} -> ${next.startUtcMillis}")
        window = next
        timeScroll.scrollTo(0)
    }

    // 2026-11-26: the window opens on the hour once, so an hour that rolls over
    // while the guide is open used to leave the axis - ruler, left edge, cell
    // places - on the hour it opened on, while the now-line ticked inside it.
    // This re-anchors the fresh window on the tick that crosses the hour, the
    // same rule the TV grid uses ([hourRolloverWindow]). The phone has no page
    // gesture that moves the WINDOW (a drag moves the viewport inside it, and
    // the follow above moves the window to live time), so a rollover is always
    // the viewer still watching the hour turn.
    LaunchedEffect(nowMs, window.startUtcMillis) {
        val next = hourRolloverWindow(
            window = window,
            nowUtcMillis = nowMs,
            windowHours = GRID_SPAN_HOURS,
            viewerPaged = false,
        ) ?: return@LaunchedEffect
        if (timelineTouched) return@LaunchedEffect
        Log.d(TAG, "hour rollover ${window.startUtcMillis} -> ${next.startUtcMillis}")
        window = next
        timeScroll.scrollTo(0)
    }

    // Memoised per channel, the same cache the TV grid uses (spec 2026-11-18,
    // Warm-ahead F5): the window page answer republishes programsByChannel, which
    // keys this remember, so without the per-channel memo a page landing rebuilt
    // every channel's cells for the whole lineup - the phone's version of the
    // whole-lineup rebuild the TV grid stopped doing (dig four §2b).
    //
    // The TV grid's next step is here too: compare a channel's inputs before
    // asking the memo, and reuse its row pair unchanged. The memo cannot hold a
    // five-figure lineup, so on a page merge most channels were missing from it
    // and paid a full rowCells rebuild even though their inputs never moved.
    val previousRows = remember {
        mutableMapOf<String, Pair<IptvChannelWithEpg, List<GridCell>>>()
    }
    val previousPrograms = remember { mutableMapOf<String, List<GridProgram>>() }
    val previousWindow = remember { arrayOfNulls<GridWindow>(1) }
    val rows = remember(items, programsVersion, window) {
        val next = ArrayList<Pair<IptvChannelWithEpg, List<GridCell>>>(items.size)
        items.forEach { item ->
            val channelKey = item.channel.id
            val programs = programsByChannel[channelKey].orEmpty()
            val existing = previousRows[channelKey]
            val cells = if (
                existing != null &&
                existing.first == item &&
                previousWindow[0] == window &&
                previousPrograms[channelKey] == programs
            ) {
                existing.second
            } else {
                GuideRowCellMemo.cells(
                    channelKey = channelKey,
                    programs = programs,
                    window = window,
                )
            }
            next += if (
                existing != null &&
                existing.first == item &&
                existing.second === cells
            ) {
                existing
            } else {
                item to cells
            }
        }
        previousRows.clear()
        previousPrograms.clear()
        next.forEach { row ->
            val channelKey = row.first.channel.id
            previousRows[channelKey] = row
            previousPrograms[channelKey] = programsByChannel[channelKey].orEmpty()
        }
        previousWindow[0] = window
        next
    }

    // F3d: a window change re-clips every cell, so the strip's copy of the tapped program
    // is re-resolved in the new window by the air time it covered - kept while
    // that time is still on the axis, dropped when it is not.
    LaunchedEffect(rows) {
        val picked = selected ?: return@LaunchedEffect
        val mid = (picked.second.startUtcMillis + picked.second.endUtcMillis) / 2
        selected = rows.firstOrNull { it.first.channel.id == picked.first.channel.id }
            ?.second
            ?.firstOrNull { mid in it.startUtcMillis until it.endUtcMillis }
            ?.let { cell -> picked.first to cell }
    }

    // The rows this view keeps loaded: what is on screen plus a page of lookahead,
    // re-asked every time a new row reaches the top (F1a). A phone viewport is a
    // handful of rows tall, so a fixed slice of the group meant the rows past it
    // were never requested at all - the group scrolled into empty cells and stayed
    // there. Keying on the first visible index is the TV grid's shape; the
    // ViewModel's already-read set makes a scroll-back free (F1b).
    // Batch 2: snapshotFlow window trigger (TV parity) - the first visible row
    // is no longer a composition read in this effect's keys.
    LaunchedEffect(rows, window) {
        if (rows.isEmpty()) return@LaunchedEffect
        snapshotFlow {
            listState.firstVisibleItemIndex to
                listState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
        }
            .distinctUntilChanged()
            .collectLatest { (first, visible) ->
                val end = (first + visible + GuideGrid.LOOKAHEAD_ROWS).coerceAtMost(rows.size)
                val ids = rows.subList(first, end).map { it.first.channel.id }
                if (ids.isNotEmpty()) onRequestWindow(ids, window.startUtcMillis, window.endUtcMillis)
            }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(bottom = MobileNavClearanceDp)
    ) {
        // F5: the paste names the geometry it was drawn at, once per process.
        LaunchedEffect(Unit) {
            GuideGeometryTrace.note(::guideGeometryLine)
        }
        Row(modifier = Modifier.fillMaxWidth().height(26.dp)) {
            Spacer(modifier = Modifier.width(CHANNEL_CELL_WIDTH))
            Box(modifier = Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                Row(modifier = Modifier.horizontalScroll(timeScroll).height(26.dp)) {
                    hourMarks(window, rememberUse24HourClock()).forEach { mark ->
                        // The same 30-minute tiling as the TV ruler (2026-11-26):
                        // hours and :30s both 180dp at the shared 6dp a minute,
                        // so the strip keeps its total width and a :30 label
                        // cannot drift from the cells under it. It locks to the
                        // columns the same way (2026-12-11, F2): the mark's own
                        // shade. The 2dp tick at its left edge is gone here too
                        // (2026-12-12) - one ruler, one look; the ticks inside
                        // the cells stay.
                        Box(
                            contentAlignment = Alignment.BottomStart,
                            modifier = Modifier.width(
                                (GRID_RULER_MARK_MINUTES * pxPerMin).dp
                            )
                                .fillMaxHeight()
                                .background(
                                    if (halfHourStripeEven(
                                            window.startUtcMillis +
                                                mark.offsetMinutes * 60_000L
                                        )
                                    ) {
                                        KBSurface
                                    } else {
                                        KBSurfaceRaised
                                    }
                                )
                        ) {
                            Text(
                                text = mark.dayLabel?.let { "$it · ${mark.label}" } ?: mark.label,
                                color = when {
                                    // The date keeps the accent; a :30 is the
                                    // same size in the low tone - the 0.65 dim
                                    // on top is what made the ruler faint.
                                    mark.dayLabel != null -> KBAccentText
                                    mark.isHalfHour -> KBTextLo
                                    else -> KBTextHi
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (mark.isHalfHour) {
                                    FontWeight.Normal
                                } else {
                                    FontWeight.SemiBold
                                },
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // The next channels' logos, decoded before the scroll reaches them
        // (spec 2026-11-18, Warm-ahead F5): the same 20dp the mark is drawn at
        // inside its plate, which is what the TV grid warms - warming the plate
        // would be a bitmap the cell never asks for.
        val logoDensity = LocalDensity.current
        WarmRowAhead(
            state = listState,
            count = rows.size,
            sizePx = with(logoDensity) {
                val side = 20.dp.roundToPx()
                IntSize(side, side)
            }
        ) { index ->
            rows.getOrNull(index)?.first?.let { row ->
                ChannelLogos.bestLogoUrl(row.channel.logoUrl, row.epgChannel?.iconUrl)
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items(items = rows, key = { row -> row.first.channel.id }) { row ->
                val item = row.first
                val cells = row.second
                // A channel with no programmes in the window is one wide gap: its
                // cell names the channel instead of saying "No program data"
                // (TiviMate parity, 2026-11-26). A hole in a populated row keeps
                // the old text.
                val gapOnlyRow = remember(cells) { isGapOnlyRow(cells) }
                Row(modifier = Modifier.fillMaxWidth().height(rowHeight)) {
                    MobileChannelCell(
                        item = item,
                        guideState = guideRowGuideState(
                            channelId = item.channel.id,
                            resolvedGuideIds = resolvedGuideIds,
                            programsByChannel = programsByChannel,
                            loadingIds = loadingGuideIds,
                        ),
                        isFavorite = guideChannelKey(item) in favorites,
                        onTap = { onPlay(item) },
                        onLongPress = onShowActions?.let { { it(item) } }
                    )
                    BoxWithConstraints(
                        modifier = Modifier.weight(1f).fillMaxHeight().clipToBounds()
                    ) {
                        // F6b: the same window the TV row draws - the viewport and
                        // a screen either side, sampled per viewport rather than
                        // per pixel so a scroll does not recompose every row. The
                        // scrolled content keeps its full width, so the axis and
                        // the now-line are unchanged; only the cells that are
                        // composed change. No anchors here: this surface is
                        // touched, so no cell holds focus behind the viewport.
                        val mobileDensity = LocalDensity.current
                        val viewportPx = with(mobileDensity) {
                            maxWidth.roundToPx()
                        }.coerceAtLeast(1)
                        val viewportDp = maxWidth.value.roundToInt().coerceAtLeast(1)
                        val page by remember(viewportPx) {
                            derivedStateOf { timeScroll.value / viewportPx }
                        }
                        val cellWidths = remember(cells) {
                            cells.map { cellWidthDp(it.startUtcMillis, it.endUtcMillis) }
                        }
                        val slice = remember(cellWidths, page, viewportDp) {
                            guideRowSlice(
                                cellWidths = cellWidths,
                                scrollDp = page * viewportDp,
                                viewportDp = viewportDp
                            )
                        }
                        Row(
                            modifier = Modifier
                                .horizontalScroll(timeScroll)
                                .height(rowHeight)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(gridContentWidthDp(window).dp)
                                    .height(rowHeight)
                            ) {
                                Row(modifier = Modifier.fillMaxSize()) {
                                    if (slice.leadDp > 0) {
                                        Spacer(modifier = Modifier.width(slice.leadDp.dp))
                                    }
                                    for (cellIndex in slice.from..slice.to) {
                                        val cell = cells.getOrNull(cellIndex) ?: continue
                                        // F3m-a: the SAME single lookup the TV
                                        // cell uses - no second score pipeline,
                                        // no second match in this file.
                                        val score = scoreFor(
                                            channelId = item.channel.id,
                                            cell = cell,
                                            nowUtcMillis = nowMs,
                                            scores = scores,
                                        )
                                        MobileProgramCell(
                                            cell = cell,
                                            channelName = item.channel.displayName,
                                            gapOnlyRow = gapOnlyRow,
                                            pxPerMin = pxPerMin,
                                            isLive = !cell.isGap &&
                                                nowMs >= cell.startUtcMillis &&
                                                nowMs < cell.endUtcMillis,
                                            nowMs = nowMs,
                                            score = score,
                                            windowStartUtcMillis = window.startUtcMillis,
                                            // One slot, two occupants (F3m-c): the
                                            // score wins it while the game is on
                                            // and the reminder marker returns
                                            // after it goes final. The reminder
                                            // itself stays set either way.
                                            reminderSet = score == null && !cell.isGap &&
                                                reminderKeys.contains(
                                                    ReminderRules.reminderKey(
                                                        item.channel.id,
                                                        cell.startUtcMillis
                                                    )
                                                ),
                                            isSelected = selected?.first?.channel?.id == item.channel.id &&
                                                selected?.second?.id == cell.id,
                                            onTap = {
                                                if (cell.isGap) {
                                                    selected = item to cell
                                                } else {
                                                    selected = item to cell
                                                    when {
                                                        cell.startUtcMillis > nowMs ->
                                                            onToggleReminder(item, cell)
                                                        nowMs < cell.endUtcMillis -> onPlay(item)
                                                        else -> onCatchup?.invoke(item, cell)
                                                    }
                                                }
                                            },
                                            onLongPress = onShowActions?.let { { it(item) } }
                                        )
                                    }
                                }
                                if (nowMs in window.startUtcMillis until window.endUtcMillis) {
                                    Box(
                                        modifier = Modifier
                                            .offset(
                                                x = ((nowMs - window.startUtcMillis) / 60_000L *
                                                    pxPerMin).toInt().dp
                                            )
                                            .width(2.dp)
                                            .fillMaxHeight()
                                            .background(KBAccent.copy(alpha = 0.9f))
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // F2a: the strip is the TAPPED program's detail, so nothing selected
        // means no strip at all - no hint text, no placeholder, and the row
        // list keeps the height. The TV removed its bottom strip entirely in
        // round-2 F10; the phone kept one because it is the only place a tapped
        // program's description shows, which is still true when one IS tapped.
        selected?.let { picked ->
            MobileGridDetailStrip(selected = picked, nowMs = nowMs)
        }
    }
}

private const val TAG = "GUIDE_GRID"

private val CHANNEL_CELL_WIDTH = 128.dp

@Composable
private fun MobileChannelCell(
    item: IptvChannelWithEpg,
    guideState: GuideRowGuideState,
    isFavorite: Boolean,
    onTap: () -> Unit,
    onLongPress: (() -> Unit)?,
) {
    val channelTitle = item.channel.displayName.ifBlank {
        stringResource(R.string.guide_grid_live_channel)
    }
    val number = item.channel.tvgChno?.trim()?.takeIf { it.isNotBlank() }
    val spoken = buildList {
        add(channelTitle)
        number?.let { add(it) }
        if (isFavorite) add(stringResource(R.string.guide_favorite_channel))
        when (guideState) {
            GuideRowGuideState.LOADING -> add(stringResource(R.string.guide_grid_loading))
            GuideRowGuideState.NO_GUIDE_DATA -> add(stringResource(R.string.guide_grid_no_guide))
            else -> Unit
        }
    }.joinToString(" · ")
    Row(
        modifier = Modifier
            .width(CHANNEL_CELL_WIDTH)
            .fillMaxHeight()
            .padding(end = 4.dp)
            .clip(KBShapePill)
            .background(KBSurface)
            .combinedClickable(
                onClick = onTap,
                onLongClick = onLongPress
            )
            .kbCustomActions(
                actions = emptyList(),
                onMoreActions = onLongPress
            )
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = spoken
            }
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val logoUrl = ChannelLogos.bestLogoUrl(
            item.channel.logoUrl,
            item.epgChannel?.iconUrl
        )
        val safeLogoUrl = com.kennyb1201.kbstream.data.iptv.IptvUrlPolicy.autoFetchUrl(
            logoUrl,
            com.kennyb1201.kbstream.data.iptv.IptvUrlPolicy.Kind.LOGO
        )
        var failedLogo by remember(safeLogoUrl) { mutableStateOf<String?>(null) }
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(KBShapePill)
                .background(KBVoid.copy(alpha = 0.6f)),
            contentAlignment = Alignment.Center
        ) {
            if (!safeLogoUrl.isNullOrBlank() && failedLogo != safeLogoUrl) {
                AsyncImage(
                    model = rememberLogoRequest(LocalContext.current, safeLogoUrl, 30f, 30f),
                    contentDescription = item.channel.displayName,
                    contentScale = ContentScale.Fit,
                    onError = { failedLogo = safeLogoUrl },
                    modifier = Modifier.fillMaxSize().padding(3.dp)
                )
            } else {
                // F5: name only, never a broken-image box (F2f); initials come
                // from the same shared rule as every other surface.
                Text(
                    text = ChannelLogos.initials(
                        item.channel.displayName
                    ),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Column(modifier = Modifier.padding(start = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = channelTitle,
                    color = KBTextHi,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isFavorite) {
                    Text(
                        text = "★",
                        color = KBAccentText,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(start = 3.dp)
                    )
                }
            }
            // The guide line under the name is only ever about the guide
            // (F3b); channel numbers are not printed under the name. "No guide
            // data" is a result, and only a finished read may print it (F3c) -
            // that is [GuideRowGuideState]'s job, not the cell's.
            Text(
                text = when {
                    guideState == GuideRowGuideState.LOADING ->
                        stringResource(R.string.guide_grid_loading)
                    guideState == GuideRowGuideState.NO_GUIDE_DATA ->
                        stringResource(R.string.guide_grid_no_guide)
                    else -> stringResource(R.string.guide_grid_blank)
                },
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun MobileProgramCell(
    cell: GridCell,
    /** The row's channel: a gap-only row draws it in place of "No program data". */
    channelName: String,
    /** True when this row has no programme at all in the window. */
    gapOnlyRow: Boolean,
    /** The grid's fixed scale (F1a); the cell is as wide as its air time at it. */
    pxPerMin: Int,
    isLive: Boolean,
    nowMs: Long,
    /** The window's left edge, for the internal half-hour ticks (F2). */
    windowStartUtcMillis: Long,
    /** The game this cell is carrying, if any (F3m-c); null draws the reminder. */
    score: GridCellScore? = null,
    reminderSet: Boolean,
    isSelected: Boolean = false,
    onTap: () -> Unit,
    onLongPress: (() -> Unit)? = null,
) {
    val fill = if (isLive) liveFillFraction(cell, nowMs) else 0f
    val use24Hour = rememberUse24HourClock()
    val readableTitle = gridCellTitle(
        cell = cell,
        channelName = channelName,
        gapOnlyRow = gapOnlyRow,
        gapText = stringResource(R.string.guide_grid_no_program)
    )
    val spoken = buildList {
        if (channelName.isNotBlank()) add(channelName)
        add(readableTitle)
        add(formatTimeRange(cell.startUtcMillis, cell.endUtcMillis, use24Hour))
        if (isLive) add(stringResource(R.string.guide_on_now))
        if (reminderSet) add(stringResource(R.string.guide_grid_reminder_set))
    }.joinToString(" · ")
    val widthDp = cellWidthDp(cell.startUtcMillis, cell.endUtcMillis, pxPerMin = pxPerMin)
    // The same alternating half-hour shade as the TV (F2), from the cell's
    // START half-hour so a long cell keeps its start parity.
    val evenStripe = halfHourStripeEven(cell.startUtcMillis)
    // One slot, two occupants (F3m-c): a score wins the second line, else the
    // reminder. Its presence caps the title to one line, as on TV.
    val reminderText = stringResource(R.string.guide_grid_reminder_set)
    val secondLine = score?.line ?: reminderText.takeIf { reminderSet }
    val boundaryTicks = remember(cell.startUtcMillis, cell.endUtcMillis, windowStartUtcMillis) {
        halfHourBoundaryTicks(cell.startUtcMillis, cell.endUtcMillis, windowStartUtcMillis, pxPerMin)
    }
    Box(
        modifier = Modifier
            .width(widthDp.dp)
            .fillMaxHeight()
            .padding(end = 1.dp)
            .clip(KBShapeCard)
            .background(
                if (cell.isGap) {
                    KBVoid.copy(alpha = 0.35f)
                } else if (isLive) {
                    KBAccent.copy(alpha = 0.18f + 0.22f * fill)
                } else if (evenStripe) {
                    KBSurface
                } else {
                    KBSurfaceRaised
                }
            )
            .border(
                width = 1.dp,
                // F2: a real edge instead of two surfaces meeting; a gap keeps
                // its own border so a hole still shows its column.
                color = if (isLive) {
                    KBAccent.copy(alpha = 0.45f)
                } else {
                    KBTextLo.copy(alpha = 0.35f)
                },
                shape = KBShapeCard
            )
            .combinedClickable(
                onClick = onTap,
                onLongClick = onLongPress
            )
            .kbCustomActions(
                actions = emptyList(),
                onMoreActions = onLongPress
            )
            .semantics(mergeDescendants = true) {
                role = Role.Button
                selected = isSelected
                contentDescription = spoken
            }
    ) {
        // Internal half-hour ticks, behind the text (F2).
        boundaryTicks.forEach { tick ->
            Box(
                modifier = Modifier
                    .offset(x = tick.offsetDp.dp)
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(
                        if (tick.isHour) KBTextLo.copy(alpha = 0.35f)
                        else KBTextLo.copy(alpha = 0.18f)
                    )
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp, vertical = 4.dp)
        ) {
            Text(
                // The gap-only name is one line so it reads as a placeholder; a
                // populated row's hole keeps the two-line "No program data".
                text = readableTitle,
                color = if (cell.isGap) KBTextLo else KBTextHi,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (isLive) FontWeight.SemiBold else FontWeight.Normal,
                // F3's width gate, the same rule the TV reads: a cell narrower
                // than a half-hour keeps one line, and the score slot caps it.
                maxLines = if (cell.isGap && gapOnlyRow) {
                    1
                } else {
                    cellTitleMaxLines(widthDp, secondLine != null)
                },
                overflow = TextOverflow.Ellipsis
            )
            if (secondLine != null) {
                Text(
                    text = secondLine,
                    color = if (score != null && !score.live) KBTextLo else KBAccentText,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun MobileGridDetailStrip(
    /** The tapped program; non-null by construction - see the call site (F2a). */
    selected: Pair<IptvChannelWithEpg, GridCell>,
    nowMs: Long,
) {
    val use24Hour = rememberUse24HourClock()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clip(KBShapeCard)
            .background(KBSurface)
            .border(1.dp, KBSurfaceRaised, KBShapeCard)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        val item = selected.first
        val cell = selected.second
        Column {
            Text(
                text = if (cell.isGap) {
                    stringResource(R.string.guide_grid_no_program)
                } else {
                    KidsLiveTvFilter.safeTitle(cell.title) ?: ""
                },
                color = if (cell.isGap) KBTextLo else KBTextHi,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!cell.isGap) {
                Text(
                    text = stringResource(
                        R.string.guide_grid_channel_line,
                        item.channel.displayName,
                        com.kennyb1201.kbstream.ui.iptv.gridCellHeadlineUi(cell, nowMs, use24Hour)
                    ),
                    color = KBAccentText,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 2.dp)
                )
                KidsLiveTvFilter.safeDescription(cell.title, cell.description)
                    ?.takeIf { it.isNotBlank() }?.let { description ->
                    Text(
                        text = description,
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }
    }
}
