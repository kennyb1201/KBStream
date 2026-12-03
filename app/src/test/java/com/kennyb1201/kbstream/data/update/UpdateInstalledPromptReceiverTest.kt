package com.kennyb1201.kbstream.data.update

import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.MainActivity
import com.kennyb1201.kbstream.data.notifications.NotificationCenter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The sideloaded install ends by saying so (spec 2026-11-25).
 *
 * The success callback is the only thing that runs after an install lands, and
 * it used to do nothing: the process it belonged to was already replaced and the
 * viewer was on the launcher. It then started this app's prompt (an activity,
 * carrying [AppUpdater.EXTRA_UPDATE_INSTALLED]) - but Android drops a background
 * activity start from a receiver WITHOUT throwing, so nothing appeared and the
 * notification fallback never fired: the prompt was only met by opening the app
 * later (field 2026-12-03).
 *
 * The order is flipped here: the alert is posted first, because it is the only
 * announcement that can be made over the launcher, and it carries OPEN and CLOSE.
 * The activity start is only for a device with notifications off.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = UpdateInstalledPromptReceiverTest.NoopApplication::class)
class UpdateInstalledPromptReceiverTest {

    /** The real app's startup does network work; this test wants the receiver only. */
    class NoopApplication : Application()

    private fun success(): Intent =
        Intent().putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_SUCCESS)

    @Test
    fun `install success posts the open-close alert without opening the app`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)

        AppUpdater.InstallStatusReceiver().onReceive(app, success())

        val posted = shadowOf(app.getSystemService(NotificationManager::class.java))
            .allNotifications
        assertEquals(
            "the install is announced the moment it lands",
            1,
            posted.size
        )
        val alert = posted.first()
        assertEquals(
            "OPEN and CLOSE, the two answers the prompt offers",
            listOf("OPEN", "CLOSE"),
            alert.actions.map { it.title.toString() }
        )
        assertNotNull(
            "OPEN has to be tappable, or it is only a sentence",
            alert.contentIntent
        )
        assertNull(
            "and the announcement must not drag the app to the front - that is " +
                "the dialog the viewer only met by reopening the app",
            shadowOf(app).nextStartedActivity
        )
    }

    @Test
    fun `the fallback prompt still carries the extra and a task of its own`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        // The arm a device with notifications off is left with: the same
        // activity-and-extra contract the shell has always drawn the dialog from.
        assertTrue(AppUpdater.startInstalledPrompt(app))

        val started = requireNotNull(shadowOf(app).nextStartedActivity) {
            "no alert and no prompt is not an option - the install happened"
        }
        assertEquals(
            "the fallback prompt is this app's own activity",
            MainActivity::class.java.name,
            started.component?.className
        )
        assertTrue(
            "and it carries the extra the shell draws the prompt from",
            started.getBooleanExtra(AppUpdater.EXTRA_UPDATE_INSTALLED, false)
        )
        assertTrue(
            "started from a receiver, so it needs a task of its own",
            started.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0
        )
    }

    @Test
    fun `the alert's close action dismisses it and nothing else`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)

        AppUpdater.InstallStatusReceiver().onReceive(app, success())
        assertEquals(
            1,
            shadowOf(app.getSystemService(NotificationManager::class.java))
                .allNotifications.size
        )

        AppUpdater.InstallStatusReceiver().onReceive(
            app,
            Intent(NotificationCenter.ACTION_UPDATE_ALERT_CLOSE)
        )

        assertEquals(
            "CLOSE means the announcement was made - it takes the alert off the screen",
            0,
            shadowOf(app.getSystemService(NotificationManager::class.java))
                .allNotifications.size
        )
    }
}
