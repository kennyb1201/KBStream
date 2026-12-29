package com.kennyb1201.kbstream.ui.components

import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.settings.AppLanguage
import java.util.Locale

/**
 * One resource-backed definition site for the shared watched-menu and
 * unavailable/destructive/more-actions templates (Actor Batch E).
 *
 * Actor, Detail, Home and every other long-press menu consume these helpers
 * through [watchedMenuLabel], [watchedMenuDescription], the shared label bundle
 * and `KBSemantics`. Pure JVM tests get the English fallback when no
 * Application context is configured.
 */
internal object PosterMenuText {

    private fun string(id: Int, fallback: String, vararg args: Any): String {
        val context = AppLanguage.configuredContext()
        if (context != null) {
            val localized = runCatching { AppLanguage.localizedContext(context) }
                .getOrDefault(context)
            val value = runCatching {
                if (args.isEmpty()) localized.getString(id)
                else localized.getString(id, *args)
            }.getOrNull()
            if (value != null) return value
        }
        return if (args.isEmpty()) {
            fallback
        } else {
            String.format(Locale.US, fallback, *args)
        }
    }

    fun watchedLabel(isWatched: Boolean, mediaType: String?): String = when {
        isSeriesType(mediaType) && isWatched ->
            string(
                R.string.detail_mark_entire_series_as_unwatched,
                "Mark Entire Series as Unwatched"
            )
        isSeriesType(mediaType) ->
            string(
                R.string.detail_mark_entire_series_as_watched,
                "Mark Entire Series as Watched"
            )
        isWatched ->
            string(R.string.detail_mark_as_unwatched, "Mark as Unwatched")
        else ->
            string(R.string.detail_mark_as_watched, "Mark as Watched")
    }

    fun watchedDescription(isWatched: Boolean, mediaType: String?): String = when {
        isSeriesType(mediaType) && isWatched ->
            string(
                R.string.detail_clear_every_season_on_this_device_and,
                "Clear every season on this device and your trackers"
            )
        isSeriesType(mediaType) ->
            string(
                R.string.menu_mark_every_season_watched,
                "Mark every season watched on this device and your trackers"
            )
        isWatched ->
            string(
                R.string.app_clear_watched_status_on_this_device_and,
                "Clear watched status on this device and Simkl"
            )
        else ->
            string(
                R.string.home_show_this_title_as_watched,
                "Show this title as watched"
            )
    }

    fun moreActions(): String = string(R.string.menu_more_actions, "More actions")

    fun unavailable(label: String): String =
        string(R.string.menu_action_unavailable, "%1\$s (unavailable)", label)

    fun destructive(label: String): String =
        string(R.string.menu_action_destructive, "%1\$s (destructive)", label)

    fun unavailableSuffix(): String =
        string(R.string.menu_action_unavailable_suffix, "unavailable")

    fun pickerEpisodeLabels(): com.kennyb1201.kbstream.ui.player.PickerEpisodeMenuLabels =
        com.kennyb1201.kbstream.ui.player.PickerEpisodeMenuLabels(
            markEpisode = string(R.string.detail_mark_as_watched, "Mark as Watched"),
            unmarkEpisode = string(R.string.detail_mark_as_unwatched, "Mark as Unwatched"),
            markPrevious = string(
                R.string.detail_mark_previous_as_watched,
                "Mark Previous as Watched"
            ),
            unmarkPrevious = string(
                R.string.detail_mark_previous_as_unwatched,
                "Mark Previous as Unwatched"
            ),
            markSeason = string(R.string.detail_mark_season_as_watched, "Mark Season as Watched"),
            unmarkSeason = string(
                R.string.detail_mark_season_as_unwatched,
                "Mark Season as Unwatched"
            ),
            markSeries = string(
                R.string.detail_mark_entire_series_as_watched,
                "Mark Entire Series as Watched"
            ),
            unmarkSeries = string(
                R.string.detail_mark_entire_series_as_unwatched,
                "Mark Entire Series as Unwatched"
            ),
            markSeriesDescription = string(
                R.string.detail_every_season_at_once_not_just_this,
                "Every season at once, not just this one"
            ),
            unmarkSeriesDescription = string(
                R.string.detail_clear_every_season_on_this_device_and,
                "Clear every season on this device and your trackers"
            )
        )
}
