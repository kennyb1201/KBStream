package com.kennyb1201.kbstream.ui.player

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.theme.themeAccentColor
import com.kennyb1201.kbstream.ui.streams.SourcePickerDerived
import com.kennyb1201.kbstream.ui.streams.bidiIsolate
import com.kennyb1201.kbstream.data.badges.StreamBadge
import com.kennyb1201.kbstream.data.settings.AppPreferences

data class PickerItem(
    val label: String,
    val isSelected: Boolean = false,
    val badges: List<StreamBadge> = emptyList(),
    /**
     * The episode still, for the episode picker's rows. Null on every other
     * row, where the thumbnail slot stays GONE.
     */
    val thumbnail: String? = null,
    /**
     * Art to fall back to when [thumbnail] is absent or dead - the title's own
     * poster, the same fallback `EpisodeCard` loads. Null leaves the still
     * empty rather than guessing at one.
     */
    val fallbackImageUrl: String? = null,
    /** The episode overview, drawn small under the title and capped at two lines. */
    val description: String? = null,
    /**
     * The episode's air date, already formatted for display (spec 2026-11-12).
     *
     * A field of its own rather than text appended to [label], because the date
     * must survive a long title: the row gives the label the remaining width and
     * lets it ellipsize, while the date keeps its own measured space. Null on
     * every non-episode row, and on an episode with no air date - the row then
     * draws no date at all, never a dangling separator.
     */
    val date: String? = null,
    /**
     * The episode's TMDB vote average - the crowd's rating, the same number the
     * episode cards print. Null on every non-episode row and on an episode TMDB
     * has no vote average for; the row then draws no chip.
     */
    val rating: Double? = null,
    /** The history already calls this episode watched: the row carries a check. */
    val watched: Boolean = false,
    /** An unaired episode: the UNAVAILABLE chip, and a press does nothing. */
    val unavailable: Boolean = false,
    /**
     * The episode on screen right now: the NOW PLAYING chip (spec 2026-11-12).
     *
     * The row also keeps the accent label - the chip is the at-a-glance mark a
     * viewer scanning the list needs, so the playing episode reads apart from
     * the watched check and from whichever row merely has focus.
     */
    val nowPlaying: Boolean = false,
    /**
     * The row's long-press action, when it has one (spec 2026-11-13).
     *
     * Only the episode picker's actionable rows pass it: the menu they open is
     * the episode menu, which is about one episode. Every other row - a source,
     * a track, the loading row, an unaired episode - leaves it null, and a
     * long-press there does nothing at all, exactly like a press.
     *
     * A long-press NEVER also fires [onClick]: the adapter's listener consumes
     * it, so holding OK on a row cannot start the episode by accident.
     */
    val onLongClick: (() -> Unit)? = null,
    /**
     * The season this chip stands for, on the season strip only (spec
     * 2026-11-30, F2.4). A rebind has to return the D-pad to the season the
     * viewer was browsing, not to the loaded one, and a position is not a
     * season: the number travels with the item.
     */
    val season: Int? = null,
    /** Batch B: false on kids source rows; no badge-pack image is fetched. */
    val allowBadgeImages: Boolean = true,
    /** SourcePicker Batch I3: painted busy state while a mint is in flight. */
    val busy: Boolean = false,
    /** SourcePicker Batch I4: queued/downloading/downloaded state on the row. */
    val downloadState: String? = null,
    /** SourcePicker Batch I4: painted long-press affordance on a source row. */
    val menuAffordance: Boolean = false,
    /** Batch H: stable row identity so in-place refreshes keep focus/scroll. */
    val key: String? = null,
    val onClick: () -> Unit
) {
    internal fun identity(): String = key ?: label
}

/**
 * What the subtitle picker paints as selected for its two action rows.
 *
 * Selected means "drawing now", never "remembered": the external file row is
 * selected only while the sidecar actually draws, and OFF is selected only
 * when neither an embedded/addon track nor the sidecar is drawing. This is the
 * one rule both engines call so exactly one row can carry the accent.
 */
internal data class SubtitlePickerSelection(
    val openFileSelected: Boolean,
    val offSelected: Boolean
)

internal fun subtitlePickerSelection(
    anyTrackSelected: Boolean,
    externalSubtitleActive: Boolean
): SubtitlePickerSelection = SubtitlePickerSelection(
    openFileSelected = externalSubtitleActive,
    offSelected = !anyTrackSelected && !externalSubtitleActive
)

/**
 * Native engine: the external file draws when the app renders its sidecar or
 * the selected text track is the sidecar track stamped at session creation.
 * A remembered URI by itself is not proof of drawing.
 */
internal fun nativeExternalSubtitleActive(
    sidecarRenderedByApp: Boolean,
    selectedTrackFormatIds: List<String?>
): Boolean = sidecarRenderedByApp || selectedTrackFormatIds.any { it == SIDECAR_TRACK_ID }

/**
 * MPV engine: the external file draws when the selected subtitle track is an
 * external track added by `sub-add`. A remembered URI with an embedded track
 * selected (or no track selected) is not proof of drawing.
 */
internal fun mpvExternalSubtitleActive(tracks: List<MpvPlayerView.Track>): Boolean =
    tracks.any { it.selected && it.external }

/** Native: the engine-armed sidecar track is represented by OPEN, not its own row. */
internal fun nativeSubtitleTrackListed(formatId: String?): Boolean =
    formatId != SIDECAR_TRACK_ID

/**
 * Provenance wins when an external sidecar and an embedded/addon track are
 * both flagged selected: OPEN owns the one selected mark, so the track row
 * must not paint a second one.
 */
internal fun subtitleTrackRowSelected(
    trackSelected: Boolean,
    externalSubtitleActive: Boolean
): Boolean = trackSelected && !externalSubtitleActive

/** Stable identity of an online search row across picker reopens. */
internal fun onlineSubtitleRowKey(fileId: Long, fileName: String): String =
    "online:$fileId:$fileName"

/** Stable identity of an addon subtitle row across picker reopens. */
internal fun addonSubtitleRowKey(url: String): String =
    "addon:${url.trim()}"

/** MPV: external tracks are represented by OPEN, not by duplicate track rows. */
internal fun mpvSubtitleTrackRows(tracks: List<MpvPlayerView.Track>): List<MpvPlayerView.Track> =
    tracks.filterNot { it.external }

/**
 * F5: one TalkBack sentence for a picker row: its name, badges/chips, and the
 * episode fields when present. The row's selected state rides the view's own
 * isSelected flag, which TalkBack appends to this description.
 */
internal fun pickerItemAccessibilityDescription(
    item: PickerItem,
    formattedRating: String? = null,
    ratingLabel: String = PickerAdapter.RATING_PLATE_LABEL,
    nowPlayingLabel: String = PickerAdapter.NOW_PLAYING_LABEL,
    unavailableLabel: String = PickerAdapter.UNAVAILABLE_LABEL
): String = buildList {
    item.label.trim().takeIf { it.isNotEmpty() }?.let(::add)
    // SourcePicker Batch G4: speak the same priority-ordered badge list the row
    // paints, so TalkBack never lists a badge that overflow dropped or reorders.
    SourcePickerDerived.orderedForPaint(item.badges)
        .map { it.name.trim() }
        .filter { it.isNotEmpty() }
        .forEach(::add)
    formattedRating?.trim()?.takeIf { it.isNotEmpty() }?.let { add("$ratingLabel $it") }
    if (item.nowPlaying) add(nowPlayingLabel)
    if (item.unavailable) add(unavailableLabel)
    item.date?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
    item.description?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
}.joinToString(", ")

/** Localized row sentence for the picker's merged TalkBack description. */
internal fun pickerItemAccessibilityDescription(
    context: Context,
    item: PickerItem,
    formattedRating: String? = null
): String = pickerItemAccessibilityDescription(
    item = item,
    formattedRating = formattedRating,
    ratingLabel = context.getString(R.string.player_picker_tmdb),
    nowPlayingLabel = context.getString(R.string.player_picker_now_playing),
    unavailableLabel = context.getString(R.string.player_picker_unavailable)
)

class PickerAdapter(
    private var items: List<PickerItem>
) : RecyclerView.Adapter<PickerAdapter.ViewHolder>() {

    private var recyclerView: RecyclerView? = null

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        this.recyclerView = recyclerView
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        if (this.recyclerView === recyclerView) this.recyclerView = null
    }

    /**
     * Replaces the rows in place (spec 2026-11-13, F2; Batch H3).
     *
     * The watched union's tracker legs land after the panel has painted, and
     * the episode menu repaints the row it touched - both change nothing but a
     * row's ✓. A fresh adapter would drop the focus and scroll the viewer is
     * sitting on, so both hand the new items to the SAME adapter: same holders,
     * same position, only the bound content changes.
     *
     * Batch H3: identity is [PickerItem.identity], and a focused row is found
     * back by that identity after the diff, while the first visible row keeps
     * its offset. A late addon/online arrival therefore inserts in place without
     * jumping the viewer or moving their focus to a different row.
     */
    fun submit(newItems: List<PickerItem>) {
        val old = items
        val recycler = recyclerView
        val focusedIdentity = focusedItemIdentity(recycler, old)
        val layout = recycler?.layoutManager as? androidx.recyclerview.widget.LinearLayoutManager
        val firstPosition = layout?.findFirstVisibleItemPosition()?.takeIf { it in old.indices }
        val firstIdentity = firstPosition?.let { old[it].identity() }
        val firstTop = firstPosition?.let { pos ->
            recycler?.findViewHolderForAdapterPosition(pos)?.itemView?.top
        }
        items = newItems
        // A watched-mark refresh changes a ✓ on a few rows. notifyDataSetChanged
        // rebound every visible one - re-setting four texts, re-issuing a Coil
        // load for the still, and re-inflating the whole chip row for a badge
        // set that did not change (see bindBadgeRow). The diff says which rows
        // actually changed, so the ✓ lands without dragging the rest of the
        // panel through a rebind.
        //
        // Contents are compared field by field because a [PickerItem] carries
        // click lambdas, and a lambda never equals itself across two builds - a
        // plain `==` would report every row changed and buy nothing.
        val diff = DiffUtil.calculateDiff(
            object : DiffUtil.Callback() {
                override fun getOldListSize(): Int = old.size

                override fun getNewListSize(): Int = newItems.size

                override fun areItemsTheSame(oldPosition: Int, newPosition: Int): Boolean =
                    old[oldPosition].identity() == newItems[newPosition].identity()

                override fun areContentsTheSame(oldPosition: Int, newPosition: Int): Boolean {
                    val before = old[oldPosition]
                    val after = newItems[newPosition]
                    return before.label == after.label &&
                        before.key == after.key &&
                        before.isSelected == after.isSelected &&
                        before.badges == after.badges &&
                        before.thumbnail == after.thumbnail &&
                        before.fallbackImageUrl == after.fallbackImageUrl &&
                        before.description == after.description &&
                        before.date == after.date &&
                        before.rating == after.rating &&
                        before.watched == after.watched &&
                        before.unavailable == after.unavailable &&
                        before.nowPlaying == after.nowPlaying &&
                        before.allowBadgeImages == after.allowBadgeImages &&
                        before.busy == after.busy &&
                        before.downloadState == after.downloadState &&
                        before.menuAffordance == after.menuAffordance
                }
            }
        )
        diff.dispatchUpdatesTo(this)
        if (recycler != null) {
            recycler.post {
                if (focusedIdentity != null) {
                    val newFocusIndex = items.indexOfFirst { it.identity() == focusedIdentity }
                    if (newFocusIndex >= 0) {
                        val holder = recycler.findViewHolderForAdapterPosition(newFocusIndex)
                        if (holder != null) holder.itemView.requestFocus()
                        else recycler.post {
                            recycler.findViewHolderForAdapterPosition(newFocusIndex)
                                ?.itemView
                                ?.requestFocus()
                        }
                    }
                } else if (firstIdentity != null && firstTop != null) {
                    val newFirst = items.indexOfFirst { it.identity() == firstIdentity }
                    val lm = recycler.layoutManager as? androidx.recyclerview.widget.LinearLayoutManager
                    if (newFirst >= 0 && lm != null) lm.scrollToPositionWithOffset(newFirst, firstTop)
                }
            }
        }
    }

    private fun focusedItemIdentity(recycler: RecyclerView?, old: List<PickerItem>): String? {
        val focused = recycler?.findFocus() ?: return null
        var current: View? = focused
        while (current != null) {
            if (current.parent === recycler) {
                val position = recycler.getChildViewHolder(current).bindingAdapterPosition
                if (position in old.indices) return old[position].identity()
                return null
            }
            current = current.parent as? View
        }
        return null
    }

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val label: TextView = view.findViewById(R.id.picker_item_label)
        val badges: LinearLayout = view.findViewById(R.id.picker_item_badges)
        val thumb: ImageView = view.findViewById(R.id.picker_item_thumb)
        val description: TextView = view.findViewById(R.id.picker_item_desc)
        val date: TextView = view.findViewById(R.id.picker_item_date)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.picker_item, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        val context = holder.itemView.context
        // Rows are inflated long after the activity's chrome walk. Reset the
        // background to the XML plate before re-walking so a recycled holder
        // cannot keep a previous theme's drawable, then let the shared walk
        // paint the current accent ring, ripple and surfaces.
        holder.itemView.setBackgroundResource(R.drawable.picker_item_bg)
        if (!com.kennyb1201.kbstream.FormFactor.isTv) {
            holder.itemView.minimumHeight = (48f * context.resources.displayMetrics.density + 0.5f).toInt()
        }
        // The watched mark rides the label: one row, one line, and the check
        // reads before the episode's own name rather than after it.
        val paintedLabel = if (item.watched) "\u2713 ${bidiIsolate(item.label)}" else bidiIsolate(item.label)
        holder.label.text = if (item.busy) {
            "$paintedLabel \u00b7 " + context.getString(R.string.download_toast_preparing)
        } else {
            paintedLabel
        }
        holder.itemView.alpha = if (item.busy) 0.62f else 1f
        holder.itemView.isSelected = item.isSelected
        // H5: the focus stop is the clickable row itself, never the inner
        // label. A focus ring on the label drew over the row plate and an OK
        // press there did not reach the row's click listener.
        holder.label.isFocusable = false
        holder.label.isFocusableInTouchMode = false
        holder.itemView.isFocusable = true
        holder.itemView.isFocusableInTouchMode = true
        holder.itemView.isClickable = true
        holder.label.isSelected = item.isSelected
        holder.label.setTextColor(
            if (item.isSelected) themeAccentColor(context)
            else ContextCompat.getColor(context, R.color.kb_text_hi)
        )
        holder.itemView.setOnClickListener { item.onClick() }
        // The long-press slot, and the clearing that has to go with it: a
        // RecyclerView hands holders between rows, so a row that HAS a menu
        // left its listener on the view the next row will use unless the null
        // case removes it. Returning true is what marks the press consumed, so
        // a hold never also picks the episode.
        val longClick = item.onLongClick
        if (longClick == null) {
            holder.itemView.setOnLongClickListener(null)
        } else {
            holder.itemView.setOnLongClickListener {
                longClick()
                true
            }
        }
        applyBadgePosition(
            holder,
            AppPreferences.getBadgesAboveFile(holder.itemView.context)
        )
        // The chips row carries the picker's own badges (a source's quality
        // chips) and, for an episode the episode list marks unavailable, the
        // UNAVAILABLE chip Detail's cards wear. Bodies of both kinds never mix:
        // no other row is ever unavailable.
        bindBadgeRow(holder.badges, item.badges, item.allowBadgeImages)
        // SourcePicker Batch I2: when bindBadgeRow reused the existing chip
        // views, only the extra chips are refreshed (no duplicate rating /
        // NOW PLAYING / UNAVAILABLE views across rebinds).
        clearExtraBadgeChips(holder.badges)
        // One fixed order for the three chips (F5): rating, then NOW PLAYING,
        // then UNAVAILABLE. Rating first because it is the number a viewer scans
        // a season for; NOW PLAYING next to the label it belongs to; UNAVAILABLE
        // last as the row's verdict. Each appends with the same gap, so any
        // combination of the three reads as one row of chips and never wraps
        // onto the title.
        bindRatingChip(holder.badges, item.rating)
        bindNowPlayingChip(holder.badges, item.nowPlaying)
        bindUnavailableChip(holder.badges, item.unavailable)
        bindStill(holder, item)
        bindDate(holder.date, item.date)
        bindDescription(
            holder.description,
            listOfNotNull(
                item.description?.takeIf { it.isNotBlank() },
                item.downloadState?.takeIf { it.isNotBlank() },
                "\u22EE".takeIf { item.menuAffordance }
            ).joinToString(" \u00b7 ").takeIf { it.isNotBlank() }
        )
        bindAccessibility(holder, item)
        retintPlayerChrome(holder.itemView, context)
    }

    /**
     * F5: the row is ONE TalkBack stop. Its content description carries the
     * source and its quality badges, while the badge chips and label are no
     * longer separate stops. The row's selected state is announced by
     * TalkBack from [PickerItem.isSelected] on the same node.
     */
    private fun bindAccessibility(holder: ViewHolder, item: PickerItem) {
        val rating = item.rating?.let {
            holder.itemView.context.getString(R.string.picker_rating_format, it)
        }
        holder.itemView.contentDescription = pickerItemAccessibilityDescription(
            holder.itemView.context,
            item,
            rating
        )
        holder.itemView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        holder.label.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        holder.badges.importantForAccessibility =
            View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        holder.thumb.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        holder.date.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        holder.description.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /**
     * Binds the air date beside the label, or hides the slot.
     *
     * Its own view, not part of the label's text: appended to the label, a long
     * episode title would ellipsize the DATE off the end - the one thing the row
     * must keep (S2). Beside it, the label takes what is left and cuts first.
     */
    private fun bindDate(date: TextView, value: String?) {
        val text = value?.trim().orEmpty()
        if (text.isEmpty()) {
            date.visibility = View.GONE
            date.text = null
            return
        }
        // The separator travels WITH the date, not with the title: a label line
        // is `S2E07 · Title · Nov 15, 2026`, and the dot has to survive whatever
        // the title does. In the label's own text, a long title would take it.
        date.text = date.context.getString(R.string.picker_date_dot, text)
        date.visibility = View.VISIBLE
    }

    /**
     * Loads the episode still, or hides the slot.
     *
     * The fallback is the title's own art, exactly the rule `EpisodeCard`
     * keeps, and a still that fails to load drops the slot rather than leaving
     * a broken box on the row: a row with no thumbnail still draws its title
     * and description.
     */
    private fun bindStill(holder: ViewHolder, item: PickerItem) {
        val url = item.thumbnail?.takeIf { it.isNotBlank() }
            ?: item.fallbackImageUrl?.takeIf { it.isNotBlank() }
        holder.thumb.visibility = View.GONE
        if (url == null) return
        holder.thumb.visibility = View.VISIBLE
        holder.thumb.load(url) {
            listener(onError = { _, _ -> holder.thumb.visibility = View.GONE })
        }
    }

    /** Draws the overview, or leaves the slot out entirely when there is none. */
    private fun bindDescription(view: TextView, description: String?) {
        val text = description?.trim().orEmpty()
        view.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        view.text = bidiIsolate(text)
    }

    /**
     * The UNAVAILABLE chip, drawn into the same row the source chips use.
     *
     * A plain chip rather than a [StreamBadge]: the episode list's unavailable
     * state is the app's own word about an unaired episode, not a provider's
     * tag with its own colours and art.
     */
    private fun clearExtraBadgeChips(row: LinearLayout) {
        fun isExtra(view: View) = view.tag == EXTRA_RATING_CHIP_TAG ||
            view.tag == EXTRA_NOW_CHIP_TAG ||
            view.tag == EXTRA_UNAVAILABLE_CHIP_TAG
        if (row.orientation != LinearLayout.VERTICAL) {
            for (index in row.childCount - 1 downTo 0) {
                if (isExtra(row.getChildAt(index))) row.removeViewAt(index)
            }
            return
        }
        for (lineIndex in 0 until row.childCount) {
            val line = row.getChildAt(lineIndex) as? LinearLayout ?: continue
            if (line.tag != BADGE_LINE_TAG) continue
            for (index in line.childCount - 1 downTo 0) {
                if (isExtra(line.getChildAt(index))) line.removeViewAt(index)
            }
        }
    }

    private fun bindUnavailableChip(row: LinearLayout, unavailable: Boolean) {
        if (!unavailable) return
        val context = row.context
        val density = context.resources.displayMetrics.density
        val chip = TextView(context).apply {
            tag = EXTRA_UNAVAILABLE_CHIP_TAG
            text = context.getString(R.string.player_picker_unavailable)
            textSize = 11f
            setTextColor(ContextCompat.getColor(context, R.color.kb_text_lo))
            typeface = runCatching {
                ResourcesCompat.getFont(context, R.font.inter_medium)
            }.getOrNull()
            setPadding((8 * density).toInt(), (3 * density).toInt(), (8 * density).toInt(), (3 * density).toInt())
            background = runCatching {
                ContextCompat.getDrawable(context, R.drawable.pill_chip_bg)
            }.getOrNull()
        }
        row.visibility = View.VISIBLE
        // With a gap, because it is no longer always the row's first chip (F5
        // puts the rating and NOW PLAYING before it); flush only when alone.
        val line = badgeLine(row)
        line.addView(
            chip,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                if (line.childCount > 0) marginStart = (BADGE_CHIP_GAP_DP * density).toInt()
            }
        )
    }

    /**
     * The NOW PLAYING chip: a filled accent plate, the one chip that is not a
     * neutral tag.
     *
     * It has to read at a glance against the two things it could be confused
     * with - the watched check, which prefixes the label, and the accent label
     * of the selected row - so it is a solid accent chip with void text rather
     * than outline or dim text, and it says the words, not a glyph.
     */
    private fun bindNowPlayingChip(row: LinearLayout, nowPlaying: Boolean) {
        if (!nowPlaying) return
        val context = row.context
        val density = context.resources.displayMetrics.density
        val chip = TextView(context).apply {
            tag = EXTRA_NOW_CHIP_TAG
            text = context.getString(R.string.player_picker_now_playing)
            textSize = 11f
            setTextColor(ContextCompat.getColor(context, R.color.kb_void))
            typeface = runCatching {
                ResourcesCompat.getFont(context, R.font.inter_medium)
            }.getOrNull()
            letterSpacing = 1f / 11f
            setPadding(
                (8 * density).toInt(),
                (3 * density).toInt(),
                (8 * density).toInt(),
                (3 * density).toInt()
            )
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = 11 * density
                setColor(themeAccentColor(context))
            }
        }
        row.visibility = View.VISIBLE
        val line = badgeLine(row)
        line.addView(
            chip,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                if (line.childCount > 0) marginStart = (BADGE_CHIP_GAP_DP * density).toInt()
            }
        )
    }

    override fun getItemCount() = items.size

    companion object {
        /**
         * Chip metrics lifted from the Compose StreamBadgeChip/StreamBadgeRow
         * (16dp art, 22dp chip, 11dp pill corners, 4dp gap, 11sp Inter
         * Medium label). The player strip and the streams picker show the same
         * badges one screen apart, so both rows have to measure the same.
         */
        /** Detail's own word for an episode that has not aired yet. */
        internal const val UNAVAILABLE_LABEL = "UNAVAILABLE"

        /** The playing episode's own mark, beside the accent label. */
        internal const val NOW_PLAYING_LABEL = "NOW PLAYING"

        /**
         * The plate's wording, unchanged from the episode cards (spec 2026-11-12)
         * - and the cards say TMDB now (spec audit 2026-11-18, Detail H1): the
         * value is TMDB's episode vote average, not an IMDb score.
         */
        internal const val RATING_PLATE_LABEL = "TMDB"

        /**
         * The View twin of Compose's EpisodeRatingChip (KBEpisodeTouch.kt:317).
         *
         * Same plate, same plate shape, same one-decimal score and the same
         * colours - read from the SAME constants (TmdbTint, KBShapeChip's 10dp,
         * KBTextHi) rather than re-typed here, because the two surfaces showing
         * one episode must not end up disagreeing about its number. The plate's
         * wording is the cards' wording too: the value is TMDB's vote average, so
         * the plate says TMDB (spec audit 2026-11-18, Detail H1).
         *
         * Null draws nothing at all - an episode without a vote average leaves
         * the row exactly as it was, with no gap for a chip that is not there.
         */
        fun bindRatingChip(row: LinearLayout, rating: Double?) {
            if (rating == null) return
            val context = row.context
            val density = context.resources.displayMetrics.density
            val plate = TextView(context).apply {
                text = context.getString(R.string.player_picker_tmdb)
                textSize = RATING_PLATE_SIZE_SP
                setTextColor(android.graphics.Color.BLACK)
                typeface = runCatching {
                    ResourcesCompat.getFont(context, R.font.inter_medium)
                }.getOrNull()
                letterSpacing = RATING_PLATE_TRACKING_EM
                setPadding(
                    (3 * density).toInt(),
                    (1 * density).toInt(),
                    (3 * density).toInt(),
                    (1 * density).toInt()
                )
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                    cornerRadius = RATING_PLATE_CORNER_DP * density
                    setColor(com.kennyb1201.kbstream.ui.components.TmdbTint.toArgb())
                }
            }
            val score = TextView(context).apply {
                // The card's own format call, so the two can never round or
                // localise one episode's number differently.
                text = context.getString(R.string.picker_rating_format, rating)
                textSize = RATING_SCORE_SIZE_SP
                setTextColor(com.kennyb1201.kbstream.ui.theme.KBTextHi.toArgb())
                typeface = runCatching {
                    ResourcesCompat.getFont(context, R.font.inter_regular)
                }.getOrNull()
            }
            val chip = LinearLayout(context).apply {
                tag = EXTRA_RATING_CHIP_TAG
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            chip.addView(plate)
            chip.addView(
                score,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = (RATING_SCORE_GAP_DP * density).toInt()
                }
            )
            row.visibility = View.VISIBLE
            val line = badgeLine(row)
            line.addView(
                chip,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    // The same gap the badge chips leave, so the rating reads as
                    // one of the row's chips and not as part of the last badge.
                    if (line.childCount > 0) marginStart = (BADGE_CHIP_GAP_DP * density).toInt()
                }
            )
        }

        private const val BADGE_IMAGE_HEIGHT_DP = 16
        private const val BADGE_CHIP_HEIGHT_DP = 22
        private const val BADGE_CHIP_GAP_DP = 4
        private const val BADGE_CHIP_CORNER_DP = 11
        private const val BADGE_LABEL_SIZE_SP = 11f

        /** 1sp of tracking at an 11sp label — TextView tracks in em, Compose in sp. */
        private const val BADGE_LABEL_TRACKING_EM = 1f / BADGE_LABEL_SIZE_SP

        /** Identifier for a wrapped horizontal line inside the vertical badge row. */
        private const val BADGE_LINE_TAG = "picker_badge_line"

        /** SourcePicker Batch I2: extra-chip tags so rebinds reuse the badge row. */
        private const val EXTRA_RATING_CHIP_TAG = "picker_extra_rating"
        private const val EXTRA_NOW_CHIP_TAG = "picker_extra_now_playing"
        private const val EXTRA_UNAVAILABLE_CHIP_TAG = "picker_extra_unavailable"

        /**
         * SourcePicker Batch G4: the in-player twin of Compose's FlowRow. The
         * outer badge row is vertical in picker_item.xml; chips are grouped into
         * whole horizontal lines that never cut a chip mid-way. Extra chips
         * (rating / NOW PLAYING / UNAVAILABLE) join the last line.
         */
        private fun newBadgeLine(row: LinearLayout): LinearLayout {
            val hadChild = row.childCount > 0
            val line = LinearLayout(row.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                tag = BADGE_LINE_TAG
            }
            if (hadChild) {
                line.setPadding(0, (BADGE_CHIP_GAP_DP * row.resources.displayMetrics.density).toInt(), 0, 0)
            }
            row.addView(
                line,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
            return line
        }

        private fun badgeLine(row: LinearLayout): LinearLayout {
            if (row.orientation != LinearLayout.VERTICAL) return row
            val last = row.getChildAt(row.childCount - 1) as? LinearLayout
            if (last != null && last.tag == BADGE_LINE_TAG) return last
            return newBadgeLine(row)
        }

        private fun badgeLineMaxWidthPx(row: LinearLayout): Int {
            val density = row.resources.displayMetrics.density
            val ownWidth = row.width - row.paddingLeft - row.paddingRight
            if (ownWidth > 0) return ownWidth
            // Before the first layout pass the panel width is not measured yet.
            // The picker panel is at most 420dp with 16dp padding each side and
            // the row adds 14dp each side; a phone is narrower and uses its own
            // screen width. Conservative by design: a chip wraps whole early
            // rather than being clipped.
            val screenDp = row.resources.configuration.screenWidthDp.toFloat()
            val availableDp = (minOf(screenDp, 420f) - 60f).coerceAtLeast(160f)
            return (availableDp * density).toInt()
        }

        // labelSmall (11sp Medium, 0.5sp tracking) and bodySmall (12sp) of the
        // app's typography, and KBShapeChip's 10dp, restated as View values.
        private const val RATING_PLATE_SIZE_SP = 11f
        private const val RATING_SCORE_SIZE_SP = 12f
        private const val RATING_PLATE_TRACKING_EM = 0.5f / RATING_PLATE_SIZE_SP
        private const val RATING_PLATE_CORNER_DP = 11

        /** EpisodeRatingChip's Arrangement.spacedBy(6.dp) between plate and score. */
        private const val RATING_SCORE_GAP_DP = 6

        /**
         * Puts the badge row above or below the file name.
         *
         * The item layout ships with the chips above the name (the default);
         * the "Badges above the file name" setting can move them under it. A
         * RecyclerView reuses holders, so this re-runs on every bind rather
         * than only when the layout is inflated -- the padding moves with the
         * row, since a header wants a gap under it and a footer wants one
         * above it.
         */
        fun applyBadgePosition(holder: ViewHolder, above: Boolean) {
            val parent = holder.badges.parent as? ViewGroup ?: return
            val target = if (above) 0 else parent.childCount - 1
            if (parent.indexOfChild(holder.badges) != target) {
                parent.removeView(holder.badges)
                parent.addView(holder.badges, target)
            }
            val density = holder.itemView.resources.displayMetrics.density
            val hPad = (14 * density).toInt()
            holder.badges.setPadding(
                hPad,
                (if (above) 10 * density else 0f).toInt(),
                hPad,
                (if (above) 0f else 8 * density).toInt()
            )
        }

        /**
         * Fills a horizontal LinearLayout with badge chips (hosted image art,
         * KB-style), mirroring the Compose StreamBadgeChip visuals.
         */
        fun bindBadgeRow(
            row: LinearLayout,
            badges: List<StreamBadge>,
            allowRemoteImages: Boolean = true
        ) {
            val ordered = SourcePickerDerived.orderedForPaint(badges)
            val maxLineWidth = badgeLineMaxWidthPx(row)
            // SourcePicker Batch I2: a rebind with the same badges, width and
            // image permission reuses the chip views (and therefore their Coil
            // loads) instead of rebuilding and re-requesting on every bind.
            val signature = buildString {
                append(allowRemoteImages)
                append('|').append(maxLineWidth)
                append('|').append(row.orientation)
                ordered.forEach { badge ->
                    append('|').append(badge.name)
                    append('~').append(badge.imageURL)
                    append('~').append(badge.tagStyle)
                    append('~').append(badge.tagColor)
                    append('~').append(badge.textColor)
                    append('~').append(badge.borderColor)
                    append('~').append(badge.proven)
                }
            }
            if (row.tag == signature) {
                row.visibility = if (badges.isEmpty() && row.childCount == 0) {
                    View.GONE
                } else {
                    View.VISIBLE
                }
                return
            }
            row.tag = signature
            row.removeAllViews()
            if (badges.isEmpty()) {
                row.visibility = View.GONE
                return
            }
            row.visibility = View.VISIBLE
            val context = row.context
            val density = context.resources.displayMetrics.density
            val gapPx = (BADGE_CHIP_GAP_DP * density).toInt()
            val hPad = (3 * density).toInt()
            val vPad = (2 * density).toInt()
            val labelTypeface = runCatching {
                ResourcesCompat.getFont(context, R.font.inter_medium)
            }.getOrNull()

            /** Same label every Compose chip falls back to: the badge's own name. */
            fun chipLabel(name: String, color: Int) = TextView(context).apply {
                text = name
                textSize = BADGE_LABEL_SIZE_SP
                setTextColor(color)
                typeface = labelTypeface
                letterSpacing = BADGE_LABEL_TRACKING_EM
                setPadding(hPad, 0, hPad, 0)
            }

            val vertical = row.orientation == LinearLayout.VERTICAL
            var line: LinearLayout? = null
            var lineUsedPx = 0
            var lineCount = 0
            var placedCount = 0
            ordered.forEach { badge ->
                val filled = badge.tagStyle.equals("filled", ignoreCase = true)
                val labelColor = badge.textColor.toArgb(fallback = 0xFFFFFFFF.toInt())
                val chip = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    minimumHeight = (BADGE_CHIP_HEIGHT_DP * density).toInt()
                    setPadding(hPad, vPad, hPad, vPad)
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                        cornerRadius = BADGE_CHIP_CORNER_DP * density
                        setColor(if (filled) badge.tagColor.toArgb(fallback = 0x00000000) else 0x00000000)
                        setStroke(
                            (1 * density).toInt(),
                            badge.borderColor.toArgb(fallback = 0x00000000)
                        )
                    }
                    // The Compose chip clips its art to its own rounded shape;
                    // the outline comes from the background set just above.
                    clipToOutline = true
                }
                if (badge.imageURL.isNotBlank() && allowRemoteImages) {
                    val text = chipLabel(badge.name, labelColor).apply {
                        visibility = View.GONE
                    }
                    val image = ImageView(context).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            (BADGE_IMAGE_HEIGHT_DP * density).toInt()
                        ).apply {
                            minimumWidth = (34 * density).toInt()
                            maxWidth = (92 * density).toInt()
                        }
                        adjustViewBounds = true
                    }
                    // On load failure (dead URL, unsupported format) swap the
                    // invisible empty image for a text chip so the badge stays
                    // visible, mirroring the Compose StreamBadgeChip fallback.
                    image.load(badge.imageURL) {
                        listener(
                            onSuccess = { _, _ -> text.visibility = View.GONE },
                            onError = { _, _ ->
                                image.visibility = View.GONE
                                text.visibility = View.VISIBLE
                            }
                        )
                    }
                    chip.addView(image)
                    chip.addView(text)
                } else {
                    if (badge.proven && badge.name.equals(
                            com.kennyb1201.kbstream.data.debrid.TorBoxCachedBadges.BADGE_NAME,
                            ignoreCase = true
                        )
                    ) {
                        chip.addView(TextView(context).apply {
                            text = "●"
                            textSize = BADGE_LABEL_SIZE_SP - 2f
                            setTextColor(0xFF3DBB6A.toInt())
                            setPadding(0, 0, (4 * density).toInt(), 0)
                        })
                    }
                    chip.addView(chipLabel(badge.name, labelColor))
                }
                if (!vertical) {
                    row.addView(
                        chip,
                        LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply {
                            if (placedCount > 0) marginStart = gapPx
                        }
                    )
                    placedCount++
                    return@forEach
                }
                if (line == null ||
                    (lineCount > 0 && lineUsedPx + gapPx + chipWidthPx(chip) > maxLineWidth)
                ) {
                    line = newBadgeLine(row)
                    lineUsedPx = 0
                    lineCount = 0
                }
                val targetLine = line ?: newBadgeLine(row).also { line = it }
                val gap = if (lineCount > 0) gapPx else 0
                targetLine.addView(
                    chip,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        // Leave the gap on every chip but the first, the way
                        // Arrangement.spacedBy does on the Compose row.
                        if (lineCount > 0) marginStart = gapPx
                    }
                )
                lineUsedPx += gap + chipWidthPx(chip)
                lineCount++
            }
        }

        private fun chipWidthPx(chip: View): Int {
            chip.measure(
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            return chip.measuredWidth
        }

        /** Parses "RRGGBB" or "AARRGGBB" hex into an ARGB Int; falls back to [fallback]. */
        private fun String.toArgb(fallback: Int): Int {
            val hex = trim().removePrefix("#")
            val padded = when (hex.length) {
                6 -> "FF$hex"
                8 -> hex
                else -> return fallback
            }
            return padded.toLongOrNull(16)?.toInt() ?: fallback
        }
    }
}
