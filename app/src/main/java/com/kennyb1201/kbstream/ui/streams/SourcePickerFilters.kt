package com.kennyb1201.kbstream.ui.streams

import android.content.Context
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.addon.KidsStreamSanitizer
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.badges.StreamBadge
import com.kennyb1201.kbstream.data.debrid.TorBoxCachedBadges
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.domain.streamengine.StreamKey
import com.kennyb1201.kbstream.domain.streamengine.StreamRanker

/**
 * SourcePicker Batch F: the list algebra shared by TV, phone and the in-player
 * picker. A tab is the All list filtered by add-on before these controls run;
 * this object only narrows or reorders the rows that tab already contains.
 *
 * Every filter keeps the original row object, so identity, badges and the
 * focused row's key survive filtering and arrival churn. Clearing restores the
 * input order unchanged.
 */
internal enum class PickerQualityFilter(val label: String, val labelRes: Int = 0) {
    ALL(""),
    UHD("2160p", R.string.streams_quality_uhd),
    FHD("1080p", R.string.streams_quality_fhd),
    HD("720p", R.string.streams_quality_hd),
    SD("480p", R.string.streams_quality_sd);

    fun matches(stream: Stream): Boolean {
        val rank = StreamRanker.resolutionRank(stream)
        return when (this) {
            ALL -> true
            UHD -> rank == 5
            FHD -> rank == 3
            HD -> rank == 2
            SD -> rank <= 1
        }
    }
}

internal enum class PickerLanguageFilter(val labelRes: Int = 0) {
    ALL,
    PREFERRED,
    OTHER(R.string.streams_language_other);

    fun matches(stream: Stream, preferredLanguage: String): Boolean {
        val tier = StreamRanker.languageClass(stream, preferredLanguage)
        return when (this) {
            ALL -> true
            PREFERRED -> tier >= StreamRanker.LANG_DUB
            OTHER -> tier < StreamRanker.LANG_DUB
        }
    }
}

internal enum class PickerSizeFilter(val label: String, val labelRes: Int = 0) {
    ALL(""),
    SMALL("Small", R.string.streams_size_small),
    LARGE("Large", R.string.streams_size_large);

    fun matches(stream: Stream): Boolean {
        val gb = StreamRanker.sizeGb(stream) ?: return false
        return when (this) {
            ALL -> true
            SMALL -> gb < 1.0
            LARGE -> gb >= 1.0
        }
    }
}

internal enum class PickerSortFilter(val label: String, val labelRes: Int = 0) {
    RANKED("Default order", R.string.streams_sort_default),
    QUALITY("Resolution", R.string.streams_sort_quality),
    SIZE("Size", R.string.streams_sort_size),
    SEEDERS("Seeders", R.string.streams_sort_seeders),
    NAME("A-Z", R.string.streams_sort_name)
}

internal data class SourcePickerFilterState(
    val query: String = "",
    val quality: PickerQualityFilter = PickerQualityFilter.ALL,
    val language: PickerLanguageFilter = PickerLanguageFilter.ALL,
    val cachedOnly: Boolean = false,
    val size: PickerSizeFilter = PickerSizeFilter.ALL,
    val sort: PickerSortFilter = PickerSortFilter.RANKED,
    val reverse: Boolean = false
) {
    val hasFilters: Boolean
        get() = query.isNotBlank() ||
            quality != PickerQualityFilter.ALL ||
            language != PickerLanguageFilter.ALL ||
            cachedOnly ||
            size != PickerSizeFilter.ALL

    val isActive: Boolean
        get() = hasFilters || sort != PickerSortFilter.RANKED || reverse

    fun summary(preferredLanguage: String, context: Context? = null): String {
        val res = context?.let { AppLanguage.localizedContext(it) }
        val parts = mutableListOf<String>()
        if (query.isNotBlank()) parts += query.trim()
        if (quality != PickerQualityFilter.ALL) {
            parts += res?.getString(quality.labelRes) ?: quality.label
        }
        if (language != PickerLanguageFilter.ALL) {
            parts += if (language == PickerLanguageFilter.PREFERRED) {
                if (context != null) pickerLanguageName(context, preferredLanguage)
                else AppLanguage.filterLanguageName(preferredLanguage)
            } else {
                res?.getString(language.labelRes) ?: "Other"
            }
        }
        if (cachedOnly) {
            parts += res?.getString(R.string.streams_filter_cached) ?: TorBoxCachedBadges.BADGE_NAME
        }
        if (size != PickerSizeFilter.ALL) {
            parts += res?.getString(size.labelRes) ?: size.label
        }
        if (sort != PickerSortFilter.RANKED) {
            parts += res?.getString(sort.labelRes) ?: sort.label
        }
        if (reverse) parts += "\u2193"
        return parts.joinToString(" \u00b7 ")
    }
}

internal object SourcePickerFilters {

    /** SourcePicker Batch I1's publish-side cap; F5 paints the count before it lands. */
    const val MAX_ROWS = 200

    fun indices(
        streams: List<Stream>,
        state: SourcePickerFilterState,
        preferredLanguage: String,
        addonOf: (Stream) -> String? = { it.addonName }
    ): List<Int> {
        if (streams.isEmpty()) return emptyList()
        val queryTokens = state.query
            .trim()
            .lowercase()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
        val indexed = streams.withIndex().filter { (_, stream) ->
            if (state.quality != PickerQualityFilter.ALL && !state.quality.matches(stream)) {
                return@filter false
            }
            if (state.language != PickerLanguageFilter.ALL &&
                !state.language.matches(stream, preferredLanguage)
            ) {
                return@filter false
            }
            if (state.cachedOnly && !TorBoxCachedBadges.isCachedProven(stream)) {
                return@filter false
            }
            if (state.size != PickerSizeFilter.ALL && !state.size.matches(stream)) {
                return@filter false
            }
            if (queryTokens.isNotEmpty()) {
                val haystack = listOfNotNull(
                    stream.name,
                    stream.title,
                    stream.description,
                    stream.addonName,
                    addonOf(stream),
                    stream.behaviorHints?.filename
                ).joinToString(" ").lowercase()
                if (queryTokens.any { token -> token !in haystack }) return@filter false
            }
            true
        }
        val comparator: Comparator<IndexedValue<Stream>>? = when (state.sort) {
            PickerSortFilter.RANKED -> null
            PickerSortFilter.QUALITY -> compareByDescending<IndexedValue<Stream>> {
                StreamRanker.resolutionRank(it.value)
            }.thenByDescending { StreamRanker.sizeGb(it.value) ?: -1.0 }
            PickerSortFilter.SIZE -> compareByDescending<IndexedValue<Stream>> {
                StreamRanker.sizeGb(it.value) ?: -1.0
            }
            PickerSortFilter.SEEDERS -> compareByDescending<IndexedValue<Stream>> {
                StreamRanker.seeders(it.value) ?: -1
            }
            PickerSortFilter.NAME -> compareBy<IndexedValue<Stream>> {
                StreamRanker.labelOf(it.value).lowercase()
            }
        }
        val ordered = if (comparator == null) indexed else indexed.sortedWith(comparator)
        val finalOrder = if (state.reverse) ordered.reversed() else ordered
        return finalOrder.map { it.index }
    }

    fun apply(
        streams: List<Stream>,
        state: SourcePickerFilterState,
        preferredLanguage: String,
        addonOf: (Stream) -> String? = { it.addonName }
    ): List<Stream> {
        if (!state.isActive) return streams
        return indices(streams, state, preferredLanguage, addonOf).map { streams[it] }
    }

    fun takeCapped(streams: List<Stream>): List<Stream> =
        if (streams.size > MAX_ROWS) streams.take(MAX_ROWS) else streams
}

/**
 * SourcePicker Batch F3/F6: what a row proves itself, plus the two marks the
 * list can show without opening diagnostics.
 *
 * Batch H copy debt: filter/sort/search labels, cached indicator, cap/hidden
 * counts, the autoplay and last-picked mark labels, and the tab-sum explanation
 * are named here and on the surfaces for Batch H to extract.
 */
internal object SourcePickerDerived {

    const val AUTOPLAY_MARK_LABEL = "Autoplay starts here"
    const val LAST_PICKED_MARK_LABEL = "Last picked"

    fun addonLabel(stream: Stream, fallback: String? = null): String? =
        stream.addonName?.takeIf { it.isNotBlank() }
            ?: stream.addonNames.firstOrNull { it.isNotBlank() }
            ?: fallback?.takeIf { it.isNotBlank() }
            ?: stream.name?.takeIf { it.isNotBlank() }

    fun sameRow(first: Stream?, second: Stream?): Boolean {
        if (first == null || second == null) return false
        if (first === second) return true
        val key = first.sourceKey?.takeIf { it.isNotBlank() }
        return key != null && key == second.sourceKey
    }

    fun identityOf(stream: Stream): String? = StreamKey.of(stream)

    fun derivedBadges(
        stream: Stream,
        seedersLabel: (Int) -> String = { peers -> "$peers seeders" }
    ): List<StreamBadge> {
        val facts = KidsStreamSanitizer.derivedFacts(stream).toMutableList()
        StreamRanker.seeders(stream)?.takeIf { it > 0 }?.let { peers ->
            val label = seedersLabel(peers)
            if (facts.none { it.equals(label, ignoreCase = true) }) facts.add(label)
        }
        return facts.map { fact ->
            StreamBadge(
                name = fact,
                tagStyle = "filled",
                tagColor = "#26FFFFFF",
                textColor = "#FFE6EAF2",
                borderColor = "#40FFFFFF"
            )
        }
    }

    /**
     * SourcePicker Batch G4: Cached/proven chips paint first, then any other
     * proven chip; the rest keep their pack order. Every surface shares this
     * order so the wrapped row and TalkBack speak the same badges.
     */
    fun orderedForPaint(badges: List<StreamBadge>): List<StreamBadge> {
        if (badges.size < 2) return badges
        fun rank(badge: StreamBadge): Int = when {
            badge.proven && badge.name.equals(TorBoxCachedBadges.BADGE_NAME, ignoreCase = true) -> 0
            badge.proven -> 1
            else -> 2
        }
        return badges.sortedWith(compareBy { rank(it) })
    }

    fun badgesFor(
        stream: Stream,
        base: List<StreamBadge>,
        autoplayPick: Boolean,
        lastPicked: Boolean,
        autoplayLabel: String = AUTOPLAY_MARK_LABEL,
        lastPickedLabel: String = LAST_PICKED_MARK_LABEL,
        seedersLabel: (Int) -> String = { peers -> "$peers seeders" }
    ): List<StreamBadge> {
        // A configured custom badge pack replaces the default facts. When no
        // custom chip is attached (no pack, or this row matched none), fall
        // back to the default derived chips added for the picker.
        val hasCustom = base.any { badge ->
            !(badge.proven && badge.name.equals(TorBoxCachedBadges.BADGE_NAME, ignoreCase = true))
        }
        val combined = buildList {
            addAll(base)
            if (!hasCustom) addAll(derivedBadges(stream, seedersLabel))
            if (autoplayPick) {
                add(
                    StreamBadge(
                        name = autoplayLabel,
                        tagStyle = "filled",
                        tagColor = "#33E6B450",
                        textColor = "#FFE6B450",
                        borderColor = "#80E6B450"
                    )
                )
            }
            if (lastPicked) {
                add(
                    StreamBadge(
                        name = lastPickedLabel,
                        tagStyle = "filled",
                        tagColor = "#33E6EAF2",
                        textColor = "#FFE6EAF2",
                        borderColor = "#80E6EAF2"
                    )
                )
            }
        }
        return orderedForPaint(
            combined
                .filter { it.name.isNotBlank() }
                .distinctBy { it.name.trim().lowercase() }
        )
    }

    /** Batch H copy debt: the plain cap/hidden phrase painted beside the count. */
    fun countDetail(shown: Int, hidden: Int, context: Context? = null): String? {
        if (hidden <= 0) return null
        if (context != null) return pickerCountDetail(context, shown, hidden)
        val total = shown + hidden
        return "$shown of $total shown \u00b7 $hidden hidden"
    }
}
