package com.kennyb1201.kbstream.ui.home

import android.content.Context
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.settings.AppLanguage
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

/**
 * The date arithmetic behind the up-next and upcoming rails.
 *
 * Extracted from HomeViewModel: these only ever read strings and
 * return dates, timestamps or labels, so they need none of the
 * class's state and can be checked on their own.
 */

/**
 * Batch B4: milliseconds until the next local midnight, at least one second so
 * a ticker can never spin on a clock that lands exactly on the boundary. Shared
 * by Home's Upcoming rebuild and Calendar's cached-month rollover.
 */
internal fun untilNextLocalMidnightMs(
    nowMs: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault()
): Long {
    val nextMidnight = java.time.Instant.ofEpochMilli(nowMs)
        .atZone(zone)
        .toLocalDate()
        .plusDays(1)
        .atStartOfDay(zone)
        .toInstant()
        .toEpochMilli()
    return (nextMidnight - nowMs).coerceAtLeast(1_000L)
}

internal fun parseTimestampMillis(
    value: String?
): Long {

    return try {

        OffsetDateTime
            .parse(value)
            .toInstant()
            .toEpochMilli()

    } catch (_: Exception) {
        0L
    }
}

internal fun isWithinDays(
    dateStr: String,
    days: Int
): Boolean {

    return try {

        val date =
            LocalDate.parse(
                dateStr
            )

        val today =
            LocalDate.now()

        val diff =
            ChronoUnit.DAYS.between(
                date,
                today
            )

        diff in 0..days.toLong()

    } catch (_: Exception) {
        false
    }
}

/**
 * Whether an episode's air date proves it has already aired.
 *
 * TMDB's episode dates are a CALENDAR DAY with no time of day, and for most
 * series that day is the evening it airs - not midnight. So a date that merely
 * EQUALS today proves nothing about availability: the episode can be fifteen
 * hours away. Treating it as aired is what put a show into Continue Watching at
 * 00:00 on its air date, offering an episode that is not out yet (reported as
 * "shows show up in continue watching at 12am the day they release but they
 * don't actually air til later in the night"). Only a date in the PAST proves
 * an episode has aired.
 *
 * The cost is deliberate and one-sided: an episode that aired late tonight is
 * offered from tomorrow rather than from midnight tonight, because this path
 * has no time of day to test against. An episode that has not aired yet is the
 * Upcoming rail's business, where [formatAirDateLabel] still labels it "Today"
 * - and [AirDateCorrection.nextAiring] counts today as still to come, so the
 * card is there.
 *
 * Blank and unparseable dates stay "aired": failing open must never hide a
 * show whose date is simply missing, and this rule is only ever a reason to
 * WITHHOLD an episode when the date says so.
 *
 * [today] is injectable so the boundary can be tested without a clock; every
 * caller in the app takes the default.
 */
internal fun isAiredOrUnknown(
    airDate: String?,
    today: LocalDate = LocalDate.now()
): Boolean {

    if (
        airDate.isNullOrBlank()
    ) {
        return true
    }

    return try {

        LocalDate
            .parse(airDate)
            .isBefore(today)

    } catch (_: Exception) {
        true
    }
}

/**
 * Whether an air date PROVES an episode has aired, for the one decision that
 * offers it as Continue Watching's next-up target (spec 2026-11-30).
 *
 * Deliberately stricter than [isAiredOrUnknown], and deliberately not a
 * replacement for it. That function fails OPEN because it also feeds the
 * Upcoming rail and the hide/show decisions, where a missing date must never
 * hide a show. Here the fail-open was the bug: Animal Control's S5E13 carries
 * no air date, so the walk certified it as watchable and offered it three
 * episodes ahead of where the viewer was (while E10-E12 were still weeks out).
 *
 * Every non-answer is false: blank, unparseable, today (TMDB dates are a
 * calendar day, and the episode can be hours away), a future date, and the
 * epoch sentinel some mirrors use for "no date" - a literal 1970-01-01 is an
 * absence, not a 1970 air date. The reader is [isAiredOrUnknown]'s opposite
 * posture on purpose: no evidence is not evidence of watchability.
 *
 * [today] is injectable so the boundary can be tested without a clock.
 */
internal fun isKnownAired(
    airDate: String?,
    today: LocalDate = LocalDate.now()
): Boolean {

    val value =
        airDate
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return false

    val date =
        try {
            LocalDate.parse(value)
        } catch (_: Exception) {
            return false
        }

    // F0, spec 2026-11-30: the app's own season listing hands E13 a null date,
    // not the epoch. Kept anyway so a mirror that renders an absent date as
    // 1970-01-01 cannot pass a real 1970 air date off as evidence.
    if (date == LocalDate.of(1970, 1, 1)) {
        return false
    }

    return date.isBefore(today)
}

internal fun hasKnownAirDateSchedule(airDate: String?): Boolean {

    val value =
        airDate
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return false

    val date =
        try {
            LocalDate.parse(value)
        } catch (_: Exception) {
            return false
        }

    if (date == LocalDate.of(1970, 1, 1)) return false

    return true
}

internal fun parseReleaseDate(raw: String): LocalDate? {

    return runCatching {
        OffsetDateTime.parse(raw).toLocalDate()
    }.recoverCatching {
        LocalDate.parse(raw)
    }.getOrNull()
}

internal fun parseTmdbAirDate(raw: String?): Long? {
    val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return try {
        LocalDate.parse(value)
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
    } catch (_: DateTimeParseException) {
        null
    } catch (_: Exception) {
        null
    }
}

/**
 * Batch D: the air-date label's semantic kind. Logic branches on this enum,
 * never on a rendered display string; a translated label can therefore never
 * change whether a premiere shows TODAY or whether the hero repeats its date.
 */
internal enum class AirDateLabelKind {
    TODAY,
    TOMORROW,
    IN_DAYS,
    DATE,
    TBA
}

/** One air-date label: its kind, the resolved date, and the relative day count. */
internal data class AirDateDescriptor(
    val kind: AirDateLabelKind,
    val date: LocalDate? = null,
    val days: Int = 0
)

internal fun isRelativeAirDate(kind: AirDateLabelKind?): Boolean =
    kind == AirDateLabelKind.TODAY ||
        kind == AirDateLabelKind.TOMORROW ||
        kind == AirDateLabelKind.IN_DAYS

/**
 * The pure air-date classification, with an injectable clock so callers and
 * tests can pin the day boundary without a device clock.
 */
internal fun airDateLabel(
    raw: String?,
    today: LocalDate = LocalDate.now(ZoneId.systemDefault())
): AirDateDescriptor {
    val value = raw?.trim()?.takeIf { it.isNotEmpty() }
        ?: return AirDateDescriptor(AirDateLabelKind.TBA)
    return try {
        val date = LocalDate.parse(value)
        val days = ChronoUnit.DAYS.between(today, date).toInt()
        when {
            days == 0 -> AirDateDescriptor(AirDateLabelKind.TODAY, date, days)
            days == 1 -> AirDateDescriptor(AirDateLabelKind.TOMORROW, date, days)
            days in 2..6 -> AirDateDescriptor(AirDateLabelKind.IN_DAYS, date, days)
            else -> AirDateDescriptor(AirDateLabelKind.DATE, date, days)
        }
    } catch (_: Exception) {
        AirDateDescriptor(AirDateLabelKind.TBA)
    }
}

/**
 * Renders [descriptor] through string resources in the active App Language.
 *
 * English fallbacks keep the pure JVM helpers usable without a configured
 * Android context (the app always supplies one at runtime).
 */
internal fun formatAirDateLabel(
    descriptor: AirDateDescriptor,
    context: Context? = AppLanguage.configuredContext()
): String {
    val kind = descriptor.kind
    val localized = context?.let { base ->
        runCatching { AppLanguage.localizedContext(base) }.getOrNull() ?: base
    }
    return when (kind) {
        AirDateLabelKind.TODAY ->
            localized?.getString(R.string.air_date_today) ?: AirDateEnglish.TODAY
        AirDateLabelKind.TOMORROW ->
            localized?.getString(R.string.air_date_tomorrow) ?: AirDateEnglish.TOMORROW
        AirDateLabelKind.IN_DAYS ->
            localized?.resources?.getQuantityString(
                R.plurals.air_date_in_days,
                descriptor.days,
                descriptor.days
            ) ?: AirDateEnglish.inDays(descriptor.days)
        AirDateLabelKind.DATE -> {
            val date = descriptor.date
            if (date == null) {
                localized?.getString(R.string.air_date_tba) ?: AirDateEnglish.TBA
            } else {
                val locale = localized?.let { AppLanguage.displayLocale(it) }
                    ?: AppLanguage.currentDisplayLocale()
                date.format(
                    java.time.format.DateTimeFormatter.ofPattern("EEE, MMM d", locale)
                )
            }
        }
        AirDateLabelKind.TBA ->
            localized?.getString(R.string.air_date_tba) ?: AirDateEnglish.TBA
    }
}

/** Legacy one-argument form: classifies against today, then renders. */
internal fun formatAirDateLabel(raw: String?): String =
    formatAirDateLabel(airDateLabel(raw))

private object AirDateEnglish {
    const val TODAY = "Today"
    const val TOMORROW = "Tomorrow"
    const val TBA = "Date TBA"
    fun inDays(days: Int): String = if (days == 1) "In 1 day" else "In $days days"
}

/**
 * Whether an episode identity is PROVEN unaired by an air record.
 *
 * The clean form of [trackerCardNamesUnairedEpisode]'s test, with the card and
 * the air record taken apart into their own fields so the rule can be read and
 * tested on its own.
 *
 * The proof is deliberately narrow. The air record must name the SAME episode
 * the card does, and that date must be today or later: an episode that has not
 * aired cannot have been completed, so no completion the viewer has can be for
 * it. A record for a different episode proves nothing about this one - which is
 * the whole point, because a show's "next episode to air" is a fact about the
 * SHOW, and a card for an episode the viewer already finished carries it too.
 *
 * A missing or unparseable date is not a proof either: [today] is the caller's,
 * so the answer does not drift with the clock inside one pass.
 */
internal fun episodeProvablyUnaired(
    cardSeason: Int?,
    cardEpisode: Int?,
    airSeason: Int?,
    airEpisode: Int?,
    airDate: String?,
    today: LocalDate
): Boolean {
    val airDay =
        episodeOwnAirEpochDay(
            cardSeason = cardSeason,
            cardEpisode = cardEpisode,
            airSeason = airSeason,
            airEpisode = airEpisode,
            airDate = airDate
        ) ?: return false

    return airDay >= today.toEpochDay()
}

/**
 * The air day of the episode a card NAMES, when the air record names that same
 * episode (spec 2026-11-16).
 *
 * The identity half of [episodeProvablyUnaired] on its own, so a surface that has
 * to ask the question again later - the home-screen widget's carried-forward rows,
 * which keep a tracker card past the publish that created it - can compare the day
 * to ITS OWN `today` instead of re-deciding which episodes the record describes.
 * The pair must match exactly: a show's "next episode to air" is a fact about the
 * show, and a card for the episode just finished carries it too.
 *
 * Null when nothing is proven: no card pair, an air record for a different
 * episode, or a date that does not parse.
 */
internal fun episodeOwnAirEpochDay(
    cardSeason: Int?,
    cardEpisode: Int?,
    airSeason: Int?,
    airEpisode: Int?,
    airDate: String?
): Long? {
    val season = cardSeason?.takeIf { it > 0 } ?: return null
    val episode = cardEpisode?.takeIf { it > 0 } ?: return null

    if (airSeason?.takeIf { it > 0 } != season) return null
    if (airEpisode?.takeIf { it > 0 } != episode) return null

    return runCatching {
        LocalDate.parse(airDate?.trim())
    }.getOrNull()?.toEpochDay()
}
