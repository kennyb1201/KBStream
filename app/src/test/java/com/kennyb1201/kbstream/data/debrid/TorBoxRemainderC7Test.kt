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
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = TorBoxRemainderC7Test.NoopApplication::class, sdk = [35])
class TorBoxRemainderC7Test {

    class NoopApplication : Application()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val hash = "0123456789abcdef0123456789abcdef01234567"
    private val apiKey = "c7-test-key"

    private fun seedProfiles(
        activeId: String,
        vararg others: String = emptyArray()
    ) {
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
    fun `stored active mismatch between two adult profiles fails closed`() {
        seedProfiles("adult", "other")
        assertFalse("matched adult identity is adult", TorBoxResolve.isKidsProfile(context))
        Prefs.file(context, ProfileManager.PREFS_NAME).edit()
            .putString("active_profile_id", "other")
            .commit()
        assertTrue(
            "persisted active other != live adult must fail closed",
            TorBoxResolve.isKidsProfile(context)
        )
    }

    @Test
    fun `stored active mismatch refuses hydrate before returning owned memo`() = runBlocking {
        seedProfiles("adult", "other")
        AppPreferences.setTorboxApiKey(context, apiKey)
        val memoPrefsName = ProfileStorage.prefsName(context, "torbox_resolve_memo")
        Prefs.preloadBlocking(context, memoPrefsName)
        val entry = TorBoxResolveMemo.Entry(
            torrentId = 44L,
            atMs = System.currentTimeMillis(),
            files = listOf(TorBoxResolveMemo.File(1, "Movie.mkv", 100L))
        )
        TorBoxResolveMemoStore.write(
            context,
            mapOf(TorBoxResolveMemo.entryKey(apiKey, "adult", hash) to entry)
        )
        Prefs.file(context, ProfileManager.PREFS_NAME).edit()
            .putString("active_profile_id", "other")
            .commit()

        assertNull(
            "hydrate must refuse when stored active != live even with a usable memo",
            TorBoxResolve.hydrateExistingTorrent(context, hash, "adult", apiKey)
        )
        val stored = TorBoxResolveMemoStore.read(context)
        assertNotNull(
            "refused hydrate does not delete the memo entry",
            stored[TorBoxResolveMemo.entryKey(apiKey, "adult", hash)]
        )
    }

    @Test
    fun `kids hydrate and hash resolve refuse with kids profile`() = runBlocking {
        seedKid()
        AppPreferences.setTorboxApiKey(context, apiKey)
        val memoPrefsName = ProfileStorage.prefsName(context, "torbox_resolve_memo")
        Prefs.preloadBlocking(context, memoPrefsName)
        TorBoxResolveMemoStore.write(
            context,
            mapOf(
                TorBoxResolveMemo.entryKey(apiKey, "kid", hash) to TorBoxResolveMemo.Entry(
                    torrentId = 77L,
                    atMs = System.currentTimeMillis(),
                    files = listOf(TorBoxResolveMemo.File(1, "Movie.mkv", 100L))
                )
            )
        )
        assertNull(
            "kids hydrate never returns the owned memo",
            TorBoxResolve.hydrateExistingTorrent(context, hash, "kid", apiKey)
        )
        val result = TorBoxResolve.playableResult(
            context,
            Stream(name = "Movie", infoHash = hash),
            null
        )
        assertNull("kids hash resolve produces no stream", result.stream)
        assertEquals("refused:kids_profile", result.outcome)
    }

    @Test
    fun `requestdl retries recheck identity with hash kids term and cloud playback fence`() {
        val source = source("com/kennyb1201/kbstream/data/debrid/TorBoxResolve.kt")
        val download = source.substringAfter("private suspend fun requestDownloadUrl(")
            .substringBefore("internal class DlIdentityRefused")
        assertTrue(
            "download retry checks the guard before every attempt",
            download.contains("guard?.invoke()?.let { refusal -> throw DlIdentityRefused(refusal) }") &&
                download.indexOf("guard?.invoke()") < download.indexOf("requestDownloadOnce(")
        )
        val web = source.substringAfter("private suspend fun requestWebDownloadUrl(")
            .substringBefore("private suspend fun requestWebDownloadOnce(")
        assertTrue(
            "web download retry checks the guard before every attempt",
            web.contains("guard?.invoke()?.let { refusal -> throw DlIdentityRefused(refusal) }") &&
                web.indexOf("guard?.invoke()") < web.indexOf("requestWebDownloadOnce(")
        )
        assertTrue(
            "hash requestdl uses the kids-bearing refusal",
            source.contains("guard = { resolveIdentity.createRefusal(context) }")
        )
        assertTrue(
            "cloud owned read keeps playback refusal so kids cloud remains playable",
            source.contains("guard = { identity.playbackRefusal(context) }")
        )
        val hydrate = source.substringAfter("suspend fun hydrateExistingTorrent(")
            .substringBefore("private fun snapshotTorrent(")
        assertTrue("hydrate uses createRefusal", hydrate.contains("identity.createRefusal(context)"))
        assertFalse("hydrate no longer skips the kids term", hydrate.contains("playbackRefusal"))
        val known = source.substringAfter("private suspend fun knownTorrent(")
            .substringBefore("private sealed interface CreateFirst")
        assertTrue("knownTorrent checks createRefusal before memo", known.contains("identity.createRefusal(context)"))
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
