package com.kennyb1201.kbstream.ui.iptv

import com.kennyb1201.kbstream.data.iptv.IptvChannel
import com.kennyb1201.kbstream.data.iptv.IptvChannelWithEpg
import com.kennyb1201.kbstream.data.iptv.db.EpgProgramRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * The timeline grid's rules, pinned as behaviour (spec T1, T2, T3, T7).
 *
 * The grid is the guide's first two-axis focus surface, and the only place in
 * the app where a cell's width is a function of the data rather than the theme.
 * All of that is [GuideGridRules]' job, which is why it is Compose-free: these
 * tests run on the JVM, and none of them needs an emulator or an EPG database.
 */
class GuideGridRulesTest {

    private val minute = 60_000L
    private val hour = GuideGrid.HOUR_MS

    /**
     * Down out of the header lands where focus came from (spec 2026-12-08).
     *
     * The 0.9.718 TCL paste: a viewer walked cells, went UP to the header and
     * pressed DOWN, and landed in the groups sidebar - because the grid's rule
     * gave the sidebar to anything it could see, and the sidebar is showing
     * whenever the header holds focus. The viewer's home is the one focus left.
     */
    @Test
    fun `a header Down returns to the home focus left, not to the visible sidebar`() {
        assertEquals(
            "a cell walk comes back to the same cell",
            "cell",
            headerReturnHome(fromSidebar = false, sidebarVisible = true, hasFocusedCell = true)
        )
        assertEquals(
            "a channel-column visit comes back to the column",
            "channel",
            headerReturnHome(fromSidebar = false, sidebarVisible = true, hasFocusedCell = false)
        )
        assertEquals(
            "the sidebar is a home only for a viewer who was in it",
            "sidebar",
            headerReturnHome(fromSidebar = true, sidebarVisible = true, hasFocusedCell = false)
        )
        assertEquals(
            "and a sidebar the viewer closed stays closed under the press",
            "channel",
            headerReturnHome(fromSidebar = true, sidebarVisible = false, hasFocusedCell = false)
        )
        assertEquals(
            "a hidden sidebar does not steal a cell home either",
            "cell",
            headerReturnHome(fromSidebar = true, sidebarVisible = false, hasFocusedCell = true)
        )
    }

    private fun at(hour: Int, minuteOfHour: Int = 0, dayOfMonth: Int = 7): Long {
        val cal = Calendar.getInstance()
        cal.set(2026, Calendar.NOVEMBER, dayOfMonth, hour, minuteOfHour, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun program(
        start: Long,
        minutes: Int,
        title: String = "Program",
        channel: String = "ch1",
    ) = GridProgram(
        channelKey = channel,
        title = title,
        description = null,
        startUtcMillis = start,
        endUtcMillis = start + minutes * minute,
    )

    // ── T1: cell width ────────────────────────────────────────────────────

    @Test
    fun `a 30 minute program is 180dp wide at 6dp per minute`() {
        val start = at(18)
        assertEquals(180, cellWidthDp(start, start + 30 * minute))
    }

    @Test
    fun `a two hour film is 720dp wide`() {
        val start = at(18)
        assertEquals(720, cellWidthDp(start, start + 120 * minute))
    }

    @Test
    fun `a five minute short renders at the minimum width but keeps its real span`() {
        val start = at(18)
        val end = start + 5 * minute

        // 5 * 4 = 20dp, under the 56dp floor.
        assertEquals(GuideGrid.MIN_CELL_WIDTH_DP, cellWidthDp(start, end))

        // The floor is geometry only: the cell still carries the real start/end,
        // so focus and the detail strip see the truth.
        val cell = rowCells("ch1", listOf(program(start, 5)), windowFrom(start)).first()
        assertEquals(start, cell.startUtcMillis)
        assertEquals(end, cell.endUtcMillis)
    }

    // ── Window geometry ───────────────────────────────────────────────────

    private fun windowFrom(start: Long) =
        GridWindow(start, start + GRID_SPAN_HOURS * hour)

    @Test
    fun `the grid opens at the top of the hour, six hours wide`() {
        val now = at(18, 42)
        val window = GridWindow.opening(now)

        assertEquals(at(18), window.startUtcMillis)
        assertEquals(at(18) + 6 * hour, window.endUtcMillis)
        // The program in progress is on screen, not scrolled away.
        assertTrue(window.contains(now))
    }

    @Test
    fun `cells are clipped to the window and gaps stay gaps`() {
        val windowStart = at(18)
        val window = windowFrom(windowStart)
        // A film that started at 17:00 runs two hours; the next starts 20:00 with
        // a half-hour hole before it.
        val cells = rowCells(
            "ch1",
            listOf(
                program(at(17), 120, title = "Film"),
                program(at(20, 30), 60, title = "Late"),
            ),
            window,
        )

        // Film (clipped to the left edge), the hole before Late, Late, and the
        // empty tail to the window's right edge.
        assertEquals(4, cells.size)
        assertEquals("Film", cells[0].title)
        assertEquals(windowStart, cells[0].startUtcMillis)
        assertEquals(at(19), cells[0].endUtcMillis)
        assertTrue(cells[1].isGap)
        assertEquals(at(19), cells[1].startUtcMillis)
        assertEquals(at(20, 30), cells[1].endUtcMillis)
        assertEquals("Late", cells[2].title)
        assertTrue(cells[3].isGap)
        assertEquals(at(21, 30), cells[3].startUtcMillis)
    }

    @Test
    fun `a program entirely outside the window is dropped`() {
        val window = windowFrom(at(18))
        // Starts exactly when the window ends: it is not part of this view.
        val cells = rowCells("ch1", listOf(program(at(18) + 6 * hour, 60)), window)

        // One gap covering the whole window, no phantom cell.
        assertEquals(1, cells.size)
        assertTrue(cells[0].isGap)
        assertEquals(window.startUtcMillis, cells[0].startUtcMillis)
        assertEquals(window.endUtcMillis, cells[0].endUtcMillis)
    }

    // ── T2: vertical target selection ─────────────────────────────────────

    @Test
    fun `up and down land on the program airing at the same time`() {
        val start = at(18)
        val focused = rowCells("a", listOf(program(start, 60, title = "A18")), windowFrom(start))[0]
        val rows = listOf(
            listOf(focused),
            rowCells(
                "b",
                listOf(
                    program(start, 30, title = "B18"),
                    program(start + 30 * minute, 30, title = "B1830"),
                ),
                windowFrom(start),
            ),
        )

        val down = verticalTarget(rows, fromRow = 0, fromCell = focused, direction = 1)
        assertNotNull(down)
        assertEquals(1, down!!.rowIndex)
        // The containing program, not the greatest overlap (both overlap fully).
        assertEquals("B18", down.cell.title)

        // And back up from the second half lands on the same containing program
        // in the row above.
        val back = verticalTarget(rows, fromRow = 1, fromCell = rows[1][1], direction = -1)
        assertNotNull(back)
        assertEquals("A18", back!!.cell.title)
    }

    @Test
    fun `with a gap the target is the greatest overlap, ties to the earlier start`() {
        val windowStart = at(18)
        val rows = listOf(
            // Focused on a gap from 18:50 to 19:00.
            rowCells(
                "a",
                listOf(
                    program(windowStart, 50, title = "A1850"),
                    program(at(19), 60, title = "A19"),
                ),
                windowFrom(windowStart),
            ),
            rowCells(
                "b",
                listOf(
                    program(at(18), 40, title = "B1840"),
                    program(at(18, 40), 20, title = "B1840b"),
                ),
                windowFrom(windowStart),
            ),
        )

        val gap = rows[0].first { it.isGap && it.startUtcMillis == at(18, 50) }
        val down = verticalTarget(rows, fromRow = 0, fromCell = gap, direction = 1)

        assertNotNull(down)
        // 18:40-19:00 overlaps the gap fully (20 min) and 18:00-18:40 not at all.
        assertEquals("B1840b", down!!.cell.title)
    }

    /**
     * REPOINTED (2026-11-12, build 262): this used to pin that an empty row is
     * SKIPPED for the next one with programs, which is the field bug - two
     * channels with no EPG data sat at the top of the guide, unreachable from
     * below, and a UP that skipped them found nothing and ejected focus to the
     * header. The empty row is drawn, has a channel and has a focusable gap
     * cell, so it is a stop; the row beyond it is reached by pressing again.
     */
    @Test
    fun `an empty row is a stop of its own, not a skip`() {
        val start = at(18)
        val focused = rowCells("a", listOf(program(start, 60, title = "A")), windowFrom(start))[0]
        val rows = listOf(
            listOf(focused),
            rowCells("b", emptyList(), windowFrom(start)),
            rowCells("c", listOf(program(start, 60, title = "C")), windowFrom(start)),
        )

        val down = verticalTarget(rows, fromRow = 0, fromCell = focused, direction = 1)
        assertNotNull("the empty row must be landable", down)
        assertEquals(1, down!!.rowIndex)
        assertTrue("and the landing cell is its gap", down.cell.isGap)

        // Pressing again continues past it, into the row that has programs.
        val beyond = verticalTarget(rows, fromRow = 1, fromCell = down.cell, direction = 1)
        assertNotNull(beyond)
        assertEquals(2, beyond!!.rowIndex)
        assertEquals("C", beyond.cell.title)

        // And back up lands on the empty row again rather than skipping it.
        val back = verticalTarget(rows, fromRow = 2, fromCell = rows[2][0], direction = -1)
        assertNotNull(back)
        assertEquals(1, back!!.rowIndex)
        assertTrue(back.cell.isGap)

        // At the last row a Down has no target at all: a defined edge no-op.
        assertNull(verticalTarget(rows, fromRow = 2, fromCell = rows[2][0], direction = 1))
    }

    @Test
    fun `up through empty rows never runs out of targets above the first row`() {
        // S2: from a program row with nothing but gap-only rows above it, UP
        // lands on the nearest one. Null here is what made the caller eject focus
        // to the header from halfway down the guide.
        val start = at(18)
        val rows = listOf(
            rowCells("a", emptyList(), windowFrom(start)),
            rowCells("b", emptyList(), windowFrom(start)),
            rowCells("c", listOf(program(start, 60, title = "C")), windowFrom(start)),
        )

        val up = verticalTarget(rows, fromRow = 2, fromCell = rows[2][0], direction = -1)
        assertNotNull(up)
        assertEquals(1, up!!.rowIndex)

        // S4: only the FIRST row has nothing above it - that is the one case the
        // caller turns into the header.
        assertNull(verticalTarget(rows, fromRow = 0, fromCell = rows[0][0], direction = -1))
    }

    @Test
    fun `a row with programs still picks the program, not its gaps`() {
        val start = at(18)
        val focused = rowCells("a", listOf(program(start, 60, title = "A")), windowFrom(start))[0]
        val rows = listOf(
            listOf(focused),
            rowCells(
                "b",
                listOf(
                    program(start, 20, title = "B0"),
                    program(start + 40 * minute, 20, title = "B40"),
                ),
                windowFrom(start),
            ),
        )

        // 18:50 on the row below is a gap between the two programs; the target
        // must still be a program, exactly as before the empty-row fix.
        val down = verticalTarget(rows, fromRow = 0, fromCell = focused, direction = 1)
        assertNotNull(down)
        assertFalse(down!!.cell.isGap)
    }

    @Test
    fun `horizontal adjacency walks slots and stops at the row edges`() {
        val windowStart = at(18)
        val cells = rowCells(
            "ch1",
            listOf(
                program(windowStart, 30, title = "One"),
                program(at(19), 60, title = "Two"),
            ),
            windowFrom(windowStart),
        )

        // One step right of the first program is the 30-minute hole; the step
        // after that is the next program.
        assertTrue(horizontalTarget(cells, cells[0].id, 1)!!.isGap)
        assertEquals("Two", horizontalTarget(cells, cells[1].id, 1)?.title)
        assertNull(horizontalTarget(cells, cells[0].id, -1))
        assertNull(horizontalTarget(cells, cells.last().id, 1))
    }

    // ── T3: window paging ─────────────────────────────────────────────────

    @Test
    fun `right pages three hours forward`() {
        val window = GridWindow.opening(at(18, 10))
        val next = window.paged(direction = 1, floorStartUtcMillis = at(18), maxEndUtcMillis = null)

        assertEquals(at(21), next.startUtcMillis)
        assertEquals(at(21) + 6 * hour, next.endUtcMillis)
    }

    @Test
    fun `left at the now window is a no-op`() {
        val window = GridWindow.opening(at(18, 10))
        val back = window.paged(direction = -1, floorStartUtcMillis = at(18), maxEndUtcMillis = null)

        assertEquals(window, back)
    }

    @Test
    fun `left pages back and clamps to the now window`() {
        val window = windowFrom(at(21))
        val floor = at(18)

        val back = window.paged(direction = -1, floorStartUtcMillis = floor, maxEndUtcMillis = null)
        assertEquals(at(18), back.startUtcMillis)

        // From the 19:00 window a full page would straddle 17:00; the clamp stops
        // at the now window rather than exposing time before it.
        val straddle = windowFrom(at(19))
        assertEquals(at(18), straddle.paged(-1, floor, null).startUtcMillis)
    }

    @Test
    fun `the axis pages back to the hour the guide's past edge falls in`() {
        // 2026-12-04 field report: at 7:40pm the grid could not show anything
        // before 7pm. The floor was `opening(now)`'s start - the clock's own
        // hour - so every program that had already started was one page too far
        // left, and LEFT at the edge went to the channel column instead.
        val now = at(19, 40)
        val floor = GridWindow.pastFloor(now)

        assertEquals("the floor is the hour two hours behind the clock", at(17), floor)

        val window = GridWindow.opening(now)
        val back = window.paged(direction = -1, floorStartUtcMillis = floor, maxEndUtcMillis = null)

        assertEquals("and a page back reaches it", at(17), back.startUtcMillis)
        assertEquals("keeping the window's own span", 6 * hour, back.durationMs)
        assertEquals(
            "at the floor itself another LEFT is a no-op, so the caller can take " +
                "the channel column instead of scrolling nothing",
            back,
            back.paged(direction = -1, floorStartUtcMillis = floor, maxEndUtcMillis = null)
        )
    }

    @Test
    fun `the per-channel cap covers the drawn span plus past margin`() {
        // Batch C (2026-12-19): the grid entry read is the drawn six-hour
        // window plus a two-hour past margin, not the old ten-hour READ cap.
        val pastHours = com.kennyb1201.kbstream.data.iptv.EpgWindow.READ_PAST_MS / hour
        assertEquals(
            "the past margin is EpgWindow's past half",
            pastHours.toInt(),
            GuideGrid.PAST_MARGIN_HOURS
        )
        assertEquals(
            "the grid reads the drawn span plus the past margin",
            GRID_SPAN_HOURS + pastHours.toInt(),
            GuideGrid.READ_WINDOW_HOURS
        )
        assertEquals(
            "the cap has to cover the read window it claims",
            (GuideGrid.READ_WINDOW_HOURS * GuideGrid.PROGRAMS_PER_HOUR),
            GuideGrid.PER_CHANNEL_LIMIT
        )
        assertTrue(
            "and it is trimmed from the old ten-hour cap",
            GuideGrid.PER_CHANNEL_LIMIT < 10 * GuideGrid.PROGRAMS_PER_HOUR
        )
    }

    @Test
    fun `the past floor is the guide's read window, not a second copy of it`() {
        val now = at(19, 40)

        assertEquals(
            "the axis may reach exactly what the grid is loaded with - a floor " +
                "inside the read window would hide loaded programs, and one " +
                "outside it would page into gaps",
            floorToHour(now - com.kennyb1201.kbstream.data.iptv.EpgWindow.READ_PAST_MS),
            GridWindow.pastFloor(now)
        )
    }

    @Test
    fun `paging stops at the guide's last program`() {
        val window = windowFrom(at(18))
        val maxEnd = at(20)

        // The next page would open at 21:00, past the last imported program.
        assertEquals(window, window.paged(1, at(18), maxEnd))
    }

    // ── Header ────────────────────────────────────────────────────────────

    @Test
    fun `the header labels every hour and dates the first and the day change`() {
        val window = windowFrom(at(22))
        val marks = hourMarks(window, use24Hour = false)

        // Every hour AND its half (2026-11-26): twelve marks over six hours.
        assertEquals(12, marks.size)
        assertEquals(0, marks[0].offsetMinutes)
        assertEquals("10 PM", marks[0].label)
        assertEquals("10:30 PM", marks[1].label)
        assertEquals(30, marks[1].offsetMinutes)
        assertNotNull(marks[0].dayLabel)

        // Midnight opens a new day and says so.
        val midnight = marks.first { it.label == "12 AM" }
        assertNotNull(midnight.dayLabel)

        // A mark inside the same day carries no date.
        assertNull(marks.first { it.label == "11 PM" }.dayLabel)
    }

    @Test
    fun `hour labels are 12 hour spellings`() {
        assertEquals("12 AM", hourLabel(0, use24Hour = false))
        assertEquals("12 PM", hourLabel(12, use24Hour = false))
        assertEquals("6 PM", hourLabel(18, use24Hour = false))
        assertEquals("1 AM", hourLabel(1, use24Hour = false))
        // The 24-hour ruler: settings -> Interface, and the labels the cells
        // under it use, so the strip and the slots cannot disagree.
        assertEquals("00:00", hourLabel(0, use24Hour = true))
        assertEquals("09:00", hourLabel(9, use24Hour = true))
        assertEquals("18:00", hourLabel(18, use24Hour = true))
    }

    // ── Cell content ──────────────────────────────────────────────────────

    @Test
    fun `the live cell fills with elapsed time and a gap never does`() {
        val start = at(18)
        val live = rowCells("ch1", listOf(program(start, 60)), windowFrom(start))[0]

        assertEquals(0f, liveFillFraction(live, start), 0.001f)
        assertEquals(0.5f, liveFillFraction(live, start + 30 * minute), 0.001f)
        assertEquals(1f, liveFillFraction(live, start + 90 * minute), 0.001f)

        val gap = GridCell(
            id = "gap|x|1|2",
            channelKey = "ch1",
            startUtcMillis = start,
            endUtcMillis = start + 30 * minute,
        )
        assertEquals(0f, liveFillFraction(gap, start + 10 * minute), 0.001f)
        assertEquals("No program data", gridCellHeadline(gap, start, use24Hour = false))
    }

    // ── Sliding window ────────────────────────────────────────────────────

    @Test
    fun `the sliding window keeps the programs it already has`() {
        val program = program(at(18), 120)
        // A 19:00 window still shows the 18:00-20:00 film, so it is kept.
        assertTrue(keepForWindow(program, windowFrom(at(19))))

        // Two pages later it is entirely behind the view and can be dropped.
        assertFalse(keepForWindow(program, windowFrom(at(24))))
    }

    @Test
    fun `merging a second window read dedupes by channel and start`() {
        val a = program(at(18), 60, title = "A")
        val merged = mergeWindowPrograms(
            existing = listOf(a),
            incoming = listOf(program(at(18), 60, title = "A"), program(at(19), 60, title = "B")),
        )

        assertEquals(listOf("A", "B"), merged.map { it.title })
    }

    // ── T7: group order ───────────────────────────────────────────────────

    @Test
    fun `saved order applies to playlist groups only and pins the three heads`() {
        val labels = listOf("All", "Recent", "Favorites", "News", "Sports", "Movies")

        val applied = applyGroupOrder(labels, listOf("Movies", "News"))

        assertEquals(
            listOf("All", "Recent", "Favorites", "Movies", "News", "Sports"),
            applied,
        )
    }

    @Test
    fun `a stale label is pruned and a new group lands at the end`() {
        val labels = listOf("All", "News", "Sports", "Docs")

        val applied = applyGroupOrder(labels, listOf("Gone", "Sports"))

        assertEquals(listOf("All", "Sports", "News", "Docs"), applied)
        assertEquals(listOf("Sports"), pruneGroupOrder(listOf("Gone", "Sports"), labels))
    }

    @Test
    fun `the pinned heads never move, even if a saved order names them`() {
        val labels = listOf("All", "Recent", "Favorites", "News")

        val applied = applyGroupOrder(labels, listOf("News", "All", "Favorites"))

        assertEquals(listOf("All", "Recent", "Favorites", "News"), applied)
    }

    @Test
    fun `the base group order is playlist first encounter, not hash order`() {
        // Regression pin for 4778b09ac: a plain HashMap reordered these keys by
        // bucket (Zebra, Alpha, Movies, Kids), changing the sidebar's base order.
        // The lineup's first-encounter order is deliberately non-alphabetical.
        val lineup = listOf(
            channel(id = "z1", group = "Zebra"),
            channel(id = "m1", group = "Movies"),
            channel(id = "z2", group = "Zebra"),
            channel(id = "a1", group = "Alpha"),
            channel(id = "k1", group = "Kids"),
        )

        val grouped = buildGuideGroupMembership(
            channels = lineup,
            favorites = emptySet(),
            recentChannelKeys = emptyList(),
            channelKey = { it.channel.id },
        )

        val playlistGroups = grouped.keys.filterNot { it in GRID_PINNED_GROUPS }
        assertEquals(listOf("Zebra", "Movies", "Alpha", "Kids"), playlistGroups)
        assertEquals(listOf("z1", "z2"), grouped.getValue("Zebra").map { it.channel.id })
    }

    @Test
    fun `moving a group up and down leaves the ends alone`() {
        val labels = listOf("A", "B", "C")

        assertEquals(listOf("B", "A", "C"), moveGroupOrder(labels, 1, -1))
        assertEquals(listOf("A", "C", "B"), moveGroupOrder(labels, 1, 1))
        // Defined no-ops, not wraps.
        assertEquals(labels, moveGroupOrder(labels, 0, -1))
        assertEquals(labels, moveGroupOrder(labels, 2, 1))
        assertEquals(labels, moveGroupOrder(labels, 5, 1))
    }

    @Test
    fun `group order survives the round trip through its stored form`() {
        val labels = listOf("News", "Sci-Fi \"HD\"", "Kids & Family", "Espa\u00f1ol")

        val encoded = encodeGroupOrder(labels)

        assertTrue(encoded.startsWith("["))
        assertTrue(encoded.endsWith("]"))
        assertEquals(labels, decodeGroupOrder(encoded))
        assertEquals(emptyList<String>(), decodeGroupOrder(null))
        assertEquals(emptyList<String>(), decodeGroupOrder(""))
        assertEquals(emptyList<String>(), decodeGroupOrder("not json"))
        assertEquals(emptyList<String>(), decodeGroupOrder("[unquoted]"))
    }

    @Test
    fun `reorderable labels exclude the pinned heads`() {
        assertEquals(
            listOf("News", "Sports"),
            reorderableGroupLabels(listOf("All", "Recent", "Favorites", "News", "Sports")),
        )
    }

    // ── The cell model carries the program ────────────────────────────────

    @Test
    fun `grid programs keep the row's message fields for the strip`() {
        val start = at(18)
        val rows = listOf(
            EpgProgramRow(
                channelId = "guide-id",
                title = "News at Six",
                description = "The day's headlines.",
                category = "News",
                startUtcMillis = start,
                endUtcMillis = start + 30 * minute,
            )
        )

        val program = gridProgramsOf("playlist-ch", rows).single()

        assertEquals("playlist-ch", program.channelKey)
        assertEquals("The day's headlines.", program.description)
        // Round 3 (F14a): the category rides along for the top block.
        assertEquals("News", program.category)
        // A zero-length row would be invisible and unfocusable; it is dropped.
        assertEquals(
            emptyList<GridProgram>(),
            gridProgramsOf(
                "x",
                listOf(rows.single().copy(endUtcMillis = rows.single().startUtcMillis)),
            ),
        )
    }

    // ── The fixed span and the fixed scale ────────────────────────────────

    @Test
    fun `both grids open on the fixed six-hour span`() {
        val window = GridWindow.opening(at(18))
        assertEquals(6, GRID_SPAN_HOURS)
        assertEquals(6 * hour, window.durationMs)
    }

    @Test
    fun `a page keeps the window's own span`() {
        val window = GridWindow.opening(at(18))
        val page = window.paged(
            direction = 1,
            floorStartUtcMillis = window.startUtcMillis,
            maxEndUtcMillis = null,
        )
        assertEquals(6 * hour, page.durationMs)
        assertEquals(window.startUtcMillis + GuideGrid.PAGE_MS, page.startUtcMillis)
    }

    @Test
    fun `the scale is six dp a minute, at any span`() {
        assertEquals(6, GRID_SCALE_DP_PER_MIN)
        val start = at(18)
        assertEquals(180, cellWidthDp(start, start + 30 * minute))
        assertEquals(360, cellWidthDp(start, start + 60 * minute))
        assertEquals(720, cellWidthDp(start, start + 120 * minute))
    }

    @Test
    fun `the canvas is the span's width, 2160dp at six hours`() {
        assertEquals(2160, contentWidthDp(GRID_SPAN_HOURS))
        assertEquals(2160, gridContentWidthDp(GridWindow.opening(at(18))))
        // An hour mark is 360dp at the new scale.
        assertEquals(360, GuideGrid.MINUTES_PER_HOUR * GRID_SCALE_DP_PER_MIN)
    }

    // ── Half-hour density: the stripe, the ticks, the title gate (2026-12-11) ──

    @Test
    fun `the half-hour stripe follows the start half-hour's parity`() {
        // Built in the zone it is read in, so the assertion does not depend on
        // the machine's own clock.
        val zone = java.util.TimeZone.getTimeZone("America/New_York")
        val cal = java.util.Calendar.getInstance(zone)
        cal.clear()
        cal.set(2026, java.util.Calendar.NOVEMBER, 7, 18, 0, 0)
        val sixPm = cal.timeInMillis
        // 6:00 PM is an even half-hour; 6:30 PM the odd one beside it.
        assertTrue(halfHourStripeEven(sixPm, zone))
        assertFalse(halfHourStripeEven(sixPm + 30 * minute, zone))
        assertTrue(halfHourStripeEven(sixPm + 60 * minute, zone))
        // A long cell keeps its START parity: the 6:00 film through to 8:00
        // draws in the even shade all the way across.
        assertTrue(halfHourStripeEven(sixPm, zone))
    }

    @Test
    fun `a long cell ticks every boundary it crosses and none it lands on`() {
        val window = GridWindow.opening(at(18))
        val start = window.startUtcMillis

        // A half-hour cell from :00 to :30 crosses nothing.
        assertEquals(
            emptyList<GridBoundaryTick>(),
            halfHourBoundaryTicks(start, start + 30 * minute, start)
        )
        // 6:00-7:00 crosses only the :30 boundary, 180dp in.
        assertEquals(
            listOf(GridBoundaryTick(offsetDp = 180, isHour = false)),
            halfHourBoundaryTicks(start, start + 60 * minute, start)
        )
        // A 6:00-7:30 film crosses the :30 and the hour; its own end is a
        // boundary but not one it crosses.
        assertEquals(
            listOf(
                GridBoundaryTick(offsetDp = 180, isHour = false),
                GridBoundaryTick(offsetDp = 360, isHour = true)
            ),
            halfHourBoundaryTicks(start, start + 90 * minute, start)
        )
        // A 6:00-8:30 film crosses :30, the hour, :30 and the hour - and its
        // own end at 8:30 is a boundary it LANDS on, not one it crosses, which
        // is the same rule the 7:30 case above asserts.
        assertEquals(
            listOf(180, 360, 540, 720),
            halfHourBoundaryTicks(start, start + 150 * minute, start).map { it.offsetDp }
        )
        // Started mid-half-hour: only boundaries strictly inside the span.
        assertEquals(
            listOf(GridBoundaryTick(offsetDp = 180, isHour = true)),
            halfHourBoundaryTicks(start + 30 * minute, start + 90 * minute, start)
        )
    }

    @Test
    fun `the title gate is two lines at a half-hour and one below it`() {
        assertEquals(1, cellTitleMaxLines(179, secondLine = false))
        assertEquals(2, cellTitleMaxLines(180, secondLine = false))
        assertEquals(2, cellTitleMaxLines(360, secondLine = false))
        // The score/reminder slot wins the second line, so the title caps.
        assertEquals(1, cellTitleMaxLines(180, secondLine = true))
        assertEquals(1, cellTitleMaxLines(360, secondLine = true))
        // The gate is one half-hour at the shared scale, not a literal.
        assertEquals(180, TWO_LINE_MIN_WIDTH_DP)
    }

    @Test
    fun `the geometry line names the scale, the half-hour and the row`() {
        assertEquals("grid scale=6 halfDp=180 rowDp=56", guideGeometryLine())
        // The row grew for the second title line (F3).
        assertEquals(56, GRID_ROW_HEIGHT_DP)
    }

    @Test
    fun `the per-channel cap follows the read window, not the drawn span`() {
        // Six-hour span at sixteen programs an hour (Live TV M2): the five-minute
        // slot case, which 24 truncated by four hours.
        assertEquals(96, GuideGrid.programsPerWindow(GRID_SPAN_HOURS))
        // Batch C: the load cap covers the drawn span plus the past margin, so
        // it still reaches the far end of the drawn window (and drops nothing
        // inside the six-hour span) without the old ten-hour over-read.
        assertEquals(
            "the cap follows the read window, not the old ten-hour cap",
            GuideGrid.READ_WINDOW_HOURS * GuideGrid.PROGRAMS_PER_HOUR,
            GuideGrid.PER_CHANNEL_LIMIT
        )
        assertTrue(
            "a cap sized to the drawn span alone would truncate the guide's own tail",
            GuideGrid.PER_CHANNEL_LIMIT > GuideGrid.programsPerWindow(GRID_SPAN_HOURS)
        )
    }

    // ── Round 3: the top block's meta line ────────────────────────────────

    @Test
    fun `the meta names the channel, the time and a starts-in`() {
        val now = at(18)
        val cell = GridCell(
            id = "c1",
            channelKey = "ch1",
            startUtcMillis = now + 25 * minute,
            endUtcMillis = now + 85 * minute,
            title = "Film",
            description = null,
            category = "Movies",
        )
        val meta = gridDetailMeta("HBO", cell, now, use24Hour = false)
        assertTrue(meta, meta.startsWith("HBO · "))
        assertTrue(meta, meta.contains("Starts in 25 min"))
        assertTrue(meta, meta.endsWith(" · Movies"))
    }

    @Test
    fun `the meta says on-now for a live program and invents no rating`() {
        val now = at(18)
        val cell = GridCell(
            id = "c1",
            channelKey = "ch1",
            startUtcMillis = now - 10 * minute,
            endUtcMillis = now + 20 * minute,
            title = "News",
            description = null,
        )
        assertEquals("Sky · On now · 20 min left", gridDetailMeta("Sky", cell, now, use24Hour = false))
    }

    @Test
    fun `A5 manager rows keep hidden groups in order and list pinned collisions once`() {
        val labels = listOf("Sports", "All", "News", "Sports", "")
        assertEquals(listOf("Sports", "All", "News"), playlistGroupLabels(labels))
        val ordered = orderedPlaylistGroupLabels(labels, listOf("News", "Sports"))
        assertEquals(
            "hidden groups are still in the full reorder list",
            listOf("News", "Sports"),
            ordered
        )
        assertEquals(
            "moving keeps the hidden group in the order",
            listOf("Sports", "News"),
            moveGroupOrder(ordered, 0, 1)
        )
        val rows = buildGroupManagerRows(
            labels = listOf("Sports", "News", "All"),
            hiddenGroups = setOf("Sports", "All"),
            savedOrder = listOf("News", "Sports")
        )
        assertEquals(listOf("News", "Sports", "All"), rows.map { it.label })
        assertEquals(listOf(true, true, false), rows.map { it.reorderable })
        assertTrue(isHideableGroupLabel("All", listOf("Sports", "All")))
        assertTrue(!isHideableGroupLabel("All", listOf("Sports", "News")))
    }

    private fun channel(id: String, group: String?): IptvChannelWithEpg = IptvChannelWithEpg(
        channel = IptvChannel(
            id = id,
            name = id,
            displayName = id,
            streamUrl = "https://example.test/$id",
            groupTitle = group,
            logoUrl = null,
            tvgId = null,
            tvgName = null,
            tvgChno = null,
            catchup = null,
            catchupDays = null,
            catchupSource = null,
            providerChannelId = null,
        ),
        epgChannel = null,
        now = null,
        next = null,
    )
}
