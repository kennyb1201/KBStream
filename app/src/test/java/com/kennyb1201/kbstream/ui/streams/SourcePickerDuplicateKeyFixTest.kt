package com.kennyb1201.kbstream.ui.streams

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.domain.streamengine.StreamKey
import com.kennyb1201.kbstream.domain.streamengine.StreamKeyOrdinals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** SourcePicker duplicate-key fix: uniqueness by construction and stable focus keys. */
class SourcePickerDuplicateKeyFixTest {

    private val addon = "a".repeat(64)
    private val hash = "955d27ec".padEnd(40, 'a')

    private fun hashOnly() = Stream(
        infoHash = hash,
        fileIdx = 1,
        addonName = "Addon",
        sourceKey = StreamKey.of(
            Stream(infoHash = hash, fileIdx = 1),
            addon,
            0
        )
    )

    @Test
    fun `stale presentation plus a tab row not in All still gives distinct keys`() {
        val row = hashOnly()
        val tabOnly = row.copy(infoHash = "b".repeat(40))
        val oldAll = listOf(row)
        val presentation = PickerPresentation(
            rowKeys = listOf("old-key"),
            rowCount = oldAll.size,
            snapshotId = 1L,
            snapshotRows = oldAll
        )
        val newAll = listOf(row)
        val visible = listOf(row, tabOnly)

        val result = StreamItemKeys.visible(visible, newAll, presentation)

        assertEquals(visible.size, result.keys.toSet().size)
        assertEquals(visible.size, result.keys.size)
        assertEquals("stale presentation falls back", false, result.paired)
    }

    @Test
    fun `the same instance twice is suffixed and counted`() {
        val row = hashOnly()
        val result = StreamItemKeys.visible(
            listOf(row, row),
            listOf(row, row),
            PickerPresentation()
        )

        assertEquals(2, result.keys.toSet().size)
        assertTrue(result.keys[1].endsWith("#2"))
        assertTrue(result.diagnostics.contains("duplicate-avoided="))
        assertTrue(result.diagnostics.contains("fallback="))
        assertTrue(result.diagnostics.contains("byIdentity="))
        assertTrue(result.diagnostics.contains("repeat="))
    }

    @Test
    fun `duplicate sourceKey twins are distinct by construction`() {
        val first = hashOnly()
        val second = first.copy()
        val result = StreamItemKeys.visible(
            listOf(first, second),
            listOf(first, second),
            PickerPresentation()
        )

        assertEquals(2, result.keys.toSet().size)
        assertEquals(false, result.keys[0] == result.keys[1])
        assertTrue(result.duplicateAvoided >= 1)
    }

    @Test
    fun `presentation landing does not flip a visible subset's keys`() {
        val first = hashOnly()
        val second = first.copy()
        val snapshot = listOf(first, second)
        val keys = StreamItemKeys.of(snapshot)
        val presentation = PickerPresentation(
            rowKeys = keys,
            rowCount = snapshot.size,
            snapshotId = 9L,
            snapshotRows = snapshot
        )
        val visible = listOf(second)

        val unpaired = StreamItemKeys.visible(visible, snapshot, PickerPresentation())
        val paired = StreamItemKeys.visible(visible, snapshot, presentation)

        assertEquals(unpaired.keys, paired.keys)
        assertTrue(paired.paired)
        assertEquals(visible.size, paired.keys.toSet().size)
    }

    @Test
    fun `a valid presentation uses byIdentity keys for the same visible list`() {
        val first = hashOnly()
        val second = first.copy(infoHash = "c".repeat(40))
        val snapshot = listOf(first, second)
        val presentation = PickerPresentation(
            rowKeys = StreamItemKeys.of(snapshot),
            rowCount = snapshot.size,
            snapshotId = 4L,
            snapshotRows = snapshot
        )

        val result = StreamItemKeys.visible(snapshot, snapshot, presentation)

        assertEquals(StreamItemKeys.of(snapshot), result.keys)
        assertEquals(2, result.byIdentityCount)
        assertTrue(result.paired)
    }

    @Test
    fun `one fetch ordinal allocator keeps two same-manifest addons apart`() {
        val row = Stream(infoHash = hash, fileIdx = 1)
        val ordinals = StreamKeyOrdinals()

        val first = ordinals.next(row, addon)
        val second = ordinals.next(row, addon)

        assertEquals(false, first == second)
        assertTrue(first.endsWith("|#0"))
        assertTrue(second.endsWith("|#1"))
    }

    @Test
    fun `seeded ordinals never mint a key already present in the payload`() {
        val preKeyed = hashOnly()
        val unkeyed = Stream(infoHash = hash, fileIdx = 1, addonName = "Addon")
        val ordinals = StreamKeyOrdinals(listOf(preKeyed))

        val next = ordinals.next(unkeyed, addon)

        assertEquals(false, next == preKeyed.sourceKey)
        assertTrue(next.endsWith("|#1"))
    }
}
