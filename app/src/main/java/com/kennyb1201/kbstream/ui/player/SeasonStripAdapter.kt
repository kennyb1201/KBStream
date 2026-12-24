package com.kennyb1201.kbstream.ui.player

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.kennyb1201.kbstream.R

/**
 * The episode picker's season strip (spec 2026-11-12).
 *
 * The seasons used to be rows at the head of the episode list, so switching
 * season meant scrolling past them; they are a pinned, horizontally scrolling
 * strip above the list now. Its items are the same [PickerItem]s the rows are -
 * built by [PlayerEpisodePicker.seasonStrip], so both engines draw the strip
 * from one builder and the chip a viewer presses is the season the list loads -
 * but it draws them as chips through its own small layout, because a season in a
 * strip is one word wide, not the still-plus-overview shape of an episode row.
 *
 * The selected chip takes the accent, the way a selected row's label does; a
 * focused chip ALWAYS wears a 3dp ring - the accent on an unselected chip, and
 * kb_text_hi on the selected one, where an accent ring would vanish into the
 * fill - so the D-pad's position is never in doubt, including on the season the
 * list is already showing.
 *
 * THE TARGET HAS TO BE UNMISTAKABLE (spec 2026-11-17, F2). A ring alone was read
 * as "no ring" three times in the field, and the two chips it has to be told
 * apart from are both neighbours: the selected one (accent fill) and the plain
 * ones. So the focused chip now carries four marks at once - the 3dp ring, a
 * bold label, the brighter text and a slight scale-up - and the strip keeps it
 * whole at the panel's edge ([reveal]), because a half-cut chip is a season the
 * viewer cannot read.
 *
 * FOCUSED ALWAYS LOOKS FOCUSED (spec 2026-11-17 amendment to F2). The marks used
 * to be gated on `!chip.isInTouchMode`, and that gate is the one thing that can
 * zero them out: a chip focused while the device is in touch mode rendered
 * exactly like an unselected, unfocused one - the field's "still no visible focus
 * indicator". It is gone, and the worry it answered does not apply: a tap SELECTS
 * that season through the chip's onClick, so a tapped chip is the accent-filled
 * selected one, where a ring marks the selection rather than inventing one.
 *
 * THE FOCUS STATE IS THE ADAPTER'S, NOT THE CHIP'S (spec 2026-11-30, F1). This
 * is the fourth report of the same thing, and the marks were still delivered
 * through one carrier: the chip's `OnFocusChangeListener`. Focus can also land
 * on the strip's RecyclerView (it is focusable, and draws nothing at all) or on
 * a chip's root, and then every mark is missing at once - ring, bold, bright
 * text, scale - which no missing-style explanation can produce. So the adapter
 * holds [focusedPosition] now, [setFocusedPosition] is the one writer, and it
 * is fed from two independent places: the chip's own listener (the fast path)
 * and each engine's window-level focus guard (the backstop, which already runs
 * on every focus change inside the panel). The bind path styles from the state
 * as well, so a recycled or re-bound chip can never draw an older focus.
 *
 * A REBIND RETURNS TO THE FOCUSED SEASON, NOT THE SELECTED ONE (spec 2026-11-30,
 * F2.4). [submit] detaches every chip, so the engines used to hand the D-pad
 * back with [focusSelected] - the loaded season - which is a different season
 * whenever the viewer was browsing. [focusedSeason] and [focusSeason] are the
 * pair that returns the viewer to where they were.
 *
 * The POSTER NEVER FOLLOWS FOCUS (spec 2026-11-17, F4): it shows the season the
 * episode list is showing, so the two cannot disagree. [PlayerEpisodePicker.seasonStrip]'s
 * selected chip is that season; the strip is what carries the target.
 */
class SeasonStripAdapter(
    items: List<PickerItem>
) : RecyclerView.Adapter<SeasonStripAdapter.ViewHolder>() {

    /**
     * The chips, replaced in place by [submit].
     *
     * ONE adapter per panel on purpose (spec 2026-11-14, F1(d)): the panel used
     * to build a brand-new adapter on every rebind, which threw away the chip's
     * focus before a ring could be drawn - a season switch or a menu refresh
     * silently ended the viewer's position in the strip.
     */
    private val items = items.toMutableList()

    /** The strip this adapter is bound to, for a restyle without a rebind. */
    private var boundStrip: RecyclerView? = null

    /**
     * The position whose chip wears the focus marks, or null (spec 2026-11-30,
     * F1.1).
     *
     * Position, not season: this is the strip's own coordinate, and every
     * writer (the chip's listener, the window guard) already speaks it.
     * [focusedSeason] is what turns it back into a season for a rebind's
     * hand-back.
     */
    private var focusedPosition: Int? = null

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val chip: TextView = view.findViewById(R.id.picker_season_chip)
    }

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        super.onAttachedToRecyclerView(recyclerView)
        boundStrip = recyclerView
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        if (boundStrip === recyclerView) boundStrip = null
        super.onDetachedFromRecyclerView(recyclerView)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.picker_season_chip, parent, false)
        // THE FRAMEWORK'S OWN FOCUS HIGHLIGHT IS OFF, AND THAT IS THE FIX (spec
        // 2026-11-15, second attempt). View.draw() paints it at step 7, after the
        // foreground (step 6) - so on a focused chip it covered both the accent
        // fill and the ring this adapter sets, which is the field's white pill
        // with no outline. Set in the layout as well; set here so a layout edit
        // cannot quietly bring the white pill back.
        view.findViewById<TextView>(R.id.picker_season_chip)
            .setDefaultFocusHighlightEnabled(false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.itemView.findViewById<TextView>(R.id.picker_season_chip)?.let { ensurePhoneTouchTarget(it) }
        val item = items[position]
        val chip = holder.chip
        // THE CHIP IS STYLED FROM THE ADAPTER'S STATE, NOT FROM `chip.isFocused`
        // (spec 2026-11-30, F1.1/F1.4). A chip bound mid-rebind is detached, so
        // `isFocused` is false for the one the viewer is about to be returned
        // to; and a chip that holds framework focus while the state says
        // otherwise must not keep marks no observer will ever take away.
        style(holder, position)
        chip.setOnFocusChangeListener { _, focused ->
            // The fast path (F1.2): in the normal case the chip itself knows
            // first. It is NOT the only writer - a focus that lands on the strip
            // or on the chip's root never reaches this listener, and that is the
            // defect this spec exists for.
            setFocusedPosition(
                SeasonStripFocus.positionFor(focused, holder.bindingAdapterPosition)
            )
            // THE TARGET STAYS WHOLE (spec 2026-11-17, F3). Focus search on a
            // RecyclerView scrolls a child just far enough to TOUCH the viewport
            // edge, which leaves half a chip under the panel's border: the season
            // the viewer was about to pick, unreadable. Posted so the chip is
            // laid out at its final position before the strip is asked to move.
            //
            // Fires on the state, not on the flag: a chip that reported focus
            // while its position was already `NO_POSITION` leaves it alone.
            if (focused && holder.itemView.hasFocus()) holder.itemView.post { reveal(holder) }
        }
        // The focused view is the CHIP, not the root, and a center press calls
        // performClick() on the focused view - so the listener has to sit on the
        // chip or OK would do nothing on a focused chip (spec 2026-11-14,
        // F1(c)). The root keeps one too, for a touch on the chip's margin.
        chip.setOnClickListener { item.onClick() }
        holder.itemView.setOnClickListener { item.onClick() }
        // THE STRIP'S OWN EDGES (spec 2026-11-14, F2). DOWN is wired through
        // nextFocusDownId; LEFT at the first chip, RIGHT at the last and UP
        // anywhere had no edge at all, so the press fell to focus search, which
        // walks the whole window and finds the cast row of the overlay drawn
        // behind the panel - the field report: the ring jumped out of the strip
        // and the next OK opened an actor page mid-episode. Consuming those
        // presses holds the ring on the end chip; the decision itself is the
        // shared, tested [PickerDpadRules.holdsWithinStrip], so the two engines
        // cannot answer differently.
        chip.setOnKeyListener { _, keyCode, event ->
            if (event.action != android.view.KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            val direction = when (keyCode) {
                android.view.KeyEvent.KEYCODE_DPAD_LEFT -> StripDirection.LEFT
                android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> StripDirection.RIGHT
                android.view.KeyEvent.KEYCODE_DPAD_UP -> StripDirection.UP
                android.view.KeyEvent.KEYCODE_DPAD_DOWN -> StripDirection.DOWN
                else -> StripDirection.OTHER
            }
            val position = holder.bindingAdapterPosition
            if (position < 0) return@setOnKeyListener false
            PickerDpadRules.holdsWithinStrip(direction, position, items.lastIndex)
        }
    }

    override fun getItemCount() = items.size

    /**
     * Writes the focus state and restyles the two chips it moves between (spec
     * 2026-11-30, F1.1).
     *
     * The one writer: the chip's focus listener (F1.2) and each engine's
     * window-level focus guard (F1.3) both call this, so a focus that never
     * reaches a chip still moves the marks. Idempotent - the same position
     * twice restyles nothing, which is what stops the two observers from
     * fighting when they report the same move.
     *
     * Restyled through the attached holders instead of `notifyItemChanged`: a
     * focus change can arrive while the strip is computing a layout, where an
     * adapter notification throws. A chip that is off screen has no holder to
     * miss - [onBindViewHolder] styles it from this state when it is bound.
     */
    fun setFocusedPosition(position: Int?) {
        val next = position?.takeIf { it in items.indices }
        val previous = focusedPosition
        val restyled = SeasonStripFocus.restyledPositions(previous, next)
        if (restyled.isEmpty()) return
        focusedPosition = next
        restyled.forEach { restyle(it) }
    }

    /** The position currently wearing the marks, for a caller that has no view. */
    fun focusedPosition(): Int? = focusedPosition

    /** Restyles the chip at [position], if it is on screen. */
    private fun restyle(position: Int) {
        val holder = boundStrip?.findViewHolderForAdapterPosition(position) as? ViewHolder ?: return
        style(holder, position)
    }

    /**
     * One chip's look, from the adapter's state - the only place a chip is
     * styled (spec 2026-11-30, F1.4). The bind path and [setFocusedPosition]
     * both come here, so there is no second opinion about the focus state and
     * no path that draws one mark without the others.
     */
    private fun style(holder: ViewHolder, position: Int) {
        val item = items.getOrNull(position) ?: return
        val chip = holder.chip
        val focused = position == focusedPosition
        chip.text = item.label
        SeasonChipStyle.apply(chip, item.isSelected, focused)
        // THE RING IS THE CHIP'S FOREGROUND (spec 2026-11-15, F2). It used to be
        // a stroke on the background, and the background is the one thing the
        // player's theme walk replaces wholesale. A foreground is never part of
        // that walk: the ring sits above the fill, where only this adapter can
        // put it or take it away (spec 2026-11-30, F3.1: inset so the whole 3dp
        // is drawn inside the chip's bounds).
        chip.foreground = if (focused) SeasonChipStyle.ring(chip.context, item.isSelected) else null
    }

    /** Replaces the chips in place, keeping the adapter (and any focus) alive. */
    fun submit(newItems: List<PickerItem>) {
        items.clear()
        items.addAll(newItems)
        // The state is a position, and the rebind may have changed what lives
        // at it: a chip that is no longer there must not keep the marks.
        if (focusedPosition?.let { it in items.indices } != true) focusedPosition = null
        notifyDataSetChanged()
    }

    /**
     * Hands the D-pad to the chip of the loaded season (spec 2026-11-14, F1(a)).
     *
     * Answers whether a request was made - immediately, or on the next layout
     * when the chip was not placed yet - so the caller can consume the press
     * that asked for it instead of letting focus search land on the strip's
     * RecyclerView, which draws no ring at all.
     */
    fun focusSelected(parent: RecyclerView): Boolean {
        val index = items.indexOfFirst { it.isSelected }
        if (index < 0) return false
        return focusAt(index, parent)
    }

    /**
     * Hands the D-pad to [season]'s chip (spec 2026-11-30, F2.4).
     *
     * The rebind's hand-back: [submit] detaches every chip, and the season the
     * viewer was browsing is the one to return to - not the loaded season,
     * which is what [focusSelected] answers and what used to move the ring.
     */
    fun focusSeason(season: Int, parent: RecyclerView): Boolean {
        val index = items.indexOfFirst { it.season == season }
        if (index < 0) return false
        return focusAt(index, parent)
    }

    /** Scrolls [index] into view and asks its chip for focus, now or on the next layout. */
    private fun focusAt(index: Int, parent: RecyclerView): Boolean {
        // THE MARKS MOVE WITH THE REQUEST, NOT AFTER IT (spec 2026-11-30, F1.4).
        // The chip may not be placed yet (the holder is created by the scroll)
        // and the request may be posted, so the state is what makes the season
        // draw as soon as it exists - and it is the same state the bind path
        // styles from, so there is no window in which focus and marks disagree.
        setFocusedPosition(index)
        parent.scrollToPosition(index)
        val placed = parent.findViewHolderForAdapterPosition(index)
            ?.itemView
            ?.findViewById<TextView>(R.id.picker_season_chip)
        if (placed != null && placed.requestFocus()) return true
        parent.post {
            parent.findViewHolderForAdapterPosition(index)
                ?.itemView
                ?.findViewById<TextView>(R.id.picker_season_chip)
                ?.requestFocus()
        }
        return true
    }

    /**
     * The season the D-pad is on, or null (spec 2026-11-30, F2.4).
     *
     * Read from the focus itself first - a chip whose listener has not been
     * delivered yet still knows which season it is - and from the state after
     * that, because the window guard keeps that current even when no chip holds
     * framework focus at all.
     */
    fun focusedSeason(parent: RecyclerView): Int? {
        val onScreen = seasonStripFocusPosition(parent, parent.findFocus())
        val position = onScreen ?: focusedPosition
        return position?.let { items.getOrNull(it)?.season }
    }

    /**
     * Scrolls the strip the least it can to show the focused chip whole
     * (spec 2026-11-17, F3).
     *
     * The arithmetic is [SeasonStripReveal]'s, so both the "how far" and the
     * "does it fit at all" answers are testable without a window.
     */
    private fun reveal(holder: ViewHolder) {
        val strip = holder.itemView.parent as? RecyclerView ?: return
        val child = holder.itemView
        // A post runs after the D-pad may have moved on, and after a recycle may
        // have handed this view to another season: a chip that is no longer the
        // focused one must not be scrolled to.
        if (!child.hasFocus()) return
        if (child.width <= 0 || strip.width <= 0) return
        // The chip is DRAWN 5% larger than it measures (SeasonChipStyle.FOCUS_SCALE),
        // so the room it needs is the grown chip's - the ring is the point of the
        // focus state and it must not be the part left under the edge.
        val grow = ((child.width * (SeasonChipStyle.FOCUS_SCALE - 1f)) / 2f).toInt()
        // The chip's own left/right are already in the strip's coordinates, which
        // start at its left edge.
        val dx = SeasonStripReveal.dx(
            childLeft = child.left - grow,
            childRight = child.right + grow,
            viewportLeft = 0,
            viewportRight = strip.width
        )
        if (dx != 0) strip.scrollBy(dx, 0)
    }

    /** True when a chip this adapter owns currently holds the D-pad. */
    fun hasChipFocus(parent: RecyclerView): Boolean =
        parent.findFocus()?.id == R.id.picker_season_chip
}

/**
 * The strip position [focus] sits in, or null when the focus is the strip
 * itself, outside it, or already gone (spec 2026-11-30, F1.3).
 *
 * The window guard's half of the fix: it sees every focus change inside the
 * picker, including the ones the chip's own listener never hears. A focused
 * chip's ROOT resolves to the chip's holder here, which is the second way a
 * root-only focus ends up wearing the marks.
 */
internal fun seasonStripFocusPosition(strip: RecyclerView, focus: View?): Int? {
    if (focus == null || focus === strip) return null
    var current: View? = focus
    while (current != null && current !== strip) current = current.parent as? View
    if (current == null) return null
    return strip.findContainingViewHolder(focus)?.bindingAdapterPosition?.takeIf { it >= 0 }
}
