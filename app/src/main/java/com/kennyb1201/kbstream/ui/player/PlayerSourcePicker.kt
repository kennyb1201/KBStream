package com.kennyb1201.kbstream.ui.player

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.addon.KidsStreamSanitizer
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.player.BingeGroupMemory
import com.kennyb1201.kbstream.data.player.SourcePickMemory
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.domain.streamengine.AutoplayPick
import com.kennyb1201.kbstream.domain.streamengine.DebridAddons
import com.kennyb1201.kbstream.ui.streams.PickerLanguageFilter
import com.kennyb1201.kbstream.ui.streams.PickerQualityFilter
import com.kennyb1201.kbstream.ui.streams.PickerSizeFilter
import com.kennyb1201.kbstream.ui.streams.PickerSortFilter
import com.kennyb1201.kbstream.ui.streams.SourcePickerDerived
import com.kennyb1201.kbstream.ui.streams.SourcePickerFilterState
import com.kennyb1201.kbstream.ui.streams.SourcePickerFilters
import com.kennyb1201.kbstream.ui.streams.pickerCount
import com.kennyb1201.kbstream.ui.streams.pickerLanguageName
import com.kennyb1201.kbstream.ui.streams.pickerLocalizedContext
import com.kennyb1201.kbstream.ui.streams.pickerSeedersLabel
import com.kennyb1201.kbstream.ui.theme.themeAccentColor

/**
 * SourcePicker Batch F4/F5/F6: shared in-player picker pieces for both engines.
 *
 * The in-player picker is the compact surface: one search field, one scrolling
 * chip row (quality / language / cached / size / sort / reverse / clear), and a
 * header that always names the row count and active filter instead of a bare
 * SOURCES label. Rows keep their original source index so selection, hash
 * resolution and external-link handling are unchanged.
 *
 * Batch H copy debt: filter/sort labels, the cached-only indicator, cap/hidden
 * counts and the autoplay/last-picked mark labels are named for Batch H.
 */
internal object PlayerSourcePicker {

    fun header(
        context: Context,
        base: String,
        shown: Int,
        total: Int,
        state: SourcePickerFilterState,
        cachedOnlySetting: Boolean,
        preferredLanguage: String
    ): String {
        val localized = pickerLocalizedContext(context)
        val parts = mutableListOf(base)
        if (shown == total) {
            parts += localized.resources.getQuantityString(
                R.plurals.streams_sources_count,
                shown,
                pickerCount(context, shown)
            )
        } else {
            parts += localized.getString(
                R.string.streams_count_detail,
                pickerCount(context, shown),
                pickerCount(context, total),
                pickerCount(context, (total - shown).coerceAtLeast(0))
            )
        }
        val summary = state.summary(preferredLanguage, context)
        if (summary.isNotBlank()) parts += summary
        if (cachedOnlySetting) {
            parts += localized.getString(R.string.settings_cached_sources_only)
        }
        return parts.joinToString(" \u00b7 ")
    }

    fun orderedIndices(
        sources: List<Stream>,
        state: SourcePickerFilterState,
        preferredLanguage: String,
        addonOf: (Stream) -> String?
    ): List<Int> = SourcePickerFilters.indices(sources, state, preferredLanguage, addonOf)

    fun addonLabel(stream: Stream, fallback: String?, kids: Boolean = false): String? {
        val raw = SourcePickerDerived.addonLabel(stream, fallback)
        return if (kids) KidsStreamSanitizer.safeLabel(raw, true) else raw
    }

    fun badgesFor(
        stream: Stream,
        base: List<com.kennyb1201.kbstream.data.badges.StreamBadge>,
        autoplayPick: Boolean,
        lastPicked: Boolean,
        context: Context? = null
    ): List<com.kennyb1201.kbstream.data.badges.StreamBadge> {
        if (context == null) {
            return SourcePickerDerived.badgesFor(stream, base, autoplayPick, lastPicked)
        }
        val localized = pickerLocalizedContext(context)
        return SourcePickerDerived.badgesFor(
            stream = stream,
            base = base,
            autoplayPick = autoplayPick,
            lastPicked = lastPicked,
            autoplayLabel = localized.getString(R.string.streams_autoplay_starts_here),
            lastPickedLabel = localized.getString(R.string.streams_last_picked),
            seedersLabel = { peers -> pickerSeedersLabel(context, peers) }
        )
    }

    fun lastPickedIdentity(
        context: Context,
        parentId: String,
        season: Int?,
        episode: Int?
    ): String? = if (parentId.isBlank()) {
        null
    } else {
        SourcePickMemory.lastPickedIdentity(context, parentId, season, episode)
    }

    fun autoplayPickIdentity(
        context: Context,
        sources: List<Stream>,
        season: Int?,
        episode: Int?,
        runtimeMinutes: Int?,
        parentId: String,
        preferredLanguage: String,
        addonOf: (Stream) -> String?
    ): String? {
        if (sources.isEmpty()) return null
        val binge = AutoplayPick.binge(
            memory = parentId.takeIf { it.isNotBlank() }?.let {
                BingeGroupMemory.recall(context, it)
            },
            handedGroup = null,
            handedAddon = null
        )
        val picked = runCatching {
            AutoplayPick.pick(
                context = context,
                remaining = sources,
                season = season,
                episode = episode,
                runtimeMinutes = runtimeMinutes,
                binge = binge,
                addonOf = addonOf,
                debridAddons = DebridAddons.forDevice(context),
                parentId = parentId.takeIf { it.isNotBlank() }
            )
        }.getOrNull() ?: return null
        return SourcePickMemory.identityOf(picked)
    }

    fun cachedOnlySetting(context: Context): Boolean =
        AppPreferences.getTorboxCachedOnly(context)
}

/**
 * One instance per activity's picker panel. It inserts itself above the list
 * once and shows/hides with SOURCE mode; the activity owns the state callback
 * and rebuilds its rows without reopening the panel.
 */
internal class PlayerSourceFilterBar(
    private val context: Context,
    container: ViewGroup,
    before: View,
    initial: SourcePickerFilterState,
    private val preferredLanguage: String,
    private val onChange: (SourcePickerFilterState) -> Unit
) {
    var state: SourcePickerFilterState = initial
        private set
    private val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        setPadding(0, 0, 0, dp(6))
    }
    private val localized = pickerLocalizedContext(context)
    private val search = EditText(context).apply {
        hint = localized.getString(R.string.settings_search_files)
        setSingleLine(true)
        textSize = 13f
        setTextColor(ContextCompat.getColor(context, R.color.kb_text_hi))
        setHintTextColor(ContextCompat.getColor(context, R.color.kb_text_lo))
        isFocusable = true
        isFocusableInTouchMode = true
    }
    private val chips = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private var syncing = false

    init {
        val index = container.indexOfChild(before)
        val params = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        if (index >= 0) container.addView(root, index, params) else container.addView(root, params)
        root.addView(
            search,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        }
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(3) }
        )
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (syncing) return
                val next = s?.toString().orEmpty()
                if (next != state.query) {
                    state = state.copy(query = next)
                    onChange(state)
                }
            }
        })
        rebuildChips()
    }

    fun show(newState: SourcePickerFilterState = state) {
        state = newState
        syncing = true
        if (search.text.toString() != state.query) {
            search.setText(state.query)
            search.setSelection(search.text.length)
        }
        syncing = false
        rebuildChips()
        root.visibility = View.VISIBLE
    }

    fun hide() {
        root.visibility = View.GONE
    }

    private fun rebuildChips() {
        chips.removeAllViews()
        val all = localized.getString(R.string.app_all)
        val cached = localized.getString(R.string.settings_cached_sources_only)
        val resolution = localized.getString(R.string.player_info_label_resolution)
        val language = localized.getString(R.string.player_info_label_language)
        val size = localized.getString(R.string.player_sub_size)
        val small = localized.getString(R.string.streams_size_small)
        val large = localized.getString(R.string.streams_size_large)
        val defaultSort = localized.getString(R.string.streams_sort_default)
        val preferred = pickerLanguageName(context, preferredLanguage)
        addChip(
            label = "$resolution: ${
                if (state.quality == PickerQualityFilter.ALL) all
                else localized.getString(state.quality.labelRes)
            }",
            selected = state.quality != PickerQualityFilter.ALL
        ) {
            val values = PickerQualityFilter.values()
            update(state.copy(quality = values[(state.quality.ordinal + 1) % values.size]))
        }
        addChip(
            label = "$language: ${
                when (state.language) {
                    PickerLanguageFilter.ALL -> all
                    PickerLanguageFilter.PREFERRED -> preferred
                    PickerLanguageFilter.OTHER -> localized.getString(R.string.streams_language_other)
                }
            }",
            selected = state.language != PickerLanguageFilter.ALL
        ) {
            val values = PickerLanguageFilter.values()
            update(state.copy(language = values[(state.language.ordinal + 1) % values.size]))
        }
        addChip(label = cached, selected = state.cachedOnly) {
            update(state.copy(cachedOnly = !state.cachedOnly))
        }
        addChip(
            label = "$size: ${
                when (state.size) {
                    PickerSizeFilter.ALL -> all
                    PickerSizeFilter.SMALL -> small
                    PickerSizeFilter.LARGE -> large
                }
            }",
            selected = state.size != PickerSizeFilter.ALL
        ) {
            val values = PickerSizeFilter.values()
            update(state.copy(size = values[(state.size.ordinal + 1) % values.size]))
        }
        val sortValue = when (state.sort) {
            PickerSortFilter.RANKED -> defaultSort
            PickerSortFilter.QUALITY -> resolution
            PickerSortFilter.SIZE -> size
            PickerSortFilter.SEEDERS -> localized.getString(R.string.streams_sort_seeders)
            PickerSortFilter.NAME -> localized.getString(R.string.streams_sort_name)
        }
        addChip(
            label = context.getString(R.string.settings_sort_label, sortValue),
            selected = state.sort != PickerSortFilter.RANKED
        ) {
            val values = PickerSortFilter.values()
            update(state.copy(sort = values[(state.sort.ordinal + 1) % values.size]))
        }
        addChip(
            label = if (state.reverse) "\u2193" else "\u2191",
            selected = state.reverse
        ) { update(state.copy(reverse = !state.reverse)) }
        if (state.isActive) {
            addChip(label = context.getString(R.string.app_clear), selected = false) {
                update(SourcePickerFilterState())
            }
        }
    }

    private fun update(next: SourcePickerFilterState) {
        state = next
        syncing = true
        if (search.text.toString() != next.query) {
            search.setText(next.query)
            search.setSelection(search.text.length)
        }
        syncing = false
        rebuildChips()
        onChange(state)
    }

    private fun addChip(label: String, selected: Boolean, onClick: () -> Unit) {
        val view = TextView(context).apply {
            text = if (selected) "\u2713 $label" else label
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(5), dp(10), dp(5))
            minHeight = dp(34)
            isFocusable = true
            isClickable = true
            setTextColor(
                if (selected) themeAccentColor(context)
                else ContextCompat.getColor(context, R.color.kb_text_hi)
            )
            setBackgroundResource(R.drawable.pill_chip_bg)
            setOnClickListener { onClick() }
        }
        chips.addView(
            view,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(4) }
        )
    }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density + 0.5f).toInt()
}
