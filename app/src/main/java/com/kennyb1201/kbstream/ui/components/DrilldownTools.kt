package com.kennyb1201.kbstream.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.kb.KBContentItem
import com.kennyb1201.kbstream.data.kb.KBRail
import com.kennyb1201.kbstream.ui.search.TitleTypeFilter
import com.kennyb1201.kbstream.ui.search.titleMatchesFilter
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBSelectedFill
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo

/**
 * One sort vocabulary for the drilldown grids (Drilldowns G1).
 *
 * CatalogGrid and KBFolder both render this model, so a sort press cannot mean
 * one thing on one grid and another thing on the next. [DEFAULT] keeps the
 * source's own order (catalog order for CatalogGrid, manifest/rail order for a
 * KB folder); every other option is a stable display order over the loaded set.
 */
enum class DrilldownSort {
    DEFAULT,
    TITLE,
    NEWEST,
    OLDEST,
    RATING
}

/**
 * In-grid tool state for a drilldown page.
 *
 * Type filtering reuses Search/Library's [TitleTypeFilter] (the one shared type
 * vocabulary in the tree), not a second enum. Search is applied to the loaded
 * set only; the count line names loaded vs visible so paging is honest.
 */
data class DrilldownTools(
    val sort: DrilldownSort = DrilldownSort.DEFAULT,
    val typeFilter: TitleTypeFilter = TitleTypeFilter.ALL,
    val search: String = "",
    val hideWatched: Boolean = false
) {
    val searchQuery: String get() = search.trim()
    val active: Boolean
        get() = sort != DrilldownSort.DEFAULT ||
            typeFilter != TitleTypeFilter.ALL ||
            searchQuery.isNotEmpty() ||
            hideWatched
}

/**
 * Applies [tools] to the loaded items: search / type / hide-watched gates first,
 * then the selected display order. Default order preserves source order.
 */
internal fun <T> applyDrilldownTools(
    items: List<T>,
    tools: DrilldownTools,
    titleOf: (T) -> String?,
    typeOf: (T) -> String,
    yearOf: (T) -> Int? = { null },
    ratingOf: (T) -> Double? = { null },
    isWatched: (T) -> Boolean = { false }
): List<T> {
    if (!tools.active) return items
    val query = tools.searchQuery
    val filtered = items.filter { item ->
        val title = titleOf(item).orEmpty()
        (query.isEmpty() || title.contains(query, ignoreCase = true)) &&
            titleMatchesFilter(typeOf(item), tools.typeFilter) &&
            (!tools.hideWatched || !isWatched(item))
    }
    return when (tools.sort) {
        DrilldownSort.DEFAULT -> filtered
        DrilldownSort.TITLE -> filtered.sortedWith(
            compareBy<T> { titleOf(it).orEmpty().lowercase() }.thenBy { titleOf(it).orEmpty() }
        )
        DrilldownSort.NEWEST -> filtered.sortedWith(
            compareByDescending<T> { yearOf(it) ?: Int.MIN_VALUE }
                .thenBy { titleOf(it).orEmpty().lowercase() }
        )
        DrilldownSort.OLDEST -> filtered.sortedWith(
            compareBy<T> { yearOf(it) ?: Int.MAX_VALUE }
                .thenBy { titleOf(it).orEmpty().lowercase() }
        )
        DrilldownSort.RATING -> filtered.sortedWith(
            compareByDescending<T> { ratingOf(it) ?: Double.NEGATIVE_INFINITY }
                .thenBy { titleOf(it).orEmpty().lowercase() }
        )
    }
}

internal fun applyDrilldownToolsToMetas(
    items: List<MetaPreview>,
    tools: DrilldownTools,
    watchedKey: (MetaPreview) -> String,
    watchedKeys: Set<String>
): List<MetaPreview> = applyDrilldownTools(
    items = items,
    tools = tools,
    titleOf = { it.name },
    typeOf = { it.type },
    yearOf = { it.yearOrNull },
    ratingOf = { it.imdbRating?.toDoubleOrNull() ?: it.tmdbRating },
    isWatched = { watchedKey(it) in watchedKeys }
)

internal fun applyDrilldownToolsToKbRails(
    rails: List<KBRail>,
    tools: DrilldownTools,
    isWatched: (KBContentItem) -> Boolean
): List<KBRail> {
    if (!tools.active) return rails
    return rails.mapNotNull { rail ->
        val items = applyDrilldownTools(
            items = rail.items,
            tools = tools,
            titleOf = { it.title },
            typeOf = { it.type },
            yearOf = { it.year?.take(4)?.toIntOrNull() },
            ratingOf = { it.rating },
            isWatched = isWatched
        )
        if (items.isEmpty()) null else rail.copy(items = items)
    }
}

/** The in-grid tool strip shared by CatalogGrid and KBFolder, TV and phone. */
@Composable
fun DrilldownToolsBar(
    tools: DrilldownTools,
    loadedCount: Int,
    visibleCount: Int,
    onUpdate: (DrilldownTools) -> Unit,
    modifier: Modifier = Modifier,
    touch: Boolean = false
) {
    val sortOptions = listOf(
        DrilldownSort.DEFAULT to stringResource(R.string.drilldown_tools_sort_default),
        DrilldownSort.TITLE to stringResource(R.string.search_a_z),
        DrilldownSort.NEWEST to stringResource(R.string.search_newest),
        DrilldownSort.OLDEST to stringResource(R.string.search_sort_oldest),
        DrilldownSort.RATING to stringResource(R.string.search_sort_rating)
    )
    val typeOptions = listOf(
        TitleTypeFilter.ALL to stringResource(R.string.library_type_all),
        TitleTypeFilter.MOVIES to stringResource(R.string.library_type_movies),
        TitleTypeFilter.SERIES to stringResource(R.string.library_type_series)
    )
    val hideWatchedLabel = stringResource(R.string.search_hide_watched)
    val countText = stringResource(
        R.string.drilldown_tools_showing_loaded,
        visibleCount,
        loadedCount
    )
    val rowModifier = modifier
        .focusGroup()
        .focusRestorer()
        .horizontalScroll(rememberScrollState())

    Row(
        modifier = rowModifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        sortOptions.forEach { (sort, label) ->
            DrilldownToolChip(
                label = label,
                selected = tools.sort == sort,
                touch = touch,
                onClick = { onUpdate(tools.copy(sort = sort)) }
            )
        }
        typeOptions.forEach { (filter, label) ->
            DrilldownToolChip(
                label = label,
                selected = tools.typeFilter == filter,
                touch = touch,
                onClick = { onUpdate(tools.copy(typeFilter = filter)) }
            )
        }
        DrilldownToolChip(
            label = hideWatchedLabel,
            selected = tools.hideWatched,
            touch = touch,
            onClick = { onUpdate(tools.copy(hideWatched = !tools.hideWatched)) }
        )
        DrilldownSearchField(
            tools = tools,
            touch = touch,
            onUpdate = onUpdate
        )
        BasicText(
            text = countText,
            style = MaterialTheme.typography.bodyMedium.copy(color = KBTextLo),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .heightIn(min = if (touch) 48.dp else 36.dp)
                .semantics { contentDescription = countText }
                .padding(horizontal = 4.dp)
        )
    }
}

@Composable
private fun DrilldownToolChip(
    label: String,
    selected: Boolean,
    touch: Boolean,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val minHeight = if (touch) 48.dp else 36.dp
    Box(
        modifier = Modifier
            .heightIn(min = minHeight)
            .clip(KBShapePill)
            .background(
                if (selected) KBSelectedFill else if (focused) KBSurfaceRaised else KBSurface,
                KBShapePill
            )
            .border(
                1.dp,
                if (focused || selected) KBAccent else KBHairline,
                KBShapePill
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .semantics {
                this.selected = selected
                role = Role.Button
                contentDescription = label
            }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        BasicText(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                color = if (selected || focused) KBTextHi else KBTextLo,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 200.dp)
        )
    }
}

@Composable
private fun DrilldownSearchField(
    tools: DrilldownTools,
    touch: Boolean,
    onUpdate: (DrilldownTools) -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val label = stringResource(R.string.drilldown_tools_search_within)
    val minHeight = if (touch) 48.dp else 36.dp
    BasicTextField(
        value = tools.search,
        onValueChange = { onUpdate(tools.copy(search = it)) },
        singleLine = true,
        textStyle = TextStyle(color = KBTextHi, fontSize = 14.sp),
        cursorBrush = SolidColor(KBAccent),
        modifier = Modifier
            .width(if (touch) 180.dp else 220.dp)
            .heightIn(min = minHeight)
            .clip(KBShapePill)
            .background(KBSurface, KBShapePill)
            .border(1.dp, if (focused) KBAccent else KBHairline, KBShapePill)
            .onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = label },
        decorationBox = { innerTextField ->
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                if (tools.search.isEmpty()) {
                    BasicText(
                        text = label,
                        style = TextStyle(color = KBTextLo, fontSize = 14.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                innerTextField()
            }
        }
    )
}
