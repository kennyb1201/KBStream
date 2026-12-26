package com.kennyb1201.kbstream.data.download

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The platform's `dataSync` budget is a field path, not a hypothetical.
 *
 * Android 15 gives the download service six hours of foreground time per 24 and
 * then calls `Service.onTimeout`; a service that does not leave the foreground
 * within a few seconds is killed. The rules below are the ones that keep that
 * from turning into a crash or a restart loop, and they are pure functions so
 * this JVM test can hold them without a service.
 *
 * The wiring half is read from the sources, the way this tree's other wiring
 * contracts are: the service and the manager cannot be instantiated here.
 */
class DownloadBudgetTest {

    private val service by lazy { read("DownloadsService.kt") }
    private val manager by lazy { read("DownloadsManager.kt") }

    @Test
    fun `a device that never hit the limit always resumes`() {
        assertTrue(
            "no stamp means no timeout has ever happened here",
            DownloadBudget.mayAutoResume(0L, 1_000L)
        )
    }

    @Test
    fun `the launch path waits out the spent budget`() {
        val exhausted = 1_000_000L
        assertFalse(
            "a relaunch a minute later must not walk back into a spent budget",
            DownloadBudget.mayAutoResume(exhausted, exhausted + 60_000L)
        )
        assertFalse(
            "nor one second before the quiet window ends",
            DownloadBudget.mayAutoResume(
                exhausted,
                exhausted + DownloadBudget.QUIET_AFTER_TIMEOUT_MS - 1
            )
        )
        assertTrue(
            "and it resumes by itself once the window has passed",
            DownloadBudget.mayAutoResume(
                exhausted,
                exhausted + DownloadBudget.QUIET_AFTER_TIMEOUT_MS
            )
        )
    }

    @Test
    fun `the budget pause is not the viewer's own pause`() {
        assertNotEquals(
            "Download.STOP_REASON_NONE is 0 and the viewer pause is 1: a third " +
                "value is what lets the two carry different copy",
            0,
            DownloadBudget.STOP_REASON
        )
        assertNotEquals(1, DownloadBudget.STOP_REASON)
        assertTrue(
            "the reason names the platform limit and what to do",
            DownloadBudget.REASON.contains("Android paused downloads") &&
                DownloadBudget.REASON.contains("six hours") &&
                DownloadBudget.REASON.contains("Resume")
        )
    }

    @Test
    fun `the service answers the timeout before media3 stops it`() {
        val timeout = service
            .substringAfter("override fun onTimeout(startId: Int, fgsType: Int) {")
            .substringBefore("\n    }\n")
        assertTrue(
            "the transfers are paused with the budget reason, or they come back " +
                "looking like a plain pause with no explanation",
            timeout.contains("DownloadsManager.onPlatformBudgetExhausted(this)")
        )
        assertTrue(
            "the user is told, in a notification of its own",
            timeout.contains("postBudgetNotice()")
        )
        assertTrue(
            "and media3's own graceful stop runs last, so the foreground " +
                "notification is removed for us",
            timeout.indexOf("onPlatformBudgetExhausted") <
                timeout.indexOf("super.onTimeout(startId, fgsType)")
        )
        assertTrue(
            "the notice uses the localized budget reason, not a second copy",
            service.contains("DownloadText.budgetReason()")
        )
        assertTrue(
            "and it is a real notification, from a real channel",
            service.contains("NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)")
        )
    }

    @Test
    fun `the notification names the download and offers cancel`() {
        assertTrue(
            "the title line is the download's own name, not a generic \"Downloading\"",
            service.contains("DownloadNotificationPolicy.title(") &&
                !service.contains("\"Downloading \$firstTitle\"")
        )
        assertTrue(
            "and the action is there to be pressed",
            service.contains(".addAction(0, DownloadText.notificationCancel(), cancel)")
        )
        assertTrue(
            "Cancel cancels: the transfers are removed with their partial bytes",
            service.contains("DownloadService.sendRemoveDownload(")
        )
        val cancel = service
            .substringAfter("if (intent?.action == ACTION_CANCEL_ALL) {")
            .substringBefore("return START_NOT_STICKY")
        assertTrue(
            "every running transfer is taken, not just the first",
            cancel.contains("running.forEach { download ->")
        )
    }

    @Test
    fun `the manager pauses rows with a reason and stamps the moment`() {
        val handler = manager
            .substringAfter("fun onPlatformBudgetExhausted(context: Context) {")
            .substringBefore("fun refresh(")
        assertTrue(
            "each running transfer gets the budget stop reason",
            handler.contains("setStopReason(download.request.id, DownloadBudget.STOP_REASON)")
        )
        assertTrue(
            "its row goes to PAUSED, not FAILED: the bytes are still good",
            handler.contains("state = DownloadState.PAUSED")
        )
        assertTrue(
            "and carries the persisted reason code",
            handler.contains("reason = DownloadFailureCode.BUDGET")
        )
        assertTrue(
            "the moment is stamped so the launch path can wait it out",
            handler.contains("DownloadsStore.markBudgetExhausted(app, now)")
        )
    }

    @Test
    fun `the launch path consults the stamp, and a press overrides it`() {
        val start = manager
            .substringAfter("fun start(context: Context) {")
            .substringBefore("fun onPlatformBudgetExhausted(")
        assertTrue(
            "no auto-resume inside the quiet window",
            start.contains("DownloadBudget.mayAutoResume(exhaustedAt, System.currentTimeMillis())")
        )
        assertTrue(
            "and once it is allowed, the stamp goes so the next timeout stamps afresh",
            start.contains("DownloadsStore.clearBudgetExhausted(app)")
        )
        val resume = manager
            .substringAfter("fun resume(context: Context, id: String) {")
            .substringBefore("fun delete(context: Context, id: String) {")
        assertTrue(
            "a viewer's Resume is intent and must win over the quiet window",
            resume.contains("DownloadsStore.clearBudgetExhausted(app)")
        )
    }

    private fun read(name: String): String {
        val dir = File(findSourceRoot(), "com/kennyb1201/kbstream/data/download")
        val file = File(dir, name)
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
