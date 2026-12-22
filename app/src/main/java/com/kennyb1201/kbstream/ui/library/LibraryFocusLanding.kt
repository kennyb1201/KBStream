package com.kennyb1201.kbstream.ui.library

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.withFrameNanos
import com.kennyb1201.kbstream.data.library.LibraryItem
import com.kennyb1201.kbstream.data.library.LibraryList
import com.kennyb1201.kbstream.data.library.LocalLibraryStore
import com.kennyb1201.kbstream.data.library.libraryListRowKey
import com.kennyb1201.kbstream.data.library.sameListAs
import com.kennyb1201.kbstream.data.reporting.LibraryFocusTrace
import com.kennyb1201.kbstream.data.reporting.libraryFocusLine
import com.kennyb1201.kbstream.ui.browse.BROWSE_RETURN_FOCUS_DELAY_MS
import com.kennyb1201.kbstream.ui.browse.BROWSE_RETURN_FOCUS_STEPS
import com.kennyb1201.kbstream.ui.browse.landFocusOn
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * The focus target currently observed on the Library's strip and panes.
 *
 * Written by the focusable surfaces' own `onFocusChanged`, never inferred from
 * a `requestFocus()` answer: a node can accept and be disposed a frame later.
 * The landing verdict and the `library-focus:` trace both read this.
 */
internal class LibraryFocusObservation {
    var focusedCardKey: String? = null
    var focusedRailKey: String? = null
    var focusedRailIndex: Int? = null
    var focusedCalendarDay: LocalDate? = null
    var focusedSort: LibrarySort? = null

    fun onCardFocus(key: String, focused: Boolean) {
        if (focused) {
            focusedCardKey = key
        } else if (focusedCardKey == key) {
            focusedCardKey = null
        }
    }

    fun onRailFocus(key: String, index: Int, focused: Boolean) {
        if (focused) {
            focusedRailKey = key
            focusedRailIndex = index
        } else if (focusedRailKey == key) {
            focusedRailKey = null
            focusedRailIndex = null
        }
    }

    fun onCalendarDayFocus(day: LocalDate, focused: Boolean) {
        if (focused) {
            focusedCalendarDay = day
        } else if (focusedCalendarDay == day) {
            focusedCalendarDay = null
        }
    }

    fun onSortFocus(sort: LibrarySort, focused: Boolean) {
        if (focused) {
            focusedSort = sort
        } else if (focusedSort == sort) {
            focusedSort = null
        }
    }
}

/** Files one settled outcome in the bounded Library focus trace. */
internal fun traceLibraryFocus(
    event: String,
    filter: LibraryFilter,
    sort: LibrarySort,
    items: Int,
    target: String,
    index: Int?,
    attempts: Int,
    via: String,
    observed: String,
    result: String,
    reason: String? = null
) {
    LibraryFocusTrace.record(
        libraryFocusLine(
            event = event,
            filter = filter.name,
            sort = sort.name,
            items = items,
            target = target,
            index = index,
            attempts = attempts,
            via = via,
            observed = observed,
            result = result,
            reason = reason
        )
    )
}

/** Press context carried into the shared landing helper and its trace line. */
internal data class LibraryFocusPressContext(
    val event: String,
    val filter: LibraryFilter,
    val sort: LibrarySort,
    val items: Int,
    val cancelled: () -> Boolean = { false }
)

/** One resolved attempt target: its trace name, index, ask and observed check. */
internal data class LibraryLandingTarget(
    val traceTarget: String,
    val index: Int?,
    val request: () -> Boolean,
    val isObserved: () -> Boolean
)

/** Outcome of one settled landing, before or after the fallback ladder. */
internal data class LibraryLandingOutcome(
    val target: String,
    val index: Int?,
    val attempts: Int,
    val via: String,
    val observed: String,
    val result: String,
    val reason: String?
)

internal data class LibraryLandingFallback(
    val target: String?,
    val index: Int?,
    val extraAttempts: Int,
    val via: String,
    val observed: String,
    val result: String,
    val reason: String?
)

private data class LibraryGeometryAttempt(
    val extraAttempts: Int,
    val landed: Boolean,
    val observed: String,
    val cancelled: Boolean = false
)

/** One visible grid cell, as the pure first-visible resolver needs it. */
internal data class VisibleGridCell(
    val index: Int,
    val offsetX: Int,
    val offsetY: Int
)

/**
 * The grid index the sort Down landing should target: the leftmost card of
 * the top visible row. A scrolled grid resolves to its top-visible row, never
 * to index 0. Pure so the resolution can be pinned without a device.
 */
internal fun libraryFirstVisibleGridIndex(
    visible: List<VisibleGridCell>,
    itemCount: Int,
    firstVisibleItemIndex: Int
): Int? {
    if (itemCount <= 0) return null
    if (visible.isEmpty()) return firstVisibleItemIndex.coerceIn(0, itemCount - 1)
    val topY = visible.minOf { it.offsetY }
    val topRow = visible.filter { it.offsetY == topY }
    val leftmost = topRow.minByOrNull { it.offsetX } ?: visible.minByOrNull { it.index }
    return (leftmost?.index ?: firstVisibleItemIndex).coerceIn(0, itemCount - 1)
}

/** The card key at [index] in the current list, or null when it is gone. */
internal fun libraryGridTargetKey(items: List<LibraryItem>, index: Int): String? =
    items.getOrNull(index)?.let { LocalLibraryStore.dedupeKey(it) }

/**
 * The return-from-Detail target in the CURRENT list: the recorded key if it is
 * still there, otherwise the recorded position if it still exists.
 */
internal fun libraryResolvedReturnIndex(
    items: List<LibraryItem>,
    itemKey: String,
    fallbackPosition: Int
): Int? {
    if (items.isEmpty()) return null
    val byKey = items.indexOfFirst { LocalLibraryStore.dedupeKey(it) == itemKey }
    if (byKey >= 0) return byKey
    return fallbackPosition.takeIf { it in items.indices }
}

/**
 * The one shared observed landing engine below the strip.
 *
 * Every attempt re-resolves the target from current state. A landing is only
 * accepted when the target answers the ask AND focus is observed on it on two
 * consecutive attempts; a target change resets the streak. A single
 * `requestFocus() == true` is never a landing.
 */
internal suspend fun landLibraryObserved(
    context: LibraryFocusPressContext,
    observedLabel: () -> String,
    detachedReason: String = "target-detached",
    recordTrace: Boolean = true,
    fallback: (suspend (attempts: Int, target: String, index: Int?, observed: String) -> LibraryLandingFallback?)? = null,
    resolve: suspend () -> LibraryLandingTarget?
): LibraryLandingOutcome {
    var attempts = 0
    var streak = 0
    var lastTarget: String? = null
    var targetTrace = "none"
    var index: Int? = null

    fun finish(
        target: String,
        shownIndex: Int?,
        shownAttempts: Int,
        via: String,
        observed: String,
        result: String,
        reason: String?
    ): LibraryLandingOutcome {
        if (recordTrace) {
            traceLibraryFocus(
                event = context.event,
                filter = context.filter,
                sort = context.sort,
                items = context.items,
                target = target,
                index = shownIndex,
                attempts = shownAttempts,
                via = via,
                observed = observed,
                result = result,
                reason = reason
            )
        }
        return LibraryLandingOutcome(
            target = target,
            index = shownIndex,
            attempts = shownAttempts,
            via = via,
            observed = observed,
            result = result,
            reason = reason
        )
    }

    var waitForFrame = false
    while (attempts < BROWSE_RETURN_FOCUS_STEPS) {
        if (attempts > 0) {
            // After an observed ask, wait one composition frame before the
            // confirming ask so a node disposed a frame later cannot pass as a
            // landing. A miss waits the usual retry delay. The frame wait also
            // advances under the Compose test clock.
            if (waitForFrame) {
                try {
                    withFrameNanos { }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    delay(BROWSE_RETURN_FOCUS_DELAY_MS)
                }
            } else {
                delay(BROWSE_RETURN_FOCUS_DELAY_MS)
            }
        }
        if (context.cancelled()) {
            return finish(targetTrace, index, attempts, "explicit", observedLabel(), "failed", "cancelled")
        }
        val target = resolve()
        if (target == null) {
            return finish(targetTrace, index, attempts, "explicit", observedLabel(), "failed", detachedReason)
        }
        targetTrace = target.traceTarget
        index = target.index
        if (targetTrace != lastTarget) {
            streak = 0
            lastTarget = targetTrace
        }
        val asked = runCatching { target.request() }.getOrDefault(false)
        val observedNow = asked && target.isObserved()
        streak = if (observedNow) streak + 1 else 0
        waitForFrame = observedNow
        attempts++
        if (streak >= 2) {
            // One settling frame before accepting: a list republish applied on
            // this frame can retarget or dispose the node that just answered.
            try {
                withFrameNanos { }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                delay(BROWSE_RETURN_FOCUS_DELAY_MS)
            }
            if (context.cancelled()) {
                return finish(targetTrace, index, attempts, "explicit", observedLabel(), "failed", "cancelled")
            }
            val confirm = resolve()
            val confirmedIndex = confirm?.index ?: index
            if (confirm != null && confirm.traceTarget == targetTrace) {
                val askedAgain = runCatching { confirm.request() }.getOrDefault(false)
                if (askedAgain && confirm.isObserved()) {
                    return finish(
                        targetTrace,
                        confirmedIndex,
                        attempts,
                        "explicit",
                        observedLabel(),
                        "landed",
                        null
                    )
                }
            }
            streak = 0
            waitForFrame = false
        }
    }

    if (context.cancelled()) {
        return finish(targetTrace, index, attempts, "explicit", observedLabel(), "failed", "cancelled")
    }
    val fallbackResult = fallback?.invoke(attempts, targetTrace, index, observedLabel())
    if (fallbackResult != null) {
        return finish(
            target = fallbackResult.target ?: targetTrace,
            shownIndex = fallbackResult.index ?: index,
            shownAttempts = attempts + fallbackResult.extraAttempts,
            via = fallbackResult.via,
            observed = fallbackResult.observed,
            result = fallbackResult.result,
            reason = fallbackResult.reason
        )
    }
    return finish(targetTrace, index, attempts, "explicit", observedLabel(), "failed", "verdict-timeout")
}

/**
 * Geometric fallback rung: focus the sort chip, press Down through the focus
 * system, and accept only when focus is observed inside the pane on two
 * consecutive frames. On a miss focus is restored to the sort chip and the
 * caller traces a geometry miss; a cancelled landing never restores focus.
 */
private suspend fun landLibraryByGeometry(
    context: LibraryFocusPressContext,
    sortRequester: FocusRequester?,
    focusManager: FocusManager?,
    isInsidePane: () -> Boolean,
    observedLabel: () -> String
): LibraryGeometryAttempt? {
    if (sortRequester == null || focusManager == null) return null
    if (context.cancelled()) {
        return LibraryGeometryAttempt(0, false, observedLabel(), cancelled = true)
    }
    landFocusOn(sortRequester) { context.cancelled() }
    if (context.cancelled()) {
        return LibraryGeometryAttempt(2, false, observedLabel(), cancelled = true)
    }
    var extra = 2
    val moved = try {
        focusManager.moveFocus(FocusDirection.Down)
    } catch (_: Throwable) {
        false
    }
    extra++
    if (moved) {
        var streak = 0
        var checks = 0
        var observed = observedLabel()
        while (checks < 4 && streak < 2) {
            delay(BROWSE_RETURN_FOCUS_DELAY_MS)
            checks++
            extra++
            if (context.cancelled()) {
                return LibraryGeometryAttempt(extra, false, observedLabel(), cancelled = true)
            }
            observed = observedLabel()
            streak = if (isInsidePane()) streak + 1 else 0
        }
        if (streak >= 2) {
            return LibraryGeometryAttempt(extra, true, observed)
        }
    }
    val restored = landFocusOn(sortRequester) { context.cancelled() }
    return LibraryGeometryAttempt(
        extraAttempts = extra,
        landed = false,
        observed = if (restored) "sort" else observedLabel()
    )
}

/** Whether the observed card key is still in the current grid list. */
private fun observedCardInPane(
    observation: LibraryFocusObservation,
    currentItems: () -> List<LibraryItem>
): Boolean {
    val key = observation.focusedCardKey ?: return false
    return currentItems().any { LocalLibraryStore.dedupeKey(it) == key }
}

/** What a grid landing aims at. */
internal sealed interface LibraryGridPolicy {
    /** Leftmost card of the top visible row, re-resolved every attempt. */
    data object FirstVisible : LibraryGridPolicy

    /** The item at a fixed index (sort-field and glide landings), re-resolved. */
    data class FixedIndex(val index: Int) : LibraryGridPolicy

    /** A recorded Detail-return key, with its recorded position as fallback. */
    data class Recorded(val itemKey: String, val fallbackPosition: Int) : LibraryGridPolicy
}

/**
 * The shared grid landing: current-state top-visible/fixed/recorded target,
 * observed two-frame verdict, scroll rung, geometric rung, restored sort chip
 * on failure, and one trace line. No leg keeps a private single-accept loop.
 */
internal suspend fun landLibraryGrid(
    context: LibraryFocusPressContext,
    currentItems: () -> List<LibraryItem>,
    gridState: LazyGridState,
    cardFocusRequesters: Map<String, FocusRequester>,
    observation: LibraryFocusObservation,
    sortRequester: FocusRequester? = null,
    focusManager: FocusManager? = null,
    policy: LibraryGridPolicy = LibraryGridPolicy.FirstVisible,
    recordTrace: Boolean = true
): LibraryLandingOutcome {
    val observedLabel = { observation.focusedCardKey ?: "none" }
    val initialOrder = currentItems().map { LocalLibraryStore.dedupeKey(it) }

    suspend fun resolveTarget(): LibraryLandingTarget? {
        val items = currentItems()
        if (items.isEmpty()) return null
        val index = when (policy) {
            LibraryGridPolicy.FirstVisible -> {
                val currentOrder = items.map { LocalLibraryStore.dedupeKey(it) }
                if (currentOrder != initialOrder) {
                    // The list republished in a new order mid-landing; the old
                    // key anchor can leave the grid scrolled to the end. Land
                    // on the current first card instead.
                    runCatching { gridState.scrollToItem(0) }
                    0
                } else {
                    val visible = gridState.layoutInfo.visibleItemsInfo.map {
                        VisibleGridCell(it.index, it.offset.x, it.offset.y)
                    }
                    libraryFirstVisibleGridIndex(
                        visible = visible,
                        itemCount = items.size,
                        firstVisibleItemIndex = gridState.firstVisibleItemIndex
                    ) ?: return null
                }
            }
            is LibraryGridPolicy.FixedIndex ->
                policy.index.coerceIn(0, items.lastIndex)
            is LibraryGridPolicy.Recorded -> {
                val resolved = libraryResolvedReturnIndex(
                    items = items,
                    itemKey = policy.itemKey,
                    fallbackPosition = policy.fallbackPosition
                ) ?: return null
                if (gridState.layoutInfo.visibleItemsInfo.none { it.index == resolved }) {
                    runCatching { gridState.scrollToItem(resolved) }
                }
                resolved
            }
        }
        val key = libraryGridTargetKey(items, index) ?: return null
        return LibraryLandingTarget(
            traceTarget = key,
            index = index,
            request = {
                val requester = cardFocusRequesters[key]
                requester != null &&
                    runCatching { requester.requestFocus() }.getOrDefault(false)
            },
            isObserved = { observation.focusedCardKey == key }
        )
    }

    suspend fun fallbackGrid(
        attemptsSoFar: Int,
        lastTarget: String,
        lastIndex: Int?,
        lastObserved: String
    ): LibraryLandingFallback? {
        if (context.cancelled()) {
            return LibraryLandingFallback(
                null, null, 0, "explicit", observedLabel(), "failed", "cancelled"
            )
        }
        if (currentItems().isEmpty()) {
            return LibraryLandingFallback(
                null, null, 0, "explicit", observedLabel(), "failed", "target-detached"
            )
        }
        var extra = 0
        // (b) Re-resolve, scroll to the target's first visible index and ask again.
        val resolved = resolveTarget()
        if (resolved != null) {
            runCatching { gridState.scrollToItem(resolved.index ?: 0) }
            var streak = 0
            var loop = 0
            while (loop < 4 && streak < 2) {
                if (loop > 0) delay(BROWSE_RETURN_FOCUS_DELAY_MS)
                if (context.cancelled()) {
                    return LibraryLandingFallback(
                        null, null, extra, "explicit", observedLabel(), "failed", "cancelled"
                    )
                }
                val current = resolveTarget()
                if (current == null) break
                val asked = runCatching { current.request() }.getOrDefault(false)
                streak = if (asked && current.isObserved()) streak + 1 else 0
                extra++
                loop++
                if (streak >= 2) {
                    return LibraryLandingFallback(
                        target = current.traceTarget,
                        index = current.index,
                        extraAttempts = extra,
                        via = "explicit",
                        observed = observedLabel(),
                        result = "landed",
                        reason = null
                    )
                }
            }
        }
        // (c) Geometric Down from the sort chip, observed inside the pane.
        val geometry = landLibraryByGeometry(
            context = context,
            sortRequester = sortRequester,
            focusManager = focusManager,
            isInsidePane = { observedCardInPane(observation, currentItems) },
            observedLabel = observedLabel
        )
        if (geometry != null) {
            extra += geometry.extraAttempts
            if (geometry.cancelled || context.cancelled()) {
                return LibraryLandingFallback(
                    null, null, extra, "geometry", observedLabel(), "failed", "cancelled"
                )
            }
            if (geometry.landed) {
                val resolvedNow = resolveTarget()
                return LibraryLandingFallback(
                    target = resolvedNow?.traceTarget ?: lastTarget,
                    index = resolvedNow?.index ?: lastIndex,
                    extraAttempts = extra,
                    via = "geometry",
                    observed = geometry.observed,
                    result = "landed",
                    reason = null
                )
            }
            return LibraryLandingFallback(
                null, null, extra, "geometry", geometry.observed, "failed", "geometry-missed"
            )
        }
        // (d) No geometric rung available: restore the sort chip if we can.
        val restored = sortRequester?.let {
            landFocusOn(it) { context.cancelled() }
        } ?: false
        if (context.cancelled()) {
            return LibraryLandingFallback(
                null, null, extra, "explicit", observedLabel(), "failed", "cancelled"
            )
        }
        return LibraryLandingFallback(
            target = null,
            index = null,
            extraAttempts = extra,
            via = "explicit",
            observed = if (restored) "sort" else lastObserved,
            result = "failed",
            reason = "verdict-timeout"
        )
    }

    return landLibraryObserved(
        context = context,
        observedLabel = observedLabel,
        detachedReason = if (context.items == 0) "empty" else "target-detached",
        recordTrace = recordTrace,
        fallback = { attempts, target, index, observed ->
            fallbackGrid(attempts, target, index, observed)
        },
        resolve = { resolveTarget() }
    )
}

/**
 * The shared personal-lists rail landing: re-resolve the selected row (and its
 * requester) every attempt, observed two-frame verdict, geometry fallback and
 * one trace line.
 */
internal suspend fun landLibraryRail(
    context: LibraryFocusPressContext,
    currentLists: () -> List<LibraryList>,
    selectedList: () -> LibraryList?,
    railState: LazyListState,
    rowRequesters: Map<String, FocusRequester>,
    observation: LibraryFocusObservation,
    sortRequester: FocusRequester? = null,
    focusManager: FocusManager? = null,
    recordTrace: Boolean = true
): LibraryLandingOutcome {
    val observedLabel = {
        observation.focusedRailIndex?.let { "row-$it" } ?: "none"
    }

    suspend fun resolveTarget(): LibraryLandingTarget? {
        val lists = currentLists()
        if (lists.isEmpty()) return null
        val selected = selectedList()
        val index = lists.indexOfFirst { it.sameListAs(selected) }
            .takeIf { it >= 0 } ?: 0
        val list = lists.getOrNull(index) ?: return null
        val rowKey = libraryListRowKey(list)
        if (railState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            runCatching { railState.scrollToItem(index) }
        }
        return LibraryLandingTarget(
            traceTarget = "row-$index",
            index = index,
            request = {
                val requester = rowRequesters[rowKey]
                requester != null &&
                    runCatching { requester.requestFocus() }.getOrDefault(false)
            },
            isObserved = { observation.focusedRailKey == rowKey }
        )
    }

    suspend fun fallbackRail(attemptsSoFar: Int): LibraryLandingFallback {
        if (context.cancelled()) {
            return LibraryLandingFallback(
                null, null, 0, "explicit", observedLabel(), "failed", "cancelled"
            )
        }
        val geometry = landLibraryByGeometry(
            context = context,
            sortRequester = sortRequester,
            focusManager = focusManager,
            isInsidePane = { observation.focusedRailKey != null },
            observedLabel = observedLabel
        )
        if (geometry != null) {
            if (geometry.cancelled || context.cancelled()) {
                return LibraryLandingFallback(
                    null, null, geometry.extraAttempts, "geometry",
                    observedLabel(), "failed", "cancelled"
                )
            }
            if (geometry.landed) {
                val resolved = resolveTarget()
                return LibraryLandingFallback(
                    target = resolved?.traceTarget,
                    index = resolved?.index,
                    extraAttempts = geometry.extraAttempts,
                    via = "geometry",
                    observed = geometry.observed,
                    result = "landed",
                    reason = null
                )
            }
            return LibraryLandingFallback(
                null, null, geometry.extraAttempts, "geometry",
                geometry.observed, "failed", "geometry-missed"
            )
        }
        val restored = sortRequester?.let { landFocusOn(it) { context.cancelled() } } ?: false
        if (context.cancelled()) {
            return LibraryLandingFallback(
                null, null, 0, "explicit", observedLabel(), "failed", "cancelled"
            )
        }
        return LibraryLandingFallback(
            null, null, 0, "explicit", if (restored) "sort" else observedLabel(),
            "failed", "verdict-timeout"
        )
    }

    return landLibraryObserved(
        context = context,
        observedLabel = observedLabel,
        detachedReason = "empty",
        recordTrace = recordTrace,
        fallback = { _, _, _, _ -> fallbackRail(0) },
        resolve = { resolveTarget() }
    )
}

/**
 * The shared calendar selected-day landing: current selected day/month and day
 * requester re-read every attempt, observed two-frame verdict, geometry
 * fallback and one trace line when [recordTrace] is true.
 */
internal suspend fun landLibraryCalendarDay(
    context: LibraryFocusPressContext,
    currentState: () -> LibraryCalendarUiState,
    currentRequesters: () -> Map<LocalDate, FocusRequester>,
    observation: LibraryFocusObservation,
    sortRequester: FocusRequester? = null,
    focusManager: FocusManager? = null,
    loadingWait: Boolean = false,
    preferredDay: () -> LocalDate? = { null },
    recordTrace: Boolean = true
): LibraryLandingOutcome {
    val observedLabel = { observation.focusedCalendarDay?.toString() ?: "none" }

    suspend fun resolveTarget(): LibraryLandingTarget? {
        val state = currentState()
        if (state.loading && loadingWait) return null
        val preferred = preferredDay()
        val day = preferred?.takeIf { java.time.YearMonth.from(it) == state.month }
            ?: state.selected.takeIf { java.time.YearMonth.from(it) == state.month }
            ?: state.month.atDay(1)
        return LibraryLandingTarget(
            traceTarget = day.toString(),
            index = day.dayOfMonth,
            request = {
                val requester = currentRequesters()[day]
                requester != null &&
                    runCatching { requester.requestFocus() }.getOrDefault(false)
            },
            isObserved = { observation.focusedCalendarDay == day }
        )
    }

    if (loadingWait) {
        var waited = 0
        while (currentState().loading && waited < BROWSE_RETURN_FOCUS_STEPS) {
            if (context.cancelled()) {
                return landLibraryObserved(
                    context = context.copy(cancelled = { true }),
                    observedLabel = { "sort" },
                    detachedReason = "loading",
                    recordTrace = recordTrace,
                    resolve = { null }
                )
            }
            delay(BROWSE_RETURN_FOCUS_DELAY_MS)
            waited++
        }
        if (currentState().loading) {
            val outcome = LibraryLandingOutcome(
                target = "none",
                index = null,
                attempts = waited,
                via = "stay",
                observed = "sort",
                result = "stay",
                reason = "loading"
            )
            if (recordTrace) {
                traceLibraryFocus(
                    event = context.event,
                    filter = context.filter,
                    sort = context.sort,
                    items = context.items,
                    target = outcome.target,
                    index = outcome.index,
                    attempts = outcome.attempts,
                    via = outcome.via,
                    observed = outcome.observed,
                    result = outcome.result,
                    reason = outcome.reason
                )
            }
            return outcome
        }
    }

    suspend fun fallbackCalendar(attemptsSoFar: Int): LibraryLandingFallback {
        if (context.cancelled()) {
            return LibraryLandingFallback(
                null, null, 0, "explicit", observedLabel(), "failed", "cancelled"
            )
        }
        val geometry = landLibraryByGeometry(
            context = context,
            sortRequester = sortRequester,
            focusManager = focusManager,
            isInsidePane = { observation.focusedCalendarDay != null },
            observedLabel = observedLabel
        )
        if (geometry != null) {
            if (geometry.cancelled || context.cancelled()) {
                return LibraryLandingFallback(
                    null, null, geometry.extraAttempts, "geometry",
                    observedLabel(), "failed", "cancelled"
                )
            }
            if (geometry.landed) {
                val resolved = resolveTarget()
                return LibraryLandingFallback(
                    target = resolved?.traceTarget,
                    index = resolved?.index,
                    extraAttempts = geometry.extraAttempts,
                    via = "geometry",
                    observed = geometry.observed,
                    result = "landed",
                    reason = null
                )
            }
            return LibraryLandingFallback(
                null, null, geometry.extraAttempts, "geometry",
                geometry.observed, "failed", "geometry-missed"
            )
        }
        val restored = sortRequester?.let { landFocusOn(it) { context.cancelled() } } ?: false
        if (context.cancelled()) {
            return LibraryLandingFallback(
                null, null, 0, "explicit", observedLabel(), "failed", "cancelled"
            )
        }
        return LibraryLandingFallback(
            null, null, 0, "explicit", if (restored) "sort" else observedLabel(),
            "failed", "verdict-timeout"
        )
    }

    return landLibraryObserved(
        context = context,
        observedLabel = observedLabel,
        detachedReason = if (loadingWait) "loading" else "target-detached",
        recordTrace = recordTrace,
        fallback = { _, _, _, _ -> fallbackCalendar(0) },
        resolve = { resolveTarget() }
    )
}
