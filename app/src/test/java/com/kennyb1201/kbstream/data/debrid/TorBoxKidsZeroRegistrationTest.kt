package com.kennyb1201.kbstream.data.debrid

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.sync.IdentityPreload
import com.kennyb1201.kbstream.data.sync.ProfileManager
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

/**
 * C2: a kids profile must never register a torrent through ANY manual or
 * background door. The test drives the real public doors with a kids active
 * profile and a valid hash, so every refusal happens before any network call.
 */
@RunWith(AndroidJUnit4::class)
class TorBoxKidsZeroRegistrationTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private val hash = "0123456789abcdef0123456789abcdef01234567"
    private val stream = Stream(title = "Kids Movie", infoHash = hash)

    @Before
    fun setUp() {
        ProfileManager.resetForTest()
        com.kennyb1201.kbstream.data.security.SecureTokenStore.allowPlaintextFallback = true
        val profiles = """[{"id":"kid","name":"Kid","avatarIndex":0,"kidsMaxAge":7}]"""
        com.kennyb1201.kbstream.data.settings.prefs.Prefs
            .file(context, ProfileManager.PREFS_NAME).edit()
            .putString("profiles_json", profiles)
            .putString("active_profile_id", "kid")
            .commit()
        com.kennyb1201.kbstream.data.settings.prefs.Prefs
            .file(context, com.kennyb1201.kbstream.ui.onboarding.OnboardingPrefs.STORE_NAME).edit()
            .putBoolean("complete", true)
            .commit()
        com.kennyb1201.kbstream.data.security.PinVault.preload(context)
        IdentityPreload.resetForTest()
        IdentityPreload.join(context)
        ProfileManager.init(context)
    }

    @After
    fun tearDown() {
        ProfileManager.resetForTest()
        IdentityPreload.resetForTest()
    }

    @Test
    fun `a kids profile is detected and mayCreate is false`() {
        assertTrue(TorBoxResolve.isKidsProfile(context))
        assertFalse(TorBoxResolve.mayCreate(context, stream))
    }

    @Test
    fun `every torrent and web add door refuses a kids profile before network`() = runBlocking {
        val byHash = TorBoxClient.createTorrentByHash(context, hash)
        assertTrue("hash add must refuse: $byHash", byHash is TorBoxWriteResult.Refused && byHash.code == "KIDS_PROFILE")

        val byMagnet = TorBoxClient.createTorrentFromMagnet(context, "magnet:?xt=urn:btih:$hash")
        assertTrue("magnet add must refuse: $byMagnet", byMagnet is TorBoxWriteResult.Refused && byMagnet.code == "KIDS_PROFILE")

        val web = TorBoxClient.createWebDownload(context, "https://example.com/kids.mkv")
        assertTrue("web add must refuse: $web", web is TorBoxWriteResult.Refused && web.code == "KIDS_PROFILE")
    }

    @Test
    fun `every background warm door refuses a kids profile`() = runBlocking {
        assertNull(TorBoxResolve.premint(context, stream, null))
        assertNull(TorBoxResolve.prepareInBackground(context, stream, null))
        assertEquals(0, TorBoxPreparer.prepareTop(context, listOf(stream), null))
        assertNull(TorBoxPreparer.warmTopRow(context, listOf(stream), null))
    }

    @Test
    fun `download and warm doors stay separated and setting off is read-only`() {
        val download = File(findSourceRoot(), "com/kennyb1201/kbstream/data/download/DownloadsManager.kt").readText()
        assertTrue(
            "download resolves owned rows read-only instead of early-refusing on warm setting",
            download.contains("approvedCreate = allowCreate") &&
                download.contains("getTorboxResolveCreate(app) && !TorBoxResolve.isKidsProfile(app)")
        )
        val head = File(findSourceRoot(), "com/kennyb1201/kbstream/data/player/NextEpisodeHeadStart.kt").readText()
        assertTrue(
            "next-episode head start reads owned rows and never creates for kids",
            head.contains("if (TorBoxResolve.isKidsProfile(context)) return false") &&
                head.contains("approvedCreate = allowCreate")
        )
        val resolve = File(findSourceRoot(), "com/kennyb1201/kbstream/data/debrid/TorBoxResolve.kt").readText()
        assertTrue(
            "allowCreate includes the kids term",
            resolve.contains("val allowCreate = approvedCreate && createSettingOn && !kidsProfile")
        )
        val client = File(findSourceRoot(), "com/kennyb1201/kbstream/data/debrid/TorBoxClient.kt").readText()
        assertNotNull(
            "web download door has the kids fence",
            Regex("createWebDownload[\\s\\S]{0,800}isKidsProfile").find(client)
        )
        val locales = listOf("values", "values-de", "values-es", "values-fr", "values-ja")
        val keys = locales.map { locale ->
            val file = File(findSourceRoot().parentFile, "res/$locale/strings.xml")
            assertTrue("locale missing: $file", file.isFile)
            Regex("<string name=\"([^\"]+)\"").findAll(file.readText())
                .map { it.groupValues[1] }.toSet()
        }
        keys.drop(1).forEach { other ->
            assertEquals("locale strings parity", keys.first(), other)
        }
        val base = File(findSourceRoot().parentFile, "res/values/strings.xml").readText()
        assertTrue(base.contains("name=\"torbox_add_offer_title\""))
        assertTrue(base.contains("name=\"torbox_add_offer_body\""))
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
        throw AssertionError("main source root not found")
    }
}
