package com.kennyb1201.kbstream

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One press on Install carries the whole flow (spec 2026-12-08).
 *
 * Field report: "i dont like the new way of updates i have to click install too
 * many times... i liked the last way befoe these changes". The presses were
 * INSTALL NOW, then a second INSTALL NOW on the UPDATE READY screen the
 * background download raised once it finished (it had no idea the viewer had
 * already said yes), then Android's own Install, then DONE.
 *
 * The fix is ownership: a press owns the flow until the installer answers
 * (`manualInstallInFlight`), so no background stage may publish a waiting
 * state over it, and success stops asking for a press at all. These pins are
 * read from source because each one is a call ORDER inside a coroutine - a
 * wrong one compiles and looks right.
 */
class UpdateOnePressContractTest {

    private val updater by lazy {
        source("com/kennyb1201/kbstream/data/update/AppUpdater.kt")
    }

    private val activity by lazy {
        source("com/kennyb1201/kbstream/MainActivity.kt")
            .replace(Regex("\\s+"), " ")
    }

    /** The dialog's Offer phase, whitespace-collapsed. */
    private val offer by lazy {
        val start = activity.indexOf("UpdatePhase.Offer -> available?.let { offer ->")
        assertTrue("the Offer phase must exist", start >= 0)
        val end = activity.indexOf("UpdatePhase.Downloading ->", start)
        assertTrue("the Offer phase must be bounded", end > start)
        activity.substring(start, end)
    }

    /** The dialog's Installed phase, whitespace-collapsed. */
    private val installed by lazy {
        val start = activity.indexOf("UpdatePhase.Installed -> installed?.let { s ->")
        assertTrue("the Installed phase must exist", start >= 0)
        val end = activity.indexOf("UpdatePhase.Failed -> failed?.let { s ->", start)
        assertTrue("the Installed phase must be bounded", end > start)
        activity.substring(start, end)
    }

    /** The dialog's Failed phase, whitespace-collapsed. */
    private val failed by lazy {
        val start = activity.indexOf("UpdatePhase.Failed -> failed?.let { s ->")
        assertTrue("the Failed phase must exist", start >= 0)
        val end = activity.indexOf("@Composable private fun PlayUpdatePrompt(", start)
        assertTrue("the Failed phase must be bounded", end > start)
        activity.substring(start, end)
    }

    private fun bodyOf(signature: String): String {
        val start = updater.indexOf(signature)
        assertTrue("$signature must exist", start >= 0)
        val rest = updater.substring(start + signature.length)
        val end = rest.indexOf("\n    /**")
            .let { at -> if (at < 0) rest.length else at }
        return rest.substring(0, end)
    }

    @Test
    fun `1 - a press owns the flow, so no background stage asks again`() {
        val press = bodyOf("fun downloadAndInstall(")
        assertTrue(
            "the press claims ownership before anything else can publish",
            press.indexOf("manualInstallInFlight = true") in 0 until
                press.indexOf("val dir = File(")
        )
        val background = bodyOf("internal suspend fun runBackgroundDownload(")
        assertTrue(
            "a background download that finishes after the press publishes no " +
                "waiting state over its progress",
            background.contains("if (manualInstallInFlight) {") &&
                background.indexOf("if (manualInstallInFlight) {") <
                background.indexOf("state.value = UpdateState.ReadyToInstall(")
        )
        val idle = bodyOf("fun installIfIdle(")
        assertTrue(
            "and the idle install opens no second session on the same file",
            idle.contains("if (manualInstallInFlight) return false")
        )
        assertTrue(
            "the flag ends with the installer's answer, not with a timeout",
            updater.contains("private fun finishManualInstall()")
        )
    }

    @Test
    fun `2 - a staged APK is installed by the press itself`() {
        val press = bodyOf("fun downloadAndInstall(")
        assertTrue(
            "the press reuses the staged file",
            press.contains("UpdateTapReuse.stagedFor(")
        )
        assertTrue(
            "and hands it to the installer in the same call, with no idle gate",
            press.contains("handOff(context, staged, available.notes)")
        )
        val stagedPress = bodyOf("fun installStagedNow(")
        assertFalse(
            "the gate is for installs nobody asked for",
            stagedPress.contains("UpdateIdleGate")
        )
    }

    @Test
    fun `3 - an install nobody pressed for keeps its idle gate`() {
        val idle = bodyOf("fun installIfIdle(")
        assertTrue(
            "the silent path still consults the gate",
            idle.contains("UpdateIdleGate.mayInstall(")
        )
        assertTrue(
            "and is still silent",
            idle.contains("silent = true")
        )
        assertTrue(
            "the background stage still publishes the waiting state when no " +
                "press is in flight",
            bodyOf("internal suspend fun runBackgroundDownload(")
                .contains("waitingForIdle = true")
        )
    }

    @Test
    fun `4 - success closes itself and failure keeps its presses`() {
        assertTrue(
            "the installed confirmation dismisses itself",
            activity.contains("LaunchedEffect(phase, installed?.versionCode)") &&
                activity.contains("delay(UPDATE_INSTALLED_DISMISS_MS)") &&
                activity.contains("if (phase == UpdatePhase.Installed) { delay(UPDATE_INSTALLED_DISMISS_MS) AppUpdater.acknowledge() }")
        )
        assertFalse(
            "and offers no DONE to press",
            installed.contains("UpdateDialogButton(\"DONE\"")
        )
        assertTrue(
            "a failure still needs an answer: TRY AGAIN and CLOSE",
            failed.contains("UpdateDialogButton(\"TRY AGAIN\"") &&
                failed.contains("UpdateDialogButton(\"CLOSE\"")
        )
    }

    @Test
    fun `5 - the manual path names exactly one INSTALL NOW`() {
        assertEquals(
            "the offer is one press, then Android's own Install",
            1,
            offer.split("UpdateDialogButton(\"INSTALL NOW\"").size - 1
        )
        assertTrue(
            "a phone presses it through the shared plate",
            offer.contains("DialogPlate(")
        )
    }

    private fun source(path: String): String {
        val file = File(findSourceRoot(), path)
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
}
