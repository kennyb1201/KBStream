package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch E2: no drag acts through a panel on either engine.
 *
 * Seek/brightness/volume gestures must be refused while INFO, error, BYW or
 * the Up Next card is on screen, as the settings sheet and pickers already are.
 */
class PlayerGestureGateParityContractTest {

    @Test
    fun `both engines block gestures for info, error, byw and up next`() {
        val native = gateOf(read("NativePlayerActivity.kt"), "override fun gesturesAllowed(): Boolean =")
        listOf(
            "!showSettingsPanel",
            "!isPickerShowing",
            "!isGuideOverlayShowing",
            "infoPanel.visibility != View.VISIBLE",
            "errorContainer.visibility != View.VISIBLE",
            "!creditsPanelForeground()",
            "nextUpPanel.visibility == View.VISIBLE",
            "bywUi.isVisible"
        ).forEach { condition ->
            assertTrue("the main player must refuse gestures while: $condition", native.contains(condition))
        }

        val mpv = gateOf(read("MpvPlayerActivity.kt"), "override fun gesturesAllowed(): Boolean =")
        listOf(
            "settingsContainer?.visibility != View.VISIBLE",
            "pickerContainer?.visibility != View.VISIBLE",
            "!infoPanelVisible",
            "errorContainer?.visibility != View.VISIBLE",
            "nextUpPanel?.visibility != View.VISIBLE",
            "bywUi?.isVisible != true"
        ).forEach { condition ->
            assertTrue("MPV must refuse gestures while: $condition", mpv.contains(condition))
        }
    }

    private fun gateOf(source: String, marker: String): String =
        source.substringAfter(marker).substringBefore("override fun toggleChrome()")

    private fun read(name: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(
                    dir,
                    "${prefix}src/main/java/com/kennyb1201/kbstream/ui/player/$name"
                )
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        error("source root not found for $name")
    }
}
