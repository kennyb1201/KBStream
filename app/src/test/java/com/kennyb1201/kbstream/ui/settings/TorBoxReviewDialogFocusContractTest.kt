package com.kennyb1201.kbstream.ui.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The TorBox "Unowned cloud titles" review dialog must be reachable by a TV
 * remote (spec 2026-11-29, narrowed 2026-12-13).
 *
 * The field report is that focus lands on KEEP and never leaves it: D-pad Up
 * from the KEEP/REMOVE row did not reach a single title row, so no row could be
 * ticked and nothing could be reviewed. Two structures caused it, and both are
 * pinned here:
 *
 *  - the landing effect ran OUTSIDE the `Dialog {}` block, in the Settings
 *    composition, while its target KEEP is composed in the dialog window's own
 *    subcomposition, and it gave up after twelve frames whether it landed or
 *    not - so on a slow TV it could stop before the window had focus at all;
 *  - the action row was drawn OVER the list's last strip, inside the list's own
 *    Box, so the final row's bounds sat under the KEEP/REMOVE plate and focus
 *    search upward from KEEP found no candidate.
 *
 * Honest limit, and it is why this file reads source instead of pressing keys:
 * this tree has no Compose test harness (`ui-test-junit4` is not a dependency)
 * and its only instrumented job runs a MINIFIED release APK, where R8 may
 * rename or strip this `internal` composable. The behavioural gate - focus KEEP,
 * send Up, assert a row is focused - needs that harness added first; until then
 * this test keeps the two structural facts the fix rests on from regressing
 * silently, and F3 of the spec is the device check.
 */
class TorBoxReviewDialogFocusContractTest {

    private val source: String by lazy { read(DIALOG) }

    /** The dialog body: its declaration to the next top-level declaration. */
    private fun dialogBody(): String = between(
        source,
        "internal fun TorBoxReviewDialog(",
        "/** The action row's height"
    )

    @Test
    fun `the focus landing effect runs inside the dialog's own composition`() {
        val body = dialogBody()
        val dialogOpens = body.indexOf("androidx.compose.ui.window.Dialog(")
        val landing = body.indexOf("LaunchedEffect(keepFocusRequester)")
        assertTrue("the dialog block is missing", dialogOpens >= 0)
        assertTrue("the landing effect is missing", landing > dialogOpens)
        assertEquals(
            "exactly one landing effect: a second one outside the Dialog is the " +
                "old cross-window request and must not come back",
            1,
            body.split("LaunchedEffect(keepFocusRequester)").size - 1
        )
        assertFalse(
            "the fixed twelve-frame budget is what stopped the request early",
            body.contains("attempts < 12")
        )
        assertTrue(
            "it retries until the request SUCCEEDS, with a only a far safety stop",
            body.contains("runCatching { keepFocusRequester.requestFocus() }") &&
                body.contains("while (attempts < FOCUS_LANDING_MAX_ATTEMPTS)") &&
                source.contains("FOCUS_LANDING_MAX_ATTEMPTS = 600")
        )
        assertTrue(
            "and an attempt count is logged, so a stranded dialog is not silent",
            body.contains("Log.i(FOCUS_TAG") && body.contains("Log.w(FOCUS_TAG")
        )
    }

    @Test
    fun `KEEP still takes the initial focus and REMOVE stays behind it`() {
        val body = dialogBody()
        assertTrue(
            "KEEP carries the requester and is the first button drawn",
            body.contains("modifier = Modifier.focusRequester(keepFocusRequester)") &&
                body.indexOf("R.string.settings_keep") < body.indexOf("REMOVE ")
        )
        assertTrue(
            "KEEP is enabled whatever is ticked, so the dialog always has a landing spot",
            !body.substring(body.indexOf("R.string.settings_keep"), body.indexOf("REMOVE "))
                .contains("enabled = false")
        )
        assertTrue(
            "REMOVE stays enabled only when something is ticked",
            body.contains("enabled = selected.isNotEmpty()")
        )
    }

    @Test
    fun `the action row is the list's sibling, not a plate over it`() {
        val body = dialogBody()
        val rowsStart = body.indexOf("items(rows, key = { it.key })")
        val countLine = body.indexOf("\"\${selected.size} selected\"")
        assertTrue("the title rows are missing", rowsStart >= 0)
        assertTrue("the selected count is missing", countLine > rowsStart)
        assertFalse(
            "the row was aligned over the list; that put the last row under it",
            body.contains("Alignment.BottomCenter")
        )
        assertFalse(
            "and the list no longer reserves height for a row drawn on top of it",
            body.contains("contentPadding = PaddingValues(bottom = ROW_HEIGHT)")
        )
        // Order in the source is the order on screen: one column holding the
        // capped list, then the action row under it.
        val columnAt = body.indexOf("Column(modifier = Modifier.fillMaxWidth())")
        assertTrue("the list and the row share one column", columnAt in 0 until rowsStart)
        assertTrue(
            "the list is still height-capped against the room the dialog has",
            body.contains("heightIn(max = listCap)") &&
                body.contains("val listCap = (maxHeight - ROW_HEIGHT).coerceIn(96.dp, 340.dp)")
        )
        assertTrue(
            "the KEEP button is built after the rows, i.e. below them",
            body.indexOf("R.string.settings_keep") > rowsStart
        )
        assertTrue(
            "the row's own height is still reserved against the list's cap",
            source.contains("private val ROW_HEIGHT = 56.dp")
        )
    }

    @Test
    fun `the phone twin and the queue's words are untouched`() {
        assertTrue(
            "the phone twin still states the same count line",
            source.contains("internal fun filedCountLine(shown: Int, filed: Int): String")
        )
        assertTrue(
            "the removal copy still names Simkl's missing removal call",
            source.contains(
                "\"Removing also drops the MDBList and Trakt copies where those APIs allow it. \" +"
            )
        )
    }

    private fun between(text: String, start: String, end: String): String {
        val from = text.indexOf(start)
        assertTrue("missing anchor: $start", from >= 0)
        val to = text.indexOf(end, from + start.length)
        assertTrue("missing anchor: $end after $start", to > from)
        return text.substring(from, to)
    }

    private fun read(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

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

    private companion object {
        const val DIALOG = "com/kennyb1201/kbstream/ui/settings/TorBoxReviewDialog.kt"
    }
}
