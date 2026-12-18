package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch I of the fourth-round spec (M2 Pick Something chrome, M3 Phone Remote). */
class BatchIFourthRoundContractTest {

    private fun read(path: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/java/$path")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $path")
    }

    @Test
    fun `picker uses theme tokens shared chip and status plate`() {
        val picker = read("com/kennyb1201/kbstream/ui/search/PickerScreen.kt")
        assertTrue(!picker.contains("Color.White"))
        assertTrue(!picker.contains("fontSize"))
        assertTrue(!picker.contains("Color(0xE60A0E14)"))
        assertTrue(!picker.contains("32.dp"))
        assertTrue(picker.contains("KBScreenEdge"))
        assertTrue(picker.contains(".kbDialogPlate(KBShapeDialog)"))
        assertTrue(picker.contains("KBChoiceChip("))
        assertTrue(picker.contains("KBStatusMessage("))
    }

    @Test
    fun `phone remote uses themed field icons and large targets`() {
        val remote = read("com/kennyb1201/kbstream/ui/remote/RemoteScreen.kt")
        assertTrue(!remote.contains("OutlinedTextField"))
        assertTrue(remote.contains("KBTextField("))
        assertTrue(remote.contains("KBStatusMessage("))
        assertTrue(remote.contains("Icons.Filled.KeyboardArrowUp"))
        assertTrue(remote.contains("Icons.Filled.FastRewind"))
        assertTrue(remote.contains("Icons.Filled.PlayArrow"))
        assertTrue(remote.contains("Icons.Filled.FastForward"))
        assertTrue(!remote.contains("RemoteKey(\"▲\""))
        assertTrue(!remote.contains("RemoteKey(\"⏪"))
        assertTrue(remote.contains("danger = true"))
        assertTrue(remote.contains("KBButton(label = \"DONE\""))
        assertTrue(remote.contains("private val KEY_SIZE = 64.dp"))
    }
}
