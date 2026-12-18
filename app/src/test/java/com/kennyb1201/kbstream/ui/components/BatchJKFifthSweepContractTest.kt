package com.kennyb1201.kbstream.ui.components

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch J (fifth sweep): danger text uses the hi token while fills keep the base tint. */
class BatchJKFifthSweepContractTest {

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
    fun `danger text is lifted and base tint stays on fills`() {
        assertTrue(
            read("com/kennyb1201/kbstream/ui/profiles/ProfileEditScreen.kt")
                .contains("color = KBDangerHi")
        )
        assertTrue(
            read("com/kennyb1201/kbstream/ui/profiles/ProfilePickerScreen.kt")
                .contains("color = KBDangerHi")
        )
        val detail = read("com/kennyb1201/kbstream/ui/detail/DetailScreen.kt")
        assertTrue(
            detail.contains(
                "color = KBDangerHi,\n                        style = MaterialTheme.typography.labelSmall"
            )
        )
        assertTrue(detail.contains(".background(KBDanger.copy(alpha = 0.22f))"))
    }
}
