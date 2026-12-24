package com.kennyb1201.kbstream.data.update

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tap path (spec 2026-12-08: "one tap on Update/Install -> download ->
 * Android's prompt, in one continuous flow").
 *
 * Field report: "now the android update prompt takes forever to show up" and
 * "i have to select update again for it to show up". The staged APK a
 * background download had already fetched was deleted and fetched again by the
 * press, so the prompt arrived only after a second full download; and the
 * dialog drew "INSTALLING UPDATE" over a file that was really waiting out the
 * idle gate, which made pressing HIDE and selecting update again the only route
 * to the prompt.
 *
 * Two halves, because they fail differently: [UpdateTapReuse] decides whether a
 * staged file IS the offered build (a pure file question, pinned here with real
 * files), and the wiring around it is read from source - that the press
 * consults it before downloading, that the manual paths never consult the idle
 * gate, and that the press cancels the background queue so two sessions cannot
 * race one file.
 */
class UpdateTapPathTest {

    // ── The decision: is the staged file the offered build? ────────────────

    private fun staged(
        dir: File,
        name: String,
        bytes: ByteArray = "apk-bytes".toByteArray()
    ): File = File(dir, name).apply { writeBytes(bytes) }

    private fun tempDir(): File =
        File.createTempFile("kbstream-update", "").let { probe ->
            probe.delete()
            probe.mkdirs()
            probe
        }

    @Test
    fun `1 - a staged APK of the offered build installs without a download`() {
        val dir = tempDir()
        val apk = staged(dir, "kbstream-0.9.716-build716.apk")
        val sha = UpdateTapReuse.sha256Of(apk)
        assertEquals(
            "the staged file is the one the tap must install",
            apk,
            UpdateTapReuse.stagedFor(dir, 716L, sha)
        )
        assertEquals(
            "the hash is the offer's, in any case",
            apk,
            UpdateTapReuse.stagedFor(dir, 716L, sha.uppercase())
        )
    }

    @Test
    fun `2 - anything else is not reused, so the download still runs`() {
        val dir = tempDir()
        val apk = staged(dir, "kbstream-0.9.716-build716.apk")
        val sha = UpdateTapReuse.sha256Of(apk)
        assertNull(
            "bytes that do not match the offer are a different (or truncated) APK",
            UpdateTapReuse.stagedFor(dir, 716L, "0".repeat(64))
        )
        assertNull(
            "the previous build's file is not this offer",
            UpdateTapReuse.stagedFor(dir, 715L, sha)
        )
        assertNull(
            "a release that published no hash cannot be verified, so it is not installed",
            UpdateTapReuse.stagedFor(dir, 716L, null)
        )
        assertNull(
            "no staging directory, nothing staged",
            UpdateTapReuse.stagedFor(null, 716L, sha)
        )
        val empty = staged(dir, "kbstream-0.9.717-build717.apk", ByteArray(0))
        assertNull(
            "a zero-length file is a download that never finished",
            UpdateTapReuse.stagedFor(dir, 717L, UpdateTapReuse.sha256Of(empty))
        )
        assertTrue(
            "and the untouched file is still there for the real press",
            apk.isFile
        )
    }

    @Test
    fun `3 - the timing line carries all four stages and what was installed`() {
        val line = UpdateTapTiming.line(
            assetName = "kbstream-arm64-v8a.apk",
            abi = "arm64-v8a",
            sizeBytes = 96L * 1024 * 1024,
            tapToDownloadMs = 3L,
            downloadMs = 41_000L,
            stagedToCommitMs = 850L,
            commitToPromptMs = 240L
        )
        listOf(
            "kbstream-arm64-v8a.apk",
            "arm64-v8a",
            "96 MB",
            "tap->download 3ms",
            "download 41000ms",
            "staged->commit 850ms",
            "commit->prompt 240ms"
        ).forEach { part ->
            assertTrue("the line must name $part (was: $line)", line.contains(part))
        }
        val reused = UpdateTapTiming.line(
            assetName = "kbstream-0.9.716-build716.apk",
            abi = "armeabi-v7a",
            sizeBytes = 0L,
            tapToDownloadMs = -1L,
            downloadMs = -1L,
            stagedToCommitMs = 12L,
            commitToPromptMs = 300L
        )
        assertTrue(
            "a reused file has no download, and says so instead of 0ms",
            reused.contains("download n/a") && reused.contains("size unknown")
        )
    }

    // ── The wiring, read from source ───────────────────────────────────────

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

    /** [fun]'s body, by brace matching from its declaration, for a negative pin. */
    private fun bodyOf(text: String, signature: String): String {
        val start = text.indexOf(signature)
        assertTrue("$signature must exist", start >= 0)
        val open = text.indexOf('{', start)
        var depth = 0
        var index = open
        while (index < text.length) {
            when (text[index]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(open, index + 1)
                }
            }
            index++
        }
        throw AssertionError("unbalanced braces after $signature")
    }

    private val updater by lazy {
        source("com/kennyb1201/kbstream/data/update/AppUpdater.kt")
    }
    private val worker by lazy {
        source("com/kennyb1201/kbstream/work/UpdateDownloadWorker.kt")
    }
    private val tvSettings by lazy {
        source("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
    }
    private val phoneSettings by lazy {
        source("com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt")
    }
    private val activity by lazy {
        source("com/kennyb1201/kbstream/MainActivity.kt")
    }

    @Test
    fun `4 - the press installs a staged file before it downloads anything`() {
        val press = bodyOf(updater, "fun downloadAndInstall(")
        val reuse = press.indexOf("UpdateTapReuse.stagedFor(")
        val download = press.indexOf("beginDownload(context, dir, available)")
        assertTrue("the press asks what is staged", reuse >= 0)
        assertTrue(
            "and asks before it starts a download of its own",
            reuse in 0 until download
        )
        assertTrue(
            "a staged hit installs and returns, never falling into the download",
            press.contains("handOff(context, staged, available.notes)") &&
                press.contains("return")
        )
        assertTrue(
            "the press cancels the background queue first, on both routes",
            press.split("cancelBackgroundWork(context, available.versionCode)").size == 3
        )
        assertTrue(
            "and both workers can be cancelled",
            worker.contains("fun cancel(context: Context, versionCode: Long)") &&
                worker.contains("fun cancel(context: Context)")
        )
    }

    @Test
    fun `5 - a manual install never waits for the idle gate`() {
        val stagedPress = bodyOf(updater, "fun installStagedNow(")
        assertFalse(
            "the gate exists for installs nobody asked for; this one was asked for",
            stagedPress.contains("UpdateIdleGate")
        )
        assertTrue(
            "it installs the staged file and cancels the queued idle attempt",
            stagedPress.contains("handOff(context, apk, notes)") &&
                stagedPress.contains("cancelBackgroundWork(")
        )
        // A fixed window rather than brace matching: the body is a try/catch
        // expression, so its first balanced block ends at the closing brace of
        // the try.
        val handoffStart = updater.indexOf("private fun handOff(")
        val handoff = updater.substring(
            handoffStart,
            minOf(updater.length, handoffStart + 2000)
        )
        assertTrue(
            "a handoff that throws is a named state with a retry, not a crash and " +
                "not a silent return to 'update available'",
            handoff.contains("UpdateState.Failed(") &&
                handoff.contains("select update to try again")
        )
        assertTrue(
            "the silent path still gates",
            bodyOf(updater, "fun installIfIdle(").contains("UpdateIdleGate.mayInstall(")
        )
        listOf(
            "the television row" to tvSettings,
            "the phone row" to phoneSettings,
            "the dialog" to activity
        ).forEach { (where, text) ->
            assertTrue(
                "$where installs a waiting file by hand",
                text.contains("AppUpdater.installStagedNow(context)")
            )
        }
    }

    @Test
    fun `7 - the launch popup's accept is a press whose outcome stays on screen`() {
        val offer = activity.substringAfter("UpdatePhase.Offer -> available?.let { offer ->")
            .substringBefore("UpdatePhase.Downloading ->")
        assertTrue(
            "the accept marks the attempt before it starts, so a refusal in the " +
                "same frame is still drawn as UPDATE FAILED: $offer",
            offer.contains("installStarted = true")
        )
        assertTrue(
            "and it starts the manual path - the one that bypasses the idle gate",
            offer.contains("AppUpdater.downloadAndInstall(context, offer)")
        )
        assertFalse(
            "it no longer hides the popup before the outcome is known: hiding is " +
                "what a first press that resolved instantly could vanish behind",
            offer.contains("hidden = true\n                                AppUpdater.downloadAndInstall")
        )

        // The second launch-specific stop: at a launch the popup and the
        // background download start together, so the press must ride that
        // download rather than restart it.
        val press = bodyOf(updater, "fun downloadAndInstall(")
        val adopt = press.indexOf("adoptBackgroundDownload(context, dir, available, inFlight)")
        assertTrue("the press adopts a running background download", adopt >= 0)
        assertTrue(
            "and does so before it decides to download on its own",
            adopt < press.indexOf("Connected over cellular")
        )
        val adoptBody = bodyOf(updater, "private fun adoptBackgroundDownload(")
        assertTrue(
            "adopting cancels the queued idle INSTALL, and only that",
            adoptBody.contains("UpdateInstallWorker.cancel(context)") &&
                !adoptBody.contains("UpdateDownloadWorker.cancel(")
        )
        val background = bodyOf(updater, "internal suspend fun runBackgroundDownload(")
        assertTrue(
            "the worker releases an adopting press on success, failure and " +
                "cancellation alike",
            background.contains("handle.finished.complete(apk)") &&
                background.contains("handle.finished.complete(null)")
        )
        assertTrue(
            "and leaves the install to the press that adopted it",
            background.contains("if (handle.adoptedByPress)")
        )
    }

    @Test
    fun `6 - a file waiting for the box is never announced as installing`() {
        val installing = activity.substringAfter("UpdatePhase.Installing ->")
            .substringBefore("UpdatePhase.Failed ->")
        assertTrue(
            "the waiting state says it is ready and offers the press",
            installing.contains("if (s.waitingForIdle)") &&
                installing.contains("R.string.update_title_ready") &&
                installing.contains("R.string.update_button_install_now")
        )
        assertTrue(
            "and it is the state a background refusal leaves behind",
            updater.contains("versionCode = versionCodeOf(apk),\n                                waitingForIdle = true")
        )
    }
}
