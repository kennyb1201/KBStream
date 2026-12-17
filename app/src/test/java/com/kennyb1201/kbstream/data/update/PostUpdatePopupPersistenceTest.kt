package com.kennyb1201.kbstream.data.update

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Device-local persistence for the post-update popup (spec 2026-12-17, F1/F2).
 *
 * Runs under a no-op Application so the real startup check cannot race the
 * prefs this test writes.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = PostUpdatePopupPersistenceTest.NoopApplication::class)
class PostUpdatePopupPersistenceTest {

    class NoopApplication : Application()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs get() = Prefs.file(context, "app_update")

    @Before
    fun setUp() {
        prefs.edit().clear().commit()
        AppUpdater.dismissPostUpdatePopup(context)
    }

    private fun seedLastSeen(code: Long) {
        prefs.edit().putLong("last_seen_version_code", code).commit()
    }

    private fun seedMarker(code: Long) {
        prefs.edit().putLong("pending_install_code", code).commit()
    }

    private fun check(
        current: Long,
        firstInstallTime: Long = 1_000L,
        lastUpdateTime: Long = 2_000L,
        packageReadable: Boolean = true
    ) {
        AppUpdater.checkPostUpdatePopup(
            context = context,
            current = current,
            firstInstallTime = firstInstallTime,
            lastUpdateTime = lastUpdateTime,
            packageReadable = packageReadable
        )
    }

    @Test
    fun `fresh install seeds and the second launch is quiet`() {
        check(current = 100L, firstInstallTime = 1_000L, lastUpdateTime = 1_000L)
        assertFalse(AppUpdater.postUpdatePopupPending.value)
        assertEquals(100L, prefs.getLong("last_seen_version_code", 0L))
        assertEquals(0L, prefs.getLong("post_update_popup_pending_code", 0L))

        check(current = 100L, firstInstallTime = 1_000L, lastUpdateTime = 1_000L)
        assertFalse(AppUpdater.postUpdatePopupPending.value)
        assertEquals(100L, prefs.getLong("last_seen_version_code", 0L))
    }

    @Test
    fun `an increase shows once and an answer clears pending`() {
        seedLastSeen(99L)
        check(current = 100L)
        assertTrue(AppUpdater.postUpdatePopupPending.value)
        assertEquals(100L, prefs.getLong("last_seen_version_code", 0L))
        assertEquals(100L, prefs.getLong("post_update_popup_pending_code", 0L))

        AppUpdater.dismissPostUpdatePopup(context)
        assertFalse(AppUpdater.postUpdatePopupPending.value)
        assertEquals(0L, prefs.getLong("post_update_popup_pending_code", 0L))

        check(current = 100L)
        assertFalse(AppUpdater.postUpdatePopupPending.value)
        assertEquals(100L, prefs.getLong("last_seen_version_code", 0L))
    }

    @Test
    fun `a crash with pending unanswered shows again and then answers once`() {
        seedLastSeen(99L)
        check(current = 100L)
        assertTrue(AppUpdater.postUpdatePopupPending.value)

        // Simulate the process dying while the dialog is up: no dismiss ran.
        check(current = 100L)
        assertTrue(AppUpdater.postUpdatePopupPending.value)

        AppUpdater.dismissPostUpdatePopup(context)
        check(current = 100L)
        assertFalse(AppUpdater.postUpdatePopupPending.value)
    }

    @Test
    fun `a downgrade follows down and the next increase shows`() {
        seedLastSeen(100L)
        check(current = 99L)
        assertFalse(AppUpdater.postUpdatePopupPending.value)
        assertEquals(99L, prefs.getLong("last_seen_version_code", 0L))

        check(current = 100L)
        assertTrue(AppUpdater.postUpdatePopupPending.value)
        assertEquals(100L, prefs.getLong("last_seen_version_code", 0L))
        assertEquals(100L, prefs.getLong("post_update_popup_pending_code", 0L))
    }

    @Test
    fun `a same-version reinstall is quiet`() {
        seedLastSeen(100L)
        check(current = 100L)
        assertFalse(AppUpdater.postUpdatePopupPending.value)
        assertEquals(100L, prefs.getLong("last_seen_version_code", 0L))
    }

    @Test
    fun `seed-with-marker shows while a silent seed does not`() {
        seedMarker(100L)
        check(current = 100L)
        assertTrue(AppUpdater.postUpdatePopupPending.value)
        assertEquals(100L, prefs.getLong("last_seen_version_code", 0L))

        prefs.edit().clear().commit()
        AppUpdater.dismissPostUpdatePopup(context)
        check(current = 100L)
        assertFalse(AppUpdater.postUpdatePopupPending.value)
        assertEquals(100L, prefs.getLong("last_seen_version_code", 0L))
    }

    @Test
    fun `a Play or sideload increase shows without a pending-install marker`() {
        seedLastSeen(99L)
        assertEquals(0L, prefs.getLong("pending_install_code", 0L))
        check(current = 100L)
        assertTrue(AppUpdater.postUpdatePopupPending.value)
        assertEquals(100L, prefs.getLong("post_update_popup_pending_code", 100L))
    }

    @Test
    fun `a package manager failure seeds nothing and shows nothing`() {
        seedLastSeen(99L)
        check(current = 0L, packageReadable = false)
        assertFalse(AppUpdater.postUpdatePopupPending.value)
        assertEquals(99L, prefs.getLong("last_seen_version_code", 0L))
        assertEquals(0L, prefs.getLong("post_update_popup_pending_code", 0L))
    }

    @Test
    fun `diagnostics records the decision and the gate holder at first composition`() {
        seedLastSeen(99L)
        check(current = 100L)
        AppUpdater.notePostUpdatePopupQueued("sync-unlock")
        val line = AppUpdater.postUpdatePopupDiagnosticLine()
        assertTrue(line, line.startsWith("update.popup: decision=show "))
        assertTrue(line, line.contains("lastSeen=99 current=100 pending=100"))
        assertTrue(line, line.contains("queued=sync-unlock"))
    }
}
