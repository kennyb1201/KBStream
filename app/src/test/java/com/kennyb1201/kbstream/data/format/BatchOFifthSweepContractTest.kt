package com.kennyb1201.kbstream.data.format

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch O (fifth sweep): display dates follow the device locale and RTL is enabled. */
class BatchOFifthSweepContractTest {

    private fun read(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                val candidate = File(dir, "${prefix}$path")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $path")
    }

    @Test
    fun `display date is locale aware and manifest supports rtl`() {
        val dates = read("src/main/java/com/kennyb1201/kbstream/data/format/DateFormats.kt")
        assertTrue(dates.contains("getLocalizedDateTimePattern("))
        assertTrue(dates.contains("fun displayDate(locale: Locale = AppLanguage.currentDisplayLocale())"))
        val manifest = read("src/main/AndroidManifest.xml")
        assertTrue(manifest.contains("android:supportsRtl=\"true\""))
    }
}
