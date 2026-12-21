package com.kennyb1201.kbstream.data.wear

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch E: wearable decision gate is "not now"; no dead exported service ships. */
class BatchWearDecisionTest {

    @Test
    fun `no wear tile service manifest sender or payload remains`() {
        val root = findProjectRoot()
        val wearDir = File(root, "app/src/main/java/com/kennyb1201/kbstream/data/wear")
        assertFalse("wear package must be absent", wearDir.exists())
        val manifest = File(root, "app/src/main/AndroidManifest.xml").readText()
        assertFalse(manifest.contains("BIND_TILE_PROVIDER"))
        assertFalse(manifest.contains("WearTileService"))
        assertFalse(manifest.contains("data.wear"))
        val main = File(root, "app/src/main/java/com/kennyb1201/kbstream")
        val refs = main.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .count { file ->
                val text = file.readText()
                text.contains("WearCompanionTransport") ||
                    text.contains("WearDataClient") ||
                    text.contains("WearMessageClient")
            }
        assertTrue("no production wear sender references", refs == 0)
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
