package com.kennyb1201.kbstream.data.badges

import com.kennyb1201.kbstream.data.addon.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The badge pass after the ANR fix (spec F1-F4, Sentry ANDROID-1X).
 *
 * The pre-fix pass resolved grouped rows twice inside one call and the same
 * rows again for each add-on tab. These tests hold the replacement's facts: one
 * resolution per distinct row per fetch, the group union still built from those
 * own results and still per list, the output unchanged for normal packs, and a
 * hard matcher budget for a pathological pattern.
 */
class BadgeSessionTest {

    private val fourK = StreamBadge(name = "4K", imageURL = "https://packs/4k.png")
    private val hdr = StreamBadge(name = "HDR", imageURL = "https://packs/hdr.png")
    private val hevc = StreamBadge(name = "HEVC", imageURL = "https://packs/hevc.png")

    private fun stream(
        title: String,
        group: String? = null,
        description: String? = null
    ): Stream = Stream(
        name = title,
        description = description,
        behaviorHints = group?.let {
            com.kennyb1201.kbstream.data.addon.StreamBehaviorHints(bingeGroup = it)
        }
    )

    private fun filter(pattern: String, badge: StreamBadge) : BadgeFilter =
        BadgeFilter(regex = Regex(pattern, RegexOption.IGNORE_CASE), badge = badge)

    private fun session(vararg filters: BadgeFilter): BadgeSession =
        BadgeSession(filters.toList(), oversizedPack = false, loadMs = 0L, cacheHit = true)

    private fun count(line: String, field: String): Int =
        Regex("""$field=(\d+)""").find(line)!!.groupValues[1].toInt()

    @Test
    fun `an ungrouped row keeps its own badges in pack order`() {
        val pass = session(
            filter("4k", fourK),
            filter("hdr", hdr)
        )
        val row = stream("4K HDR release")

        assertEquals(listOf(fourK, hdr), pass.apply(listOf(row)).single().badges)
    }

    @Test
    fun `a grouped row takes the group union without a second resolve`() {
        val pass = session(
            filter("4k", fourK),
            filter("hdr", hdr)
        )
        val a = stream("a 4K line", group = "release-1")
        val b = stream("an HDR line", group = "release-1")

        val badged = pass.apply(listOf(a, b))

        assertEquals(listOf(fourK, hdr), badged[0].badges)
        assertEquals(listOf(fourK, hdr), badged[1].badges)
        // One own-resolution per row: the union added none.
        assertEquals(2, count(pass.reportLine(), "resolves"))
        assertEquals(2, count(pass.reportLine(), "grouped"))
    }

    @Test
    fun `a tab's group union does not widen from a row the tab cannot see`() {
        val pass = session(
            filter("4k", fourK),
            filter("hdr", hdr)
        )
        val a = stream("a 4K line", group = "release-1")
        val b = stream("an HDR line", group = "release-1")

        // Merged All sees both members, and shares the rows' own results.
        val merged = pass.apply(listOf(a, b))
        assertEquals(listOf(fourK, hdr), merged[1].badges)

        // This add-on's tab carries only b. Its union is built from the tab's
        // rows, so it must not inherit a's 4K badge.
        assertEquals(listOf(hdr), pass.apply(listOf(b)).single().badges)
    }

    @Test
    fun `a row shared by All and a tab resolves once`() {
        val pass = session(filter("4k", fourK))
        val a = stream("a 4K line")
        val b = stream("plain")
        val c = stream("also plain")

        pass.apply(listOf(a, b))
        pass.apply(listOf(b, c))

        // Distinct rows, not four passes: a, b, c. `streams` is the merged
        // list's own size, so the field check can read resolves ≈ streams.
        assertEquals(3, count(pass.reportLine(), "resolves"))
        assertEquals(2, count(pass.reportLine(), "streams"))
    }

    @Test
    fun `a row with no badges is the same object and a badged row is a copy`() {
        val pass = session(filter("4k", fourK))
        val plain = stream("plain")
        val match = stream("a 4K line")

        val badged = pass.apply(listOf(plain, match))

        assertSame("a bare row must keep its identity", plain, badged[0])
        assertTrue("a badged row must not be edited in place", match !== badged[1])
        assertEquals(emptyList<StreamBadge>(), match.badges)
        assertEquals(listOf(fourK), badged[1].badges)
    }

    @Test
    fun `duplicate badge keys collapse to the first in pack order`() {
        val first = StreamBadge(name = "4K", imageURL = "https://packs/4k.png")
        val second = StreamBadge(name = "4K again", imageURL = "https://packs/4k.png")
        val pass = session(filter("4k", first), filter("4k", second))

        assertEquals(listOf(first), pass.apply(listOf(stream("4K"))).single().badges)
    }

    @Test
    fun `a blank group is not a group`() {
        val pass = session(filter("4k", fourK))
        val row = stream("a 4K line", group = "   ")

        assertEquals(listOf(fourK), pass.apply(listOf(row)).single().badges)
        assertEquals(0, count(pass.reportLine(), "grouped"))
    }

    @Test
    fun `a catastrophic pattern spends its budget and the other filters still match`() {
        // Nested quantifier over long non-matching text: without a bound this
        // is the shape that hangs source resolution / the ANR window.
        val pass = session(
            filter("(a+)+$", fourK),
            filter("hdr", hdr)
        )
        // Under the candidate cap, so the trailing `b` that defeats the
        // anchored quantifier survives truncation too.
        val row = stream("HDR " + "a".repeat(1_500) + "b")

        val badged = pass.apply(listOf(row))

        assertEquals(listOf(hdr), badged.single().badges)
        assertEquals(1, count(pass.reportLine(), "budgetSkips"))
    }

    @Test
    fun `a long candidate is truncated from the beginning and counted`() {
        val pass = session(filter("^4k", fourK))
        val row = stream("4K at the start", description = "x".repeat(5_000))

        assertEquals(listOf(fourK), pass.apply(listOf(row)).single().badges)
        assertEquals(1, count(pass.reportLine(), "truncated"))
    }

    @Test
    fun `an oversized stored pack skips matching and says so`() {
        val pass = BadgeSession(
            filters = emptyList(),
            oversizedPack = true,
            loadMs = 3L,
            cacheHit = false
        )
        val row = stream("4K")

        assertSame(row, pass.apply(listOf(row)).single())
        val line = pass.reportLine()
        assertEquals(1, count(line, "oversizedPack"))
        assertEquals(0, count(line, "resolves"))
        assertTrue(line.contains("cache=miss"))
        assertTrue(line.contains("loadMs=3"))
    }
}
