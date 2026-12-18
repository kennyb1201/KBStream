package com.kennyb1201.kbstream.ui.mobile

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch E (fifth sweep): small-tile Coil configs are right-sized and remembered. */
class BatchEFifthSweepContractTest {

    private fun read(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                val candidate = File(dir, "${prefix}src/main/java/$path")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $path")
    }

    @Test
    fun `stats and catalog builder small tiles use remembered rgb565 requests without crossfade`() {
        val stats = read("com/kennyb1201/kbstream/ui/mobile/StatsScreenMobile.kt")
        val catalog = read("com/kennyb1201/kbstream/ui/addons/CatalogBuilderScreen.kt")
        assertTrue(stats.contains("Batch E: small tile, dropped 8888+crossfade."))
        assertTrue(stats.contains(".allowRgb565(true)"))
        assertTrue(stats.contains("model = remember(poster)"))
        assertTrue(catalog.contains("Batch E: small tile, dropped 8888+crossfade."))
        assertTrue(catalog.contains(".allowRgb565(true)"))
        assertTrue(catalog.contains("model = remember(meta.poster)"))
    }
}
