package com.kennyb1201.kbstream.data.debrid

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.data.security.PinVault
import com.kennyb1201.kbstream.data.security.SecureTokenStore
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.IdentityPreload
import com.kennyb1201.kbstream.data.sync.ProfileManager
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = TorBoxRemainderC6Test.NoopApplication::class, sdk = [35])
class TorBoxRemainderC6Test {

    class NoopApplication : Application()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val hash = "0123456789abcdef0123456789abcdef01234567"

    private fun seedProfile(id: String, kids: Int? = null, active: Boolean = true) {
        val kidsField = if (kids != null) ",\"kidsMaxAge\":$kids" else ""
        val json = """[{"id":"$id","name":"Profile","avatarIndex":0$kidsField}]"""
        val editor = Prefs.file(context, ProfileManager.PREFS_NAME).edit()
            .putString("profiles_json", json)
            .remove("no_active_profile")
            .remove("deleted_profile_ids")
        if (active) editor.putString("active_profile_id", id) else editor.remove("active_profile_id")
        editor.commit()
        Prefs.file(context, Prefs.ONBOARDING_STORE).edit().putBoolean("complete", true).commit()
        Prefs.preloadBlocking(context, ProfileManager.PREFS_NAME)
        Prefs.preloadBlocking(context, Prefs.ONBOARDING_STORE)
        PinVault.preload(context)
        PinVault.setReadyForTest(true)
        IdentityPreload.resetForTest()
        IdentityPreload.join(context)
        ProfileManager.resetForTest()
        ProfileManager.init(context)
        assertEquals("seeded active profile", id, ProfileManager.activeProfile.value?.id)
    }

    @Before
    fun setUp() {
        SecureTokenStore.allowPlaintextFallback = true
        PinVault.setReadyForTest(null)
        PinVault.setProfileClearFailureForTest(null)
        PinVault.preload(context)
        AppPreferences.setTorboxApiKey(context, "")
        IdentityPreload.resetForTest()
        ProfileManager.resetForTest()
        Prefs.file(context, ProfileManager.PREFS_NAME).edit().clear().commit()
        Prefs.preloadBlocking(context, ProfileManager.PREFS_NAME)
    }

    @After
    fun tearDown() {
        PinVault.setReadyForTest(null)
        PinVault.setProfileClearFailureForTest(null)
        IdentityPreload.resetForTest()
        ProfileManager.resetForTest()
        Prefs.file(context, ProfileManager.PREFS_NAME).edit().clear().commit()
        com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext = null
    }

    @Test
    fun `persisted kids and nonready vault cannot be masked by stale adult memory`() {
        seedProfile("adult")
        assertTrue(!TorBoxResolve.isKidsProfile(context))
        // The persisted identity becomes kids while the in-memory adult remains.
        Prefs.file(context, ProfileManager.PREFS_NAME).edit()
            .putString(
                "profiles_json",
                """[{"id":"adult","name":"Profile","avatarIndex":0,"kidsMaxAge":7}]"""
            )
            .commit()
        assertTrue(
            "persisted kids profile must win over stale in-memory adult",
            TorBoxResolve.isKidsProfile(context)
        )
        // Restore an adult persisted record, then make the PIN vault non-ready:
        // the in-memory adult must not unmask writes while identity is unreadable.
        Prefs.file(context, ProfileManager.PREFS_NAME).edit()
            .putString(
                "profiles_json",
                """[{"id":"adult","name":"Profile","avatarIndex":0}]"""
            )
            .commit()
        ProfileManager.resetForTest()
        ProfileManager.init(context)
        assertTrue(!TorBoxResolve.isKidsProfile(context))
        PinVault.setReadyForTest(false)
        assertTrue(
            "non-ready vault must fail closed despite in-memory adult",
            TorBoxResolve.isKidsProfile(context)
        )
    }

    @Test
    fun `no active selection fails closed at every producer instead of leaking another refusal`() = runBlocking {
        seedProfile("adult")
        Prefs.file(context, ProfileManager.PREFS_NAME).edit()
            .remove("active_profile_id")
            .putBoolean("no_active_profile", true)
            .commit()
        assertTrue(TorBoxResolve.isKidsProfile(context))
        val hashResult = TorBoxClient.createTorrentByHash(context, hash)
        assertTrue(
            "hash producer reaches kids fence: $hashResult",
            hashResult is TorBoxWriteResult.Refused && hashResult.code == "KIDS_PROFILE"
        )
        val webResult = TorBoxClient.createWebDownload(context, "https://example.com/a.mkv")
        assertTrue(
            "web producer reaches kids fence: $webResult",
            webResult is TorBoxWriteResult.Refused && webResult.code == "KIDS_PROFILE"
        )
    }

    @Test
    fun `unknown stored active id fails closed instead of falling back to the adult first profile`() {
        seedProfile("adult")
        Prefs.file(context, ProfileManager.PREFS_NAME).edit()
            .putString("active_profile_id", "ghost")
            .commit()
        ProfileManager.resetForTest()
        ProfileManager.init(context)
        assertTrue(
            "stale stored active id must not resolve to the adult fallback",
            TorBoxResolve.isKidsProfile(context)
        )
    }

    @Test
    fun `delete on a kids profile refuses before key or verification`() = runBlocking {
        seedProfile("kid", kids = 7)
        val item = TorBoxItem(
            kind = TorBoxItemKind.TORRENT,
            id = 42L,
            name = "Owned",
            complete = true,
            progress = 1.0,
            state = "completed",
            size = 100L,
            files = emptyList()
        )
        val result = TorBoxClient.deleteAccountItem(context, item)
        assertTrue(
            "delete must hit the kids fence, not NO_KEY: $result",
            result is TorBoxWriteResult.Refused && result.code == "KIDS_PROFILE"
        )
    }

    @Test
    fun `kids cloud playback is not refused by the create kids fence`() = runBlocking {
        seedProfile("kid", kids = 7)
        com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext = context
        val match = CloudMatch(
            torrentId = 77L,
            fileId = 0,
            torrentName = "Movie.2024.1080p",
            fileName = "Movie.2024.1080p.mkv",
            size = 1000L,
            year = 2024,
            confidence = CloudMatchConfidence.EXACT
        )
        val row = TorBoxCloudPicker.rowStream(match)
        val result = TorBoxResolve.playableResult(context, row, null)
        assertNull(result.stream)
        assertEquals(
            "owned cloud read must pass the playback fence to the key check",
            "cloud-failed",
            result.outcome
        )
    }
}
