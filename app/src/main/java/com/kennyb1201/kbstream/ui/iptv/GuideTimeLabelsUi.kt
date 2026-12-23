package com.kennyb1201.kbstream.ui.iptv

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.format.DateFormats
import java.util.Calendar

/** E1: localized remaining-time label for Guide cards and cells. */
@Composable
internal fun remainingLabelUi(msUntilEnd: Long): String? {
    if (msUntilEnd <= 0L) return null
    val totalMinutes = ((msUntilEnd + 59_999L) / 60_000L).toInt()
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes > 0 ->
            stringResource(R.string.guide_time_hr_min_left, hours, minutes)
        hours > 0 -> stringResource(R.string.guide_time_hr_left, hours)
        else -> stringResource(R.string.guide_time_min_left, minutes)
    }
}

/** E1: localized starts-in label. */
@Composable
internal fun startsInLabelUi(msUntilStart: Long): String = when {
    msUntilStart <= 0L -> stringResource(R.string.guide_starts_starting)
    msUntilStart < 60_000L -> stringResource(R.string.guide_starts_under_min)
    msUntilStart < 3_600_000L ->
        stringResource(R.string.guide_starts_in_min, msUntilStart / 60_000L)
    msUntilStart < 86_400_000L ->
        stringResource(R.string.guide_starts_in_hr, msUntilStart / 3_600_000L)
    else -> stringResource(R.string.guide_starts_in_days, msUntilStart / 86_400_000L)
}

/** E1: localized catch-up day and clock while keeping the tested day boundary rule. */
@Composable
internal fun catchupWindowUi(
    startUtcMillis: Long,
    endUtcMillis: Long,
    nowMillis: Long = System.currentTimeMillis(),
    use24Hour: Boolean = false
): String {
    val todayLabel = stringResource(R.string.guide_today)
    val yesterdayLabel = stringResource(R.string.guide_yesterday)
    val clock = if (use24Hour) DateFormats.clock24h() else DateFormats.clock12h()
    val now = Calendar.getInstance().apply { timeInMillis = nowMillis }
    val dayStart = (now.clone() as Calendar).apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val today = dayStart.timeInMillis
    val yesterday = (dayStart.clone() as Calendar).apply {
        add(Calendar.DAY_OF_MONTH, -1)
    }.timeInMillis
    val startDay = (dayStart.clone() as Calendar).apply {
        timeInMillis = startUtcMillis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val dayLabel = when (startDay) {
        today -> todayLabel
        yesterday -> yesterdayLabel
        else -> DateFormats.WEEKDAY.format(
            java.time.Instant.ofEpochMilli(startUtcMillis)
                .atZone(java.time.ZoneId.systemDefault())
        )
    }
    val start = clock.format(
        java.time.Instant.ofEpochMilli(startUtcMillis)
            .atZone(java.time.ZoneId.systemDefault())
    )
    val end = clock.format(
        java.time.Instant.ofEpochMilli(endUtcMillis)
            .atZone(java.time.ZoneId.systemDefault())
    )
    return "$dayLabel \u00b7 $start\u2013$end"
}

/** E1: localized headlne for a grid cell's empty/gap/past/now states. */
@Composable
internal fun gridCellHeadlineUi(
    cell: GridCell,
    nowUtcMillis: Long,
    use24Hour: Boolean
): String = when {
    cell.isGap -> stringResource(R.string.guide_grid_no_program)
    nowUtcMillis < cell.startUtcMillis ->
        formatTimeRange(cell.startUtcMillis, cell.endUtcMillis, use24Hour)
    nowUtcMillis >= cell.endUtcMillis ->
        stringResource(R.string.guide_ended) + " · " +
            formatTimeRange(cell.startUtcMillis, cell.endUtcMillis, use24Hour)
    else -> stringResource(R.string.guide_on_now) + " · " +
        (remainingLabelUi(cell.endUtcMillis - nowUtcMillis)
            ?: stringResource(R.string.guide_ending))
}

/** E1: localized detail meta line for the selected Guide cell. */
@Composable
internal fun gridDetailMetaUi(
    channelName: String,
    cell: GridCell,
    nowUtcMillis: Long,
    use24Hour: Boolean
): String {
    val whenLabel = if (!cell.isGap && nowUtcMillis < cell.startUtcMillis) {
        val range = formatTimeRange(cell.startUtcMillis, cell.endUtcMillis, use24Hour)
        val starts = startsInLabelUi(cell.startUtcMillis - nowUtcMillis)
        if (cell.startUtcMillis - nowUtcMillis <= 0L) {
            "$range · ${stringResource(R.string.guide_starting_now)}"
        } else {
            "$range · ${stringResource(R.string.guide_starts_label, starts)}"
        }
    } else {
        gridCellHeadlineUi(cell, nowUtcMillis, use24Hour)
    }
    return listOfNotNull(
        channelName.takeIf { it.isNotBlank() },
        whenLabel,
        cell.category?.trim()?.takeIf { it.isNotBlank() }
    ).joinToString(" · ")
}

