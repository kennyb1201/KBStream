package com.kennyb1201.kbstream

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the launch window may spend on the main thread, and how a paste is told
 * where it went (spec 2026-12-02).
 *
 * The 13:10 field paste read `startup.mainCreate=42525ms` while every step the
 * app recorded was under six seconds - `homeRailReconcile=5568ms` was the
 * largest. `mainCreate` runs from `Application.onCreate` to the first Activity's
 * onCreate, so the unexplained seconds are in the two segments nothing measured:
 * the Application's own synchronous body, and the platform's work between it and
 * the Activity - where Android runs every ContentProvider initialiser, always
 * AFTER `Application.onCreate`.
 *
 * Three things therefore have to stay true, and each of them was false before
 * this build:
 *
 *  - WorkManager is not initialised by `androidx.startup` (that initialiser
 *    opens `androidx.work.workdb` on the thread that runs it, which is the
 *    launch);
 *  - the queue drains and the notification channels are not in the synchronous
 *    body, where each is at least one preferences read and the first of them
 *    drags WorkManager's own initialisation in;
 *  - the window is split and recorded, so the next paste answers the question
 *    instead of reporting the residue again.
 */
class StartupLaunchWindowContractTest {

    private val app by lazy { source("com/kennyb1201/kbstream/MainApplication.kt") }
    private val activity by lazy { source("com/kennyb1201/kbstream/MainActivity.kt") }
    private val manifest by lazy { source("AndroidManifest.xml") }

    @Test
    fun `WorkManager initialises on demand, not in the launch window`() {
        assertTrue(
            "the initialiser must be removed from androidx.startup, which runs " +
                "it inside the window this spec is about",
            manifest.contains("androidx.work.WorkManagerInitializer") &&
                manifest.contains("tools:node=\"remove\"")
        )
        assertTrue(
            "and the configuration it would have used must still be supplied, " +
                "or the first getInstance() throws",
            app.contains("Configuration.Provider") &&
                app.contains("override val workManagerConfiguration: Configuration")
        )
        assertTrue(
            "Sentry's auto-init stays off: it runs in the same phase",
            manifest.contains("io.sentry.auto-init")
        )
    }

    @Test
    fun `queue drains and notification channels are not in the synchronous body`() {
        val drainStepAt = app.indexOf("startupStep(\"startup.drains\"")
        assertTrue("the drains are not a startup step", drainStepAt >= 0)

        Regex("requestDrain\\(applicationContext\\)").findAll(app).forEach { match ->
            assertTrue(
                "every queue drain runs inside the IO step, not before it",
                match.range.first > drainStepAt
            )
        }
        assertTrue(
            "the BingeCat flushes go with them",
            app.indexOf("schedulePendingHistoryFlush()") > drainStepAt &&
                app.indexOf("schedulePendingFavoritesFlush()") > drainStepAt
        )
        val channelStepAt = app.indexOf("startupStep(\"startup.notificationChannels\"")
        assertTrue("notification channels are not a startup step", channelStepAt >= 0)
        assertTrue(
            "and ensureChannels runs there, not in onCreate's body",
            app.indexOf("ensureChannels(applicationContext)") > channelStepAt
        )
    }

    @Test
    fun `a tracker remove parked by the last session is drained at start`() {
        val drainStepAt = app.indexOf("startupStep(\"startup.drains\"")
        val removesAt = app.indexOf("PendingTrackerRemovesDrain")
        assertTrue(
            "F2 (2026-12-13): the remove queue is drained at app start, or a " +
                "remove parked before a force-stop waits for the next unmark",
            drainStepAt >= 0 && removesAt > drainStepAt
        )
        assertTrue(
            "and inside that IO step, before the notification channels",
            app.indexOf("startup.notificationChannels") > removesAt
        )
    }

    @Test
    fun `the launch window is split, so the next paste names the half`() {
        assertTrue(
            "the Application's own body is measured and the boundary stamped",
            app.contains("PerfTrace.markAppCreateDone()") &&
                app.contains("\"startup.appCreate\"")
        )
        assertTrue(
            "and the Activity records what happened between the two, which is " +
                "where the ContentProvider initialisers are",
            activity.contains("sinceAppCreateDoneMs()") &&
                activity.contains("\"startup.launchGap\"")
        )
        // The 15:41 paste read `startup.launchGap=162753ms` beside
        // `mainCreate=3764ms` and `firstFrame=279ms`: the gap had been recorded
        // from a LATER Activity create, where it is the session's elapsed time,
        // not the launch. A figure read against mainCreate has to be pinned to
        // the same create mainCreate is pinned to.
        assertTrue(
            "the gap is recordLaunch's, not record's: it is elapsed-PROCESS " +
                "time and this runs on every Activity create",
            activity.contains("recordLaunch(\"startup.launchGap\"") &&
                !activity.contains(".record(\"startup.launchGap\"")
        )
    }

    private fun source(path: String): String {
        val prefixes = listOf("app/src/main/java/", "app/src/main/", "src/main/java/", "")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val file = File(dir, prefix + path)
                if (file.isFile) return file.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "source not found walking up from " + System.getProperty("user.dir") + ": " + path
        )
    }
}
