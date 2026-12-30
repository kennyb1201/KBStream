package com.kennyb1201.kbstream.ui.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.data.notifications.AirReminderRules
import com.kennyb1201.kbstream.data.notifications.AirReminderStore
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.spoiler.SpoilerFree
import com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier
import android.content.Context
import com.kennyb1201.kbstream.ui.components.KBBadgePill
import com.kennyb1201.kbstream.ui.components.KBCard
import com.kennyb1201.kbstream.ui.components.KBFeedbackState
import com.kennyb1201.kbstream.ui.components.KBStatusMessage
import com.kennyb1201.kbstream.ui.components.WatchedCheckBadge
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.PosterContextMenu
import com.kennyb1201.kbstream.ui.components.PosterMenuActionId
import com.kennyb1201.kbstream.ui.components.KBCustomAction
import com.kennyb1201.kbstream.ui.components.kbCustomActions
import com.kennyb1201.kbstream.ui.components.rememberKBFeedback
import com.kennyb1201.kbstream.ui.components.rememberLongPressModifier
import com.kennyb1201.kbstream.ui.browse.BrowseReturnFocus
import com.kennyb1201.kbstream.ui.browse.BrowseReturnTarget
import com.kennyb1201.kbstream.ui.browse.landFocusOn
import com.kennyb1201.kbstream.ui.home.airDateLabel
import com.kennyb1201.kbstream.ui.home.airDateLabelText
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBFocusBorder
import com.kennyb1201.kbstream.ui.theme.KBFocusRowInset
import com.kennyb1201.kbstream.ui.components.posterEdgeShape
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBShapePanel
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.work.NewEpisodeWorker
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import java.time.LocalDate
import java.time.YearMonth

/**
 * The Library calendar pane: one month at a time, of the whole year, of every
 * tracked show.
 *
 * One composition serves both form factors. The grid, the header controls and
 * the day list are drawn once; what a television adds is focus (a day is
 * selected by focus, the grid's left/right edges page the month, Down enters the
 * list and Up comes back to the selected cell) and what a phone adds is a tap
 * on the same plate.
 *
 * Two things this pane had to learn about the TV `Surface` the field reported on
 * 2026-10-24:
 *
 *  - it is a FOCUS surface. Its activation is a D-pad OK, and a finger cannot
 *    press it at all - the same trap the phone's update popup hit. So every
 *    pressable here is branched: a television draws the `Surface` (focus,
 *    ring, glow), a phone draws the same plate with a plain foundation
 *    `clickable`. Without that branch the whole calendar was dead to touch.
 *  - its focused fill is NOT this app's. Passing only the resting pair leaves
 *    tv-material3's near-white focused container in place, with the bright
 *    resting label on top of it - "focus is bright white and hard to read
 *    what you're focused on". Every pressable below therefore names its
 *    focused and pressed containers as well, exactly as `KBCard` and the
 *    Add-ons list card do.
 *
 * The day list is a COLUMN OF ITS OWN on a television, beside the grid. It used
 * to sit under the grid in the same column, where the six grid rows left it
 * roughly one row of height - so a day with three episodes looked like a day
 * with one, and the other two were unreachable because the list was cropped
 * before it began. Beside the grid it has the pane's whole height, which is
 * what a list of a day's episodes needs.
 *
 * The pane never asks for the D-pad unless it was handed it ([takeInitialFocus]
 * is true, which is only the Home rail's shortcut): arriving from the CALENDAR
 * chip keeps focus on the chip, exactly as every other Library pane does.
 */
@Composable
internal fun LibraryCalendarPane(
    onOpenDetails: (navigationId: String) -> Unit,
    modifier: Modifier = Modifier,
    takeInitialFocus: Boolean = false,
    // Sort Down hands focus to the pane's landing day; the signal only advances
    // on that explicit press (the Home shortcut still uses takeInitialFocus).
    focusRequestSignal: Int = 0,
    // The pane's top controls hand Up back to the Library's sort landing chip.
    onUpToSort: (() -> Unit)? = null,
    sort: LibrarySort = LibrarySort.ADDED,
    focusObservation: LibraryFocusObservation? = null,
    sortRequester: FocusRequester? = null,
    landingGeneration: () -> Int = { 0 },
    returnTarget: BrowseReturnTarget? = null,
    onReturnHandled: ((Boolean) -> Unit)? = null,
    viewModel: LibraryCalendarViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.open() }
    LibraryCalendarPaneContent(
        state = state,
        onOpenDetails = onOpenDetails,
        takeInitialFocus = takeInitialFocus,
        focusRequestSignal = focusRequestSignal,
        onUpToSort = onUpToSort,
        sort = sort,
        focusObservation = focusObservation,
        sortRequester = sortRequester,
        landingGeneration = landingGeneration,
        returnTarget = returnTarget,
        onReturnHandled = onReturnHandled,
        onSelect = viewModel::select,
        onPageMonth = viewModel::pageMonth,
        onGoToToday = viewModel::goToToday,
        onRetryShows = viewModel::retryShowSet,
        onRetryMonth = viewModel::retryMonth,
        modifier = modifier
    )
}

/**
 * The calendar pane's state-driven body: everything except the ViewModel
 * wiring, so the D-pad walk test can compose the real pane with seeded state.
 */
@Composable
internal fun LibraryCalendarPaneContent(
    state: LibraryCalendarUiState,
    onOpenDetails: (navigationId: String) -> Unit,
    onSelect: (LocalDate) -> Unit,
    onPageMonth: (Int) -> Unit,
    onGoToToday: () -> Unit,
    onRetryShows: () -> Unit,
    onRetryMonth: () -> Unit = onRetryShows,
    modifier: Modifier = Modifier,
    takeInitialFocus: Boolean = false,
    focusRequestSignal: Int = 0,
    onUpToSort: (() -> Unit)? = null,
    sort: LibrarySort = LibrarySort.ADDED,
    focusObservation: LibraryFocusObservation? = null,
    sortRequester: FocusRequester? = null,
    landingGeneration: () -> Int = { 0 },
    returnTarget: BrowseReturnTarget? = null,
    onReturnHandled: ((Boolean) -> Unit)? = null
) {
    val touch = !FormFactor.isTv

    /*
     * One requester per day of the visible month, built in a remember rather
     * than lazily by the grid's cell loop: FocusRequester() is
     * @RememberInComposition, so constructing one while composing a cell is a
     * composition-time allocation lint refuses (and the map only ever holds the
     * month on screen, so keying it on the month is the whole lifetime it
     * needs).
     */
    val dayRequesters = remember(state.month) {
        calendarCells(state.month)
            .filterNotNull()
            .associateWith { FocusRequester() }
    }

    /*
     * The day list's first row. Down on the grid's bottom row hands the D-pad
     * here; it is the list's own requester rather than a requester on the list
     * container, because a Column is not a focus target - asking one for focus
     * answered false and the list could not be entered at all.
     */
    val firstEpisodeRequester = remember { FocusRequester() }
    val headerRequester = remember { FocusRequester() }

    // The day the D-pad should be on, once the month it belongs to has landed.
    var landDay by remember { mutableStateOf(LocalDate.now()) }
    var landRequest by remember { mutableStateOf(if (takeInitialFocus) 1 else 0) }

    /*
     * A press on a day is a request to SEE that day, and on a television "see"
     * means the D-pad has to get there: selecting the day only retitles the side
     * list, which the viewer could not otherwise reach (Down enters it from the
     * grid's BOTTOM row, so every earlier row's episodes were readable but not
     * pressable). The request is retried rather than asked once, because the
     * list re-composes for the new day in the same breath as the press - the
     * same rule the month landing follows.
     */
    var listLandRequest by remember { mutableStateOf(0) }

    val focusManager = LocalFocusManager.current
    val observation = focusObservation ?: remember { LibraryFocusObservation() }
    val latestState = rememberUpdatedState(state)
    val latestRequesters = rememberUpdatedState(dayRequesters)

    var handledFocusSignal by remember { mutableStateOf(focusRequestSignal) }
    LaunchedEffect(focusRequestSignal) {
        // Only a press AFTER composition hands focus in; re-entering the
        // Library on CALENDAR must not replay an old sort Down over the entry
        // landing on the filter chip.
        if (focusRequestSignal == handledFocusSignal) return@LaunchedEffect
        handledFocusSignal = focusRequestSignal
        // Batch C4: painted order puts the month header (prev / month / next /
        // today) between the strip and the grid, so Sort Down lands on the
        // header control rather than jumping over it to a day cell.
        landFocusOn(headerRequester)
    }

    // Batch C3: returning from Detail restores the selected day so the row
    // effect below can put the list back on the episode that was opened.
    LaunchedEffect(returnTarget, state.month, state.resolved) {
        val target = returnTarget ?: return@LaunchedEffect
        if (target.screenKey != LIBRARY_BROWSE_SCREEN_KEY) return@LaunchedEffect
        val day = target.calendarDay
            ?.let { raw -> runCatching { LocalDate.parse(raw) }.getOrNull() }
            ?: return@LaunchedEffect
        if (state.month == YearMonth.from(day) && state.selected != day) {
            onSelect(day)
        }
    }

    LaunchedEffect(listLandRequest) {
        if (listLandRequest == 0) return@LaunchedEffect
        landFocusOn(firstEpisodeRequester)
    }

    /*
     * One landing effect for both cases it has to serve: the initial focus the
     * Home shortcut asks for, and the cell a month page must hand the D-pad to.
     */
    LaunchedEffect(landRequest, state.loading, state.month) {
        if (landRequest == 0 || state.loading) return@LaunchedEffect
        val current = latestState.value
        val token = landingGeneration()
        val context = LibraryFocusPressContext(
            event = "calendar-month",
            filter = LibraryFilter.CALENDAR,
            sort = sort,
            items = current.days.values.sumOf { it.size },
            cancelled = { landingGeneration() != token }
        )
        landLibraryCalendarDay(
            context = context,
            currentState = { latestState.value },
            currentRequesters = { latestRequesters.value },
            observation = observation,
            sortRequester = null,
            focusManager = focusManager,
            loadingWait = false,
            preferredDay = { landDay },
            recordTrace = false
        )
    }

    fun page(delta: Int) {
        // The landing day belongs to the month being LEFT, so the incoming one
        // decides its own (today, or its first episode day).
        landDay = state.today
        landRequest++
        onPageMonth(delta)
    }

    val today = state.today

    CalendarPaneLayout(
        state = state,
        today = today,
        touch = touch,
        dayRequesters = dayRequesters,
        firstEpisodeRequester = firstEpisodeRequester,
        onSelect = onSelect,
        onPrevMonth = { page(-1) },
        onNextMonth = { page(1) },
        onToday = {
            landDay = state.today
            landRequest++
            onGoToToday()
        },
        onEnterDayList = { listLandRequest++ },
        onOpenDetails = onOpenDetails,
        onRetryShows = onRetryShows,
        onRetryMonth = onRetryMonth,
        onUpToSort = onUpToSort,
        focusObservation = focusObservation,
        headerRequester = headerRequester,
        returnTarget = returnTarget,
        onReturnHandled = onReturnHandled,
        modifier = modifier
    )
}

/**
 * The pane's two arrangements.
 *
 * A television has the width for the grid and the day list side by side, and
 * that is the only arrangement in which a day's episodes are all reachable. A
 * phone does not, so it keeps them stacked and gives the list the remaining
 * height (`weight`) rather than letting the grid take its size first.
 */
@Composable
private fun CalendarPaneLayout(
    state: LibraryCalendarUiState,
    today: LocalDate,
    touch: Boolean,
    dayRequesters: Map<LocalDate, FocusRequester>,
    firstEpisodeRequester: FocusRequester,
    onSelect: (LocalDate) -> Unit,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onToday: () -> Unit,
    /** Take the D-pad into the selected day's list. */
    onEnterDayList: () -> Unit,
    onOpenDetails: (String) -> Unit,
    /** The shows could not be loaded: ask again without leaving the tab. */
    onRetryShows: () -> Unit,
    /** Batch B5: retry a partial month's failed shows. */
    onRetryMonth: () -> Unit,
    onUpToSort: (() -> Unit)?,
    focusObservation: LibraryFocusObservation?,
    headerRequester: FocusRequester,
    returnTarget: BrowseReturnTarget?,
    onReturnHandled: ((Boolean) -> Unit)?,
    modifier: Modifier
) {
    val configuration = LocalConfiguration.current
    val phoneLandscape = touch && configuration.screenWidthDp > configuration.screenHeightDp
    val backToGrid = {
        if (!touch) {
            runCatching { dayRequesters[state.selected]?.requestFocus() ?: false }
        }
    }

    // The episode whose air-reminder menu is open, if any (see
    // [CalendarEpisodeMenu]). Held HERE, above both arrangements, because the
    // menu is a full-screen overlay and both branches below are laid out inside
    // this one Box - a menu composed inside the Column would be clipped to the
    // list's box instead of covering the pane.
    var reminderEpisode by remember { mutableStateOf<CalendarEpisode?>(null) }

    val onEpisodeMenu: (CalendarEpisode) -> Unit = { reminderEpisode = it }

    Box(modifier = modifier.fillMaxSize()) {
        if (touch && !phoneLandscape) {
            Column(modifier = Modifier.fillMaxSize()) {
                CalendarMonthSection(
                    state = state,
                    today = today,
                    touch = touch,
                    dayRequesters = dayRequesters,
                    onSelect = onSelect,
                    onOpenDay = onEnterDayList,
                    onPrevMonth = onPrevMonth,
                    onNextMonth = onNextMonth,
                    onToday = onToday,
                    onEnterDayList = onEnterDayList,
                    onUpToSort = onUpToSort,
                    focusObservation = focusObservation,
                    headerRequester = headerRequester,
                    fillAvailableHeight = false,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(10.dp))

                CalendarDayList(
                    state = state,
                    touch = touch,
                    firstEpisodeRequester = firstEpisodeRequester,
                    onUpToGrid = backToGrid,
                    onOpenDetails = onOpenDetails,
                    onEpisodeMenu = onEpisodeMenu,
                    onRetryShows = onRetryShows,
                    onRetryMonth = onRetryMonth,
                    returnTarget = returnTarget,
                    onReturnHandled = onReturnHandled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            }
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(if (touch) 12.dp else 22.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                CalendarMonthSection(
                    state = state,
                    today = today,
                    touch = touch,
                    dayRequesters = dayRequesters,
                    onSelect = onSelect,
                    onOpenDay = onEnterDayList,
                    onPrevMonth = onPrevMonth,
                    onNextMonth = onNextMonth,
                    onToday = onToday,
                    onEnterDayList = onEnterDayList,
                    onUpToSort = onUpToSort,
                    focusObservation = focusObservation,
                    headerRequester = headerRequester,
                    fillAvailableHeight = true,
                    modifier = Modifier
                        .weight(1.1f)
                        .fillMaxHeight()
                )

                CalendarDayList(
                    state = state,
                    touch = touch,
                    firstEpisodeRequester = firstEpisodeRequester,
                    onUpToGrid = backToGrid,
                    onOpenDetails = onOpenDetails,
                    onEpisodeMenu = onEpisodeMenu,
                    onRetryShows = onRetryShows,
                    onRetryMonth = onRetryMonth,
                    returnTarget = returnTarget,
                    onReturnHandled = onReturnHandled,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        }

        // Over the whole pane, which is what the scrim needs (see
        // PosterContextMenu).
        reminderEpisode?.let { episode ->
            CalendarEpisodeMenu(
                episode = episode,
                onDismiss = { reminderEpisode = null }
            )
        }
    }
}

/** The header, the weekday initials and the month grid, as one column. */
@Composable
private fun CalendarMonthSection(
    state: LibraryCalendarUiState,
    today: LocalDate,
    touch: Boolean,
    dayRequesters: Map<LocalDate, FocusRequester>,
    onSelect: (LocalDate) -> Unit,
    /** A day was activated: select it AND move the D-pad into its list. */
    onOpenDay: () -> Unit,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onToday: () -> Unit,
    /** Down on the grid's bottom row: enter the day list. */
    onEnterDayList: () -> Unit,
    onUpToSort: (() -> Unit)? = null,
    focusObservation: LibraryFocusObservation? = null,
    headerRequester: FocusRequester? = null,
    fillAvailableHeight: Boolean = false,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    Column(modifier = modifier) {
        CalendarHeader(
            month = state.month,
            touch = touch,
            headerRequester = headerRequester,
            onPrev = onPrevMonth,
            onNext = onNextMonth,
            onToday = onToday,
            onUpToSort = onUpToSort,
            onDownToGrid = {
                if (!touch) {
                    runCatching { dayRequesters[state.selected]?.requestFocus() ?: false }
                }
            }
        )

        CalendarWeekdayRow()

        if (fillAvailableHeight) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
                val rows = remember(state.month) { calendarCells(state.month).chunked(7).size.coerceAtLeast(1) }
                val fit = ((maxHeight - 16.dp - (rows * 4).dp) / rows)
                    .coerceIn(CALENDAR_CELL_MIN_HEIGHT, CALENDAR_CELL_HEIGHT)
                // Batch C2: in phone landscape a 48dp touch target can be taller
                // than six rows allow; keep the target and let the grid scroll
                // rather than shrink the tap area.
                val touchScroll = touch && fit < 48.dp
                val compact = fit < 44.dp || density.fontScale > 1.15f
                CalendarGrid(
                    month = state.month,
                    days = state.days,
                    selected = state.selected,
                    today = today,
                    touch = touch,
                    dayRequesters = dayRequesters,
                    cellHeight = if (touchScroll) CALENDAR_CELL_HEIGHT else fit,
                    compact = compact,
                    scrollable = touchScroll,
                    onSelect = onSelect,
                    onOpenDay = onOpenDay,
                    onPrevMonth = onPrevMonth,
                    onNextMonth = onNextMonth,
                    onEnterDayList = onEnterDayList,
                    focusObservation = focusObservation,
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
            CalendarGrid(
                month = state.month,
                days = state.days,
                selected = state.selected,
                today = today,
                touch = touch,
                dayRequesters = dayRequesters,
                cellHeight = CALENDAR_CELL_HEIGHT,
                compact = density.fontScale > 1.15f,
                onSelect = onSelect,
                onOpenDay = onOpenDay,
                onPrevMonth = onPrevMonth,
                onNextMonth = onNextMonth,
                onEnterDayList = onEnterDayList,
                focusObservation = focusObservation
            )
        }
    }
}

/** The month header: prev, the month, next, and the way back to today. */
@Composable
private fun CalendarHeader(
    month: YearMonth,
    touch: Boolean,
    headerRequester: FocusRequester? = null,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
    onUpToSort: (() -> Unit)? = null,
    onDownToGrid: (() -> Unit)? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) {
                    false
                } else if (event.key == Key.DirectionUp && onUpToSort != null) {
                    onUpToSort?.invoke()
                    true
                } else if (event.key == Key.DirectionDown && onDownToGrid != null) {
                    onDownToGrid?.invoke()
                    true
                } else {
                    false
                }
            }
    ) {
        CalendarChip(
            label = "‹",
            touch = touch,
            description = stringResource(R.string.library_previous_month),
            requester = headerRequester,
            onClick = onPrev
        )
        Text(
            text = calendarMonthLabel(month),
            color = KBTextHi,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier
                .width(180.dp)
                .semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                }
        )
        CalendarChip(
            label = "›",
            touch = touch,
            description = stringResource(R.string.library_next_month),
            onClick = onNext
        )
        Spacer(modifier = Modifier.weight(1f))
        CalendarChip(label = stringResource(R.string.library_today), touch = touch, onClick = onToday)
    }
}

/** The seven weekday initials above the grid. */
@Composable
private fun CalendarWeekdayRow() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp)
            // Batch E1: weekday initials are decorative column markers, never
            // seven single-letter TalkBack stops.
            .clearAndSetSemantics { }
    ) {
        calendarWeekdayLabels().forEach { label ->
            Text(
                text = label,
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/**
 * One header control: a chip that both a D-pad and a finger can press.
 *
 * [description] names the action for accessibility - "‹" is not a sentence on
 * its own - and is never drawn.
 *
 * Passing only the resting colours left tv-material3's near-white focused fill
 * under the focused label, so the pair is named here as well - and a phone,
 * which cannot press a focus surface at all, gets the foundation clickable on
 * the same plate (see the pane's KDoc).
 */
@Composable
private fun CalendarChip(
    label: String,
    touch: Boolean,
    description: String? = null,
    requester: FocusRequester? = null,
    onClick: () -> Unit,
    selected: Boolean = false
) {
    var focused by remember { mutableStateOf(false) }
    val accessibility = if (description == null) {
        Modifier
    } else {
        Modifier.semantics { contentDescription = description }
    }
    if (touch) {
        Box(
            modifier = Modifier
                .clip(KBShapeCard)
                .background(KBSurface)
                .clickable(onClick = onClick)
                .semantics { this.selected = selected }
                .then(accessibility)
        ) {
            CalendarChipLabel(label = label, color = KBTextLo, focused = false)
        }
        return
    }

    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape = KBShapeCard),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (focused) KBSurfaceRaised else KBSurface,
            contentColor = if (focused) KBTextHi else KBTextLo,
            focusedContainerColor = KBSurfaceRaised,
            focusedContentColor = KBTextHi,
            pressedContainerColor = KBSurfaceRaised,
            pressedContentColor = KBTextHi
        ),
        modifier = Modifier
            .testTag("library-calendar-chip")
            .then(
                if (requester == null) Modifier else Modifier.focusRequester(requester)
            )
            .semantics { this.selected = selected }
            .onFocusChanged { focused = it.isFocused }
            .then(accessibility)
    ) {
        CalendarChipLabel(
            label = label,
            color = if (focused) KBTextHi else KBTextLo,
            focused = focused
        )
    }
}

/** A chip's label, at the weight focus calls for. */
@Composable
private fun CalendarChipLabel(label: String, color: Color, focused: Boolean) {
    Text(
        text = label,
        color = color,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
    )
}

/**
 * The month grid: seven columns, one cell per day, empty cells padded so the
 * 1st sits under its own weekday.
 *
 * Not a lazy grid on purpose. A month is at most six rows of seven, every cell
 * has to exist for focus search to walk it, and the D-pad's month edges are a
 * property of the CELL (is this column 0 or 6?) rather than of a scrolling
 * viewport.
 */
@Composable
private fun CalendarGrid(
    month: YearMonth,
    days: Map<LocalDate, List<CalendarEpisode>>,
    selected: LocalDate,
    today: LocalDate,
    touch: Boolean,
    dayRequesters: Map<LocalDate, FocusRequester>,
    cellHeight: Dp = CALENDAR_CELL_HEIGHT,
    compact: Boolean = false,
    scrollable: Boolean = false,
    onSelect: (LocalDate) -> Unit,
    onOpenDay: () -> Unit,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onEnterDayList: () -> Unit,
    focusObservation: LibraryFocusObservation? = null,
    modifier: Modifier = Modifier
) {
    val rows = remember(month) { calendarCells(month).chunked(7) }
    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (scrollable) Modifier.verticalScroll(scrollState) else Modifier)
            .shadow(12.dp, KBShapePanel, clip = false)
            .background(
                KBSurfaceRaised.copy(alpha = 0.82f),
                KBShapePanel
            )
            .border(
                1.dp,
                KBTextLo.copy(alpha = 0.18f),
                KBShapePanel
            )
            .padding(8.dp)
    ) {
        rows.forEachIndexed { rowIndex, week ->
            Row(modifier = Modifier.fillMaxWidth()) {
                week.forEachIndexed { column, day ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(2.dp)
                    ) {
                        if (day == null) {
                            Box(modifier = Modifier.fillMaxWidth().height(cellHeight))
                        } else {
                            CalendarDayCell(
                                day = day,
                                episodeCount = days[day].orEmpty().size,
                                selected = day == selected,
                                isToday = day == today,
                                touch = touch,
                                cellHeight = cellHeight,
                                compact = compact,
                                isFirstColumn = column == 0,
                                isLastColumn = column == 6,
                                isLastRow = rowIndex == rows.lastIndex,
                                // A press on a day is a request to see that
                                // day, and Down leaves the grid only when there
                                // is a list to land in. (Down is consumed on
                                // the last row either way - see the cell's key
                                // handler.)
                                hasEpisodesBelow = days[day].orEmpty().isNotEmpty(),
                                requester = if (touch) null else dayRequesters[day],
                                onSelect = onSelect,
                                onOpenDay = onOpenDay,
                                onPrevMonth = onPrevMonth,
                                onNextMonth = onNextMonth,
                                onEnterDayList = onEnterDayList,
                                focusObservation = focusObservation
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * One day: its number, a marker when episodes land on it, a ring on today.
 *
 * Selection follows FOCUS on a television (the Home hero's rule), which is what
 * makes the day list under the grid follow the D-pad without a press; a phone
 * selects on tap. The grid's left/right edges page the month rather than
 * walking off into nothing, and Down on the bottom row enters the day list.
 *
 * The cell's height is a fixed [CALENDAR_CELL_HEIGHT] and its two lines are
 * sized to fit inside it. It used to be 42dp, which is less than one label's
 * line box plus the smallest label's - so the episode COUNT under the day
 * number was drawn about half outside the cell, clipped by the Surface. The
 * count is how a viewer knows a day has more than one episode, so it has to be
 * legible, not decorative.
 *
 * Focus and touch are two different plates, for the two reasons in the pane's
 * KDoc: a television names its focused fill (tv-material3's own is near-white
 * on bright text) and keeps the accent ring that says where focus is; a phone
 * gets a foundation clickable on the same plate, because it cannot press a
 * focus surface at all.
 */
@Composable
private fun CalendarDayCell(
    day: LocalDate,
    episodeCount: Int,
    selected: Boolean,
    isToday: Boolean,
    touch: Boolean,
    cellHeight: Dp = CALENDAR_CELL_HEIGHT,
    compact: Boolean = false,
    isFirstColumn: Boolean,
    isLastColumn: Boolean,
    isLastRow: Boolean,
    hasEpisodesBelow: Boolean,
    requester: FocusRequester?,
    onSelect: (LocalDate) -> Unit,
    onOpenDay: () -> Unit,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onEnterDayList: () -> Unit,
    focusObservation: LibraryFocusObservation? = null
) {
    var focused by remember { mutableStateOf(false) }

    val selectedFill = KBAccent.copy(alpha = 0.18f)
    val labelColor = if (selected || isToday) KBAccentText else KBTextHi

    val plate = if (selected) selectedFill else KBSurface
    val selectedWord = stringResource(R.string.calendar_day_selected)
    val todayWord = stringResource(R.string.air_date_today)
    val countWord = pluralStringResource(
        R.plurals.library_episode_count,
        episodeCount,
        episodeCount
    )
    val dayDescription = listOfNotNull(
        calendarDaySpokenDate(day),
        selectedWord.takeIf { selected },
        todayWord.takeIf { isToday },
        countWord
    ).joinToString(", ")
    val daySemantics = Modifier.semantics(mergeDescendants = true) {
        contentDescription = dayDescription
        this.selected = selected
    }

    if (touch) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .height(cellHeight)
                .clip(KBShapeCard)
                .background(plate)
                .border(
                    width = 1.dp,
                    color = if (isToday) KBAccent else Color.Transparent,
                    shape = KBShapeCard
                )
                .then(daySemantics)
                .clickable { onSelect(day) }
        ) {
            CalendarDayCellContent(
                day = day,
                episodeCount = episodeCount,
                selected = selected,
                labelColor = labelColor,
                compact = compact
            )
        }
        return
    }

    Surface(
        onClick = {
            onSelect(day)
            // On a television the press is a request to see the day: take the
            // D-pad into its list so the episodes can be opened, not just read
            // in the pane beside the grid. A day with nothing on it keeps the
            // press as a plain selection.
            if (hasEpisodesBelow) onOpenDay()
        },
        shape = ClickableSurfaceDefaults.shape(shape = KBShapeCard),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = when {
                selected -> selectedFill
                focused -> KBSurfaceRaised
                else -> KBSurface
            },
            contentColor = labelColor,
            // NAMED, not left to tv-material3: its focused fill is a near-white
            // that this palette never uses, and the label keeps its bright
            // resting colour on it - the "bright white, hard to read" report.
            focusedContainerColor = if (selected) selectedFill else KBSurfaceRaised,
            focusedContentColor = labelColor,
            pressedContainerColor = if (selected) selectedFill else KBSurfaceRaised,
            pressedContentColor = labelColor
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                border = BorderStroke(
                    1.dp,
                    if (isToday) KBAccent else Color.Transparent
                ),
                shape = KBShapeCard
            ),
            focusedBorder = Border(
                border = BorderStroke(1.dp, KBAccent),
                shape = KBShapeCard
            )
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(cellHeight)
            .then(
                if (requester == null) Modifier else Modifier.focusRequester(requester)
            )
            .testTag("library-calendar-day-$day")
            .then(daySemantics)
            .onFocusChanged { focusState ->
                focused = focusState.isFocused
                focusObservation?.onCalendarDayFocus(day, focusState.isFocused)
                if (focusState.isFocused) onSelect(day)
            }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) {
                    false
                } else if (event.nativeKeyEvent.repeatCount > 0) {
                    // A KEY HELD DOWN IS ONE PAGE, NOT ONE PER REPEAT. Both the
                    // paging arms and the Down-into-the-list arm ask the page to
                    // do real work (a month page cancels the build in flight and
                    // fans out over every tracked show again), and a remote's
                    // auto-repeat arrives as a stream of KeyDowns with a rising
                    // repeatCount - so holding Right on a month's last column
                    // used to page months as fast as the remote could repeat,
                    // starting a full TMDB/TVmaze fan-out per repeat. On the
                    // field report ("scrolled through the calendar quickly and
                    // it kicked me out to launcher, nothing in Sentry") that is
                    // the app asking the box for far more than it can hold at
                    // once. The first press still does the thing; the repeats of
                    // that same press do nothing at all.
                    false
                } else {
                    when {
                        // Batch C4: month paging is the header's named controls.
                        // Left on the first column is consumed (no escape to a
                        // neighbouring rail) and Right on the last column enters
                        // the day list instead of paging the month.
                        event.key == Key.DirectionLeft && isFirstColumn -> true

                        event.key == Key.DirectionRight && isLastColumn -> {
                            onEnterDayList()
                            true
                        }

                        // Down on the grid's last row is consumed EVEN when
                        // the day has nothing airing. Letting it fall through
                        // handed the press to Compose's geometric focus
                        // search, which has nothing below a bottom-row cell to
                        // find - the D-pad then jumped backwards (the chip
                        // strip is the last target above this pane), which
                        // reads as focus escaping the calendar. A day with
                        // episodes has a list to enter; an empty one keeps the
                        // press as the plain selection an OK on it already
                        // makes.
                        event.key == Key.DirectionDown && isLastRow -> {
                            if (hasEpisodesBelow) onEnterDayList()
                            true
                        }

                        else -> false
                    }
                }
            }
    ) {
        CalendarDayCellContent(
            day = day,
            episodeCount = episodeCount,
            selected = selected,
            labelColor = labelColor,
            compact = compact
        )
    }
}

/** A day cell's two lines: the number, and how many episodes land on it. */
@Composable
private fun CalendarDayCellContent(
    day: LocalDate,
    episodeCount: Int,
    selected: Boolean,
    labelColor: Color,
    compact: Boolean = false
) {
    if (compact) {
        // Batch C1: six-week months at large font scale compact each cell to one
        // line so the day number and count never clip. The full two-line layout
        // stays for every cell with room.
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = day.dayOfMonth.toString(),
                color = labelColor,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
            if (episodeCount > 0) {
                Text(
                    text = stringResource(R.string.library_calendar_episode_count, episodeCount),
                    color = KBAccentText,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1
                )
            }
        }
        return
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
    ) {
        Text(
            text = day.dayOfMonth.toString(),
            color = labelColor,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
        if (episodeCount > 0) {
            Text(
                text = episodeCount.toString(),
                color = KBAccentText,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1
            )
        }
    }
}

/**
 * The selected day's episodes, in their own column.
 *
 * The three empty states are deliberately different sentences: no tracked shows
 * at all (naming the sources that would fill it), a month with nothing in it,
 * and a day with nothing in it. A day with many episodes scrolls HERE and only
 * here - the grid never moves.
 *
 * The FIRST row is the list's entry point: Down on the grid's bottom row asks
 * for it, and Up on it hands the D-pad back to the selected day. Before this
 * the requester sat on the (non-focusable) container Column, so the press
 * answered false and a day's episodes could not be reached with a remote at
 * all - the only way to an episode was to open the show from somewhere else.
 */
@Composable
private fun CalendarDayList(
    state: LibraryCalendarUiState,
    touch: Boolean,
    firstEpisodeRequester: FocusRequester,
    onUpToGrid: () -> Unit,
    onOpenDetails: (String) -> Unit,
    /** A row was asked for its menu: phone long-press, TV Select held. */
    onEpisodeMenu: (CalendarEpisode) -> Unit,
    /** The shows could not be loaded: ask again without leaving the tab. */
    onRetryShows: () -> Unit,
    onRetryMonth: () -> Unit,
    returnTarget: BrowseReturnTarget? = null,
    onReturnHandled: ((Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    // Nothing to draw because every leg that was asked failed: this is a load
    // failure, not an empty profile, and telling a connected viewer to "connect
    // a tracker" was the wrong sentence for it (spec 2026-11-30, audit L5).
    // The retry re-reads the show set in place - the same path leaving and
    // re-entering the tab takes - so recovery no longer needs a tab change, and
    // the card is the app's own focus-grabbing error state (D-pad reaches it).
    val retryRequester = remember { FocusRequester() }
    var wasRetrying by remember { mutableStateOf(false) }
    LaunchedEffect(state.retrying) {
        if (state.retrying) {
            wasRetrying = true
        } else if (wasRetrying) {
            wasRetrying = false
            if (state.partial || state.showSetPartial || state.showSetFailed) {
                landFocusOn(retryRequester)
            }
        }
    }
    val partial = state.partial || state.showSetPartial

    if (!state.hasShows && !state.loading && state.showSetFailed) {
        KBStatusMessage(
            message = stringResource(R.string.library_couldnt_load_your_shows_check_your_connection),
            loading = state.retrying,
            onRetry = if (state.retrying) null else onRetryShows,
            retryFocusRequester = retryRequester,
            modifier = modifier
        )
        return
    }

    if (!state.hasShows && !state.loading) {
        CalendarNotice(
            text = stringResource(R.string.library_nothing_to_schedule_yet_watch_something_or),
            modifier = modifier
        )
        return
    }

    if (state.loading || (state.monthIsEmpty && !state.resolved)) {
        CalendarNotice(
            text = stringResource(R.string.calendar_loading_month),
            modifier = modifier
        )
        return
    }

    if (state.monthIsEmpty) {
        if (partial) {
            CalendarPartialNotice(
                text = stringResource(R.string.detail_couldnt_load_episodes),
                busy = state.retrying,
                requester = retryRequester,
                onRetry = onRetryMonth,
                modifier = modifier
            )
        } else {
            CalendarNotice(
                text = stringResource(R.string.calendar_nothing_scheduled),
                modifier = modifier
            )
        }
        return
    }

    val episodes = state.episodesOn(state.selected)

    Column(modifier = modifier) {
        if (partial) {
            CalendarPartialNotice(
                text = stringResource(R.string.detail_couldnt_load_episodes),
                busy = state.retrying,
                requester = retryRequester,
                onRetry = onRetryMonth,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = calendarDayLabel(state.selected),
                color = KBTextLo,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                modifier = Modifier
                    .weight(1f)
                    .semantics {
                        heading()
                        liveRegion = LiveRegionMode.Polite
                    }
            )
            if (episodes.isNotEmpty()) {
                // How many there are, in words, on the shared badge pill.
                KBBadgePill(
                    text = pluralStringResource(
                        R.plurals.library_episode_count,
                        episodes.size,
                        episodes.size
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (episodes.isEmpty()) {
            Text(
                text = stringResource(R.string.library_nothing_airing),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
            return@Column
        }

        val rowKeys = remember(episodes) { calendarRowKeys(episodes) }
        val rowRequesters = remember(rowKeys) {
            rowKeys.associateWith { FocusRequester() }
        }
        LaunchedEffect(returnTarget, episodes, state.selected, state.month, state.resolved) {
            val target = returnTarget ?: return@LaunchedEffect
            if (target.screenKey != LIBRARY_BROWSE_SCREEN_KEY) return@LaunchedEffect
            val rawDay = target.calendarDay ?: return@LaunchedEffect
            val day = runCatching { LocalDate.parse(rawDay) }.getOrNull()
                ?: return@LaunchedEffect
            val targetMonth = target.calendarMonth
                ?.let { runCatching { YearMonth.parse(it) }.getOrNull() }
                ?: YearMonth.from(day)
            if (state.month != targetMonth || !state.resolved) return@LaunchedEffect
            if (state.selected != day) return@LaunchedEffect
            if (episodes.isEmpty()) {
                onReturnHandled?.invoke(false)
                return@LaunchedEffect
            }
            val keyIndex = target.calendarEpisodeKey
                ?.let { wanted -> rowKeys.indexOf(wanted) }
                ?: -1
            val index = keyIndex
                .takeIf { it >= 0 }
                ?: target.calendarRowIndex.coerceIn(0, episodes.lastIndex)
            runCatching { listState.scrollToItem(index) }
            val requester = if (index == 0) {
                firstEpisodeRequester
            } else {
                rowRequesters[rowKeys[index]]
            }
            val landed = if (touch) true else landFocusOn(requester)
            onReturnHandled?.invoke(landed)
        }

        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            // The vertical inset is the room a focused row needs INSIDE the
            // list's own clips-to-bounds viewport (see KBFocusRowInset). With
            // only bottom padding, the FIRST row's ring was drawn at the very
            // top edge of the scroll and sliced off flat - the reported "first
            // row is clipped up top" once a day was focused.
            contentPadding = PaddingValues(
                top = KBFocusRowInset,
                bottom = KBFocusRowInset
            ),
            modifier = Modifier.fillMaxSize()
        ) {
            itemsIndexed(
                items = episodes,
                // Unique per ROW, not per watched key: a day can hold two
                // entries with the same show/season/episode, and reusing that
                // key crashed the list (ANDROID-11, see [calendarRowKeys]).
                key = { index, _ -> rowKeys[index] }
            ) { index, episode ->
                val reminderContext = LocalContext.current
                val reminderFeedback = rememberKBFeedback()
                val reminderShowId = AirReminderRules.showIdFor(
                    imdbId = episode.openId.takeIf { it.startsWith("tt", ignoreCase = true) },
                    tmdbId = episode.showId.removePrefix("tmdb:").toIntOrNull()
                )
                var reminderArmed by remember(reminderShowId) {
                    mutableStateOf(
                        reminderShowId != null &&
                            AirReminderStore(reminderContext).isFlagged(reminderShowId)
                    )
                }
                val episodeActions = calendarReminderActions(
                    context = reminderContext,
                    reminderShowId = reminderShowId,
                    reminderArmed = reminderArmed
                ) {
                    reminderShowId?.let { showId ->
                        toggleCalendarReminder(
                            context = reminderContext,
                            feedback = reminderFeedback,
                            episode = episode,
                            showId = showId
                        ) { reminderArmed = it }
                    }
                }
                val rowKey = rowKeys[index]
                CalendarEpisodeRow(
                    episode = episode,
                    watched = state.isWatched(episode),
                    touch = touch,
                    onClick = {
                        // Batch C3: record the exact episode row/list place before
                        // opening Detail, under the same return contract every
                        // poster grid uses.
                        BrowseReturnFocus.record(
                            BrowseReturnTarget(
                                screenKey = LIBRARY_BROWSE_SCREEN_KEY,
                                itemId = rowKey,
                                position = index,
                                railKey = state.selected.toString(),
                                calendarDay = state.selected.toString(),
                                calendarMonth = state.month.toString(),
                                calendarEpisodeKey = rowKey,
                                calendarRowIndex = index,
                                calendarRowOffset = listState.firstVisibleItemScrollOffset
                            )
                        )
                        onOpenDetails(episode.openId)
                    },
                    onLongPress = { if (!episode.isDigitalRelease) onEpisodeMenu(episode) },
                    semanticsActions = episodeActions,
                    // Every row has its own requester so a Detail return can land
                    // on the exact row; index 0 keeps the entry requester.
                    requester = if (index == 0) firstEpisodeRequester else rowRequesters[rowKey],
                    onUpPressed = if (index == 0 && !touch) onUpToGrid else null,
                    onLeftPressed = if (!touch) onUpToGrid else null,
                    reminderArmed = reminderArmed
                )
            }
        }
    }
}

/** A plain line of copy where a list would be. */
@Composable
private fun CalendarNotice(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = KBTextLo,
        style = MaterialTheme.typography.bodyMedium,
        modifier = modifier.padding(top = 8.dp)
    )
}

/** Batch B5: compact partial-failure notice with a busy-aware retry control. */
@Composable
private fun CalendarPartialNotice(
    text: String,
    busy: Boolean,
    requester: FocusRequester,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
    ) {
        Text(
            text = text,
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f)
        )
        KBCard(
            onClick = { if (!busy) onRetry() },
            shape = KBShapeCard,
            modifier = Modifier.focusRequester(requester)
        ) {
            Text(
                text = stringResource(
                    if (busy) R.string.library_loading else R.string.action_retry
                ),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1
            )
        }
    }
}

/**
 * One episode on the selected day.
 *
 * Show name, S/E with the episode's title, the air-date label (the same
 * formatter the Upcoming rail uses, so "Today" means the same thing on both),
 * a PREMIERE/FINALE badge where the season payload says so, and a watched mark
 * for a past episode from the merged watched union. The press opens the SHOW's
 * detail page, which is what a rail card does - an episode is not a route.
 *
 * Focus is painted by the plate and the ring, never by a brighter label, and the
 * focused fill is named: left to tv-material3 it was an almost solid white under
 * the row's bright copy, which is the "hard to read what you're focused on"
 * report. A phone presses the row through a foundation clickable - the TV
 * `Surface` is a focus surface, and a finger cannot press it.
 *
 * A HOLD on the row offers the air reminder ([CalendarEpisodeMenu]), on the same
 * gesture its poster menu uses: on a phone `combinedClickable`'s long-press, on a
 * television Select held down ([rememberLongPressModifier], the shared helper for
 * surfaces that cannot use KBCard). The tap is untouched - it still opens
 * Detail; the reminder is an additional action, not a replacement.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CalendarEpisodeRow(
    episode: CalendarEpisode,
    watched: Boolean,
    touch: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    requester: FocusRequester?,
    onUpPressed: (() -> Unit)?,
    onLeftPressed: (() -> Unit)? = null,
    reminderArmed: Boolean = false,
    semanticsActions: List<KBCustomAction> = emptyList()
) {
    var focused by remember { mutableStateOf(false) }
    val spoilerFree = rememberCalendarSpoilerFree()
    val hideEpisodeTitle = SpoilerFree.hidesIdentity(
        enabled = spoilerFree,
        watched = false,
        started = false
    )
    val seText = if (episode.isDigitalRelease) {
        stringResource(R.string.calendar_badge_digital_release)
    } else {
        "S%02d · E%02d".format(episode.season, episode.episode)
    }
    val airText = airDateLabelText(airDateLabel(episode.airDate.toString()))
    val premiereText = if (episode.isPremiere) {
        stringResource(R.string.calendar_badge_premiere)
    } else {
        null
    }
    val finaleText = if (episode.isFinale) {
        stringResource(R.string.calendar_badge_finale)
    } else {
        null
    }
    val watchedText = if (watched) stringResource(R.string.library_watched) else null
    val reminderText = if (reminderArmed) {
        stringResource(R.string.app_reminder_on_2)
    } else {
        null
    }
    val rowDescription = listOfNotNull(
        episode.showTitle,
        seText,
        episode.episodeTitle
            ?.trim()
            ?.takeIf { it.isNotBlank() && !hideEpisodeTitle },
        airText,
        premiereText,
        finaleText,
        watchedText,
        reminderText
    ).joinToString(", ")
    val rowSemantics = Modifier.semantics(mergeDescendants = true) {
        contentDescription = rowDescription
        if (reminderText != null) stateDescription = reminderText
    }

    // Built before the branches: it is a @Composable, and the TV plate below is
    // the only user of it.
    val holdToMenu = rememberLongPressModifier(onLongClick = onLongPress)

    if (touch) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(KBShapeCard)
                .background(KBSurface)
                .then(rowSemantics)
                .kbCustomActions(semanticsActions)
                .combinedClickable(onClick = onClick, onLongClick = onLongPress)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            CalendarEpisodeContent(
                episode = episode,
                watched = watched,
                reminderArmed = reminderArmed
            )
        }
        return
    }

    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape = KBShapeCard),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (focused) KBSurfaceRaised else KBSurface,
            contentColor = KBTextHi,
            focusedContainerColor = KBSurfaceRaised,
            focusedContentColor = KBTextHi,
            pressedContainerColor = KBSurfaceRaised,
            pressedContentColor = KBTextHi
        ),
        // A ring, not a scale or a glow. The row is full width inside the day
        // list's LazyColumn, which clips to its own bounds - a row that grew
        // would have its ring sheared off flat along both edges (the reason the
        // theme keeps KBFocusChipInset and KBFocusRowInset for lazy rows).
        border = ClickableSurfaceDefaults.border(
            border = Border(
                border = BorderStroke(1.dp, Color.Transparent),
                shape = KBShapeCard
            ),
            focusedBorder = Border(
                border = KBFocusBorder,
                shape = KBShapeCard
            )
        ),
        modifier = Modifier
            .fillMaxWidth()
            .then(rowSemantics)
            .kbCustomActions(semanticsActions)
            .then(
                if (requester == null) Modifier else Modifier.focusRequester(requester)
            )
            .onFocusChanged { focused = it.isFocused }
            .then(holdToMenu)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) {
                    false
                } else if (event.key == Key.DirectionLeft && onLeftPressed != null) {
                    // Batch C4: Left from an episode row returns to the same day
                    // cell in the grid.
                    onLeftPressed()
                    true
                } else if (event.key == Key.DirectionUp && onUpPressed != null) {
                    onUpPressed()
                    true
                } else {
                    false
                }
            }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            CalendarEpisodeContent(
                episode = episode,
                watched = watched,
                reminderArmed = reminderArmed
            )
        }
    }
}

/**
 * The Calendar row's menu: the air reminder for the SHOW the episode belongs to.
 *
 * The reminder system already exists and is per show
 * ([AirReminderStore], offered as "Remind me when it airs" / "Reminder on ✓"
 * from a poster's menu, and always checked by the new-episode round even with
 * the global toggle off), but the only way to reach it from the Calendar was to
 * find the same show's poster somewhere else and long-press that. A calendar
 * row is the one place a viewer already knows a show is about to air.
 *
 * Every part mirrors the poster menu's row rather than re-deciding it: the same
 * two labels, the same store and toggle, the same id derivation
 * ([AirReminderRules.showIdFor], IMDb first then TMDB), the same re-arm of the
 * round, and the same confirmation on the app's shared feedback channel. The
 * flag covers the show's FUTURE airings - one flag, not one per episode - which
 * is how the store already works.
 */
@Composable
private fun CalendarEpisodeMenu(episode: CalendarEpisode, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val feedback = rememberKBFeedback()

    val reminderShowId = AirReminderRules.showIdFor(
        // The row carries both ids the derivation needs: `openId` is the IMDb id
        // when the show has one (else the bare TMDB number) and `showId` is
        // always "tmdb:<n>".
        imdbId = episode.openId.takeIf { it.startsWith("tt", ignoreCase = true) },
        tmdbId = episode.showId.removePrefix("tmdb:").toIntOrNull()
    )

    // Read as the menu composes, as the poster menu does: the sheet only exists
    // while it is open, so the answer is as fresh as the row that was held.
    var reminderOn by remember(reminderShowId) {
        mutableStateOf(
            reminderShowId != null && AirReminderStore(context).isFlagged(reminderShowId)
        )
    }

    val rows = if (reminderShowId == null) {
        emptyList()
    } else {
        listOf(
            PosterContextAction(
                menuId = if (reminderOn) {
                    PosterMenuActionId.REMINDER_ON
                } else {
                    PosterMenuActionId.REMIND_ME
                },
                label = if (reminderOn) {
                    stringResource(R.string.app_reminder_on_2)
                } else {
                    stringResource(R.string.app_remind_me_when_it_airs)
                },
                selected = reminderOn,
                description = if (reminderOn) {
                    stringResource(R.string.app_youll_be_alerted_on_the_day_a)
                } else {
                    stringResource(R.string.app_get_a_notification_on_the_day_a)
                }
            ) {
                toggleCalendarReminder(
                    context = context,
                    feedback = feedback,
                    episode = episode,
                    showId = reminderShowId
                ) { reminderOn = it }
            }
        )
    }

    val spoilerFree = rememberCalendarSpoilerFree()
    val hideEpisodeTitle = SpoilerFree.hidesIdentity(
        enabled = spoilerFree,
        watched = false,
        started = false
    )
    PosterContextMenu(
        title = episode.showTitle,
        subtitle = listOfNotNull(
            "S%02d · E%02d".format(episode.season, episode.episode),
            episode.episodeTitle.takeUnless { hideEpisodeTitle }
        ).joinToString("  "),
        actions = rows,
        onDismiss = onDismiss
    )
}

/** The Calendar row's reminder action: the same resource labels and toggle seam. */
internal fun calendarReminderActions(
    context: Context,
    reminderShowId: String?,
    reminderArmed: Boolean,
    onToggle: () -> Unit
): List<KBCustomAction> = if (reminderShowId == null) {
    emptyList()
} else {
    listOf(
        KBCustomAction(
            label = context.getString(
                if (reminderArmed) R.string.app_reminder_on_2 else R.string.app_remind_me_when_it_airs
            )
        ) { onToggle() }
    )
}

/** Toggles the show's air reminder and confirms it on the feedback channel. */
internal fun toggleCalendarReminder(
    context: Context,
    feedback: KBFeedbackState,
    episode: CalendarEpisode,
    showId: String,
    onChanged: (Boolean) -> Unit
) {
    val nowOn = AirReminderStore(context).toggle(showId)
    onChanged(nowOn)
    runCatching {
        NewEpisodeWorker.syncScheduleForPrefs(context, runImmediate = nowOn)
    }
    feedback.show(
        text = if (nowOn) {
            context.getString(R.string.poster_reminder_on, episode.showTitle)
        } else {
            context.getString(R.string.poster_reminder_off, episode.showTitle)
        }
    )
}

/**
 * One episode row's content, shared by the two form factors' plates: artwork,
 * the two lines, the state tags and the date.
 *
 * Extracted rather than drawn twice so the string set can never drift between a
 * television and a phone - only the plate underneath them differs.
 */
@Composable
private fun rememberCalendarSpoilerFree(): Boolean {
    val context = LocalContext.current
    val revision by PrefsPayloadApplier.revision.collectAsStateWithLifecycle()
    return remember(context, revision) {
        AppPreferences.getSpoilerFree(context)
    }
}

@Composable
private fun RowScope.CalendarEpisodeContent(
    episode: CalendarEpisode,
    watched: Boolean,
    reminderArmed: Boolean = false
) {
    val spoilerFree = rememberCalendarSpoilerFree()
    val hideEpisodeTitle = SpoilerFree.hidesIdentity(
        enabled = spoilerFree,
        watched = false,
        started = false
    )
    val artUrl = episode.poster ?: episode.backdrop
    val thumbShape = posterEdgeShape()
    Box(
        modifier = Modifier
            .width(46.dp)
            .height(64.dp)
            .clip(thumbShape)
            .background(KBSurfaceRaised),
        contentAlignment = Alignment.Center
    ) {
        if (!artUrl.isNullOrBlank()) {
            AsyncImage(
                model = artUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            // Batch C5: a named placeholder, never a blank box.
            Text(
                text = stringResource(R.string.poster_no_image),
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 2,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 2.dp)
            )
        }
        if (watched) {
            WatchedCheckBadge(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(2.dp),
                diameter = 18.dp
            )
        }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.weight(1f)
    ) {
        Text(
            text = episode.showTitle,
            color = if (watched) KBAccentText else KBTextHi,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = if (episode.isDigitalRelease) {
                stringResource(R.string.calendar_badge_digital_release)
            } else {
                listOfNotNull(
                    "S%02d · E%02d".format(episode.season, episode.episode),
                    episode.episodeTitle.takeUnless { hideEpisodeTitle }
                ).joinToString("  ")
            },
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        // Batch C5: badges live in the title column so they can never squeeze
        // the title to nothing; the date gets its own compact trailing line.
        if (episode.isPremiere || episode.isFinale || watched || reminderArmed) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (episode.isPremiere) {
                    CalendarBadge(stringResource(R.string.calendar_badge_premiere))
                }
                if (episode.isFinale) {
                    CalendarBadge(stringResource(R.string.calendar_badge_finale))
                }
                if (watched) {
                    Text(
                        text = stringResource(R.string.library_watched),
                        color = KBAccentText,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1
                    )
                }
                if (reminderArmed) {
                    Text(
                        text = stringResource(R.string.app_reminder_on_2),
                        color = KBAccentText,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Text(
            text = airDateLabelText(airDateLabel(episode.airDate.toString())),
            color = KBTextLo,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.End
        )
    }
}

/** A small all-caps tag: PREMIERE / FINALE. */
@Composable
private fun CalendarBadge(label: String) {
    KBBadgePill(text = label, dotColor = KBAccent)
}

/** A day cell's height: the day number plus the episode count, both legible. */
private val CALENDAR_CELL_HEIGHT = 48.dp

/** Smallest compact cell a bounded six-week grid shrinks to before clipping. */
private val CALENDAR_CELL_MIN_HEIGHT = 30.dp
