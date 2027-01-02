package com.kennyb1201.kbstream.data.debrid

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.security.PinVault
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.IdentityPreload
import com.kennyb1201.kbstream.data.sync.ProfileManager
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = TorBoxRemainderC8Test.NoopApplication::class, sdk = [35])
class TorBoxRemainderC8Test {

    class NoopApplication : Application()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val hash = "0123456789abcdef0123456789abcdef01234567"
    private val apiKey = "c8-test-key"

    private fun seedProfiles(activeId: String, vararg others: String = emptyArray()) {
        val ids = listOf(activeId) + others
        val json = ids.joinToString(prefix = "[", postfix = "]") { id ->
            """{"id":"$id","name":"$id","avatarIndex":0}"""
        }
        Prefs.file(context, ProfileManager.PREFS_NAME).edit()
            .putString("profiles_json", json)
            .putString("active_profile_id", activeId)
            .remove("no_active_profile")
            .remove("deleted_profile_ids")
            .commit()
        Prefs.file(context, Prefs.ONBOARDING_STORE).edit().putBoolean("complete", true).commit()
        Prefs.preloadBlocking(context, ProfileManager.PREFS_NAME)
        Prefs.preloadBlocking(context, Prefs.ONBOARDING_STORE)
        PinVault.preload(context)
        IdentityPreload.resetForTest()
        IdentityPreload.join(context)
        ProfileManager.resetForTest()
        ProfileManager.init(context)
    }

    private fun seedKid(id: String = "kid") {
        val json = """[{"id":"$id","name":"Kid","avatarIndex":0,"kidsMaxAge":7}]"""
        Prefs.file(context, ProfileManager.PREFS_NAME).edit()
            .putString("profiles_json", json)
            .putString("active_profile_id", id)
            .remove("no_active_profile")
            .remove("deleted_profile_ids")
            .commit()
        Prefs.file(context, Prefs.ONBOARDING_STORE).edit().putBoolean("complete", true).commit()
        Prefs.preloadBlocking(context, ProfileManager.PREFS_NAME)
        Prefs.preloadBlocking(context, Prefs.ONBOARDING_STORE)
        PinVault.preload(context)
        IdentityPreload.resetForTest()
        IdentityPreload.join(context)
        ProfileManager.resetForTest()
        ProfileManager.init(context)
    }

    @Before
    fun setUp() {
        PinVault.setReadyForTest(null)
        PinVault.setProfileClearFailureForTest(null)
        PinVault.preload(context)
        AppPreferences.setTorboxApiKey(context, "")
        IdentityPreload.resetForTest()
        ProfileManager.resetForTest()
        Prefs.file(context, ProfileManager.PREFS_NAME).edit().clear().commit()
        Prefs.preloadBlocking(context, ProfileManager.PREFS_NAME)
        TorBoxResolveMemoStore.write(context, emptyMap())
    }

    @After
    fun tearDown() {
        PinVault.setReadyForTest(null)
        PinVault.setProfileClearFailureForTest(null)
        IdentityPreload.resetForTest()
        ProfileManager.resetForTest()
        AppPreferences.setTorboxApiKey(context, "")
        Prefs.file(context, ProfileManager.PREFS_NAME).edit().clear().commit()
    }

    @Test
    fun `adult stored active mismatch refuses playback and create with mismatch not kids`() = runBlocking {
        seedProfiles("adult", "other")
        AppPreferences.setTorboxApiKey(context, apiKey)
        val identity = TorBoxWriteIdentity.capture(context)
        assertEquals("adult", identity.profileId)
        Prefs.file(context, ProfileManager.PREFS_NAME).edit()
            .putString("active_profile_id", "other")
            .commit()
        assertTrue("isKidsProfile stays fail-closed on mismatch", TorBoxResolve.isKidsProfile(context))
        assertEquals("playback fence detects mismatch", "PROFILE_MISMATCH", identity.playbackRefusal(context))
        assertEquals("create fence detects mismatch", "PROFILE_MISMATCH", identity.createRefusal(context))
        val result = TorBoxResolve.playableResult(
            context,
            Stream(name = "Movie", infoHash = hash),
            null
        )
        assertNull("mismatch playback has no stream", result.stream)
        assertEquals("mismatch playback refused distinctly", "refused:profile_mismatch", result.outcome)
        assertNull(
            "hydrate still refuses on mismatch",
            TorBoxResolve.hydrateExistingTorrent(context, hash, "adult", apiKey)
        )
        val create = TorBoxClient.createTorrentByHash(context, hash, identity)
        assertTrue(
            "create reports mismatch rather than kids: $create",
            create is TorBoxWriteResult.Refused && create.code == "PROFILE_MISMATCH"
        )
    }

    @Test
    fun `matched kids profile keeps playback playable but create refused as kids`() {
        seedKid()
        AppPreferences.setTorboxApiKey(context, apiKey)
        val identity = TorBoxWriteIdentity.capture(context)
        assertEquals("kid", identity.profileId)
        assertEquals("matched kids has no playback mismatch", null, identity.playbackRefusal(context))
        assertEquals("matched kids create refuses as kids", "KIDS_PROFILE", identity.createRefusal(context))
        assertTrue(TorBoxResolve.isKidsProfile(context))
    }

    @Test
    fun `init persists first-profile fallback when active id is absent`() {
        val json = """[{"id":"adult","name":"Adult","avatarIndex":0},{"id":"other","name":"Other","avatarIndex":0}]"""
        Prefs.file(context, ProfileManager.PREFS_NAME).edit()
            .putString("profiles_json", json)
            .remove("active_profile_id")
            .remove("no_active_profile")
            .remove("deleted_profile_ids")
            .commit()
        Prefs.file(context, Prefs.ONBOARDING_STORE).edit().putBoolean("complete", true).commit()
        Prefs.preloadBlocking(context, ProfileManager.PREFS_NAME)
        Prefs.preloadBlocking(context, Prefs.ONBOARDING_STORE)
        PinVault.preload(context)
        IdentityPreload.resetForTest()
        IdentityPreload.join(context)
        ProfileManager.resetForTest()
        ProfileManager.init(context)
        assertEquals("first profile is active", "adult", ProfileManager.activeProfile.value?.id)
        assertEquals(
            "fallback active id persisted",
            "adult",
            Prefs.file(context, ProfileManager.PREFS_NAME).getString("active_profile_id", null)
        )
        assertFalse("persisted fallback adult is not mislabelled", TorBoxResolve.isKidsProfile(context))
        AppPreferences.setTorboxApiKey(context, apiKey)
        val identity = TorBoxWriteIdentity.capture(context)
        assertNull("fallback adult playback allowed", identity.playbackRefusal(context))
        assertNull("fallback adult create allowed", identity.createRefusal(context))
    }

    @Test
    fun `requestdl and knownTorrent guards use the separated refusal`() {
        val source = source("com/kennyb1201/kbstream/data/debrid/TorBoxResolve.kt")
        val download = source.substringAfter("private suspend fun requestDownloadUrl(")
            .substringBefore("internal class DlIdentityRefused")
        assertTrue(
            "requestdl still checks guard before every attempt",
            download.contains("guard?.invoke()?.let { refusal -> throw DlIdentityRefused(refusal) }")
        )
        val known = source.substringAfter("private suspend fun knownTorrent(")
            .substringBefore("private sealed interface CreateFirst")
        assertTrue("knownTorrent uses separated create refusal", known.contains("identity.createRefusal(context)"))
        val identity = source("com/kennyb1201/kbstream/data/debrid/TorBoxWriteIdentity.kt")
        val playback = identity.substringAfter("fun playbackRefusal(")
            .substringBefore("companion object")
        assertTrue(
            "playback fence checks profile mismatch before returning",
            playback.contains("TorBoxResolve.profileMismatchRefusal(context)?.let { return it }")
        )
        val refusal = identity.substringAfter("fun createRefusal(")
            .substringBefore("fun playbackRefusal(")
        assertTrue(
            "create fence distinguishes mismatch before kids",
            refusal.indexOf("profileMismatchRefusal") < refusal.indexOf("isKidsProfile")
        )
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }
}
