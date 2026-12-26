package com.kennyb1201.kbstream.ui.screensaver

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch A (screensaver improvements, 2026-12-26), wired.
 *
 * The module has no Compose harness, so the gate joins are read from source:
 * one shell-blocked registry, every host consuming it, every shell window
 * holding it, falling-edge restarts on every host, the Library TVDB gate,
 * live Settings prefs, and activity-based Settings text fields.
 */
class ScreensaverBatchAGateContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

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
        throw AssertionError("main source root not found from ${System.getProperty("user.dir")}")
    }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun squash(text: String): String = text.replace(Regex("\\s+"), " ")

    private val host = source("com/kennyb1201/kbstream/ui/screensaver/ScreensaverHost.kt")
    private val registry =
        source("com/kennyb1201/kbstream/ui/screensaver/ScreensaverShellGate.kt")
    private val rules = source("com/kennyb1201/kbstream/ui/home/ScreensaverRules.kt")
    private val prefs = source("com/kennyb1201/kbstream/data/settings/AppPreferences.kt")

    @Test
    fun `shell dialogs and the top bar hold one registry every host consumes`() {
        assertTrue(
            "one shared registry holds shell windows and carries their activity",
            squash(registry).contains("internal object ScreensaverShellGate") &&
                registry.contains("mutableStateMapOf") &&
                registry.contains("val blocked: Boolean") &&
                registry.contains("fun hold(key: Any)") &&
                registry.contains("fun release(key: Any)") &&
                squash(registry).contains("internal fun ScreensaverShellHold()") &&
                registry.contains("onDispose { ScreensaverShellGate.release(key) }") &&
                registry.contains("val activity: Long") &&
                registry.contains("fun noteActivity()") &&
                squash(registry).contains(
                    "onPreviewKeyEvent { event -> if (event.type == KeyEventType.KeyDown)"
                )
        )
        assertTrue(
            "every host reads the shared registry into its armed gate",
            squash(host).contains("val shellBlocked = ScreensaverShellGate.blocked") &&
                squash(host).contains(
                    "val armed = enabled && resumed && !visible && pool.isNotEmpty() && " +
                        "!shellBlocked && !blocked && !trailerPlaying"
                )
        )
        assertTrue(
            "shell activity resets the host idle clock",
            squash(host).contains("val shellActivity = ScreensaverShellGate.activity") &&
                squash(host).contains("if (seenShellActivity != shellActivity)") &&
                squash(host).contains("lastKeyAt = SystemClock.uptimeMillis()")
        )

        listOf(
            "com/kennyb1201/kbstream/ui/components/KBDialogPanel.kt",
            "com/kennyb1201/kbstream/ui/sync/SyncDialogPlate.kt",
            "com/kennyb1201/kbstream/ui/components/TvTopBarOverlay.kt",
            "com/kennyb1201/kbstream/ui/components/PosterMenuHost.kt",
            "com/kennyb1201/kbstream/ui/components/LibraryPicker.kt"
        ).forEach { path ->
            assertTrue("$path must hold the shared shell gate", source(path).contains("ScreensaverShellHold()"))
        }
        assertTrue(
            "the shared plate reports keys inside every TV dialog, and the poster list does too",
            source("com/kennyb1201/kbstream/ui/components/KBDialogPanel.kt")
                .contains(".screensaverShellActivity()") &&
                source("com/kennyb1201/kbstream/ui/components/LibraryPicker.kt")
                    .contains(".screensaverShellActivity()") &&
                source("com/kennyb1201/kbstream/ui/components/TvTopBarOverlay.kt")
                    .contains(".screensaverShellActivity()")
        )
        assertTrue(
            "the rating dialog uses the shared plate",
            source("com/kennyb1201/kbstream/ui/components/TitleRatingDialog.kt")
                .contains("KBDialogPanel(")
        )

        val main = source("com/kennyb1201/kbstream/MainActivity.kt")
        listOf(
            "KidsTimeLockOverlay",
            "UpdateAvailablePopup",
            "PlayUpdatePrompt",
            "ExitConfirmDialog"
        ).forEach { name ->
            val start = main.indexOf("private fun $name(")
            assertTrue("$name must exist", start >= 0)
            val next = main.indexOf("@Composable", start + 1)
            val body = main.substring(start, if (next > start) next else main.length)
            assertTrue("$name must hold the shared shell gate", body.contains("ScreensaverShellHold()"))
            assertTrue(
                "$name must report key presses inside it as activity",
                body.contains(".screensaverShellActivity()")
            )
        }
        assertTrue(
            "setup approval shares the plate that holds the gate",
            source("com/kennyb1201/kbstream/ui/settings/SetupFromDeviceDialog.kt")
                .contains("KBDialogPanel(")
        )
    }

    @Test
    fun `blocked falling edge restarts the wait and a late pool starts its own clock`() {
        assertTrue(
            "the host closes the blocked edge through a pure rule, for screen and shell gates",
            squash(host).contains("val anyBlocked = blocked || shellBlocked") &&
                squash(host).contains(
                    "lastKeyAt = screensaverIdleClockAfterBlocked( wasBlocked = blockedWas, " +
                        "blocked = anyBlocked,"
                ) &&
                squash(host).contains("if (blockedWas != anyBlocked)")
        )
        assertTrue(
            "the rule restarts on the falling edge only",
            squash(rules).contains(
                "internal fun screensaverIdleClockAfterBlocked( wasBlocked: Boolean, " +
                    "blocked: Boolean, nowMs: Long, lastKeyAtMs: Long " +
                    "): Long = if (wasBlocked && !blocked) nowMs else lastKeyAtMs"
            )
        )
        assertTrue(
            "pool-ready restarts or keeps the later activity, never the stale screen entry",
            squash(host).contains("var poolWasEmpty by remember { mutableStateOf(pool.isEmpty()) }") &&
                squash(host).contains(
                    "lastKeyAt = screensaverIdleClockAfterPoolReady( wasEmpty = poolWasEmpty, " +
                        "poolReady = poolReady,"
                ) &&
                squash(rules).contains(
                    "internal fun screensaverIdleClockAfterPoolReady( wasEmpty: Boolean, " +
                        "poolReady: Boolean, nowMs: Long, lastKeyAtMs: Long " +
                        "): Long = if (wasEmpty && poolReady) maxOf(lastKeyAtMs, nowMs) else lastKeyAtMs"
                )
        )
    }

    @Test
    fun `the Library TVDB import field gets the create field's IME gate`() {
        val library = squash(
            source("com/kennyb1201/kbstream/ui/library/LibraryScreen.kt")
        )
        val gate = library.substringAfter("blocked = menuItem != null")
            .substringBefore("trailerPlaying = false")
        assertTrue(
            "the TVDB field holds the gate beside the create field",
            gate.contains("showCreateField") && gate.contains("showTvdbField")
        )
    }

    @Test
    fun `Settings switch and wait are observed live by the host`() {
        assertTrue(
            "prefs exposes a flow with a shared-preference change listener",
            prefs.contains(
                "fun observeScreensaverSettings(context: Context): Flow<ScreensaverSettings>"
            ) &&
                squash(prefs).contains("callbackFlow {") &&
                prefs.contains("registerOnSharedPreferenceChangeListener(listener)") &&
                prefs.contains("unregisterOnSharedPreferenceChangeListener(listener)") &&
                prefs.contains("KEY_SCREENSAVER_ENABLED") &&
                prefs.contains("KEY_SCREENSAVER_TIMEOUT_MINUTES") &&
                prefs.contains("distinctUntilChanged()")
        )
        assertTrue(
            "the host collects the flow and applies enabled and wait live",
            squash(host).contains(
                "LaunchedEffect(context) { AppPreferences.observeScreensaverSettings(context).collect { settings -> enabled = settings.enabled idleMs = screensaverIdleTimeoutMs(settings.timeoutMinutes) } }"
            )
        )
    }

    @Test
    fun `Settings text fields are activity-based and not focus-held`() {
        val gate = source("com/kennyb1201/kbstream/ui/settings/SettingsModalGate.kt")
        assertTrue(
            "focus alone no longer holds the screensaver gate",
            gate.contains("internal fun Modifier.settingsTextEntryHold(): Modifier") &&
                gate.contains("ScreensaverShellGate.noteActivity()") &&
                !gate.contains("onFocusChanged") &&
                !gate.contains("hold(state.hasFocus)") &&
                !gate.contains("setTextEntryFocused")
        )
        val field = source("com/kennyb1201/kbstream/ui/components/KBTextField.kt")
        assertTrue(
            "typed text resets the idle clock through the shared activity tick",
            squash(field).contains(
                "onValueChange = { next -> if (next != value) ScreensaverShellGate.noteActivity() onValueChange(next) }"
            ) &&
                squash(field).contains(
                    "if (next.text != value) { ScreensaverShellGate.noteActivity() onValueChange(next.text) }"
                )
        )
    }
}
