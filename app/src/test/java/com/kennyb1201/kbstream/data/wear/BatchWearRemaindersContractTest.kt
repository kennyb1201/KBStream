package com.kennyb1201.kbstream.data.wear

import com.kennyb1201.kbstream.data.widget.CwWidgetRow
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch Wear remainders: tile + message/data client on the existing payload. */
class BatchWearRemaindersContractTest {

    private fun row() = CwWidgetRow(
        parentType = "series",
        parentId = "tt1",
        streamId = "s1",
        showTitle = "Show",
        episodeTitle = "Ep 1",
        season = 1,
        episode = 1,
        isResume = true,
        positionMs = 1200L
    )

    @Test
    fun `tile and companion clients exist and are declared in the manifest`() {
        val root = findProjectRoot()
        val tile = File(root, "app/src/main/java/com/kennyb1201/kbstream/data/wear/WearTileService.kt").readText()
        assertTrue("tile service must be a TileService provider", tile.contains("TileService"))
        val transport = File(
            root,
            "app/src/main/java/com/kennyb1201/kbstream/data/wear/WearCompanionTransport.kt"
        ).readText()
        assertTrue(transport.contains("WearDataClient") && transport.contains("DataClient"))
        assertTrue(transport.contains("WearMessageClient") && transport.contains("MessageClient"))
        val manifest = File(root, "app/src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains(".data.wear.WearTileService"))
        assertTrue(manifest.contains("androidx.wear.tiles.action.BIND_TILE_PROVIDER"))
    }

    @Test
    fun `tile content follows active profile and never leaks across profiles`() {
        val active = WearCompanionRules.fromRows("kid", "kid", listOf(row()))
        assertEquals(listOf("tt1"), active.rows.map { it.parentId })
        val other = WearCompanionRules.fromRows("parent", "kid", listOf(row()))
        assertTrue("a sibling profile sees a neutral empty tile", other.rows.isEmpty())
        val neutral = WearCompanionRules.fromRows(null, null, emptyList())
        assertTrue("signed out or no CW is a neutral tile", neutral.rows.isEmpty())
    }

    private fun findProjectRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "app/src/main/AndroidManifest.xml").isFile) return dir
            dir = dir.parentFile
        }
        throw AssertionError("project root not found")
    }
}
