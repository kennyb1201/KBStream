package com.kennyb1201.kbstream.data.update

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sideload updater's file and space rules.
 *
 * Three field failures are pinned here: a partial download left under the final
 * name (looked staged, failed to install, retried forever), a download that
 * filled a small phone and then could not be copied in, and a first update on a
 * device that never granted "install unknown apps" ending at a blocked install
 * with nothing to press.
 */
class UpdateDownloadRulesTest {

    private val updater by lazy { read("AppUpdater.kt") }

    @Test
    fun `the download needs room for the file and the installer's copy`() {
        val apk = 90L * 1024 * 1024
        assertTrue(
            "twice the APK plus the margin",
            UpdateDownloadRules.requiredBytes(apk) ==
                apk * 2 + UpdateDownloadRules.SPACE_MARGIN_BYTES
        )
        assertTrue(
            "exactly the requirement fits",
            UpdateDownloadRules.hasRoom(UpdateDownloadRules.requiredBytes(apk), apk)
        )
        assertFalse(
            "one byte short does not",
            UpdateDownloadRules.hasRoom(UpdateDownloadRules.requiredBytes(apk) - 1, apk)
        )
        assertTrue(
            "an unknown size never blocks: the server may not send one",
            UpdateDownloadRules.hasRoom(0L, 0L)
        )
    }

    @Test
    fun `the short-of-space message names the megabytes and the next press`() {
        val apk = 90L * 1024 * 1024
        val message = UpdateDownloadRules.spaceMessage(usableBytes = 100L * 1024 * 1024, apkBytes = apk)
        assertTrue("it says what is missing", message.contains("Not enough space"))
        assertTrue("in whole megabytes", message.contains(" MB"))
        assertTrue("and what to do", message.contains("press Update again"))
        assertTrue(
            "no zero-MB message when a byte is short",
            UpdateDownloadRules.spaceMessage(
                UpdateDownloadRules.requiredBytes(apk) - 1, apk
            ).contains("free 1 MB")
        )
    }

    @Test
    fun `a download is written as a part file and renamed after its hash`() {
        val download = updater
            .substringAfter("private fun download(")
            .substringBefore("private fun sessionInstall(")
        assertTrue(
            "the bytes land in `.part`, which stagedApk never accepts",
            download.contains("UpdateDownloadRules.PART_SUFFIX")
        )
        assertTrue(
            "the rename happens after the hash comparison",
            download.indexOf("integrity check") < download.indexOf("part.renameTo(target)")
        )
        assertFalse(
            "and the final name is never written directly",
            download.contains("target.outputStream()")
        )
        assertTrue(
            "a failed check deletes the part, not the (absent) target",
            download.contains("part.delete()")
        )
    }

    @Test
    fun `a staged file is re-hashed before it is offered`() {
        val staged = updater
            .substringAfter("internal fun stagedApk(context: Context): File? {")
            .substringBefore("private fun ensureInstallPermission(")
        assertTrue(
            "the offer's own hash is the expectation",
            staged.contains("persistedOffer(context)")
        )
        assertTrue(
            "a mismatch deletes the file so the next check re-downloads",
            staged.contains("!shaMatches(apk, offer.sha256)") && staged.contains("apk.delete()")
        )
        assertTrue(
            "and clears the pending install marker with it",
            staged.contains("clearPendingInstall(")
        )
    }

    @Test
    fun `every installer failure discards the staged file`() {
        listOf(
            "PackageInstaller.STATUS_FAILURE_ABORTED ->",
            "PackageInstaller.STATUS_FAILURE_BLOCKED ->"
        ).forEach { branch ->
            val body = updater.substringAfter(branch).substringBefore("}")
            assertTrue(
                "$branch must discard the staged file",
                body.contains("discardStaged(context,")
            )
        }
        val fallback = updater
            .substringAfter("                else -> {\n                    val message =")
            .substringBefore("state.value = UpdateState.Failed(message)")
        assertTrue(
            "and so must an unlisted status",
            fallback.contains("discardStaged(context,")
        )
    }

    @Test
    fun `the install permission is asked before a download and a staged install`() {
        val downloadGate = updater
            .substringAfter("fun downloadAndInstall(context: Context, available: UpdateState.Available) {")
            .substringBefore("manualInstallInFlight = true")
        assertTrue(
            "a press checks the switch before it downloads anything",
            downloadGate.contains("ensureInstallPermission(context)")
        )
        val stagedGate = updater
            .substringAfter("fun installStagedNow(context: Context): Boolean {")
            .substringBefore("val apk = stagedApk(context) ?: return false")
        assertTrue(
            "and so does installing a file that is already here",
            stagedGate.contains("ensureInstallPermission(context)")
        )
        val permission = updater
            .substringAfter("private fun ensureInstallPermission(context: Context): Boolean {")
            .substringBefore("private fun discardStaged(")
        assertTrue(
            "the switch is opened for this package",
            permission.contains("Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES") &&
                permission.contains("package:\${context.packageName}")
        )
        assertTrue(
            "with a fallback for TV settings that lack that screen",
            permission.contains("Settings.ACTION_APPLICATION_DETAILS_SETTINGS")
        )
    }

    private fun read(name: String): String {
        val file = File(
            findSourceRoot(),
            "com/kennyb1201/kbstream/data/update/$name"
        )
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
