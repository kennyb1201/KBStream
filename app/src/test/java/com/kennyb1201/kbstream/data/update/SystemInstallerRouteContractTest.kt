package com.kennyb1201.kbstream.data.update

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * System installer route (Open / Done) and removal of the in-app post-update
 * popup (spec 2026-12-17, F1-F3).
 *
 * The manual press goes to the system installer activity, whose screen owns the
 * completion Open / Done buttons. The idle leg stays a session and asks Android
 * for silence on API 31+. The in-app confirmation is deleted, not disabled.
 */
class SystemInstallerRouteContractTest {

    private val updater by lazy {
        source("com/kennyb1201/kbstream/data/update/AppUpdater.kt")
    }
    private val activity by lazy { source("com/kennyb1201/kbstream/MainActivity.kt") }
    private val application by lazy { source("com/kennyb1201/kbstream/MainApplication.kt") }
    private val diagnostics by lazy { source("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt") }
    private val notificationCenter by lazy {
        source("com/kennyb1201/kbstream/data/notifications/NotificationCenter.kt")
    }
    private val ringPrompt by lazy {
        source("com/kennyb1201/kbstream/ui/sync/SyncRingUnlockPrompt.kt")
    }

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

    private fun block(text: String, start: String, end: String): String {
        val from = text.indexOf(start)
        assertTrue("missing start: $start", from >= 0)
        val to = text.indexOf(end, from + start.length)
        assertTrue("missing end: $end after $start", to > from)
        return text.substring(from, to)
    }

    // ── T1: manual route contract ─────────────────────────────────────────

    @Test
    fun `manual press hands to the system installer activity first`() {
        val installApk = bodyOf(updater, "fun installApk(")
        assertTrue(
            "manual mode builds the installer intent",
            installApk.contains("val intent = installIntent(context, apk)")
        )
        val resolveAt = installApk.indexOf("resolveActivity(intent, 0)")
        val startAt = installApk.indexOf("context.startActivity(intent)")
        assertTrue("a handler is resolved before starting", resolveAt >= 0)
        assertTrue("the resolve check precedes startActivity", resolveAt < startAt)
        assertTrue(
            "an intent failure falls back to the session",
            installApk.contains("sessionInstall(context, apk, silent = false)")
        )
        assertTrue(
            "the fallback ladder is bounded when the intent was already tried",
            installApk.contains("if (intentTried) throw denied") &&
                installApk.indexOf("if (intentTried) throw denied") <
                installApk.indexOf("intentInstall(context, apk)")
        )
        assertTrue(
            "the marker is recorded before the route branch",
            installApk.indexOf("recordPendingInstall(context, apk, notes = notes)") <
                installApk.indexOf("if (silent) {")
        )
        listOf(
            "Intent.ACTION_INSTALL_PACKAGE",
            ".setDataAndType(uri, \"application/vnd.android.package-archive\")",
            "Intent.FLAG_GRANT_READ_URI_PERMISSION",
            "Intent.FLAG_ACTIVITY_NEW_TASK",
            "putExtra(Intent.EXTRA_ALLOW_REPLACE, true)"
        ).forEach { token ->
            assertTrue(
                "the installer intent must carry $token",
                updater.contains(token)
            )
        }
        assertFalse(
            "asking the installer for a result can skip its completion screen",
            updater.contains("EXTRA_RETURN_RESULT")
        )
    }

    // ── T2: queries declaration ───────────────────────────────────────────

    @Test
    fun `package visibility declares the installer intent for the resolve check`() {
        val queries = manifest("src/main/AndroidManifest.xml")
            .substringAfter("<queries>")
            .substringBefore("</queries>")
        val flat = queries.replace(Regex("\\s+"), " ")
        assertTrue(
            "Android 11+ filters the implicit resolve unless declared: $flat",
            flat.contains("<action android:name=\"android.intent.action.INSTALL_PACKAGE\" />") &&
                flat.contains("<data android:mimeType=\"application/vnd.android.package-archive\" />")
        )
    }

    // ── T4: the in-app popup is gone ──────────────────────────────────────

    @Test
    fun `the in-app post-update popup identifiers are absent from all sources`() {
        val needles = listOf(
            "PostUpdate" + "Popup",
            "checkPostUpdate" + "Popup",
            "update." + "popup",
            "POST_UPDATE_" + "POPUP"
        )
        val roots = listOf(
            File(sourceRoot().parentFile, "java"),
            File(projectFile("app/build.gradle.kts").parentFile, "src/test/java")
        )
        var scanned = 0
        roots.forEach { root ->
            assertTrue("source root missing: $root", root.isDirectory)
            root.walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .forEach { file ->
                    scanned++
                    val text = file.readText()
                    needles.forEach { needle ->
                        assertFalse(
                            "removed popup reference '$needle' found in ${file.name}",
                            text.contains(needle)
                        )
                    }
                }
        }
        assertTrue("the scan must read the source tree", scanned > 0)
        assertFalse(diagnostics.contains("postUpdate" + "DiagnosticLine"))
        assertFalse(ringPrompt.contains("queueHolder" + "Name"))
        assertFalse(activity.contains("PostUpdate" + "Popup"))
        assertFalse(application.contains("checkPostUpdate" + "Popup"))
    }

    @Test
    fun `the old announcement arms stay deleted`() {
        val all = listOf(activity, updater, notificationCenter).joinToString("\n")
        listOf(
            "UPDATE_INSTALLED_DISMISS_MS",
            "EXTRA_UPDATE_INSTALLED",
            "requestsInstalledPrompt",
            "startInstalledPrompt",
            "rearmInstallAnnouncement",
            "UpdateInstalledPrompt",
            "UpdatePhase.Installed",
            "ACTION_UPDATE_ALERT_CLOSE",
            "UPDATE_INSTALLED_ID",
            "LEGACY_UPDATE_INSTALLED_ID",
            "fun updateInstalled(",
            "fun cancelUpdateInstalled("
        ).forEach { token ->
            assertFalse("deleted path came back: $token", all.contains(token))
        }
    }

    // ── T5: idle silence gating ───────────────────────────────────────────

    @Test
    fun `silent sessions request no user action exactly once and only on API 31 plus`() {
        assertEquals(
            "only the idle session requests silence",
            1,
            Regex("setRequireUserAction\\(").findAll(updater).count()
        )
        assertEquals(
            "the request appears once",
            1,
            Regex("USER_ACTION_NOT_REQUIRED").findAll(updater).count()
        )
        val session = bodyOf(updater, "private fun sessionInstall(")
        assertTrue(
            "the session takes the silent flag explicitly",
            updater.contains("private fun sessionInstall(context: Context, apk: File, silent: Boolean)")
        )
        assertTrue(
            "the no-user-action request is gated by silent and API 31",
            session.contains(
                "if (silent && Build.VERSION.SDK_INT >= 31) {\n" +
                    "            params.setRequireUserAction(" +
                    "PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)"
            )
        )
        val installApk = bodyOf(updater, "fun installApk(")
        assertTrue(
            "the idle leg passes silent = true",
            installApk.contains("sessionInstall(context, apk, silent = true)")
        )
        assertTrue(
            "the manual session fallback keeps user action required",
            installApk.contains("sessionInstall(context, apk, silent = false)")
        )
        assertTrue(
            "the background pending-action suppression stays as the safety net",
            updater.contains("if (silentInstallInFlight) {")
        )
    }

    // ── T7: the intent-route guard cannot wedge ───────────────────────────

    @Test
    fun `the press guard is released at the intent handoff and the staged file stays`() {
        val installApk = bodyOf(updater, "fun installApk(")
        val startAt = installApk.indexOf("context.startActivity(intent)")
        val guardAt = installApk.indexOf("finishManualInstall()", startAt)
        assertTrue(
            "the guard is released when the installer activity takes over",
            startAt >= 0 && guardAt > startAt
        )
        val intentBranch = installApk.substring(startAt, guardAt + 40)
        assertTrue(
            "the intent route reports nothing back, so it never discards the staged APK",
            !intentBranch.contains("discardStaged")
        )
        assertTrue(
            "a canceled install stays re-offerable from the staged file",
            updater.contains("internal fun stagedApk(context: Context): File?")
        )
    }

    private fun source(path: String): String {
        val file = File(sourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun manifest(relative: String): String {
        val file = File(projectFile("app/build.gradle.kts").parentFile, relative)
        assertTrue("manifest missing: $file", file.isFile)
        return file.readText()
    }

    private fun projectFile(relative: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("not found: $relative")
    }

    private fun sourceRoot(): File {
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
