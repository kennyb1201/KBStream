package com.kennyb1201.kbstream.ui.player

import android.app.Application
import android.content.Context
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The season strip's focus state, driven (spec 2026-11-30, F1).
 *
 * The field's fourth "no visible focus indicator" was a delivery failure, not a
 * missing style: the four marks - ring, bold cut, bright text, 1.05x scale - were
 * carried by one thing only, the chip's `OnFocusChangeListener`. Focus can land
 * on the strip's RecyclerView (which draws nothing at all) or on a chip's root,
 * and then every mark disappears at once. So the adapter owns the focused
 * position, and the two tests that matter are here: a chip is styled from that
 * state rather than from whether the view happens to hold framework focus, and a
 * chip that never heard a focus event still wears the marks when the state names
 * it - the photo's signature, pinned.
 *
 * Real views, a real RecyclerView, the real layout: this is the class of test
 * that was missing when the marks were only ever checked as strings.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = SeasonStripAdapterTest.NoopApplication::class)
class SeasonStripAdapterTest {

    class NoopApplication : Application()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    // ── F1.1 / F1.4: one driver, one restyle ──────────────────────────────

    @Test
    fun `the marks move from the chip they leave to the chip they land on, and nowhere else`() {
        val (stripView, adapter) = strip()
        adapter.setFocusedPosition(2)

        assertEquals("exactly one chip is marked", listOf(2), markedChips(stripView))
        assertEquals(
            "the chip that gained it wears all four marks",
            SeasonChipStyle.FOCUS_SCALE,
            chip(stripView, 2).scaleX,
            0.001f
        )
        assertNotNull("including the ring", chip(stripView, 2).foreground)

        adapter.setFocusedPosition(4)

        assertEquals("the marks moved, they did not multiply", listOf(4), markedChips(stripView))
        assertEquals(
            "and the chip they left is its measured size again",
            1f,
            chip(stripView, 2).scaleX,
            0.001f
        )
        assertNull("with no ring left behind", chip(stripView, 2).foreground)
        assertEquals(
            "the selected chip is untouched by any of this - it keeps its own look",
            1f,
            chip(stripView, 0).scaleX,
            0.001f
        )
    }

    @Test
    fun `the same position twice changes nothing`() {
        val (stripView, adapter) = strip()
        adapter.setFocusedPosition(1)
        adapter.setFocusedPosition(1)

        assertEquals(listOf(1), markedChips(stripView))
        assertEquals(1, adapter.focusedPosition())
    }

    // ── F1.1: the bind styles from the state, not from chip.isFocused ─────

    @Test
    fun `a chip draws whatever the adapter's state says, not what its own focus flag says`() {
        val (stripView, adapter) = strip()
        // RecyclerView hands back the base ViewHolder type; the adapter bound
        // this row, so it is the adapter's own.
        val holder = requireNotNull(
            stripView.findViewHolderForAdapterPosition(3)
        ) as SeasonStripAdapter.ViewHolder
        val view = holder.itemView.findViewById<TextView>(R.id.picker_season_chip)

        // The state says nothing: a chip rebound here must draw unfocused even
        // though the state is a position (this is the "no stale marks" rule).
        adapter.bindViewHolder(holder, 3)
        assertNull("unfocused is what the state says", view.foreground)
        assertEquals(1f, view.scaleX, 0.001f)

        // The state names it, and the view holds no framework focus at all.
        adapter.setFocusedPosition(3)
        adapter.bindViewHolder(holder, 3)
        assertEquals(
            "a focused chip is styled from the adapter, not from its own flag",
            SeasonChipStyle.FOCUS_SCALE,
            view.scaleX,
            0.001f
        )
        assertNotNull("and the ring comes with the state", view.foreground)

        adapter.setFocusedPosition(null)
        adapter.bindViewHolder(holder, 3)
        assertNull("which also means the state can take it away on a rebind", view.foreground)
    }

    @Test
    fun `a chip whose focus listener never fires still gains the marks`() {
        // The photo: Season 10 selected, the D-pad on Season 11, no mark on
        // Season 11 - the shape of a listener that was never called. No focus
        // event is delivered anywhere in this test.
        val (stripView, adapter) = strip(count = 6, selected = 1)
        adapter.setFocusedPosition(2)
        // ...and the adapter state is the only thing that moved.
        assertEquals(2, adapter.focusedPosition())
        assertEquals(
            "the browsed season wears the marks with no focus event at all",
            SeasonChipStyle.FOCUS_SCALE,
            chip(stripView, 2).scaleX,
            0.001f
        )
    }

    // ── F2.4: the rebind returns to the browsed season ────────────────────

    @Test
    fun `a rebind restores the season being browsed, not the loaded one`() {
        val (stripView, adapter) = strip(count = 6, selected = 1)
        adapter.setFocusedPosition(3)
        assertEquals("the D-pad is on season 4", 4, adapter.focusedSeason(stripView))

        // The season switch: the list now shows season 2 and the strip is
        // re-submitted - submit() detaches every chip.
        adapter.submit(items(count = 6, selected = 2))
        adapter.focusSeason(4, stripView)
        // notifyDataSetChanged() detaches every chip: lay the strip out again,
        // the way the panel does after a re-submit, before reading the chips.
        relayout(stripView)

        assertEquals(
            "the browsed season keeps the D-pad - the loaded one does not take it",
            3,
            adapter.focusedPosition()
        )
        assertEquals(4, adapter.focusedSeason(stripView))
        assertNotNull(
            "and the marks are on that chip",
            chip(stripView, 3).foreground
        )
        assertNull(
            "while the newly selected chip is unfocused and ringless",
            chip(stripView, 1).foreground
        )
        assertTrue(
            "and TalkBack hears which season is selected",
            chip(stripView, 1).isSelected
        )
        assertFalse(
            "the chip that lost the selection must clear its selected state",
            chip(stripView, 0).isSelected
        )
    }

    @Test
    fun `the state does not survive past the chips it names`() {
        val (stripView, adapter) = strip(count = 6)
        adapter.setFocusedPosition(5)

        adapter.submit(items(count = 3, selected = 1))

        assertNull("a position that no longer exists clears", adapter.focusedPosition())
        assertEquals(emptyList<Int>(), markedChips(stripView))
    }

    // ── Helpers ───────────────────────────────────────────────────────────

    private fun items(count: Int, selected: Int = 1): List<PickerItem> = (1..count).map { season ->
        PickerItem(
            label = "Season $season",
            isSelected = season == selected,
            season = season,
            onClick = {}
        )
    }

    /** A laid-out horizontal strip, as the panel builds it. */
    private fun strip(count: Int = 6, selected: Int = 1): Pair<RecyclerView, SeasonStripAdapter> {
        val adapter = SeasonStripAdapter(items(count, selected))
        val view = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context, RecyclerView.HORIZONTAL, false)
            this.adapter = adapter
        }
        relayout(view)
        return view to adapter
    }

    /** Lays the strip out at its panel size, creating (or rebinding) the chips. */
    private fun relayout(stripView: RecyclerView) {
        stripView.measure(
            View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY)
        )
        stripView.layout(0, 0, 1600, 200)
    }

    private fun chip(stripView: RecyclerView, position: Int): TextView =
        requireNotNull(stripView.findViewHolderForAdapterPosition(position)) {
            "the strip laid position $position out"
        }.itemView.findViewById(R.id.picker_season_chip)

    /** The positions whose chip is drawn with the focus ring. */
    private fun markedChips(stripView: RecyclerView): List<Int> =
        (0 until (stripView.adapter?.itemCount ?: 0)).mapNotNull { position ->
            val holder = stripView.findViewHolderForAdapterPosition(position) ?: return@mapNotNull null
            val view = holder.itemView.findViewById<TextView>(R.id.picker_season_chip)
            position.takeIf { view.foreground != null }
        }

}
