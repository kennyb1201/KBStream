package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Field fix for the live OSD (spec 2026-12-15 night; full-width 2026-12-16 F2): the first
 * landing looked right but showed no visible scrim and no channel logo.
 *
 * Pins the wiring: the block's background is the edge-fading scrim drawable (no
 * solid panel), and the logo at the left loads from the channel's existing logo
 * URL through the player's builder-block path, hiding with no gap when blank.
 */
class LiveOsdFieldFixContractTest {

    private fun readSource(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, path)
                    assertTrue("source missing: $file", file.isFile)
                    return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    @Test
    fun `the OSD block carries an edge-fading scrim, never a solid panel`() {
        val drawable = readSource("com/kennyb1201/kbstream/ui/player/LiveOsdScrimDrawable.kt")
        assertTrue(
            "the gradient ends fully transparent so no rectangle edge shows",
            drawable.contains("0x00000000")
        )
        assertTrue(
            "the shader is built on bounds change, not per frame",
            drawable.contains("override fun onBoundsChange(bounds: Rect)") &&
                drawable.contains("invalidateSelf()")
        )
        assertFalse(
            "draw() must only draw, never allocate a shader",
            drawable.substringAfter("override fun draw(canvas: Canvas)").contains("Gradient(")
        )

        val activity = readSource("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt")
        assertTrue(
            "both the banner and the controls block install the scrim",
            activity.contains("root.background = LiveOsdScrimDrawable()") &&
                activity.contains("zapOsd = bindLiveOsd(banner)") &&
                activity.contains("liveProgramOsd = bindLiveOsd(liveBlock)")
        )
    }

    @Test
    fun `the channel logo is wired at the left with no gap when absent`() {
        val layout = File(
            File(System.getProperty("user.dir") ?: ".").absoluteFile,
            "app/src/main/res/layout/player_exo_live_program.xml"
        ).let { file ->
            if (file.isFile) file.readText() else File(
                File(System.getProperty("user.dir") ?: ".").absoluteFile,
                "src/main/res/layout/player_exo_live_program.xml"
            ).readText()
        }
        assertTrue("logo view exists", layout.contains("android:id=\"@+id/live_osd_logo\""))
        assertTrue(
            "logo sits before the content column",
            layout.indexOf("live_osd_logo") < layout.indexOf("live_osd_content")
        )

        val activity = readSource("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt")
        assertTrue(
            "the logo uses the channel's existing logo source",
            activity.contains("bindLiveOsdLogo(binding, channel.logoUrl)")
        )
        val binder = activity
            .substringAfter("private fun bindLiveOsdLogo(")
            .substringBefore("/** One-second progress update")
        assertTrue("a missing logo is hidden", binder.contains("binding.logo.visibility = View.GONE"))
        assertTrue(
            "the content margin closes when there is no logo",
            binder.contains("lp.marginStart = if (normalized == null)")
        )
        assertTrue(
            "the logo loads through the builder-block path so it is not lost before attach",
            binder.contains("binding.logo.loadLogo(normalized, surface = \"live-osd\")")
        )
    }
}
