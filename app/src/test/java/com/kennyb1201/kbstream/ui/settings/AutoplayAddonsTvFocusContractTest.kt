package com.kennyb1201.kbstream.ui.settings

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Autoplay add-ons checklist, reachable by a D-pad (spec 2026-12-14, F1/F2).
 *
 * The field report on a TV: the screen could not be focused at all, and the
 * Settings row that opens it had a tighter focus bar than its neighbours. The
 * first half was the component class - the panel was drawn with the TOUCH cards,
 * which are `combinedClickable` with a press scale and no focus behaviour, so on
 * a TV nothing could be landed on or lit. The second was the row: it drew its own
 * bare Row where every toggle around it draws a padded plate.
 *
 * There is no Compose UI test harness in this tree (known limit), so what is
 * pinned here is the shape that makes the field check possible: the TV
 * components on a TV, the landing request inside the dialog's own composition,
 * the shared row shell, and the focus return. The device is the gate.
 */
class AutoplayAddonsTvFocusContractTest {

    private val dialog: String by lazy { source(DIALOG) }
    private val settings: String by lazy { source(SETTINGS) }
    private val phone: String by lazy { source(PHONE) }

    // ── F1: the TV panel is built from TV parts ─────────────────────────────

    @Test
    fun `the panel picks its components by form factor`() {
        assertTrue(
            "the TV twins are imported under their own names",
            dialog.contains("import com.kennyb1201.kbstream.ui.components.KBCard as TvKBCard") &&
                dialog.contains(
                    "import com.kennyb1201.kbstream.ui.components.KBDialogPanel as TvKBDialogPanel"
                ) &&
                dialog.contains(
                    "import com.kennyb1201.kbstream.ui.components.KBButton as TvKBButton"
                )
        )
        assertTrue(
            "and the touch twins stay, for the phone",
            dialog.contains(
                "import com.kennyb1201.kbstream.ui.components.touch.KBCard as TouchKBCard"
            ) &&
                dialog.contains(
                    "import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel " +
                        "as TouchKBDialogPanel"
                )
        )
        assertTrue(
            "one flag, read from the device",
            dialog.contains("val tv = FormFactor.isTv")
        )
        assertTrue(
            "the TV panel is the TV dialog",
            dialog.contains("if (tv) {\n            TvKBDialogPanel(") &&
                dialog.contains("TouchKBDialogPanel(")
        )
        assertTrue(
            "the rows and the DONE press are the TV focus surface",
            dialog.contains("TvKBCard(") &&
                dialog.contains("TvKBButton(label = stringResource(R.string.action_done)")
        )
        // The failure this pins: a row that is only the touch card. The touch
        // card must stay the phone's branch and never the TV's.
        val row = dialog.substringAfter("private fun AutoplayAddonRow(")
            .substringBefore("/** The log tag")
        assertTrue("the TV branch is a TV card", row.contains("if (tv) {\n        TvKBCard("))
        assertTrue("and the phone branch is the touch one", row.contains("TouchKBCard("))
    }

    @Test
    fun `the landing request runs inside the dialog and retries until it lands`() {
        val content = dialog.indexOf("val dialogContent: @Composable () -> Unit = {")
        val landing = dialog.indexOf("LaunchedEffect(masterFocus)")
        assertTrue("the dialog content is composed by a host", content >= 0)
        assertTrue(
            "the effect that lands focus runs in the DIALOG's own composition: window " +
                "focus is handed over by the window manager, so where it runs is the fix",
            landing > content
        )
        assertTrue(
            "the TV host is still a Dialog and the phone host composes the same content",
            dialog.contains("Dialog(onDismissRequest = onDismiss) { dialogContent() }") &&
                dialog.contains("TouchDialogHost(onDismissRequest = onDismiss) { dialogContent() }")
        )
        assertTrue(
            "it asks the master row, frame by frame, until the request succeeds",
            dialog.contains("withFrameNanos { }") &&
                dialog.contains("masterFocus.requestFocus()") &&
                dialog.contains("while (attempts < AUTOPLAY_FOCUS_MAX_ATTEMPTS)")
        )
        assertTrue(
            "and a failure is logged, not silent",
            dialog.contains("master row never took focus in \$attempts frames")
        )
        assertTrue(
            "only a TV asks: there is no D-pad to land a phone's focus",
            dialog.contains("if (tv) {\n            LaunchedEffect(masterFocus)")
        )
    }

    @Test
    fun `the master row is the entry point, and the list follows focus`() {
        assertTrue(
            "All add-ons is the first row and the request's target",
            dialog.contains("label = stringResource(R.string.autoplay_addons_all)") &&
                dialog.contains("focus = if (tv) masterFocus else null")
        )
        assertTrue(
            "the rows are a capped lazy list, so a walk down them scrolls them in",
            dialog.contains("LazyColumn(") && dialog.contains(".heightIn(max = 380.dp)")
        )
        assertTrue(
            "and DONE sits below the list, so Down reaches it after the last row",
            dialog.indexOf("TvKBButton(label = stringResource(R.string.action_done)") >
                dialog.indexOf("label = stringResource(R.string.autoplay_addons_all)")
        )
    }

    // ── F2: one row shell, so one focus bar ─────────────────────────────────

    @Test
    fun `the settings row draws through the same shell as the toggles`() {
        val shell = settings.substringAfter("private fun SettingsRowContent(")
            .substringBefore("private const val AUTOPLAY_FOCUS_RETURN_ATTEMPTS")
        assertTrue(
            "the shell is the artwork every row shares",
            shell.contains("KBSurfaceRaised") &&
                shell.contains("KBShapeCard") &&
                shell.contains(".padding(horizontal = 14.dp, vertical = 10.dp)") &&
                shell.contains("MaterialTheme.typography.bodySmall") &&
                shell.contains("MaterialTheme.typography.labelSmall")
        )
        assertTrue(
            "the toggles draw through it",
            settings.substringAfter("private fun ToggleRow(")
                .substringBefore("private fun FrameRateDiagnosticRow(")
                .contains("SettingsRowContent(")
        )
        val autoplayRow = settings
            .substringAfter("onClick = { autoplayAddonsOpen = true },")
            .substringBefore("ToggleRow(\n                    label = \"Stream Ranker\"")
        assertTrue(
            "and so does the row this spec is about - that is what makes its focus " +
                "bar the same height and inset as Auto-select Stream",
            autoplayRow.contains("SettingsRowContent(") &&
                autoplayRow.contains("text = autoplayAddonsValue")
        )
        assertFalse(
            "the bare Row it shipped with is gone",
            autoplayRow.contains("Row(\n                        modifier = Modifier.fillMaxWidth(),")
        )
    }

    @Test
    fun `back returns the D-pad to the row that opened the checklist`() {
        assertTrue(
            "the row keeps a requester",
            settings.contains("val autoplayAddonsRowFocus = remember { FocusRequester() }") &&
                settings.contains(".focusRequester(autoplayAddonsRowFocus)")
        )
        val effect = settings.substringAfter("LaunchedEffect(autoplayAddonsOpen) {")
            .substringBefore("if (autoplayAddonsOpen) {\n        AutoplayAddonsDialog(")
        assertTrue(
            "and a close asks for focus back on it, for a few frames",
            effect.contains("autoplayAddonsWasOpen") &&
                effect.contains("autoplayAddonsRowFocus.requestFocus()") &&
                effect.contains("AUTOPLAY_FOCUS_RETURN_ATTEMPTS")
        )
    }

    @Test
    fun `the row flashes with the page, and a return that fails is logged`() {
        // Both from the audit of this spec. The row was the one on the page that
        // scrolled into view from a search jump with no highlight, because every
        // other row asks `isFlashingSetting` and this one did not.
        val autoplayRow = settings
            .substringAfter("onClick = { autoplayAddonsOpen = true },")
            .substringBefore("ToggleRow(\n                    label = \"Stream Ranker\"")
        assertTrue(
            "the search jump must highlight this row like its neighbours",
            autoplayRow.contains("flashing = isFlashingSetting(")
        )
        // And the return's budget matched nothing: the dialog's own landing waits
        // 600 frames for the window hand-over this one also depends on, so a slow
        // TV could fail the return with no trace. It waits properly now, and says
        // so when it cannot land.
        val effect = settings.substringAfter("LaunchedEffect(autoplayAddonsOpen) {")
            .substringBefore("if (autoplayAddonsOpen) {\n        AutoplayAddonsDialog(")
        // The effect asks for the log; the log itself lives in the dialog's
        // file, because SettingsScreen.kt holds every API key and its contract
        // is that it never logs at all (KeyFieldMaskingContractTest).
        assertTrue(
            "a failed return must ask for a log line under the focus tag",
            effect.contains("logAutoplayFocusReturnMiss(AUTOPLAY_FOCUS_RETURN_ATTEMPTS)")
        )
        assertTrue(
            "and that call must draw the line under the focus tag",
            dialog.contains("internal fun logAutoplayFocusReturnMiss(") &&
                dialog.contains(
                    "Log.w(AUTOPLAY_TAG, \"the Autoplay Add-ons row never took focus " +
                        "back in \$attempts frames\")"
                ) &&
                !settings.contains("Log.")
        )
        assertTrue(
            "and its budget must be the hand-over's order, not a handful of frames",
            settings.contains("private const val AUTOPLAY_FOCUS_RETURN_ATTEMPTS = 200")
        )
    }

    @Test
    fun `the phone row keeps the page's rhythm without losing its value`() {
        assertTrue(
            "the phone row takes the switches' spacing around it",
            phone.contains("verticalPadding = 6.dp") &&
                phone.contains("horizontalPadding = 0.dp")
        )
        assertTrue(
            "and still says what it is set to",
            phone.contains("R.string.settings_autoplay_addons_summary")
        )
    }

    // ── helpers ────────────────────────────────────────────────────────────

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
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

    private val sourceRoot: File by lazy { findSourceRoot() }

    private companion object {
        const val DIALOG = "com/kennyb1201/kbstream/ui/settings/AutoplayAddonsDialog.kt"
        const val SETTINGS = "com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt"
        const val PHONE = "com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt"
    }
}
