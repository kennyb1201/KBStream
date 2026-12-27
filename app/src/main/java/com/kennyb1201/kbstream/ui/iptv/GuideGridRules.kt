package com.kennyb1201.kbstream.ui.iptv

import com.kennyb1201.kbstream.data.format.DateFormats
import com.kennyb1201.kbstream.data.iptv.EpgWindow
import com.kennyb1201.kbstream.data.iptv.IptvGroupIdentity
import com.kennyb1201.kbstream.data.iptv.IptvChannelWithEpg
import com.kennyb1201.kbstream.data.iptv.db.EpgProgramRow
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The pure half of the timeline guide: how a grid cell is sized, which cell an
 * arrow press lands on, how the time window pages, and how saved group order is
 * applied.
 *
 * The list guide's rules were pulled out of the composable because they are
 * decisions with edge cases a viewer meets as bugs (see `GuideRules.kt`). The
 * grid multiplies that: focus over two axes across cells whose widths change
 * with every program is the one thing this screen can get badly wrong, and it
 * cannot be pinned at all from inside a composable. Everything here is
 * `internal`, Compose-free, and takes primitives, [GridCell]s, or the guide's
 * channel rows, so `GuideGridRulesTest` runs it on the JVM.
 *
 * The geometry constants are the spec's, not tunables invented here: 6dp per
 * minute (a 30-minute program is 180dp), a 56dp floor so a 5-minute short is
 * still a target, one fixed 6-hour span on both grids paged 3 hours at a time,
 * 24 programs per channel per window read, and the 80-row page the ViewModel
 * already caps a guide request at.
 */

// The three pinned group labels. The phone guide has its own spellings
// (GUIDE_GROUP_* in MobileGuideGroups.kt); these are the same three values, and
// both derivations read them through [applyGroupOrder] so the two screens cannot
// disagree about which labels are pinned.
internal const val GRID_GROUP_ALL = "All"
internal const val GRID_GROUP_RECENT = "Recent"
internal const val GRID_GROUP_FAVORITES = "Favorites"

/** Batch D4: blank-group channels get their own hideable/reorderable chip. */
internal const val GRID_GROUP_UNGROUPED = IptvGroupIdentity.UNGROUPED_DISPLAY

/** The three labels a saved order may never move. */
internal val GRID_PINNED_GROUPS = setOf(GRID_GROUP_ALL, GRID_GROUP_RECENT, GRID_GROUP_FAVORITES)

/** E2: localize pinned group DISPLAY labels; identity keys stay canonical. */
internal fun guideGroupDisplayLabel(
    label: String,
    allLabel: String,
    recentLabel: String,
    favoritesLabel: String,
    ungroupedLabel: String = label
): String = when (IptvGroupIdentity.identity(label)) {
    IptvGroupIdentity.ALL_IDENTITY -> allLabel
    IptvGroupIdentity.RECENT_IDENTITY -> recentLabel
    IptvGroupIdentity.FAVORITES_IDENTITY -> favoritesLabel
    IptvGroupIdentity.UNGROUPED_IDENTITY -> ungroupedLabel
    else -> label
}

/**
 * The guide's group membership map, built in one pass over the lineup.
 *
 * The `LinkedHashMap` is LOAD-BEARING: callers derive the sidebar's base group
 * order from [Map.keys], and that must be playlist first-encounter order. A
 * plain `HashMap` silently reorders those keys by hash bucket, which is the
 * 2026-11-22 regression (`4778b09ac`) that changed viewers' IPTV group order.
 * Do not "simplify" this back to `HashMap`. The pinned groups are inserted
 * first (All, Favorites, Recent); playlist groups follow in the order their
 * first channel appears. `byKey` is lookup-only and stays a `HashMap`.
 */
internal fun buildGuideGroupMembership(
    channels: List<IptvChannelWithEpg>,
    favorites: Set<String>,
    recentChannelKeys: List<String>,
    channelKey: (IptvChannelWithEpg) -> String,
    /** F1: manual favorite order; favorites missing from it follow in lineup order. */
    favoriteOrder: List<String> = emptyList(),
): LinkedHashMap<String, List<IptvChannelWithEpg>> {
    val favoritesList = ArrayList<IptvChannelWithEpg>()
    val byKey = HashMap<String, IptvChannelWithEpg>(channels.size * 2)
    val byPlaylistGroup = LinkedHashMap<String, MutableList<IptvChannelWithEpg>>()
    val groupDisplayByIdentity = LinkedHashMap<String, String>()
    // The favorite flag is copied in ONCE here, when the lineup or the
    // favorites change - not per row on every recomposition. The list row
    // used to call item.copy() for every visible channel each time the
    // screen recomposed, which defeats Compose's row skipping outright.
    val all = ArrayList<IptvChannelWithEpg>(channels.size)
    channels.forEach { item ->
        val favorite = channelKey(item) in favorites
        val shown = if (item.isFavorite == favorite) item else item.copy(isFavorite = favorite)
        all.add(shown)
        byKey[channelKey(shown)] = shown
        if (favorite) favoritesList.add(shown)
        // Batch D4: case-fold + whitespace-collapse identity, display from
        // first-seen; blank-group channels join the Ungrouped set.
        val rawGroup = shown.channel.groupTitle
        val display = IptvGroupIdentity.display(rawGroup)
        val label = if (display.isEmpty()) GRID_GROUP_UNGROUPED else display
        val identity = IptvGroupIdentity.identity(rawGroup)
        if (!IptvGroupIdentity.isPinned(label)) {
            val canonicalDisplay = groupDisplayByIdentity.getOrPut(identity) {
                if (display.isEmpty()) GRID_GROUP_UNGROUPED else display
            }
            byPlaylistGroup.getOrPut(canonicalDisplay) { ArrayList() }.add(shown)
        }
    }
    val orderedFavorites = if (favoriteOrder.isEmpty() || favoritesList.size < 2) {
        favoritesList
    } else {
        val orderIndex = HashMap<String, Int>(favoriteOrder.size * 2)
        favoriteOrder.forEachIndexed { index, key -> orderIndex.putIfAbsent(key, index) }
        favoritesList.sortedWith(
            compareBy<IptvChannelWithEpg> { item -> orderIndex[channelKey(item)] ?: Int.MAX_VALUE }
        )
    }
    val grouped = LinkedHashMap<String, List<IptvChannelWithEpg>>(
        byPlaylistGroup.size + 3
    )
    grouped[GRID_GROUP_ALL] = all
    grouped[GRID_GROUP_FAVORITES] = orderedFavorites
    // Newest-first over the persisted play order; keys that no longer
    // resolve (channel removed/hidden) drop out.
    grouped[GRID_GROUP_RECENT] = recentChannelKeys.mapNotNull(byKey::get)
    // A playlist group named like All/Recent/Favorites (case-folded) is
    // shadowed by the pinned group, exactly as groupChannels() treated it
    // before; Ungrouped and the playlist groups follow in encounter order.
    byPlaylistGroup.forEach { (label, items) ->
        grouped[label] = items
    }
    return grouped
}

/** `Sat Nov 7` - the time header's day label, where the grid crosses midnight. */
private val GRID_DAY_LABEL: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEE MMM d", Locale.US)

/**
 * How the guide is drawn: the list it has always been, or the timeline grid.
 *
 * The stored value is the pref's own spelling, so a build that ships the grid
 * and one that predates it read the same store without a migration: anything
 * unrecognised (including a missing key) falls back to the default its caller
 * names.
 *
 * The default belongs to the surface, not to the mode: the television has a
 * D-pad and room for the timeline, so a guide that has never been set there
 * opens on the grid, while the phone keeps the list. [fromPref] therefore takes
 * the default as a parameter and the enum itself stays neutral - a stored
 * choice always wins over it.
 */
internal enum class GuideViewMode(val prefValue: String) {
    LIST("list"),
    GRID("grid");

    companion object {
        fun fromPref(
            value: String?,
            default: GuideViewMode = LIST,
        ): GuideViewMode =
            entries.firstOrNull { it.prefValue == value } ?: default

        fun toggled(current: GuideViewMode): GuideViewMode =
            if (current == LIST) GRID else LIST
    }
}

/**
 * The scale both grids draw at, in dp per minute of air time: a half-hour
 * program is 180dp wide and an hour mark 360dp.
 *
 * Six, not eight (2026-12-11): at 8dp the TV's 760dp of grid held ~3.2
 * half-hours, so a press of Play on "what is on in an hour" was a scroll, and
 * the photo of a working guide beside ours showed ~4.5 columns. At 6dp that is
 * ~4.2, five ruler labels on screen - and it is the density where the TV's two
 * title lines (see [cellTitleMaxLines]) still hold a whole episode name. Five
 * dp would show 5.1 columns but 150dp cells, which truncate most titles to a
 * fragment.
 *
 * One scale for both surfaces, deliberately: the phone's ~284dp of grid goes
 * from 1.2 to 1.6 half-hours, its row keeps its own height, and the ruler, the
 * cell widths and the tests cannot drift apart between the two.
 *
 * Fixed, not a function of the span: a wider span scrolls further, it does not
 * squeeze the cells.
 */
internal const val GRID_SCALE_DP_PER_MIN = 6

/**
 * The span both grids draw, in hours: an evening at a glance at full cell size.
 *
 * Fixed, not a pref - three hours paged to the next program too often and
 * twelve squeezed the cells, so there is one span and no zoom control to leave
 * it. The window still pages in [GuideGrid.PAGE_HOURS] pages.
 */
internal const val GRID_SPAN_HOURS = 6

internal object GuideGrid {

    /** How far one page of the time axis moves, in hours. */
    const val PAGE_HOURS = 3

    /**
     * Programs per channel per hour of window (F3c).
     *
     * SIXTEEN, not four (spec audit 2026-11-18, Live TV M2). The bound has to
     * cover the SHORTEST realistic slot or the grid truncates mid-window and
     * draws a false blank gap: at four an hour, the fixed six-hour window asked
     * for 24 programs, which is exactly right for 15-minute slots and wrong for
     * everything faster - a 10-minute music channel lost its last two hours, a
     * 5-minute one its last four. Sixteen an hour is the 5-minute case with
     * headroom, and it is still a bound: the DAO read cannot grow past it.
     */
    const val PROGRAMS_PER_HOUR = 16

    /**
     * Extra past air time the per-channel cap allows for a programme that
     * started before the drawn window and still overlaps it (Batch C, spec
     * 2026-12-19). Pinned to [EpgWindow.READ_PAST_MS]: two hours.
     */
    const val PAST_MARGIN_HOURS = 2

    /** Drawn span plus the past margin the grid read is allowed to keep. */
    const val READ_WINDOW_HOURS = GRID_SPAN_HOURS + PAST_MARGIN_HOURS

    /**
     * The narrowest a cell may render. A 5-minute program is 30dp at
     * [GRID_SCALE_DP_PER_MIN] - too small to read, focus or hit - so it renders
     * here and clips its title; its real start/end still drive focus and the
     * top block.
     */
    const val MIN_CELL_WIDTH_DP = 56

    /** The fixed groups sidebar, left of the channel column. */
    const val SIDEBAR_WIDTH_DP = 220

    /** The fixed channel column (logo + name + number). */
    const val CHANNEL_COLUMN_WIDTH_DP = 200

    /**
     * Programs per channel the grid is LOADED with.
     *
     * Sized to the drawn span plus the past margin, not the old ten-hour
     * read-window cap (Batch C, guide instant-load spec 2026-12-19). The grid
     * asks for the six-hour drawn window; the two-hour past margin covers a
     * programme already in progress when the window opens and any clipped
     * overlap, while the cap keeps the EARLIEST programs of what is read. It
     * still covers the whole read window the grid claims (six drawn + two past
     * = eight hours at [PROGRAMS_PER_HOUR]), so the far end of the drawn window
     * is never cut off at its 97th program - the correctness rule at the old
     * `PER_CHANNEL_LIMIT` note still holds. `GuideGridRulesTest` pins the
     * arithmetic to [EpgWindow]'s halves so the two cannot drift.
     */
    const val PER_CHANNEL_LIMIT = READ_WINDOW_HOURS * PROGRAMS_PER_HOUR

    /**
     * Rows loaded ahead of the viewport. The list's own cap
     * (`IptvViewModel.MAX_GUIDE_CHANNELS_PER_REQUEST`) sizes a request; this is
     * how many rows of lookahead the grid keeps loaded past the last visible
     * one, so a Down press does not land on a row that is still loading.
     */
    const val LOOKAHEAD_ROWS = 12

    const val MINUTES_PER_HOUR = 60

    /** One hour in milliseconds - the grid's own unit, used by paging. */
    const val HOUR_MS = 3_600_000L

    val PAGE_MS: Long = PAGE_HOURS * HOUR_MS

    /**
     * How many programs a [windowHours] span of air time can hold at
     * [PROGRAMS_PER_HOUR]: 96 for the fixed six-hour span.
     *
     * The DRAWN span's ceiling, not a load cap - the cap is [PER_CHANNEL_LIMIT],
     * which covers the drawn span plus the past margin and keeps the earliest
     * programs of the window it reads.
     */
    fun programsPerWindow(windowHours: Int): Int =
        windowHours.coerceAtLeast(1) * PROGRAMS_PER_HOUR
}

/**
 * The span of time the grid is showing.
 *
 * Always hour-aligned: the grid opens at the top of the hour so the program in
 * progress is on screen with its start cell visible, and paging moves whole
 * hours. [opening] is the only constructor the screen uses; [paged] is the only
 * way the window moves.
 */
internal data class GridWindow(
    val startUtcMillis: Long,
    val endUtcMillis: Long,
) {

    val durationMs: Long get() = endUtcMillis - startUtcMillis

    /** Where [millis] sits in the window, in minutes from its left edge. */
    fun offsetMinutesOf(millis: Long): Int =
        ((millis - startUtcMillis) / 60_000L).toInt()

    fun contains(millis: Long): Boolean = millis in startUtcMillis until endUtcMillis

    /**
     * One page in [direction] (+1 forward, -1 back).
     *
     * [floorStartUtcMillis] is the window of `now` the axis may never go behind:
     * paging left at the now-window is a no-op, and a page that would straddle
     * it clamps to it instead of exposing time before it. [maxEndUtcMillis] is
     * the hard right edge (`maxProgramEndForSource`): a page that would start at
     * or past it is also a no-op, so the axis can never scroll into time the
     * guide has no programs for.
     */
    fun paged(
        direction: Int,
        floorStartUtcMillis: Long,
        maxEndUtcMillis: Long?,
    ): GridWindow {
        if (direction == 0) return this
        // The page keeps the window's OWN span, so a page is the same six hours
        // it was showing, moved (F2c).
        val span = durationMs
        val nextStart = startUtcMillis + direction * GuideGrid.PAGE_MS
        if (direction < 0 && nextStart < floorStartUtcMillis) {
            return if (startUtcMillis > floorStartUtcMillis) {
                GridWindow(floorStartUtcMillis, floorStartUtcMillis + span)
            } else {
                this
            }
        }
        if (direction > 0 && maxEndUtcMillis != null && nextStart >= maxEndUtcMillis) return this
        return GridWindow(nextStart, nextStart + span)
    }

    companion object {
        /**
         * The window the grid opens on: the current hour, [windowHours] wide.
         *
         * Both grids open on [GRID_SPAN_HOURS]; the parameter is what lets a
         * rule (and its test) build a narrower window without a zoom control.
         */
        fun opening(
            nowUtcMillis: Long,
            windowHours: Int = GRID_SPAN_HOURS,
        ): GridWindow {
            val start = floorToHour(nowUtcMillis)
            val span = windowHours.coerceAtLeast(1) * GuideGrid.HOUR_MS
            return GridWindow(start, start + span)
        }

        /**
         * The earliest hour [paged] may page back to: the hour the guide's own
         * past edge falls in, not the clock's hour.
         *
         * The floor used to be [opening]'s start, i.e. the current hour, which
         * made every program that had already started unreachable by paging: the
         * 2026-12-04 report is a viewer at 7:40pm pressing LEFT to see the start
         * of the evening and leaving the grid for the channel column instead,
         * because the axis had nothing behind 7pm to show. The data was there -
         * [EpgWindow.READ_PAST_MS] is what the grid is loaded with - so the
         * floor is that edge now, floored to the hour the grid labels.
         */
        fun pastFloor(
            nowUtcMillis: Long,
            pastMs: Long = EpgWindow.READ_PAST_MS,
        ): Long = floorToHour(nowUtcMillis - pastMs)
    }
}

/**
 * The width of [window]'s scrolled content in dp: [GRID_SCALE_DP_PER_MIN] per
 * minute of it, so the fixed six-hour window is 2160dp and a page of the axis
 * never changes the scale under the cells.
 */
internal fun gridContentWidthDp(window: GridWindow): Int =
    ((window.durationMs / 60_000L) * GRID_SCALE_DP_PER_MIN).toInt()

/**
 * The width [spanHours] of air time is drawn at (F1b): the canvas is the span's
 * width, not a fixed 1440dp the cells get squeezed into.
 */
internal fun contentWidthDp(spanHours: Int): Int =
    spanHours.coerceAtLeast(1) * GuideGrid.MINUTES_PER_HOUR * GRID_SCALE_DP_PER_MIN

/** The top of the hour [millis] falls in, in the device's zone. */
internal fun floorToHour(millis: Long): Long {
    val cal = Calendar.getInstance()
    cal.timeInMillis = millis
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}

/**
 * One program as the grid holds it: the row it belongs to and what a cell says.
 *
 * Deliberately not [EpgProgramRow] - the grid is keyed by the PLAYLIST channel
 * key (what the guide's rows and the zap lineup use), while the DAO row is keyed
 * by the guide's program channel key. Keeping the mapping out of the cell model
 * is what lets the focus rules be tested without a database.
 */
internal data class GridProgram(
    val channelKey: String,
    val title: String,
    val description: String?,
    val startUtcMillis: Long,
    val endUtcMillis: Long,
    /** The guide's own category, when the source carries one (F14a). */
    val category: String? = null,
)

/** [programs] as grid cells for [channelKey], in start order. */
internal fun gridProgramsOf(
    channelKey: String,
    programs: List<EpgProgramRow>,
): List<GridProgram> = programs
    .filter { it.endUtcMillis > it.startUtcMillis }
    .sortedBy { it.startUtcMillis }
    .map {
        GridProgram(
            channelKey = channelKey,
            title = it.title,
            description = it.description,
            startUtcMillis = it.startUtcMillis,
            endUtcMillis = it.endUtcMillis,
            category = it.category,
        )
    }

/**
 * One cell on screen: a program, or the empty span between two of them.
 *
 * Gaps are cells too (F2g): they occupy their real width, they are focusable,
 * and OK on one does nothing. That is what stops the row from silently
 * compressing a 20-minute hole into a butt joint - a viewer reading the grid's
 * time labels would otherwise see a program start 20 minutes before its stated
 * time.
 */
internal data class GridCell(
    val id: String,
    val channelKey: String,
    val startUtcMillis: Long,
    val endUtcMillis: Long,
    val title: String? = null,
    val description: String? = null,
    /** The program's guide category, when it has one (F14a). */
    val category: String? = null,
) {
    val isGap: Boolean get() = title == null

    val durationMs: Long get() = endUtcMillis - startUtcMillis

    /** The stable per-cell key the FocusRequester map is keyed by (F3e). */
    companion object {
        fun cellId(channelKey: String, startUtcMillis: Long, endUtcMillis: Long, gap: Boolean): String =
            if (gap) {
                "gap|$channelKey|$startUtcMillis|$endUtcMillis"
            } else {
                "cell|$channelKey|$startUtcMillis|$endUtcMillis"
            }
    }
}

/**
 * [programs] laid across [window] as cells, with the holes between them and
 * either side of them filled by gap cells.
 *
 * Programs are clipped to the window: a two-hour film that started before the
 * window opens renders from the left edge, at the width of the part that is
 * actually on screen, and keeps its real start for the detail block and for
 * focus. A program entirely outside the window is dropped.
 *
 * An OVERLAPPING listing is clipped the same way, against the row's own cursor
 * (Live TV M1): the drawn span starts where the previous cell ended, because
 * the row is laid out by summing widths under an absolutely-positioned time
 * axis - a cell starting behind the cursor shifted every later cell on the row
 * away from its true time.
 */
internal fun rowCells(
    channelKey: String,
    programs: List<GridProgram>,
    window: GridWindow,
): List<GridCell> {
    val out = ArrayList<GridCell>(programs.size + 2)
    var cursor = window.startUtcMillis
    programs.forEach { program ->
        val clipped = program.startUtcMillis.coerceAtLeast(window.startUtcMillis)
        val end = program.endUtcMillis.coerceAtMost(window.endUtcMillis)
        if (end <= clipped) return@forEach
        // A program that STARTS BEFORE THE PREVIOUS ONE ENDS is clamped to the
        // cursor (spec audit 2026-11-18, Live TV M1). Cells are laid out
        // sequentially by width in a fixed box while the hour marks and the
        // now-line sit at absolute offsets, so an unclamped overlap emitted a
        // cell whose left edge was behind the cursor - and everything after it
        // on that row sat right of its true time for the rest of the window. The
        // real start/end still key the cell (so a page change cannot swap focus
        // ids around); only the drawn span is clamped.
        val start = clipped.coerceAtLeast(cursor)
        if (end <= start) return@forEach
        if (start > cursor) {
            out += GridCell(
                id = GridCell.cellId(channelKey, cursor, start, gap = true),
                channelKey = channelKey,
                startUtcMillis = cursor,
                endUtcMillis = start,
            )
        }
        out += GridCell(
            id = GridCell.cellId(channelKey, program.startUtcMillis, program.endUtcMillis, gap = false),
            channelKey = channelKey,
            startUtcMillis = start,
            endUtcMillis = end,
            title = program.title,
            description = program.description,
            category = program.category,
        )
        cursor = maxOf(cursor, end)
    }
    if (cursor < window.endUtcMillis) {
        out += GridCell(
            id = GridCell.cellId(channelKey, cursor, window.endUtcMillis, gap = true),
            channelKey = channelKey,
            startUtcMillis = cursor,
            endUtcMillis = window.endUtcMillis,
        )
    }
    return out
}

/**
 * Width of a cell in dp: [GRID_SCALE_DP_PER_MIN] a minute, floored at
 * [GuideGrid.MIN_CELL_WIDTH_DP] - 180dp for half an hour.
 *
 * [startUtcMillis] and [endUtcMillis] are the cell's CLIPPED span, i.e. the part
 * on screen, because the width has to match the geometry of the axis; the
 * program's real span is carried by the cell and shown in the top block.
 */
internal fun cellWidthDp(
    startUtcMillis: Long,
    endUtcMillis: Long,
    pxPerMin: Int = GRID_SCALE_DP_PER_MIN,
    minWidthDp: Int = GuideGrid.MIN_CELL_WIDTH_DP,
): Int {
    val minutes = ((endUtcMillis - startUtcMillis) / 60_000L).toInt()
    return maxOf(minWidthDp, minutes * pxPerMin)
}

/**
 * The TV row's height in dp (2026-12-11, F3): 56, not 48.
 *
 * The extra 8dp is the second title line. It costs one visible row (~7 under
 * the top band instead of ~8), which is the row count the photo of a working
 * guide has, and it is why a whole episode name now fits where it used to be
 * cut at the first line.
 */
internal const val GRID_ROW_HEIGHT_DP = 56

/** F5: grow grid rows with the viewer's font scale so second lines never clip. */
internal fun guideGridRowHeightDp(
    fontScale: Float,
    baseDp: Int = GRID_ROW_HEIGHT_DP
): Int = maxOf(baseDp, (baseDp * fontScale.coerceAtLeast(1f)).roundToInt())

/**
 * The narrowest cell that may draw TWO title lines: one half-hour cell.
 *
 * A narrower cell (< 30 minutes, or a short floored to
 * [GuideGrid.MIN_CELL_WIDTH_DP]) is one column of a half-hour wide, and two
 * lines in it are two fragments, not a title - so it keeps one line and clips.
 * The rule lives here beside the width it reads, so the TV and the phone test
 * the same arithmetic instead of each comparing to its own literal.
 */
internal val TWO_LINE_MIN_WIDTH_DP = GRID_RULER_MARK_MINUTES * GRID_SCALE_DP_PER_MIN

/**
 * How many lines a cell's title may draw.
 *
 * [secondLine] is the score/reminder slot: when it is present that slot wins
 * the second line (its information is not in the title), so the title goes back
 * to one line. Otherwise the width decides - see [TWO_LINE_MIN_WIDTH_DP].
 */
internal fun cellTitleMaxLines(widthDp: Int, secondLine: Boolean): Int =
    if (secondLine || widthDp < TWO_LINE_MIN_WIDTH_DP) 1 else 2

/**
 * Where the time axis has to sit to REVEAL a cell, or null when it already
 * shows all of it.
 *
 * One axis is shared by every row, and a cell move used to re-anchor it: the
 * target cell's left edge was put flush with the viewport's left edge on every
 * press, whether or not the cell was already in view. At 8dp a minute a
 * half-hour cell is 180dp and an hour is 360dp, so one D-pad step slid the whole
 * schedule a quarter to half a screen sideways, and the programmes either side
 * of the one being pressed went with it. A guide is read by position, so the
 * lurch is what "scrolling through the guide cells is a little wonky" means -
 * and the scroll it starts is also what disposes a cell under the focus and
 * makes the header take it (field 2026-12-07, TCL Smart TV).
 *
 * A reveal moves the axis only when it must, by the smallest amount that puts
 * the cell inside the window: nothing when it is already visible, its start when
 * it is off the left, its end when it is off the right, and its start when the
 * cell is wider than the window - there is no way to show all of that one, and
 * the beginning is the part that names the programme.
 *
 * [maxScrollPx] is the axis' own limit: a reveal cannot go past it, and a clamp
 * that lands on the current offset is no move at all - the caller must not start
 * an animation for it.
 */
internal fun revealScrollTargetPx(
    cellStartPx: Int,
    cellEndPx: Int,
    scrollPx: Int,
    viewportPx: Int,
    maxScrollPx: Int
): Int? {
    if (viewportPx <= 0 || maxScrollPx <= 0) return null
    val wanted = when {
        cellEndPx - cellStartPx >= viewportPx -> cellStartPx
        cellStartPx < scrollPx -> cellStartPx
        cellEndPx > scrollPx + viewportPx -> cellEndPx - viewportPx
        else -> return null
    }
    val target = wanted.coerceIn(0, maxScrollPx)
    return target.takeIf { it != scrollPx }
}

/**
 * Width of one ruler mark: 30 minutes at [GRID_SCALE_DP_PER_MIN] - 180dp.
 *
 * The marks used to be an hour wide, one per hour. A mark at :30 is half an
 * hour, so every mark is now this wide and they tile the window exactly as
 * before: the same total content width, the same scroll geometry, no drift.
 */
internal const val GRID_RULER_MARK_MINUTES = GuideGrid.MINUTES_PER_HOUR / 2

/** One label in the sticky time header. */
internal data class GridHourMark(
    /** Minutes from the window's left edge where this label sits. */
    val offsetMinutes: Int,
    /** `6 PM`, `6:30 PM`… */
    val label: String,
    /** `Sat Nov 7` when this mark opens a new day, else null. */
    val dayLabel: String?,
    /**
     * A :30 mark (2026-11-26). The hours stay the primary marks, so the
     * drawing sites style these down - dimmer than [GridHourMark]'s ordinary
     * colour - without re-parsing [label].
     */
    val isHalfHour: Boolean = false,
)

/**
 * The hour mark's single line (header-clip F1a): `Sun Nov 8 · 3 PM` where the
 * day turns, `4 PM` everywhere else.
 *
 * The day used to sit ABOVE the hour in a two-line column, which needs ~28-31dp
 * of Inter at the header's type sizes; the compaction left the strip 24dp, so
 * the day-boundary mark's hour was clipped at the bottom edge - it was the only
 * mark carrying a date, which is why the hours beside it read clean. One line
 * fits the strip, and it is the shape the phone has always drawn, so the two
 * guides now say the same thing.
 */
internal fun hourMarkLine(mark: GridHourMark): String =
    mark.dayLabel?.let { day -> "$day · ${mark.label}" } ?: mark.label

/**
 * The hour labels across [window], with a day label where the day changes.
 *
 * [use24Hour] is the viewer's clock setting (settings -> Interface). The ruler
 * is a clock like any other: a 24-hour guide whose ruler still said `3 PM`
 * while every cell under it said `15:00` would be the loudest disagreement in
 * the app, because both are in the same field of view.
 */
internal fun hourMarks(window: GridWindow, use24Hour: Boolean): List<GridHourMark> {
    val marks = ArrayList<GridHourMark>((window.durationMs / GuideGrid.HOUR_MS).toInt() * 2 + 1)
    val halfHourMs = GuideGrid.HOUR_MS / 2
    val cal = Calendar.getInstance()
    cal.timeInMillis = window.startUtcMillis
    // A paged window can begin mid-hour. The ruler opens on the next :00 or
    // :30 - a mark is never drawn before the window's own left edge.
    val intoBoundary = (cal.get(Calendar.MINUTE) % 30) * 60_000L +
        cal.get(Calendar.SECOND) * 1_000L + cal.get(Calendar.MILLISECOND)
    if (intoBoundary != 0L) cal.timeInMillis += halfHourMs - intoBoundary
    var labelledDay: Int? = null
    while (cal.timeInMillis < window.endUtcMillis) {
        val millis = cal.timeInMillis
        val isHalfHour = cal.get(Calendar.MINUTE) >= 30
        val day = cal.get(Calendar.DAY_OF_YEAR) + cal.get(Calendar.YEAR) * 1_000
        // The date rides on an HOUR mark that opens a day and never on a :30,
        // which repeats nothing: `Sun Nov 8 · 3 PM`, then `3:30 PM`. When a
        // window opens at :30 there is no hour mark to date, so the next hour
        // takes it - the grid can be paged into tomorrow, and a bare "12 AM"
        // does not say which day.
        val opensDay = !isHalfHour && day != labelledDay
        marks += GridHourMark(
            offsetMinutes = window.offsetMinutesOf(millis),
            label = hourLabel(
                hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
                use24Hour = use24Hour,
                minuteOfHour = cal.get(Calendar.MINUTE),
            ),
            dayLabel = if (opensDay) DateFormats.time(millis, GRID_DAY_LABEL) else null,
            isHalfHour = isHalfHour,
        )
        if (opensDay) labelledDay = day
        cal.add(Calendar.MINUTE, GRID_RULER_MARK_MINUTES)
    }
    return marks
}

/**
 * Whether the half-hour column that [millis] starts in is an EVEN one.
 *
 * The cell fill alternates on this (2026-12-11, F2): an even half-hour (the
 * `:00` of every even hour) draws KBSurface and an odd one KBSurfaceRaised,
 * so two adjacent programs differ in fill even when the border is missed and a
 * program starting at `:00` never shares a shade with one starting at `:30`.
 *
 * Read from the local clock, not from the epoch: a half-hour column is a
 * column of the RULER, and the ruler steps local half-hours. The zone is a
 * parameter so the rule is a pure test, one fixed zone at a time.
 */
internal fun halfHourStripeEven(
    millis: Long,
    zone: java.util.TimeZone = java.util.TimeZone.getDefault()
): Boolean {
    val cal = Calendar.getInstance(zone)
    cal.timeInMillis = millis
    val halfHour = cal.get(Calendar.HOUR_OF_DAY) * 2 + if (cal.get(Calendar.MINUTE) >= 30) 1 else 0
    return halfHour % 2 == 0
}

/** One `:00`/`:30` boundary a cell spans, as an offset inside that cell. */
internal data class GridBoundaryTick(
    /** dp from the cell's left edge to the divider. */
    val offsetDp: Int,
    /** A whole hour is stronger than a half hour. */
    val isHour: Boolean
)

/**
 * The half-hour boundaries a cell CROSSES, as offsets inside it (F2).
 *
 * A program that runs over the half-hour - a football game, a film - is still
 * ONE focusable cell, but its span across the columns is visible: one divider
 * at each boundary strictly inside its clipped span. A cell that starts or ends
 * ON a boundary gets none there (the boundary is its own edge, already drawn by
 * the cell's border and the gap).
 *
 * Boundaries are the window's own tiling - [windowStartUtcMillis] plus a whole
 * number of half-hours - the same grid the ruler's marks step, so a divider
 * cannot land where no mark sits.
 */
internal fun halfHourBoundaryTicks(
    startUtcMillis: Long,
    endUtcMillis: Long,
    windowStartUtcMillis: Long,
    pxPerMin: Int = GRID_SCALE_DP_PER_MIN
): List<GridBoundaryTick> {
    if (endUtcMillis <= startUtcMillis) return emptyList()
    val halfHourMs = GuideGrid.HOUR_MS / 2
    val hourMs = GuideGrid.HOUR_MS
    // The first boundary strictly after the cell's start, in the window's grid.
    val firstAt = windowStartUtcMillis +
        ((startUtcMillis - windowStartUtcMillis) / halfHourMs + 1) * halfHourMs
    val out = mutableListOf<GridBoundaryTick>()
    var at = firstAt
    while (at < endUtcMillis) {
        val minutes = ((at - startUtcMillis) / 60_000L).toInt()
        out += GridBoundaryTick(
            offsetDp = minutes * pxPerMin,
            isHour = (at - windowStartUtcMillis) % hourMs == 0L
        )
        at += halfHourMs
    }
    return out
}

/**
 * The one line that proves which grid geometry a build carries (F5).
 *
 * A paste that reports the guide's behaviour without its scale cannot be
 * compared to a paste from a denser build: the same press reads differently at
 * 6dp and at 8dp. Printed once per process by the grids themselves.
 */
internal fun guideGeometryLine(): String =
    "grid scale=$GRID_SCALE_DP_PER_MIN " +
        "halfDp=${GRID_RULER_MARK_MINUTES * GRID_SCALE_DP_PER_MIN} " +
        "rowDp=$GRID_ROW_HEIGHT_DP"

/**
 * `12 AM`, `6 PM`, `3:30 PM` - or `00:00`, `18:00`, `15:30` on a 24-hour clock.
 *
 * The half-hours (2026-11-26) are the same clock, so the minutes ride through
 * the same flag: a 24-hour guide must never show `3:30 PM` under cells that
 * say `15:30`. A whole hour keeps the bare spelling the ruler always had.
 */
internal fun hourLabel(hourOfDay: Int, use24Hour: Boolean, minuteOfHour: Int = 0): String {
    val h = ((hourOfDay % 24) + 24) % 24
    val m = ((minuteOfHour % 60) + 60) % 60
    if (use24Hour) {
        return "${h.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}"
    }
    val h12 = if (h % 12 == 0) 12 else h % 12
    val minutes = if (m == 0) "" else ":${m.toString().padStart(2, '0')}"
    return "$h12$minutes ${if (h < 12) "AM" else "PM"}"
}

/** Where a vertical press lands: a row index, and the cell inside it. */
internal data class GridFocusTarget(val rowIndex: Int, val cell: GridCell)

/**
 * The cell an UP/DOWN press lands on (F3a), or null at the edge of the grid.
 *
 * Walks outward from [fromRow] one row at a time and answers with the first row
 * that has any CELL in the window. Inside that row the target is the program
 * whose interval contains [fromCell]'s start time; failing that - the arrows
 * were on a gap, or the row's schedule is staggered - it is the program with the
 * greatest overlap with the focused cell, ties broken toward the earlier start.
 *
 * A GAP-ONLY ROW IS A STOP, NOT A VOID (spec 2026-11-12, build 262). It used to
 * be skipped for having no program in the window, and that skip is what the
 * field report is: two channels at the top of the guide with no EPG data were
 * unreachable from below, and pressing UP from the first program row found
 * nothing above it and ejected focus to the header. The row is real - it is
 * drawn, it has a channel, and its gap cell is focusable horizontally - so the
 * vertical search stops there and lands on the gap cell under the cell being
 * left. The same pick rule decides it: the gap containing the focused cell's
 * start, else the one with the greatest overlap.
 *
 * The target is computed from the loaded program lists, never from the positions
 * of composed nodes: that is the difference between this and the geometric
 * default search that made Detail's focus wander, and it is why a row that has
 * not been scrolled to yet is still a valid target.
 */
internal fun verticalTarget(
    rows: List<List<GridCell>>,
    fromRow: Int,
    fromCell: GridCell,
    direction: Int,
): GridFocusTarget? = verticalTargetAt(rows.size, { rows[it] }, fromRow, fromCell, direction)

/**
 * [verticalTarget] over a lazily addressed row list.
 *
 * The grid's Up/Down press used to pass `rows.map { it.cells }`, allocating one
 * list of all 80 loaded rows merely to read the ONE row it lands on. This walks
 * only the rows between the origin and the target, and the caller supplies the
 * cells on demand.
 */
internal fun verticalTargetAt(
    rowCount: Int,
    cellsAt: (Int) -> List<GridCell>,
    fromRow: Int,
    fromCell: GridCell,
    direction: Int
): GridFocusTarget? {
    if (direction == 0) return null
    var row = fromRow + direction
    while (row in 0 until rowCount) {
        val cells = cellsAt(row)
        // An empty ROW cannot happen (rowCells fills the window with a gap), but
        // a skipped one is honest: there is nothing to land on.
        if (cells.isEmpty()) {
            row += direction
            continue
        }
        val programs = cells.filterNot { it.isGap }
        // A gap-only row is a valid stop (F1, 2026-11-12): pick its gap cell by
        // the same rule the programs use, so the landing point is under the cell
        // the viewer left.
        return GridFocusTarget(
            rowIndex = row,
            cell = verticalPick(if (programs.isEmpty()) cells else programs, fromCell),
        )
    }
    return null
}

private fun verticalPick(programs: List<GridCell>, fromCell: GridCell): GridCell {
    programs.firstOrNull {
        fromCell.startUtcMillis >= it.startUtcMillis && fromCell.startUtcMillis < it.endUtcMillis
    }?.let { return it }

    var best = programs.first()
    var bestOverlap = -1L
    programs.forEach { candidate ->
        val overlap = minOf(candidate.endUtcMillis, fromCell.endUtcMillis) -
            maxOf(candidate.startUtcMillis, fromCell.startUtcMillis)
        // `>` not `>=`: the list is in start order, so a tie keeps the earlier
        // start, which is what F3a asks for.
        if (overlap > bestOverlap) {
            bestOverlap = overlap
            best = candidate
        }
    }
    return best
}

/**
 * The cell a LEFT/RIGHT press lands on in the same row, or null at the row's
 * edge (F3b's defined edge no-op).
 *
 * Adjacency is by SLOT, not by program: a gap between two programs is a
 * legitimate stop, because the row's geometry puts it under the viewer's thumb.
 */
internal fun horizontalTarget(
    cells: List<GridCell>,
    fromCellId: String,
    direction: Int,
): GridCell? {
    if (direction == 0) return null
    val index = cells.indexOfFirst { it.id == fromCellId }
    if (index < 0) return null
    return cells.getOrNull(index + direction)
}

/**
 * The cell a paged press lands on: the programme covering [edgeUtcMillis], or
 * the first one that starts after it, or the last programme in the row (spec
 * 2026-12-08, F3).
 *
 * The edge is the new page's own left edge, so this is the continuation of the
 * press: a viewer who paged right sees the schedule they were reading shifted a
 * page over and lands on what sits under that edge in the row they were on. The
 * old landing was the row's FIRST programme in the window, which for a channel
 * with a gap at the edge is a different time entirely - the press then looked
 * like a jump rather than a page. The fallbacks keep the landing inside the grid
 * when the row has nothing at the edge: next programme, else the last one, else
 * null (a row with no programmes has nothing to land on, and the handoff falls
 * back to the channel column).
 */
internal fun cellAtEdge(cells: List<GridCell>, edgeUtcMillis: Long): GridCell? {
    val programs = cells.filter { !it.isGap }
    if (programs.isEmpty()) return null
    return programs.firstOrNull {
        edgeUtcMillis >= it.startUtcMillis && edgeUtcMillis < it.endUtcMillis
    } ?: programs.firstOrNull { it.startUtcMillis >= edgeUtcMillis }
        ?: programs.last()
}

/**
 * The cell a landing may take, when the one asked for is a hole (spec
 * 2026-12-09).
 *
 * The third field paste: RIGHT out of the channel column landed on a
 * `gap|tvg:dummy-...` cell, and the walk kept reporting `cell=null` while the
 * rows it crossed had programmes. A gap cell is the blank drawn to fill the
 * picture - the hole between two programmes, or a channel with no EPG - so a
 * landing in one reads as focus lost to nothing and the press as swallowed.
 *
 * So a landing never stops in a hole while the row has a programme to take
 * instead: the next programme at or after the hole's start, else the row's last
 * one. Forward is the answer because that is the direction the press was going -
 * a RIGHT into a hole that snapped back to the programme which just ended would
 * read as the press being undone. A row whose EVERY cell is a gap is the pinned
 * exception: that row is a deliberate stop (spec 2026-11-12,
 * GuideGapRowFocusContractTest), so its gap is the landing.
 */
internal fun landingCell(cells: List<GridCell>, requested: GridCell): GridCell {
    if (!requested.isGap) return requested
    val programs = cells.filterNot { it.isGap }
    if (programs.isEmpty()) return requested
    return programs.firstOrNull {
        requested.startUtcMillis >= it.startUtcMillis &&
            requested.startUtcMillis < it.endUtcMillis
    } ?: programs.firstOrNull { it.startUtcMillis >= requested.startUtcMillis }
        ?: programs.last()
}

/**
 * The group labels with a saved order applied (F2k-g / T7).
 *
 * All, Recent and Favorites are pinned: they lead in that order, and only when
 * they exist. The playlist groups follow in the saved order, and a group the
 * saved order has never heard of (a new playlist group, or one that was never
 * moved) goes after the ordered ones, in playlist order. A saved label that is
 * no longer a group is dropped rather than accumulated.
 */
internal fun applyGroupOrder(
    labels: List<String>,
    savedOrder: List<String>,
): List<String> {
    if (labels.isEmpty()) return emptyList()
    if (savedOrder.isEmpty()) return labels

    val pinnedNames = listOf(GRID_GROUP_ALL, GRID_GROUP_RECENT, GRID_GROUP_FAVORITES)
    val pinned = pinnedNames.filter { it in labels }
    val playlistLabels = labels.filterNot { IptvGroupIdentity.isPinned(it) }
    val byIdentity = playlistLabels.associateBy { IptvGroupIdentity.identity(it) }

    val ordered = ArrayList<String>(playlistLabels.size)
    val seen = HashSet<String>(playlistLabels.size)
    savedOrder.forEach { saved ->
        val id = IptvGroupIdentity.identity(saved)
        val label = byIdentity[id]
        if (label != null && seen.add(id)) ordered += label
    }
    ordered += playlistLabels.filterNot { IptvGroupIdentity.identity(it) in seen }
    return pinned + ordered
}

/** The saved order with anything that is no longer a playlist group removed. */
internal fun pruneGroupOrder(savedOrder: List<String>, labels: List<String>): List<String> {
    val live = labels.filterNot { IptvGroupIdentity.isPinned(it) }
        .associateBy { IptvGroupIdentity.identity(it) }
    val seen = HashSet<String>(savedOrder.size)
    return savedOrder.mapNotNull { saved ->
        val id = IptvGroupIdentity.identity(saved)
        live[id]?.takeIf { seen.add(id) }
    }
}

/**
 * The saved order as it is stored: a JSON array of group labels.
 *
 * Hand-written rather than `JSONArray` because this value is read in unit tests
 * and on a device, and the android.json stub throws in the first. Only what a
 * group title can actually contain is escaped: quotes, backslashes and the
 * whitespace escapes.
 */
internal fun encodeGroupOrder(labels: List<String>): String {
    val body = labels.joinToString(",") { label ->
        val escaped = buildString(label.length + 2) {
            append('"')
            label.forEach { ch ->
                when (ch) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(ch)
                }
            }
            append('"')
        }
        escaped
    }
    return "[$body]"
}

/** [encodeGroupOrder]'s reader: blank or malformed input is no saved order. */
internal fun decodeGroupOrder(raw: String?): List<String> {
    val text = raw?.trim().orEmpty()
    if (text.length < 2 || !text.startsWith("[") || !text.endsWith("]")) return emptyList()

    val out = ArrayList<String>()
    val current = StringBuilder()
    var inString = false
    var escaped = false
    var index = 1
    val last = text.length - 1
    while (index < last) {
        val ch = text[index]
        if (escaped) {
            current.append(
                when (ch) {
                    'n' -> '\n'
                    'r' -> '\r'
                    't' -> '\t'
                    else -> ch
                }
            )
            escaped = false
        } else {
            when {
                ch == '\\' -> escaped = true
                ch == '"' -> {
                    if (inString) {
                        out += current.toString()
                        current.setLength(0)
                    } else {
                        current.setLength(0)
                    }
                    inString = !inString
                }
                inString -> current.append(ch)
            }
        }
        index++
    }
    return out
}

/**
 * The detail block's one-line meta: the channel, when the program is on, and the
 * guide's category when it carries one (F14a).
 *
 * A future program says `Starts in 25 min` - the block draws no progress bar for
 * it, because a bar would be an empty rail that never moves - a live one says
 * `On now · 12 min left`, and an ended one says `Ended`. There is no score and
 * no rating: the guide carries neither, and a placeholder says more than the
 * data does.
 */
internal fun gridDetailMeta(
    channelName: String,
    cell: GridCell,
    nowUtcMillis: Long,
    use24Hour: Boolean,
): String {
    val whenLabel = if (!cell.isGap && nowUtcMillis < cell.startUtcMillis) {
        val range = formatTimeRange(cell.startUtcMillis, cell.endUtcMillis, use24Hour)
        val starts = formatStartsInLabel(cell.startUtcMillis - nowUtcMillis)
        if (starts == "starting") "$range · Starting now" else "$range · Starts $starts"
    } else {
        gridCellHeadline(cell, nowUtcMillis, use24Hour)
    }
    return listOfNotNull(
        channelName.takeIf { it.isNotBlank() },
        whenLabel,
        cell.category?.trim()?.takeIf { it.isNotBlank() },
    ).joinToString(" · ")
}

/**
 * Whether every cell in a row is a gap - the row has no programme at all in the
 * window, so the whole row is one span the guide cannot fill.
 */
internal fun isGapOnlyRow(cells: List<GridCell>): Boolean = cells.none { !it.isGap }

/**
 * The text a grid cell draws as its title.
 *
 * A channel with no programmes in the window is a single gap cell: a blank box on
 * the TV and "No program data" on the phone. TiviMate names the channel in that
 * cell instead, and the field report behind this (2026-11-26, Prime's "24/7
 * Laughs") is the same fact read from the other side: that channel is a
 * `<channel>` with zero `<programme>` entries in the epg6.xml.gz both apps read,
 * so the cell is genuinely empty, not mismatched - and an empty box looks like a
 * rendering failure. Naming the channel reads as a line-up the guide has no data
 * for, which is what it is.
 *
 * Only a gap-ONLY row gets the name: repeating the channel in every hole between
 * two programmes would be noise, so a hole in a populated row keeps the
 * surface's own text ([gapText] - blank on the TV, "No program data" on the
 * phone). The cell is still a gap to everything else: focusable, OK does nothing,
 * no live fill, no score or reminder line.
 */
internal fun gridCellTitle(
    cell: GridCell,
    channelName: String,
    gapOnlyRow: Boolean,
    gapText: String,
): String = when {
    !cell.isGap -> cell.title.orEmpty()
    gapOnlyRow -> channelName.trim().ifBlank { gapText }
    else -> gapText
}

/**
 * The label the grid's own cells fall back to for [cell] - the time range and
 * whether that press can do anything at all (`Ended` is the one that cannot,
 * where the channel has no catch-up).
 */
internal fun gridCellHeadline(
    cell: GridCell,
    nowUtcMillis: Long,
    use24Hour: Boolean
): String = when {
    cell.isGap -> "No program data"
    nowUtcMillis < cell.startUtcMillis ->
        formatTimeRange(cell.startUtcMillis, cell.endUtcMillis, use24Hour)
    nowUtcMillis >= cell.endUtcMillis ->
        "Ended · ${formatTimeRange(cell.startUtcMillis, cell.endUtcMillis, use24Hour)}"
    else -> "On now · ${formatRemainingLabel(cell.endUtcMillis - nowUtcMillis) ?: "ending"}"
}

/**
 * What a grid row says about its guide data (F3a-c).
 *
 * Three states, not two, because "no answer yet" and "answered, and there is
 * nothing" are different facts and only the second one may be reported as a
 * result. The per-game channels are the case that forces it: the guide has no
 * match for them, their read finishes empty, and nothing will ever change - so
 * a row that only knows "no programs on screen" calls them loading forever.
 */
internal enum class GuideRowGuideState {
    /** Nothing has answered yet for this channel: the read is out or still to come. */
    LOADING,

    /** The read finished and this channel has no guide data at all. */
    NO_GUIDE_DATA,

    /** An answer is in: the channel is matched, or its read found programs. */
    ANSWERED,
}

/**
 * Which of [GuideRowGuideState] a row is in (F3a, F3c).
 *
 * A matched channel is always answered - its guide rows exist, so the grid has
 * said everything it can about it, and an empty window on it is a feed gap, not
 * a missing guide (F3d). A row that already holds programs is answered too: the
 * next window is a slide, and flipping it back to "Loading guide…" over the data
 * it is still drawing would be a lie (F1c, F2b).
 *
 * What is left is a row with nothing to show. Its entry decides: absent means
 * nothing has answered, so it is still loading; while it is in [loadingIds] an
 * empty entry is stale for the window being read and it is loading too - never a
 * result the read is about to replace (F3c). Only an empty entry with no read out
 * is a finished answer.
 */
internal fun guideRowGuideState(
    channelId: String,
    resolvedGuideIds: Set<String>,
    programsByChannel: Map<String, List<GridProgram>>,
    loadingIds: Set<String>,
): GuideRowGuideState {
    if (channelId in resolvedGuideIds) return GuideRowGuideState.ANSWERED
    val programs = programsByChannel[channelId]
    return when {
        programs == null -> GuideRowGuideState.LOADING
        programs.isNotEmpty() -> GuideRowGuideState.ANSWERED
        channelId in loadingIds -> GuideRowGuideState.LOADING
        else -> GuideRowGuideState.NO_GUIDE_DATA
    }
}

/**
 * One live or finished game as the grid draws it on a cell (F3b, F3m-c).
 *
 * [channelIds] is the answer of the HUB's game-to-channel resolution, not a
 * second match: the grid only asks which of its cells show the game, never
 * which channel carries it. [line] is [com.kennyb1201.kbstream.data.sports]
 * gameScoreLine's own sentence - `TB 3 - 2 MIN · 2nd 14:32` while live,
 * `Final 3 - 2` after - so the hub's card and the grid's cell cannot disagree
 * about what a game's score reads like.
 */
internal data class GuideScore(
    val channelIds: Set<String>,
    /** The game's scheduled kickoff, epoch millis. */
    val startUtcMillis: Long,
    val line: String,
    /** True while the game is being played, false once it is final. */
    val live: Boolean,
)

/** What a single cell's second line says about a game, when it has one. */
internal data class GridCellScore(
    val line: String,
    val live: Boolean,
)

/**
 * The score a cell draws, or null when its program is not carrying a game
 * (F3b, F3m-c).
 *
 * The ONE lookup both surfaces use - the TV cell and the phone cell render what
 * this returns, so there is no second score pipeline and no second match.
 *
 * "Its program carries the game" is asked of the cell, not of the clock alone:
 * a cell is CLIPPED to the window (a program that started before the window
 * opens has the window's start), so a kickoff is not always inside it even
 * though the program is the game's own broadcast slot. The two cases are
 * therefore:
 *
 *  - **live**: the cell is the one on air right now on that channel. That is
 *    the program carrying the game at this moment, whether it began ten minutes
 *    or two hours ago.
 *  - **final**: the cell whose span contains the kickoff - the program the game
 *    was scheduled in. It keeps reading `Final 3 - 2` until its own end, which
 *    is what F3b asks for, and the next program does not inherit it.
 *
 * A gap cell never shows a score: nothing is airing there.
 */
internal fun scoreFor(
    channelId: String,
    cell: GridCell,
    nowUtcMillis: Long,
    scores: List<GuideScore>,
): GridCellScore? {
    if (cell.isGap) return null
    val score = scores.firstOrNull { game ->
        channelId in game.channelIds && scoreOverlapsCell(game, cell, nowUtcMillis)
    } ?: return null
    return GridCellScore(line = score.line, live = score.live)
}

/** Whether [score]'s game is the one [cell] is airing (see [scoreFor]). */
internal fun scoreOverlapsCell(
    score: GuideScore,
    cell: GridCell,
    nowUtcMillis: Long,
): Boolean = if (score.live) {
    nowUtcMillis >= cell.startUtcMillis && nowUtcMillis < cell.endUtcMillis
} else {
    cell.startUtcMillis <= score.startUtcMillis && score.startUtcMillis < cell.endUtcMillis
}

/**
 * How far past a window's right edge the auto-follow still counts as "just
 * crossed" (F2a).
 *
 * The grid's clock ticks every 30 seconds, so the tick that sees the crossing is
 * at most one tick late. Two minutes leaves room for a device that slept a beat
 * without letting a viewer who has been away for an hour be yanked forward: that
 * is a window that no longer contains now, not one the clock just left.
 */
internal const val GRID_AUTO_FOLLOW_SLACK_MS = 120_000L

/**
 * The window auto-follow moves to, or null when it must not move (F2a, T3).
 *
 * The rule, in one place so it can be checked without a grid on screen:
 *
 *  - only a window the clock has JUST left follows. A viewer paged forward is
 *    never yanked back to now, and one who has been away for an hour is not
 *    dragged forward - [nowUtcMillis] may sit past the edge by at most
 *    [GRID_AUTO_FOLLOW_SLACK_MS];
 *  - the move is one page, keeping the window's own span, through
 *    [GridWindow.paged] - so the floor (never before the current hour) and the
 *    guide's schedule end still apply, and a window pinned at the end answers
 *    itself;
 *  - a schedule that has ended before the next page answers null, i.e. no move.
 */
internal fun autoFollowWindow(
    window: GridWindow,
    nowUtcMillis: Long,
    windowHours: Int,
    scheduleEndMs: Long?,
): GridWindow? {
    if (nowUtcMillis < window.endUtcMillis) return null
    if (nowUtcMillis - window.endUtcMillis > GRID_AUTO_FOLLOW_SLACK_MS) return null
    val next = window.paged(
        direction = 1,
        floorStartUtcMillis = GridWindow.opening(nowUtcMillis, windowHours).startUtcMillis,
        maxEndUtcMillis = scheduleEndMs,
    )
    return next.takeIf { it != window }
}

/**
 * The window the guide re-anchors to when the clock rolls into a new hour, or
 * null when it must stay put (2026-11-26).
 *
 * The grid opens on the hour once and a six-hour window is wide enough that the
 * F2a edge follow does not fire for hours: a guide opened at 1 AM still read
 * 1-7 AM at 2 AM, with the ruler, the left edge and every cell's place on the
 * axis anchored to an hour that had ended. The now-line and the live highlight
 * were never the stale part - [rememberNowMillis] ticks them - the AXIS was.
 *
 * The rule:
 *
 *  - only the hour that just ended rolls. A window opening two or more hours
 *    back is a viewer who has been away, not one who watched the rollover, so
 *    it is left where it is (the F2a follow is what handles a window the clock
 *    has left entirely);
 *  - a viewer who paged the axis keeps it - the same "never yank a paged
 *    viewer" rule [autoFollowWindow] enforces at the right edge, applied to the
 *    rollover. [viewerPaged] is the caller's flag, set on a manual page and
 *    cleared by a re-anchor or a fresh open;
 *  - the move is a fresh [GridWindow.opening] at the same span, so the ruler
 *    and the hour marks recompute from the new hour. It is a slide, not a
 *    reload: [keepForWindow] holds every programme that overlaps the new
 *    window, and only the newly exposed span is read.
 */
internal fun hourRolloverWindow(
    window: GridWindow,
    nowUtcMillis: Long,
    windowHours: Int,
    viewerPaged: Boolean,
): GridWindow? {
    if (viewerPaged) return null
    val opening = GridWindow.opening(nowUtcMillis, windowHours)
    // Already on the new hour: nothing to do.
    if (opening.startUtcMillis == window.startUtcMillis) return null
    // Exactly one hour behind is a rollover; anything further back is a viewer
    // who has been away, and is not dragged forward.
    if (window.startUtcMillis != opening.startUtcMillis - GuideGrid.HOUR_MS) return null
    return opening
}

/** Fraction of the cell already aired, 0..1 - the live cell's fill (F2h). */
internal fun liveFillFraction(cell: GridCell, nowUtcMillis: Long): Float {
    if (cell.isGap || cell.durationMs <= 0L) return 0f
    if (nowUtcMillis <= cell.startUtcMillis) return 0f
    if (nowUtcMillis >= cell.endUtcMillis) return 1f
    return ((nowUtcMillis - cell.startUtcMillis).toDouble() / cell.durationMs.toDouble())
        .toFloat()
        .coerceIn(0f, 1f)
}

/**
 * Whether the guide's corner preview may play right now (2026-11-26).
 *
 * The preview is the guide's foreground audio and nothing else. Three things
 * have to hold, and each is a case that was reported as sound where it should
 * have been silent:
 *
 *  - the app is in the FOREGROUND - TV Home and an input switch stop the
 *    activity without disposing the guide, and the audio used to play over the
 *    launcher;
 *  - no fullscreen player is ACTIVE - the player is an overlay above the host,
 *    so the guide (and this preview) stay composed under it and the two used to
 *    play together;
 *  - the preview has not FAILED (F13h) - its error path stops the player, and a
 *    later start or a cleared player must not restart a dead feed.
 *
 * Pure so the truth table is checked on the JVM; the composable owns the player.
 */
internal fun previewCanPlay(
    inForeground: Boolean,
    playerActive: Boolean,
    failed: Boolean,
): Boolean = inForeground && !playerActive && !failed

/**
 * Where Down out of the guide's header lands (spec 2026-12-08).
 *
 * The TCL paste of 2026-12-08 (build 0.9.718) had `header->grid ... landed=sidebar`
 * for a viewer who had walked cells, gone UP into the header and come back DOWN:
 * the press landed in the groups sidebar instead of on the cell it left. The
 * rule the grid ran was "a sidebar that is showing gets the sidebar, asked
 * directly" - and the sidebar is showing again by the time the header holds
 * focus, so it always won, whether or not the viewer had ever been in it.
 *
 * The home is what focus LEFT, not what happens to be visible: the sidebar only
 * when the viewer was in the sidebar, otherwise the cell it was on, and the
 * channel column when there is no cell to return to (a row of gaps, or a home
 * that was never a cell). A sidebar that is hidden stays hidden - a group list
 * the viewer closed must not reopen itself under the Down press.
 *
 * Pure, and separate from the effect that acts on it, so the table is pinned
 * without a focus system: the field report is a table error, not a plumbing one.
 */
internal fun headerReturnHome(
    fromSidebar: Boolean,
    sidebarVisible: Boolean,
    hasFocusedCell: Boolean
): String = when {
    fromSidebar && sidebarVisible -> "sidebar"
    hasFocusedCell -> "cell"
    else -> "channel"
}

/**
 * Whether a cell in the window read should still be held for the new window.
 *
 * The sliding window keeps what it already has (F1c): a program whose span
 * overlaps [window] is kept even though it was read for the previous window, and
 * only the newly exposed span is fetched. Keeping this a pure predicate is what
 * makes "no flash back to loading" checkable.
 */
internal fun keepForWindow(program: GridProgram, window: GridWindow): Boolean =
    program.endUtcMillis > window.startUtcMillis && program.startUtcMillis < window.endUtcMillis

/**
 * The grid's programs after a window read answered [loaded] for [requestedIds].
 *
 * Every requested channel gets an entry, even when the read held nothing for it
 * (F2a): an explicit empty list means "this window was read and it is empty for
 * this channel", so absence can mean exactly one thing - never read. Without
 * that, a channel whose read finishes empty is indistinguishable from one that
 * was never asked for, and a row that can never be answered waits forever.
 *
 * The entries are merged like any other ([mergeWindowPrograms]), so a channel
 * read for one window keeps what it already has when the next window is read.
 */
internal fun mergeWindowAnswer(
    existing: Map<String, List<GridProgram>>,
    requestedIds: Set<String>,
    loaded: Map<String, List<EpgProgramRow>>,
): Map<String, List<GridProgram>> {
    val ids = requestedIds + loaded.keys
    if (ids.isEmpty()) return existing
    val merged = HashMap<String, List<GridProgram>>(existing)
    ids.forEach { channelId ->
        merged[channelId] = mergeWindowPrograms(
            existing = merged[channelId].orEmpty(),
            incoming = gridProgramsOf(channelId, loaded[channelId].orEmpty()),
        )
    }
    return merged
}

/** Deduplicates rows read for overlapping windows: same channel, same start. */
internal fun mergeWindowPrograms(
    existing: List<GridProgram>,
    incoming: List<GridProgram>,
): List<GridProgram> {
    if (incoming.isEmpty()) return existing
    val seen = HashSet<Long>(existing.size + incoming.size)
    val out = ArrayList<GridProgram>(existing.size + incoming.size)
    (existing + incoming).sortedBy { it.startUtcMillis }.forEach { program ->
        if (seen.add(program.startUtcMillis)) out += program
    }
    return out
}

/** Group labels the sidebar/dialog may reorder: the playlist's own, never pinned. */
internal fun reorderableGroupLabels(labels: List<String>): List<String> =
    labels.filterNot { IptvGroupIdentity.isPinned(it) }

/** One row of the TV/phone group manager. */
internal data class GroupManagerRow(
    val label: String,
    val reorderable: Boolean,
    /** Batch C6: channels painted in this group (0 when the group has none). */
    val channelCount: Int = 0
)

/**
 * Batch D3: manager rows narrowed by a case-insensitive search over the
 * display label and the identity spelling. Painted order is the returned order.
 */
internal fun filterGroupManagerRows(
    rows: List<GroupManagerRow>,
    query: String,
    displayLabel: (String) -> String = { it }
): List<GroupManagerRow> {
    val wanted = query.trim().lowercase(Locale.US)
    if (wanted.isEmpty()) return rows
    return rows.filter { row ->
        displayLabel(row.label).lowercase(Locale.US).contains(wanted) ||
            row.label.lowercase(Locale.US).contains(wanted) ||
            IptvGroupIdentity.identity(row.label).contains(wanted)
    }
}

/** Batch D3: generic manager-row filter (channels use name, group and number). */
internal fun <T> filterManagerItems(
    items: List<T>,
    query: String,
    vararg fields: (T) -> String?
): List<T> {
    val wanted = query.trim().lowercase(Locale.US)
    if (wanted.isEmpty()) return items
    return items.filter { item ->
        fields.any { field ->
            field(item).orEmpty().lowercase(Locale.US).contains(wanted)
        }
    }
}

/**
 * Trimmed, whitespace-collapsed, non-blank playlist group titles in encounter
 * order. Case-folded variants are one group; the first-seen spelling is the
 * display label.
 */
internal fun playlistGroupLabels(labels: List<String>): List<String> =
    IptvGroupIdentity.firstSeen(labels.filter { IptvGroupIdentity.hasLabel(it) })
        .values
        .toList()

/**
 * Batch D4: the full manager/sidebar group universe including the Ungrouped
 * chip when any channel carries a blank group title.
 */
internal fun playlistGroupLabelsWithUngrouped(labels: List<String?>): List<String> {
    val out = LinkedHashSet<String>()
    val seen = HashSet<String>()
    labels.forEach { raw ->
        val display = IptvGroupIdentity.display(raw)
            .ifEmpty { GRID_GROUP_UNGROUPED }
        val id = IptvGroupIdentity.identity(raw)
        if (seen.add(id)) out += display
    }
    return out.toList()
}

/**
 * A5: the full playlist group order used by reorder, hidden groups included.
 *
 * Before this, moving a group used only the visible `groups` list, so a hidden
 * group was absent from the "whole order" rewrite and its place was lost (or
 * the move of a visible neighbour silently rewrote the order without it).
 * Pinned collision labels (a playlist group literally named All/Recent/
 * Favorites) are not reorderable; they are listed by [buildGroupManagerRows].
 */
internal fun orderedPlaylistGroupLabels(
    labels: List<String>,
    savedOrder: List<String>
): List<String> {
    val reorderable = playlistGroupLabels(labels)
        .filterNot { IptvGroupIdentity.isPinned(it) }
    val ordered = applyGroupOrder(reorderable, savedOrder)
        .filter { candidate -> reorderable.any { IptvGroupIdentity.identity(it) == IptvGroupIdentity.identity(candidate) } }
    return ordered
}

/**
 * A5: rows the group manager lists - full playlist groups (hidden included)
 * in guide order, plus pinned-label collisions with a non-reorderable row so
 * a hidden collision label can always be unhidden without Show All.
 */
internal fun buildGroupManagerRows(
    labels: List<String>,
    hiddenGroups: Set<String>,
    savedOrder: List<String>,
    groupCounts: Map<String, Int> = emptyMap()
): List<GroupManagerRow> {
    val all = playlistGroupLabels(labels + hiddenGroups.toList())
    val reorderable = applyGroupOrder(
        all.filterNot { IptvGroupIdentity.isPinned(it) },
        savedOrder
    )
    val collisions = all.filter { IptvGroupIdentity.isPinned(it) }
    val countByIdentity = HashMap<String, Int>()
    groupCounts.forEach { (key, count) ->
        countByIdentity[IptvGroupIdentity.identity(key)] = count
    }
    return reorderable.map {
        GroupManagerRow(
            it,
            reorderable = true,
            channelCount = countByIdentity[IptvGroupIdentity.identity(it)] ?: groupCounts[it] ?: 0
        )
    } + collisions.map {
        GroupManagerRow(
            it,
            reorderable = false,
            channelCount = countByIdentity[IptvGroupIdentity.identity(it)] ?: groupCounts[it] ?: 0
        )
    }
}

/** A5: a pinned label may only be hidden when a playlist group actually has it. */
internal fun isHideableGroupLabel(label: String, playlistGroups: List<String>): Boolean =
    !IptvGroupIdentity.isPinned(label) ||
        playlistGroups.any { IptvGroupIdentity.identity(it) == IptvGroupIdentity.identity(label) }

/**
 * [labels] with the group at [index] moved one slot in [direction].
 *
 * Returns the list unchanged at either end - the dialog's ▲ on the first row and
 * ▼ on the last are defined no-ops, not a wrap (a wrap would silently send a
 * group from the top of the list to the bottom on a stray press).
 */
internal fun moveGroupOrder(labels: List<String>, index: Int, direction: Int): List<String> {
    if (direction == 0) return labels
    if (index !in labels.indices) return labels
    val target = index + direction
    if (target !in labels.indices) return labels
    val out = labels.toMutableList()
    val moved = out.removeAt(index)
    out.add(target, moved)
    return out
}

/**
 * The slice of a row's cells that the compose pass draws (round four F6b).
 *
 * A row used to compose its WHOLE six-hour span - 2880dp of cells, every one of
 * them - because the span scrolls as one `horizontalScroll` and a non-lazy `Row`
 * has no other way to lay it out. Dig four's count is against exactly that: the
 * cells off screen are composed, remembered and re-composed on every clock tick
 * for nothing.
 *
 * [from]/[to] are the cell indices to draw and [leadDp] is the width of the cells
 * skipped before them, drawn as a spacer. The scrolled content keeps its full
 * [gridContentWidthDp] width, so the scroll range, the hour marks and the
 * now-line do not move: only what is COMPOSED changes.
 */
internal data class GuideRowSlice(
    val from: Int,
    val to: Int,
    val leadDp: Int,
) {
    val isEmpty: Boolean get() = to < from
}

/**
 * Which of [cellWidths] a row at [scrollDp] has to draw.
 *
 * The window is the viewport plus [bufferScreens] viewports each side, which is
 * the same slack the app's lists pre-compose with; every index in [anchors] is kept
 * composed together with its immediate neighbours,
 * because focus is what walks this axis and a cell that is not composed has no
 * focus node to land on - the one failure that would make a windowed row feel
 * broken rather than faster.
 *
 * Pure on purpose: the arithmetic is the part worth testing, and it needs no
 * Compose, no context and no clock.
 */
internal fun guideRowSlice(
    cellWidths: List<Int>,
    scrollDp: Int,
    viewportDp: Int,
    anchors: List<Int> = emptyList(),
    bufferScreens: Int = 1,
): GuideRowSlice {
    if (cellWidths.isEmpty()) return GuideRowSlice(from = 0, to = -1, leadDp = 0)
    val viewport = viewportDp.coerceAtLeast(1)
    val buffer = bufferScreens.coerceAtLeast(0)
    val lowDp = scrollDp - buffer * viewport
    val highDp = scrollDp + (buffer + 1) * viewport

    // Cumulative start of each cell, so a binary search can answer both edges.
    val starts = IntArray(cellWidths.size)
    var run = 0
    cellWidths.forEachIndexed { index, width ->
        starts[index] = run
        run += width
    }

    // The first cell still visible at the low edge: the last one that starts at
    // or before it, stepped forward when that cell has already ended there.
    var from = starts.indexOfLast { it <= lowDp }.coerceAtLeast(0)
    if (starts[from] + cellWidths[from] <= lowDp) {
        from = (from + 1).coerceAtMost(cellWidths.lastIndex)
    }
    // The last cell that starts before the high edge.
    val firstPastHigh = starts.indexOfFirst { it >= highDp }
    var to = if (firstPastHigh < 0) cellWidths.lastIndex else firstPastHigh - 1
    to = to.coerceIn(from, cellWidths.lastIndex)

    // Every anchor is a cell focus is ON or is being handed TO, and both have to
    // be composed: a cell with no composition has no focus node, and a window
    // that pushed the handoff's target out would be the D-pad trap this rule
    // exists to avoid.
    anchors.forEach { focus ->
        if (focus !in cellWidths.indices) return@forEach
        if (focus - 1 < from) from = (focus - 1).coerceAtLeast(0)
        if (focus + 1 > to) to = (focus + 1).coerceAtMost(cellWidths.lastIndex)
    }

    return GuideRowSlice(from = from, to = to, leadDp = starts[from])
}
