package com.kennyb1201.kbstream.ui

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.w3c.dom.Node

/**
 * Modernize audit contract pins (2026-12-17).
 *
 * Source-reading scans keep the shared tokens in place across the batches:
 * one focus ring definition, one dialog plate, true-pill player chips, and the
 * floating feedback pill. The behavior/focus pins live with each surface's own
 * contract tests.
 */
class ModernizeContractTest {

    private val sourceRoot = findSourceRoot()

    private fun sources(): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        sourceRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            out += file.relativeTo(sourceRoot).path to file.readText()
        }
        return out
    }

    @Test
    fun `focus rings are only spelled in the shared theme tokens`() {
        val offenders = sources().filter { (path, text) ->
            path != "com/kennyb1201/kbstream/ui/theme/Theme.kt" &&
                Regex("BorderStroke\\(\\s*(?:\\n\\s*)?2\\.dp\\s*,\\s*(?:\\n\\s*)?KBAccent\\b")
                    .containsMatchIn(text)
        }.map { it.first }
        assertTrue("spelled-out 2dp accent rings: $offenders", offenders.isEmpty())
        val theme = source("com/kennyb1201/kbstream/ui/theme/Theme.kt")
        assertTrue(
            "B1: the focus ring token must stay a getter so it reads the live accent",
            theme.contains("val KBFocusBorder: BorderStroke get() = BorderStroke(2.dp, KBAccentFocus)") &&
                theme.contains(
                    "val KBFocusBorderSelected: BorderStroke get() = BorderStroke(1.dp, KBAccent.copy(alpha = 0.35f))"
                )
        )
        val badge = source("com/kennyb1201/kbstream/ui/components/KBBadgePill.kt")
        assertTrue(
            "B2: KBBadgeTone.Accent must be a getter, not a class-load capture",
            badge.contains("val Accent: Color get() = KBAccentText")
        )
    }

    @Test
    fun `no top-level or object val captures the live accent at class load`() {
        fun stripped(text: String): String = text
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("//[^\\n]*"), "")

        val valWithAccent = Regex("\\bval\\s+\\w+[^=]*=\\s*[^\\n]*\\bKBAccent\\b")
        val topLevel = Regex("^(?:public |internal |private |const )?val\\s+\\w+[^=]*=\\s*[^\\n]*\\bKBAccent\\b")
        val objectHeader = Regex("\\bobject\\s+\\w+\\s*\\{")
        val offenders = mutableListOf<String>()
        sources().forEach { (path, raw) ->
            val clean = stripped(raw)
            clean.lines().forEach { line ->
                if (
                    !line.startsWith(" ") &&
                    !line.startsWith("\t") &&
                    !line.contains("get() =") &&
                    topLevel.containsMatchIn(line)
                ) {
                    offenders += "$path (top-level)"
                }
            }
            objectHeader.findAll(clean).forEach { match ->
                var depth = 0
                var end = clean.length
                for (i in match.range.last until clean.length) {
                    when (clean[i]) {
                        '{' -> depth++
                        '}' -> {
                            depth--
                            if (depth == 0) {
                                end = i
                                break
                            }
                        }
                    }
                }
                val block = clean.substring(match.range.last, end)
                val captures = block.lines().any { line ->
                    !line.contains("get() =") && valWithAccent.containsMatchIn(line)
                }
                if (captures) {
                    offenders += "$path (${match.value})"
                }
            }
        }
        assertTrue(
            "B4: live accent captured by a val initializer (use get() =): $offenders",
            offenders.isEmpty()
        )
    }

    @Test
    fun `hand-rolled dialog plates and stock AlertDialogs are gone`() {
        val all = sources()
        val plates = all.filter { it.second.contains("background(KBSurface, KBShapePanel)") }
        assertTrue("hand-rolled dialog plates remain: ${plates.map { it.first }}", plates.isEmpty())
        // The player parent-PIN gate is a native View dialog with EditTexts in
        // the two View-based player activities, so it uses the platform dialog.
        val viewNativePinGate = "com/kennyb1201/kbstream/ui/player/PlayerKidsGate.kt"
        val stock = all.filter {
            it.first != viewNativePinGate && it.second.contains("AlertDialog.Builder")
        }
        assertTrue("stock AlertDialog.Builder remains: ${stock.map { it.first }}", stock.isEmpty())
        // S2: the Compose AlertDialog slipped the Builder-only ban; launch and
        // sync dialogs must use the Dialog + shared plate instead.
        val composeAlert = all.filter { (path, text) ->
            path != "com/kennyb1201/kbstream/ui/theme/Theme.kt" &&
                Regex("\\bAlertDialog\\s*\\(")
                    .containsMatchIn(
                        text.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
                            .replace(Regex("//[^\\n]*"), "")
                    )
        }.map { it.first }
        assertTrue("Compose AlertDialog remains: $composeAlert", composeAlert.isEmpty())
        val panel = source("com/kennyb1201/kbstream/ui/components/KBDialogPanel.kt")
        assertTrue(panel.contains(".kbDialogPlate()"))
        val theme = source("com/kennyb1201/kbstream/ui/theme/Theme.kt")
        assertTrue(
            "one plate token: 24dp radius, 0.95 raised fill, 12dp shadow, hairline",
            theme.contains("val KBShapeDialog = RoundedCornerShape(24.dp)") &&
                theme.contains("val KBPlateSurface: Color get() = KBSurfaceRaised.copy(alpha = 0.95f)") &&
                theme.contains("shadow(12.dp, shape, clip = false)") &&
                theme.contains("border(1.dp, KBHairline, shape)")
        )
    }

    @Test
    fun `player pills are true capsules with the shared wash`() {
        val drawable = File(sourceRoot, "../res/drawable/pill_chip_bg.xml").normalize()
        assertTrue(drawable.readText().contains("android:radius=\"999dp\""))
        val panelBg = File(sourceRoot, "../res/drawable/panel_bg.xml").normalize()
        assertTrue(panelBg.readText().contains("android:radius=\"24dp\""))
        val pill = source("com/kennyb1201/kbstream/ui/player/PillPanelUi.kt")
        assertTrue(pill.contains("cornerRadius = 999f * density"))
        assertTrue(pill.contains("selected -> (accent and 0x00FFFFFF) or (0x2E shl 24)"))
        assertTrue(pill.contains("selected -> (accent and 0x00FFFFFF) or (0x59 shl 24)"))
        assertFalse("selected pills are not solid accent", pill.contains("selected -> themeAccentColor"))
    }

    @Test
    fun `feedback is a floating pill without the zero-height accent bar`() {
        val feedback = source("com/kennyb1201/kbstream/ui/components/KBFeedback.kt")
        assertTrue(feedback.contains("KBPillSurface"))
        assertTrue(feedback.contains("KBShapePill"))
        assertTrue(feedback.contains("shadow(12.dp, KBShapePill)"))
        assertTrue(feedback.contains("if (current.isError)"))
        assertFalse("the old 3dp accent bar is gone", feedback.contains(".width(3.dp)"))
    }

    @Test
    fun `raw Toasts are replaced by the shared pill toast`() {
        val offenders = sources().filter { it.second.contains("Toast.makeText") }
            .map { it.first }
        assertTrue("raw Toast.makeText remains: $offenders", offenders.isEmpty())
        val toast = source("com/kennyb1201/kbstream/ui/components/KBToast.kt")
        assertTrue(toast.contains("fun showPillToast("))
        assertTrue(toast.contains("cornerRadius = 24f * density"))
        assertTrue(toast.contains("KBPlateSurface"))
    }

    @Test
    fun `profile names and guide chips carry the shared pill selection`() {
        val picker = source("com/kennyb1201/kbstream/ui/profiles/ProfilePickerScreen.kt")
        val phonePicker = source("com/kennyb1201/kbstream/ui/mobile/ProfilePickerScreenMobile.kt")
        assertTrue(picker.contains("internal fun ProfileNamePill("))
        assertTrue(picker.contains(".height(24.dp)"))
        assertTrue(picker.contains("KBSelectedFill"))
        assertTrue(picker.contains("KBSelectedBorder"))
        assertTrue(picker.contains("background(KBAccent, CircleShape)"))
        assertTrue(phonePicker.contains("ProfileNamePill("))
        val guide = source("com/kennyb1201/kbstream/ui/iptv/GuideScreen.kt")
        assertTrue(guide.contains("shape = KBShapePill"))
        assertTrue(guide.contains("if (selected) KBAccent.copy(alpha = 0.18f)"))
        val grid = source("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt")
        assertTrue(grid.contains(".clip(KBShapePill)"))
        assertTrue(grid.contains("KBAccent.copy(alpha = 0.18f)"))
        assertTrue(guide.contains(".clip(KBShapePill)"))
        assertTrue(guide.contains("KBPillSurface"))
        assertTrue(grid.contains("rememberMotionMs(180)"))
        assertTrue(grid.contains("indicatorTop.animateTo("))
        assertTrue(grid.contains("indicatorHeight.animateTo("))
        val guidePhone = source("com/kennyb1201/kbstream/ui/mobile/GuideScreenMobile.kt")
        assertTrue(guidePhone.contains("private fun GuideIconPlate("))
        assertTrue(guidePhone.contains(".size(48.dp)"))
        assertTrue(guidePhone.contains("background(KBPillSurface)"))
        val libraryPhone = source("com/kennyb1201/kbstream/ui/mobile/LibraryScreenMobile.kt")
        assertTrue(
            "phone Library has floating pill containers for filter, type and sort",
            libraryPhone.split(".background(KBPillSurface)").size - 1 >= 3
        )
        val splash = source("com/kennyb1201/kbstream/ui/components/LaunchSplash.kt")
        assertTrue(splash.contains("if (animate && !started)"))
        assertTrue(splash.contains("LinearProgressIndicator("))
        assertTrue(splash.contains(".clip(KBShapePill)"))
        val detail = source("com/kennyb1201/kbstream/ui/detail/DetailScreen.kt")
        assertTrue(detail.contains("text = playLabel,"))
        assertTrue(detail.contains("modifier = Modifier.widthIn(min = 136.dp)"))
    }

    @Test
    fun `the seek capsule is one 48dp line with times inside and chapters below`() {
        val layout = File(sourceRoot, "../res/layout/player_chrome.xml").normalize()
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        val document = factory.newDocumentBuilder().parse(layout)
        val android = "http://schemas.android.com/apk/res/android"

        fun attr(element: Element, name: String): String =
            element.getAttributeNS(android, name)

        fun childrenOf(element: Element): List<Element> =
            (0 until element.childNodes.length)
                .map { element.childNodes.item(it) }
                .filter { it.nodeType == Node.ELEMENT_NODE }
                .map { it as Element }

        fun elementById(id: String): Element {
            val nodes = document.getElementsByTagName("*")
            for (i in 0 until nodes.length) {
                val element = nodes.item(i) as Element
                if (attr(element, "id") == "@+id/$id") return element
            }
            error("$id missing from player_chrome.xml")
        }

        val row = elementById("chrome_seekbar_row")
        assertEquals("the scrub row is a transparent container", "", attr(row, "background"))
        val rowChildren = childrenOf(row)
        assertEquals("the row holds the pill and the chapter slot only", 2, rowChildren.size)

        val pill = rowChildren[0]
        assertEquals("the pill is a horizontal container", "LinearLayout", pill.tagName)
        assertEquals("the capsule is exactly 48dp tall", "48dp", attr(pill, "layout_height"))
        assertEquals("@drawable/player_cluster_bg", attr(pill, "background"))
        assertEquals("horizontal", attr(pill, "orientation"))
        assertEquals("center_vertical", attr(pill, "gravity"))
        assertEquals("16dp", attr(pill, "paddingHorizontal"))
        assertEquals("the capsule has no vertical padding", "", attr(pill, "paddingVertical"))

        val pillChildren = childrenOf(pill)
        assertEquals("position, bar and duration live in the pill", 3, pillChildren.size)
        val position = pillChildren[0]
        assertEquals("@+id/chrome_position", attr(position, "id"))
        assertEquals("56dp", attr(position, "layout_width"))
        assertEquals("center_vertical|start", attr(position, "gravity"))
        assertEquals("12sp", attr(position, "textSize"))
        assertEquals("1", attr(position, "maxLines"))

        val seekbar = pillChildren[1]
        assertEquals("@+id/chrome_seekbar", attr(seekbar, "id"))
        assertEquals("0dp", attr(seekbar, "layout_width"))
        assertEquals("1", attr(seekbar, "layout_weight"))
        assertEquals("48dp", attr(seekbar, "layout_height"))
        assertEquals("12dp", attr(seekbar, "layout_marginHorizontal"))
        assertEquals("the bar has no top offset inside the pill", "", attr(seekbar, "layout_marginTop"))
        assertEquals("10dp", attr(seekbar, "paddingHorizontal"))
        assertEquals("@id/chrome_btn_play_pause", attr(seekbar, "nextFocusDown"))

        val duration = pillChildren[2]
        assertEquals("@+id/chrome_duration", attr(duration, "id"))
        assertEquals("56dp", attr(duration, "layout_width"))
        assertEquals("center_vertical|end", attr(duration, "gravity"))
        assertEquals("12sp", attr(duration, "textSize"))
        assertEquals("1", attr(duration, "maxLines"))

        val extraSeek = rowChildren[1]
        assertEquals("the chapter slot sits below the pill, inside the scrub row", "@+id/chrome_extra_seek", attr(extraSeek, "id"))
        assertEquals("6dp", attr(extraSeek, "layout_marginTop"))
        assertEquals("", attr(extraSeek, "background"))

        val controls = elementById("chrome_btn_play_pause").parentNode as Element
        assertEquals("the controls pill keeps its 10dp gap below the seek row", "10dp", attr(controls, "layout_marginTop"))
    }

    @Test
    fun `settings and library chips use true pills with the selected wash`() {
        val settings = source("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
        assertTrue(settings.contains("private fun PillChip(label: String, selected: Boolean)"))
        val settingsPhone = source("com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt")
        assertTrue(settingsPhone.contains("private fun SettingsGroupRowMobile("))
        assertTrue(settingsPhone.contains(".clip(KBShapeDialog)"))
        val tvField = source("com/kennyb1201/kbstream/ui/components/KBTextField.kt")
        val touchField = source("com/kennyb1201/kbstream/ui/components/touch/TouchTextField.kt")
        assertTrue(tvField.contains("private val KBFieldShape = KBShapePill"))
        assertTrue(touchField.contains("else KBShapePill"))
        val cluster = File(sourceRoot, "../res/layout/player_chrome.xml").normalize()
        assertTrue(cluster.readText().contains("@drawable/player_cluster_bg"))
        val clusterBg = File(sourceRoot, "../res/drawable/player_cluster_bg.xml").normalize()
        assertTrue(clusterBg.readText().contains("android:radius=\"999dp\""))
        assertTrue(settings.contains("KBChoiceChip(label = label, selected = selected)"))
        val choiceChip = source("com/kennyb1201/kbstream/ui/components/KBChoiceChip.kt")
        assertTrue(choiceChip.contains("KBAccent.copy(alpha = 0.18f)"))
        assertTrue(choiceChip.contains("KBAccent.copy(alpha = 0.35f)"))
        val library = source("com/kennyb1201/kbstream/ui/library/LibraryScreen.kt")
        assertTrue(library.contains("val shape = KBShapePill"))
        assertTrue(library.contains("KBSelectedFill"))
        assertTrue(
            "TV Library has floating pill containers for filter, type and sort",
            library.split(".background(KBPillSurface)").size - 1 >= 3
        )
        val touch = source("com/kennyb1201/kbstream/ui/components/touch/TouchChips.kt")
        assertTrue(touch.contains("KBSelectedFill"))
        assertTrue(touch.contains("shape = KBShapePill"))
    }

    private fun source(relative: String): String =
        File(sourceRoot, relative).readText()

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }
}
