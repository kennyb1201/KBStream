package com.kennyb1201.kbstream.ui.components

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch K (fifth sweep, finish partials): TalkBack semantics primitives and
 * their wiring. Semantics-only - the D-pad focus graph is not touched.
 */
class BatchKSemanticsTest {

    @Test
    fun `shared primitives expose heading paneTitle and customActions`() {
        val semantics = read("ui/components/KBSemantics.kt")
        assertTrue(semantics.contains("fun Modifier.kbHeading(): Modifier = semantics { heading() }"))
        assertTrue(semantics.contains("paneTitle = title"))
        assertTrue(semantics.contains("customActions = exposed"))
        assertTrue(semantics.contains("data class KBCustomAction"))
        assertTrue(
            "destructive actions must be marked through the shared localized template",
            semantics.contains("PosterMenuText.destructive(label)")
        )
        assertTrue(
            "disabled actions must stay listed through the shared localized template",
            semantics.contains("PosterMenuText.unavailable(action.label)")
        )
        // Semantics-only: no focusable/focusOrder/focusRequester in the primitives.
        assertFalse(semantics.contains("focusable("))
        assertFalse(semantics.contains("focusRequester("))
        assertFalse(semantics.contains("focusOrder("))
    }

    @Test
    fun `cards merge into one stop and carry the long-press action`() {
        val card = read("ui/components/KBCard.kt")
        assertTrue(card.contains(".kbCardSemantics("))
        assertTrue(card.contains("onMoreActions = onLongClick"))
        val touch = read("ui/components/touch/TouchCard.kt")
        assertTrue(touch.contains(".kbCardSemantics("))
        assertTrue(touch.contains("onMoreActions = onLongClick"))
        val poster = read("ui/components/PosterCard.kt")
        assertTrue(poster.contains("semanticsActions: List<KBCustomAction>"))
        val touchPoster = read("ui/components/touch/TouchPosterCard.kt")
        assertTrue(touchPoster.contains("semanticsActions: List<KBCustomAction>"))
    }

    @Test
    fun `headings and panes are wired at shared and screen call sites`() {
        val headings = read("ui/components/KBHeadings.kt")
        assertEquals(2, "kbHeading\\(\\)".toRegex().findAll(headings).count())
        val dialog = read("ui/components/KBDialogPanel.kt")
        assertTrue(dialog.contains(".kbPaneTitle(title)"))
        assertTrue(dialog.contains("Modifier.kbHeading()"))
        val touchDialog = read("ui/components/touch/TouchDialog.kt")
        assertTrue(touchDialog.contains(".kbPaneTitle(title)"))
        assertTrue(touchDialog.contains("Modifier.kbHeading()"))
        val menu = read("ui/components/PosterContextMenu.kt")
        assertTrue(menu.contains("paneTitle = title"))
        assertTrue(menu.contains("import androidx.compose.ui.semantics.paneTitle"))
        val mobileSettings = read("ui/mobile/SettingsScreenMobile.kt")
        assertTrue(mobileSettings.contains(".semantics { heading() }"))
        // Main-source grep for the three primitives is more than one token.
        val hits = mainSources().sumOf { file ->
            Regex("customActions|paneTitle|heading\\(\\)").findAll(file.readText()).count()
        }
        assertTrue("expected real call sites, found $hits", hits >= 8)
    }

    @Test
    fun `text fields keep persistent labels and link error semantics`() {
        val field = read("ui/components/KBTextField.kt")
        assertTrue(field.contains("semanticsLabel: String? = null"))
        assertTrue(field.contains("semanticsLabel?.takeIf { it.isNotBlank() }?.let { contentDescription = it }"))
        assertTrue(field.contains("errorText?.takeIf { it.isNotBlank() }?.let { error(it) }"))
        val search = read("ui/mobile/SearchScreenMobile.kt")
        assertTrue(search.contains("semanticsLabel = stringResource(R.string.search_field_label)"))
        assertTrue(search.contains("semanticsLabel = stringResource(R.string.filter_titles_label)"))
    }

    private fun read(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun mainSources(): List<File> {
        val root = findSourceRoot()
        return root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }
}
