package com.kennyb1201.kbstream.ui.components

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch K (fifth sweep): touch choice chips expose their selected state to TalkBack. */
class BatchKFifthSweepContractTest {

    @Test
    fun `touch choice chip reports selected state in semantics`() {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        var source: String? = null
        while (dir != null && source == null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(
                    dir,
                    "${prefix}src/main/java/com/kennyb1201/kbstream/ui/components/touch/TouchChips.kt"
                )
                if (candidate.isFile) source = candidate.readText()
            }
            dir = dir.parentFile
        }
        val chips = requireNotNull(source) { "TouchChips.kt missing" }
        assertTrue(chips.contains(".semantics { this.selected = selected }"))
        assertTrue(chips.contains("import androidx.compose.ui.semantics.selected"))
    }
}
