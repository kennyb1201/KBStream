package com.kennyb1201.kbstream.data.mdblist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F1 of the 2026-12-13 tracker spec: the household's MDBList allowance is the
 * SUM of the devices' own spend, not the largest one.
 *
 * The 14:34 paste on 0.9.897 is the case: `budget=468/1000 own=465 shared=455`
 * on a key two devices had each spent about 465 of. The gate took the higher of
 * the two figures, so ~920 of 1,000 was invisible and the next call earned the
 * 429 the local 850/980 ceilings existed to prevent.
 */
class MdbListSpendLedgerTest {

    private val today = "2026-12-13"

    @Test
    fun `two devices' spend adds up`() {
        val record = MdbListSpendLedger.format(
            listOf(
                MdbListSpendLedger.Entry("kb-tcl", today, 465),
                MdbListSpendLedger.Entry("kb-phone", today, 455)
            )
        )
        assertEquals(
            "the phone's spend is added to the TCL's, which is the whole fix",
            455,
            MdbListSpendLedger.siblingsTotal(record, today, ownDevice = "kb-tcl")
        )
        assertEquals(
            "and from the other side, the TCL's 465 is what the phone adds",
            465,
            MdbListSpendLedger.siblingsTotal(record, today, ownDevice = "kb-phone")
        )
    }

    @Test
    fun `this device's own row is never added to itself`() {
        val record = MdbListSpendLedger.merge(null, "kb-tcl", today, 465)
        assertEquals(
            "its own count comes back in every pull; counting it would double the spend",
            0,
            MdbListSpendLedger.siblingsTotal(record, today, ownDevice = "kb-tcl")
        )
    }

    @Test
    fun `yesterday's spend is not today's`() {
        val record = MdbListSpendLedger.format(
            listOf(
                MdbListSpendLedger.Entry("kb-phone", "2026-12-12", 900),
                MdbListSpendLedger.Entry("kb-tcl", today, 10)
            )
        )
        assertEquals(
            "the allowance resets at UTC midnight",
            0,
            MdbListSpendLedger.siblingsTotal(record, today, ownDevice = "kb-tcl")
        )
        assertEquals(
            "and a merge drops the other day rather than carrying it forward",
            "kb-tcl|$today|10",
            MdbListSpendLedger.merge(record, "kb-phone", today, 0)
        )
    }

    @Test
    fun `one device's count only grows, and the larger one wins`() {
        val first = MdbListSpendLedger.merge(null, "kb-phone", today, 40)
        val ahead = MdbListSpendLedger.merge(first, "kb-phone", today, 90)
        assertEquals(90, MdbListSpendLedger.siblingsTotal(ahead, today, "kb-tcl"))
        val replay = MdbListSpendLedger.merge(ahead, "kb-phone", today, 50)
        assertEquals(
            "a replayed older figure must not hand quota back",
            90,
            MdbListSpendLedger.siblingsTotal(replay, today, "kb-tcl")
        )
    }

    @Test
    fun `a malformed entry is dropped, never read as zero`() {
        val record = "kb-phone|$today|90,garbage,kb-x|$today|,kb-y|2026-12-13|nope"
        assertEquals(90, MdbListSpendLedger.siblingsTotal(record, today, "kb-tcl"))
        assertEquals(
            "and nothing is invented into the record either",
            1,
            MdbListSpendLedger.parse(record).size
        )
    }

    @Test
    fun `a record from an older build is not parsed as a device`() {
        assertTrue(MdbListSpendLedger.parse(null).isEmpty())
        assertTrue(MdbListSpendLedger.parse("").isEmpty())
        assertEquals(0, MdbListSpendLedger.siblingsTotal(null, today, "kb-tcl"))
        assertEquals(
            "a blank device or day is dropped rather than merged under a blank name",
            "",
            MdbListSpendLedger.merge(null, "", today, 90)
        )
    }

    @Test
    fun `the record is one stable, greppable line`() {
        val record = MdbListSpendLedger.mergeAll(
            null,
            listOf(
                MdbListSpendLedger.Entry("kb-zzz", today, 3),
                MdbListSpendLedger.Entry("kb-aaa", today, 7)
            ),
            today
        )
        assertEquals("kb-aaa|$today|7,kb-zzz|$today|3", record)
        assertFalse("no key, token or title can appear in this format", record.contains(" "))
    }
}
