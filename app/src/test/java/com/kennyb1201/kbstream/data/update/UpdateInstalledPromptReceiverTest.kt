package com.kennyb1201.kbstream.data.update

import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The installer receiver's job ends at bookkeeping (spec 2026-12-17, F5).
 *
 * The old notification and background-activity arms are gone. Success needs no
 * announcement: the system installer screen already said it (manual) or
 * Settings' Updated copy records it (idle).
 */
@RunWith(AndroidJUnit4::class)
@Config(application = UpdateInstalledPromptReceiverTest.NoopApplication::class)
class UpdateInstalledPromptReceiverTest {

    class NoopApplication : Application()

    private fun success(): Intent =
        Intent().putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_SUCCESS)

    @Test
    fun `install success posts no notification and starts no activity`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)

        AppUpdater.InstallStatusReceiver().onReceive(app, success())

        val posted = shadowOf(app.getSystemService(NotificationManager::class.java))
            .allNotifications
        assertEquals(
            "the old notification announcement arm must stay deleted",
            0,
            posted.size
        )
        assertNull(
            "the receiver must not start the prompt activity",
            shadowOf(app).nextStartedActivity
        )
    }
}
