package com.kennyb1201.kbstream.data.sync

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Batch D6: a fresh install reads DV compat as Auto, while an explicit stored
 * None stays exactly as written and reads do not seed or migrate it.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = DolbyVisionFreshInstallTest.NoopApplication::class)
class DolbyVisionFreshInstallTest {

    class NoopApplication : Application()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val store
        get() = Prefs.file(context, ProfileStorage.prefsName(context, DISPLAY_STORE))

    private val deviceStore
        get() = Prefs.file(context, "kbstream_device_prefs")

    @Before
    fun clearStore() {
        store.edit().clear().commit()
        deviceStore.edit().clear().commit()
    }

    @Test
    fun `fresh install reads Auto without writing a stored value`() {
        assertFalse(store.contains("dv_compat_mode"))
        assertFalse(deviceStore.contains("dv_compat_mode"))
        assertEquals(AppPreferences.DV_COMPAT_AUTO, AppPreferences.getDvCompatMode(context))
        assertFalse("reading the default must not seed the profile pref", store.contains("dv_compat_mode"))
        assertFalse("reading the default must not seed the device pref", deviceStore.contains("dv_compat_mode"))
    }

    @Test
    fun `explicit stored None is preserved byte-identical`() {
        store.edit()
            .putInt("dv_compat_mode", AppPreferences.DV_COMPAT_OFF)
            .putBoolean("strip_hdr10_plus", true)
            .putString("unrelated_marker", "keep-me")
            .commit()

        assertEquals(AppPreferences.DV_COMPAT_OFF, AppPreferences.getDvCompatMode(context))
        assertEquals(AppPreferences.DV_COMPAT_OFF, store.getInt("dv_compat_mode", -1))
        assertEquals(AppPreferences.DV_COMPAT_OFF, deviceStore.getInt("dv_compat_mode", -1))
        assertEquals(true, store.getBoolean("strip_hdr10_plus", false))
        assertEquals("keep-me", store.getString("unrelated_marker", null))
    }

    @Test
    fun `legacy modes still migrate to Auto`() {
        store.edit().putInt("dv_compat_mode", AppPreferences.DV_COMPAT_AUTO_HDR10_PLUS_LEGACY).commit()
        assertEquals(AppPreferences.DV_COMPAT_AUTO, AppPreferences.getDvCompatMode(context))
        assertEquals(true, store.getBoolean("strip_hdr10_plus", false))

        // Each legacy mode is an independent pre-device-store install.
        deviceStore.edit().clear().commit()
        store.edit().clear().putInt("dv_compat_mode", AppPreferences.DV_COMPAT_TO_81).commit()
        assertEquals(AppPreferences.DV_COMPAT_AUTO, AppPreferences.getDvCompatMode(context))
        assertEquals(true, store.getBoolean("dv_convert_p7_to_81", false))
        assertEquals(true, store.getBoolean("dv_convert_p5_to_81", false))
    }

    private companion object {
        const val DISPLAY_STORE = "kbstream_player_prefs"
    }
}
