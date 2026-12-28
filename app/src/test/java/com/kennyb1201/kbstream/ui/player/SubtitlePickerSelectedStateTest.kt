package com.kennyb1201.kbstream.ui.player

import android.app.Application
import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.ui.theme.KBAccentPalette
import com.kennyb1201.kbstream.ui.theme.themeAccentColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Subtitle picker selected-state proof (spec 2026-12-22, Batch C).
 *
 * The field report: OPEN SUBTITLE FILE letters stayed theme-colored while an
 * embedded EN track was the current choice, because the OPEN row tested a
 * remembered URI instead of what is drawing now. These tests exercise the real
 * PickerAdapter and real inflated rows, asserting each bound row's label color,
 * selected state, and themed focus plate. The engine activities cannot be
 * hosted in this JVM module, so the active-external derivations are pure rules
 * tested here and the activity wiring is left to CI/field verification.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = SubtitlePickerSelectedStateTest.NoopApplication::class)
class SubtitlePickerSelectedStateTest {

    class NoopApplication : Application()

    private companion object {
        const val EMERALD_INDEX = 17
        const val AMOLED_RAISED = 0xFF0D1117.toInt()
        const val DEFAULT_RAISED = 0xFF1D2530.toInt()
    }

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val emerald: Int
        get() = KBAccentPalette[EMERALD_INDEX].color.toArgb()

    private val textHi: Int
        get() = ContextCompat.getColor(context, R.color.kb_text_hi)

    @Before
    fun resetTheme() {
        AppPreferences.setAccentIndex(context, 0)
        AppPreferences.setAmoledBlack(context, false)
        AppPreferences.setPureBlackSurface(context, false)
    }

    // ── Native engine pure derivation + bound rows ───────────────────────

    @Test
    fun `Native - EN active with a remembered external URI selects only EN`() {
        val selection = nativeSelection(embeddedSelected = true)
        val items = subtitleItems(selection, listOf("ENG • SUBRIP" to true))

        assertExactlyOneSelected(items)
        val rows = bind(items).rows
        assertRowPaint(rows[0], selected = false, label = "OPEN SUBTITLE FILE")
        assertRowPaint(rows[1], selected = false, label = "OFF")
        assertRowPaint(rows[2], selected = true, label = "ENG • SUBRIP")
    }

    @Test
    fun `Native - app-rendered sidecar selects OPEN and keeps EN normal`() {
        val selection = nativeSelection(
            embeddedSelected = false,
            sidecarRenderedByApp = true
        )
        val items = subtitleItems(selection, listOf("ENG • SUBRIP" to false))

        assertExactlyOneSelected(items)
        val rows = bind(items).rows
        assertRowPaint(rows[0], selected = true, label = "OPEN SUBTITLE FILE")
        assertRowPaint(rows[1], selected = false, label = "OFF")
        assertRowPaint(rows[2], selected = false, label = "ENG • SUBRIP")
    }

    @Test
    fun `Native - engine-armed sidecar selects OPEN and never a duplicate track row`() {
        val selection = nativeSelection(sidecarTrackSelected = true)
        val items = subtitleItems(selection, listOf("ENG • SUBRIP" to false))

        assertTrue(nativeSubtitleTrackListed("embedded"))
        assertFalse(nativeSubtitleTrackListed(SIDECAR_TRACK_ID))
        assertExactlyOneSelected(items)
        val rows = bind(items).rows
        assertRowPaint(rows[0], selected = true, label = "OPEN SUBTITLE FILE")
        assertRowPaint(rows[1], selected = false, label = "OFF")
    }

    @Test
    fun `Native - OFF chosen with remembered URI retained selects OFF and reopen stays OFF`() {
        // A remembered URI is not an input to the rule: neither drawing proof
        // is set, so both the first open and the reopen select OFF.
        val selection = nativeSelection()
        val items = subtitleItems(selection)

        assertExactlyOneSelected(items)
        val rows = bind(items).rows
        assertRowPaint(rows[0], selected = false, label = "OPEN SUBTITLE FILE")
        assertRowPaint(rows[1], selected = true, label = "OFF")

        // Reopening the picker sees the same remembered URI with nothing drawing.
        val reopened = subtitleItems(nativeSelection())
        assertExactlyOneSelected(reopened)
        assertFalse(reopened[0].isSelected)
        assertTrue(reopened[1].isSelected)
    }

    @Test
    fun `Native - a later rebuild that reattaches the remembered file turns OPEN selected again`() {
        val afterReattach = subtitleItems(
            nativeSelection(sidecarTrackSelected = true)
        )

        assertExactlyOneSelected(afterReattach)
        assertTrue(afterReattach[0].isSelected)
        assertFalse(afterReattach[1].isSelected)
    }

    @Test
    fun `Native - downloaded or auto-fetched sidecar drawing selects OPEN only`() {
        val downloaded = subtitleItems(
            nativeSelection(sidecarRenderedByApp = true),
            listOf("ENG • SUBRIP" to false)
        )
        val autoFetched = subtitleItems(
            nativeSelection(sidecarTrackSelected = true),
            listOf("ENG • SUBRIP" to false)
        )

        assertExactlyOneSelected(downloaded)
        assertExactlyOneSelected(autoFetched)
        assertTrue(downloaded[0].isSelected)
        assertTrue(autoFetched[0].isSelected)
    }

    @Test
    fun `Native - attach failure or still copying leaves OPEN normal`() {
        val selection = nativeSelection(embeddedSelected = true)
        val items = subtitleItems(selection, listOf("ENG • SUBRIP" to true))

        assertExactlyOneSelected(items)
        assertFalse(items[0].isSelected)
        assertTrue(items[2].isSelected)

        val nothingDrawing = subtitleItems(nativeSelection())
        assertExactlyOneSelected(nothingDrawing)
        assertFalse(nothingDrawing[0].isSelected)
        assertTrue(nothingDrawing[1].isSelected)
    }

    // ── MPV engine pure derivation + bound rows ──────────────────────────

    @Test
    fun `MPV - EN active with a remembered external URI selects only EN`() {
        val selection = mpvSelection(
            embeddedSelected = true,
            externalSelected = false
        )
        val items = subtitleItems(selection, listOf("ENG • SUBRIP" to true))

        assertExactlyOneSelected(items)
        val rows = bind(items).rows
        assertRowPaint(rows[0], selected = false, label = "OPEN SUBTITLE FILE")
        assertRowPaint(rows[1], selected = false, label = "OFF")
        assertRowPaint(rows[2], selected = true, label = "ENG • SUBRIP")
    }

    @Test
    fun `MPV - selected external track selects OPEN and never duplicates its own row`() {
        val tracks = listOf(
            mpvTrack(1, language = "eng", selected = false),
            mpvTrack(2, language = "eng", selected = true, external = true)
        )
        val embedded = mpvSubtitleTrackRows(tracks)
        assertEquals(listOf(1), embedded.map { it.id })
        val active = mpvExternalSubtitleActive(tracks)
        val selection = subtitlePickerSelection(
            anyTrackSelected = embedded.any { it.selected },
            externalSubtitleActive = active
        )
        val items = subtitleItems(
            selection,
            embedded.map { it.subtitleLabel to it.selected }
        )

        assertTrue(active)
        assertEquals(3, items.size)
        assertExactlyOneSelected(items)
        val rows = bind(items).rows
        assertRowPaint(rows[0], selected = true, label = "OPEN SUBTITLE FILE")
        assertRowPaint(rows[1], selected = false, label = "OFF")
        assertRowPaint(rows[2], selected = false, label = "ENG • SUBRIP")
    }

    @Test
    fun `MPV - settings language pick after external attach keeps OPEN normal`() {
        val selection = mpvSelection(
            embeddedSelected = true,
            externalSelected = false
        )
        val items = subtitleItems(selection, listOf("ENG • SUBRIP" to true))

        assertExactlyOneSelected(items)
        assertFalse(items[0].isSelected)
        assertTrue(items[2].isSelected)
    }

    @Test
    fun `MPV - attach failure or copying leaves OPEN normal and OFF selected`() {
        val selection = mpvSelection(
            embeddedSelected = false,
            externalSelected = false
        )
        val items = subtitleItems(selection)

        assertExactlyOneSelected(items)
        assertFalse(items[0].isSelected)
        assertTrue(items[1].isSelected)
    }

    @Test
    fun `MPV - downloaded or addon external drawing selects OPEN only`() {
        val selection = mpvSelection(
            embeddedSelected = false,
            externalSelected = true
        )
        val items = subtitleItems(selection, listOf("ENG • SUBRIP" to false))

        assertExactlyOneSelected(items)
        assertTrue(items[0].isSelected)
        assertFalse(items[1].isSelected)
        assertFalse(items[2].isSelected)
    }

    // ── Focus paint, theme follows bind, TalkBack selected state ─────────

    @Test
    fun `focused picker rows use the themed plate and keep the selected letters unchanged`() {
        AppPreferences.setAccentIndex(context, EMERALD_INDEX)
        AppPreferences.setAmoledBlack(context, true)
        val items = listOf(
            PickerItem("selected", isSelected = true) {},
            PickerItem("unselected") {},
            PickerItem("playing", nowPlaying = true) {}
        )

        val rows = bind(items).rows
        rows.forEach { row ->
            assertFalse(
                "the picker label must opt out of the platform focus highlight",
                row.label.defaultFocusHighlightEnabled
            )
        }
        assertRowPaint(rows[0], selected = true)
        assertRowPaint(rows[1], selected = false)

        assertEquals(
            "focused selected keeps its accent letters over the raised plate",
            emerald,
            rows[0].label.currentTextColor
        )
        assertEquals(
            "focused unselected keeps kb_text_hi letters",
            textHi,
            rows[1].label.currentTextColor
        )
        assertEquals(
            "the focused plate follows AMOLED",
            AMOLED_RAISED,
            focusedPlate(rows[0].view.background)?.color?.defaultColor
        )
        assertEquals(
            "both selected and unselected rows get the same themed focused plate",
            AMOLED_RAISED,
            focusedPlate(rows[1].view.background)?.color?.defaultColor
        )

        val playingChip = playingChip(rows[2].holder.badges)
        assertEquals(
            "NOW PLAYING chips use the current accent, not fixed kb_accent",
            emerald,
            (playingChip.background as? GradientDrawable)?.color?.defaultColor
        )
    }

    @Test
    fun `recycled picker row repaints for the new theme on rebind`() {
        val adapter = PickerAdapter(listOf(PickerItem("OPEN SUBTITLE FILE", isSelected = true) {}))
        val recycler = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            this.adapter = adapter
        }
        relayout(recycler)
        val holder = requireNotNull(
            recycler.findViewHolderForAdapterPosition(0)
        ) as PickerAdapter.ViewHolder
        val brass = themeAccentColor(context)

        assertEquals(
            "default palette keeps the XML raised plate",
            DEFAULT_RAISED,
            focusedPlate(holder.itemView.background)?.color?.defaultColor
        )
        assertEquals("default selected letters stay the default accent", brass, holder.label.currentTextColor)

        AppPreferences.setAccentIndex(context, EMERALD_INDEX)
        AppPreferences.setAmoledBlack(context, true)
        adapter.bindViewHolder(holder, 0)

        assertEquals(
            "a rebound holder paints the new selected accent",
            emerald,
            holder.label.currentTextColor
        )
        assertTrue(
            "and reports selected to accessibility after the rebind",
            holder.itemView.isSelected && holder.label.isSelected
        )
        assertEquals(
            "and replaces the stale plate with the new themed one",
            AMOLED_RAISED,
            focusedPlate(holder.itemView.background)?.color?.defaultColor
        )
    }

    @Test
    fun `other classic-view picker surfaces opt out of the platform focus fill`() {
        val inflater = LayoutInflater.from(context)
        val item = inflater.inflate(R.layout.picker_item, null)
        assertFalse(
            item.findViewById<View>(R.id.picker_item_label).defaultFocusHighlightEnabled
        )

        val chapter = inflater.inflate(R.layout.player_chapter_row, null)
        assertFalse(chapter.findViewById<View>(R.id.chapter_prev).defaultFocusHighlightEnabled)
        assertFalse(chapter.findViewById<View>(R.id.chapter_next).defaultFocusHighlightEnabled)

        assertFalse(PillPanelUi(context).pill("Subtitle").defaultFocusHighlightEnabled)
    }

    // ── Helpers ──────────────────────────────────────────────────────────

    private data class BoundRow(
        val item: PickerItem,
        val holder: PickerAdapter.ViewHolder
    ) {
        val label: TextView get() = holder.label
        val view: View get() = holder.itemView
    }

    private data class Bound(
        val adapter: PickerAdapter,
        val rows: List<BoundRow>
    )

    private fun nativeSelection(
        embeddedSelected: Boolean = false,
        sidecarTrackSelected: Boolean = false,
        sidecarRenderedByApp: Boolean = false
    ): SubtitlePickerSelection {
        val selectedIds = buildList {
            if (embeddedSelected) add("embedded")
            if (sidecarTrackSelected) add(SIDECAR_TRACK_ID)
        }
        val externalActive = nativeExternalSubtitleActive(
            sidecarRenderedByApp = sidecarRenderedByApp,
            selectedTrackFormatIds = selectedIds
        )
        return subtitlePickerSelection(
            anyTrackSelected = selectedIds.isNotEmpty(),
            externalSubtitleActive = externalActive
        )
    }

    private fun mpvSelection(
        embeddedSelected: Boolean = false,
        externalSelected: Boolean = false
    ): SubtitlePickerSelection {
        // The external track stays present, unselected, to model a remembered
        // URI/attached track while an embedded track or nothing is drawing.
        val tracks = listOf(
            mpvTrack(1, language = "eng", selected = embeddedSelected),
            mpvTrack(2, language = "eng", selected = externalSelected, external = true)
        )
        val embedded = mpvSubtitleTrackRows(tracks)
        return subtitlePickerSelection(
            anyTrackSelected = embedded.any { it.selected },
            externalSubtitleActive = mpvExternalSubtitleActive(tracks)
        )
    }

    private fun mpvTrack(
        id: Int,
        language: String = "eng",
        selected: Boolean = false,
        external: Boolean = false
    ) = MpvPlayerView.Track(
        id = id,
        type = "sub",
        language = language,
        title = null,
        codec = "subrip",
        channels = null,
        selected = selected,
        external = external
    )

    private fun subtitleItems(
        selection: SubtitlePickerSelection,
        embeddedTracks: List<Pair<String, Boolean>> = emptyList(),
        nowPlaying: Boolean = false
    ): List<PickerItem> = buildList {
        add(PickerItem("OPEN SUBTITLE FILE", isSelected = selection.openFileSelected) {})
        add(PickerItem("OFF", isSelected = selection.offSelected) {})
        embeddedTracks.forEach { (label, selected) ->
            add(PickerItem(label, isSelected = selected, nowPlaying = nowPlaying) {})
        }
    }

    private fun assertExactlyOneSelected(items: List<PickerItem>) {
        assertEquals(
            "exactly one row must read selected",
            1,
            items.count { it.isSelected }
        )
    }

    private fun assertRowPaint(row: BoundRow, selected: Boolean, label: String? = null) {
        if (label != null) assertEquals(label, row.item.label)
        assertEquals("item selected state", selected, row.item.isSelected)
        assertEquals("root selected state", selected, row.view.isSelected)
        assertEquals("label selected state", selected, row.label.isSelected)
        assertEquals(
            if (selected) themeAccentColor(context) else textHi,
            row.label.currentTextColor
        )
    }

    private fun bind(items: List<PickerItem>): Bound {
        val adapter = PickerAdapter(items)
        val recycler = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            this.adapter = adapter
        }
        relayout(recycler)
        val rows = items.indices.map { position ->
            val holder = recycler.findViewHolderForAdapterPosition(position)
                ?: error("the row at $position was not laid out")
            BoundRow(items[position], holder as PickerAdapter.ViewHolder)
        }
        return Bound(adapter, rows)
    }

    private fun relayout(recycler: RecyclerView) {
        recycler.measure(
            View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY)
        )
        recycler.layout(0, 0, 1200, 4000)
    }

    private fun focusedPlate(background: Drawable?): GradientDrawable? {
        val ripple = background as? RippleDrawable ?: return null
        val selector = ripple.getDrawable(0) as? StateListDrawable ?: return null
        selector.setState(intArrayOf(android.R.attr.state_focused))
        return selector.current as? GradientDrawable
    }

    private fun playingChip(row: LinearLayout): TextView {
        fun find(view: View): TextView? {
            if (view is TextView && view.text == PickerAdapter.NOW_PLAYING_LABEL) return view
            if (view is android.view.ViewGroup) {
                for (i in 0 until view.childCount) {
                    find(view.getChildAt(i))?.let { return it }
                }
            }
            return null
        }
        val chip = find(row)
        assertNotNull("NOW PLAYING chip missing", chip)
        return chip!!
    }
}
