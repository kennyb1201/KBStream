package com.kennyb1201.kbstream.ui.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.data.addon.AppContextHolder
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The phone Detail trailer prefs and the billboard's own delay/mute
 * (spec 2026-12-17).
 *
 * Absent keys inherit the locally stored hero value at read time and write
 * nothing; the first explicit pick pins that field on its own. Stored false and
 * 0L are real choices, never inherited over.
 */
@RunWith(AndroidJUnit4::class)
class DetailTrailerPrefsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val store by lazy {
        Prefs.file(context, ProfileStorage.prefsName(context, "kbstream_player_prefs"))
    }

    @Before
    fun clear() {
        AppContextHolder.appContext = null
        store.edit().clear().commit()
    }

    @Test
    fun `absent Detail keys inherit the hero values for every option`() {
        listOf(true, false).forEach { autoplay ->
            AppPreferences.setHeroTrailerAutoplay(context, autoplay)
            assertEquals(autoplay, AppPreferences.getDetailTrailerAutoplay(context))
        }
        AppPreferences.HERO_TRAILER_DELAY_OPTIONS_MS.forEach { ms ->
            AppPreferences.setHeroTrailerDelayMs(context, ms)
            assertEquals(ms, AppPreferences.getDetailTrailerDelayMs(context))
        }
        assertFalse("reading must not materialize the Detail autoplay key", store.contains("detail_trailer_autoplay"))
        assertFalse("reading must not materialize the Detail delay key", store.contains("detail_trailer_delay_ms"))
    }

    @Test
    fun `stored false and stored zero are honored over inheritance`() {
        AppPreferences.setHeroTrailerAutoplay(context, true)
        AppPreferences.setDetailTrailerAutoplay(context, false)
        assertFalse(AppPreferences.getDetailTrailerAutoplay(context))

        AppPreferences.setHeroTrailerDelayMs(context, 8_000L)
        AppPreferences.setDetailTrailerDelayMs(context, 0L)
        assertEquals(0L, AppPreferences.getDetailTrailerDelayMs(context))
    }

    @Test
    fun `pinning one Detail field does not pin the other`() {
        AppPreferences.setDetailTrailerDelayMs(context, 8_000L)
        AppPreferences.setHeroTrailerDelayMs(context, 2_000L)
        assertEquals(8_000L, AppPreferences.getDetailTrailerDelayMs(context))

        AppPreferences.setDetailTrailerAutoplay(context, true)
        AppPreferences.setHeroTrailerAutoplay(context, false)
        assertTrue(AppPreferences.getDetailTrailerAutoplay(context))

        // Toggling Detail autoplay leaves an unpinned delay following the hero.
        store.edit().clear().commit()
        AppPreferences.setHeroTrailerDelayMs(context, 6_000L)
        AppPreferences.setDetailTrailerAutoplay(context, false)
        AppPreferences.setHeroTrailerDelayMs(context, 2_000L)
        assertEquals(2_000L, AppPreferences.getDetailTrailerDelayMs(context))
    }

    @Test
    fun `an off-list stored Detail delay snaps to the nearest option`() {
        store.edit().putLong("detail_trailer_delay_ms", 3_600L).commit()
        assertEquals(4_000L, AppPreferences.getDetailTrailerDelayMs(context))

        store.edit().putLong("detail_trailer_delay_ms", 3_000L).commit()
        assertEquals(2_000L, AppPreferences.getDetailTrailerDelayMs(context))
    }

    @Test
    fun `billboard delay and mute inherit hero values until explicitly pinned`() {
        AppPreferences.setHeroTrailerDelayMs(context, 6_000L)
        AppPreferences.setHeroTrailerMuted(context, true)
        assertEquals(6_000L, AppPreferences.getHomeBillboardTrailerDelayMs(context))
        assertTrue(AppPreferences.getHomeBillboardTrailerMuted(context))

        // Detail changes never move the billboard.
        AppPreferences.setDetailTrailerDelayMs(context, 2_000L)
        assertEquals(6_000L, AppPreferences.getHomeBillboardTrailerDelayMs(context))

        AppPreferences.setHomeBillboardTrailerDelayMs(context, 0L)
        AppPreferences.setHomeBillboardTrailerMuted(context, false)
        AppPreferences.setHeroTrailerDelayMs(context, 8_000L)
        AppPreferences.setHeroTrailerMuted(context, true)
        assertEquals(0L, AppPreferences.getHomeBillboardTrailerDelayMs(context))
        assertFalse(AppPreferences.getHomeBillboardTrailerMuted(context))
    }
}
