package com.kennyb1201.kbstream.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.format.DateFormats
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Batch D: Compose-side rendering of an [AirDateDescriptor] through resources
 * in the App Language locale, so Calendar and Upcoming repaint together when
 * the language setting changes.
 */
@Composable
internal fun airDateLabelText(descriptor: AirDateDescriptor): String =
    when (descriptor.kind) {
        AirDateLabelKind.TODAY -> stringResource(R.string.air_date_today)
        AirDateLabelKind.TOMORROW -> stringResource(R.string.air_date_tomorrow)
        AirDateLabelKind.IN_DAYS -> pluralStringResource(
            R.plurals.air_date_in_days,
            descriptor.days,
            descriptor.days
        )
        AirDateLabelKind.DATE -> descriptor.date?.format(DateFormats.AIR_DATE)
            ?: stringResource(R.string.air_date_tba)
        AirDateLabelKind.TBA -> stringResource(R.string.air_date_tba)
    }

@Composable
internal fun airDateLabelText(
    kind: AirDateLabelKind?,
    dateIso: String?,
    fallback: String
): String {
    if (kind == null) return fallback
    val date = dateIso
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let { raw -> runCatching { LocalDate.parse(raw) }.getOrNull() }
    val today = LocalDate.now(ZoneId.systemDefault())
    val days = date?.let { ChronoUnit.DAYS.between(today, it).toInt() } ?: 0
    if (kind == AirDateLabelKind.IN_DAYS && date == null) return fallback
    return airDateLabelText(AirDateDescriptor(kind, date, days))
}
