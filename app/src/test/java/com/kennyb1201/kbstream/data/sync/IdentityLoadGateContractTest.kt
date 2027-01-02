package com.kennyb1201.kbstream.data.sync

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.ui.onboarding.OnboardingPrefs
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Batch A/B/C/D/G/H wiring contract.
 *
 * Source checks pin the identity gate and write fence, and the Robolectric
 * cases exercise the closed main-Looper path with the thread explicitly named
 * "main" (the old Robolectric exemption is gone).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = IdentityLoadGateContractTest.NoopApplication::class)
class IdentityLoadGateContractTest {

    class NoopApplication : Application()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun source(relative: String): String {
        val prefixes = listOf("", "app/src/main/java/com/kennyb1201/kbstream/", "src/main/java/com/kennyb1201/kbstream/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, prefix + relative)
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        error("source missing: $relative")
    }

    @Test
    fun `identity stores join before first composition and onboarding has no saveable pin`() {
        val main = source("MainActivity.kt")
        val join = main.indexOf("IdentityPreload.join(applicationContext)")
        val init = main.indexOf("ProfileManager.init(applicationContext)")
        val setContent = main.indexOf("setContent {")
        assertTrue("identity join must be called", join >= 0)
        assertTrue("profile init must be called", init >= 0)
        assertTrue("setContent must exist", setContent >= 0)
        assertTrue("identity join must precede ProfileManager.init", join < init)
        assertTrue("identity join must precede setContent", join < setContent)
        assertFalse(
            "onboardingComplete must not be pinned in rememberSaveable",
            main.contains("onboardingComplete by rememberSaveable")
        )
        assertTrue(
            "onboarding re-reads after load complete",
            main.contains("OnboardingPrefs.awaitLoaded(context)") &&
                main.contains("OnboardingPrefs.reRead(context)")
        )

        val prefs = source("data/settings/prefs/DataStorePrefs.kt")
        assertFalse(
            "the Robolectric thread-name exemption must be closed",
            prefs.contains("Thread.currentThread().name == \"main\"")
        )
        assertTrue(
            "loadNow notifies and records load milliseconds",
            prefs.contains("notifyListeners(keys)") &&
                prefs.contains("loadMillis") &&
                prefs.contains("loadListeners.toList()")
        )
    }

    @Test
    fun `profile mutators and blob publish refuse an unloaded store`() {
        val manager = source("data/sync/ProfileManager.kt")
        val writable = manager.substringAfter("private fun writableProfiles(")
            .substringBefore("private fun saveProfiles(")
        assertTrue(
            "writableProfiles refuses an unloaded store as unreadable",
            writable.contains("if (!Prefs.isLoaded(context, PREFS))") &&
                writable.contains("if (load.unloaded)")
        )
        val save = manager.substringAfter("private fun saveProfiles(")
            .substringBefore("fun profilesSyncBlob(")
        assertTrue(
            "saveProfiles returns the commit outcome",
            save.contains("if (!Prefs.isLoaded(context, PREFS))") &&
                save.contains("val saved = editor.commit()") &&
                save.contains("if (!saved)")
        )
        val blob = manager.substringAfter("fun profilesSyncBlob(")
            .substringBefore("private fun pushProfilesBlob(")
        assertTrue(
            "profilesSyncBlob refuses unloaded/unreadable/empty",
            blob.contains("if (!Prefs.isLoaded(context, PREFS))") &&
                blob.contains("load.unloaded || load.unreadable") &&
                blob.contains("profiles.isEmpty() && deleted.isEmpty()")
        )
        val apply = manager.substringAfter("fun applyProfilesPayload(")
        assertTrue(
            "adopted rewrite respects the save outcome and lands stamps atomically",
            apply.contains("val saved = saveProfiles(") &&
                apply.contains("cloudRepair = true,") &&
                apply.contains("stampEdits = false,") &&
                apply.contains("extraEdits = adoptedEdits") &&
                apply.contains("if (!saved)") &&
                apply.indexOf("recordDeletions(context, remoteDeleted)") >
                apply.indexOf("if (!saved)")
        )
        val sync = source("data/sync/SupabaseSync.kt")
        assertTrue(
            "empty profile payloads never enter the outbox",
            sync.contains("empty profiles and no tombstones not published")
        )
    }

    @Test
    fun `apply refuses an unloaded identity or PIN vault and FAILED has a recovery path`() {
        val manager = source("data/sync/ProfileManager.kt")
        val apply = manager.substringAfter("fun applyProfilesPayload(")
            .substringBefore("val activeBefore =")
        assertTrue(
            "apply must refuse before comparing against an unloaded local list",
            apply.contains("identity or PIN store not loaded") &&
                apply.contains("PinVault.isReady(context)") &&
                apply.contains("lastSyncApplyResult = \"refused(unloaded)\"") &&
                apply.contains("if (localLoad.unloaded)")
        )
        val preload = source("data/sync/IdentityPreload.kt")
        assertTrue(
            "a FAILED latch rechecks loaded stores instead of never recovering",
            preload.contains("fun recheckLoaded(context: Context)") &&
                preload.contains("IdentityState.READY") &&
                preload.contains("addLoadListener")
        )
        val main = source("MainActivity.kt")
        assertTrue(
            "the settled gate persists across configuration changes",
            main.contains("rememberSaveable { mutableStateOf(identityGateSettled)") ||
                Regex("var identityGateSettled by rememberSaveable").containsMatchIn(main)
        )
    }

    @Test
    fun `avatar merge fence, decoder exemption and diagnostics are wired`() {
        val rules = source("data/sync/ProfileMergeRules.kt")
        assertTrue(
            "avatar merge keeps local non-null unless an explicit clear stamp exists",
            rules.contains("fun avatarFor(") &&
                rules.contains("remoteAvatarClearedAtMs") &&
                rules.contains("remoteAvatarDataClearedAtMs")
        )
        val manager = source("data/sync/ProfileManager.kt")
        assertTrue(
            "blob carries explicit avatar clear stamps",
            manager.contains("avatarClearedAtMs") &&
                manager.contains("avatarDataClearedAtMs") &&
                manager.contains("profileAvatarClearedKey") &&
                manager.contains("profileAvatarDataClearedKey")
        )
        val arbiter = source("ui/components/DecoderArbiter.kt")
        assertTrue(
            "avatar/data-URI decodes use the dedicated bounded avatar lane",
            arbiter.contains("isAvatarDataUri(url)") &&
                arbiter.contains("withAvatarSlot") &&
                arbiter.contains("AVATAR_URL_REGISTRATION_TTL_MS") &&
                arbiter.contains("chain.proceed()")
        )
        assertTrue(
            "avatar retries are capped",
            source("ui/components/touch/ProfileAvatar.kt").contains("AVATAR_MAX_RETRIES")
        )
        val avatar = source("ui/components/touch/ProfileAvatar.kt")
        assertTrue(
            "avatar onError falls back to initials and retries instead of pinning failure",
            avatar.contains("onError") &&
                avatar.contains("avatarAttempt") &&
                avatar.contains("AVATAR_FAILED_RETRY_MS") &&
                avatar.contains("customAvatarUrl != null && !avatarFailed -> AsyncImage(")
        )
        val home = source("ui/home/HomeScreen.kt")
        assertTrue(
            "Home chip falls back on error and retries",
            home.contains("avatarFailed = true") &&
                home.contains("avatarAttempt") &&
                home.contains("if (customAvatarUrl != null && !avatarFailed)")
        )
        val diagnostics = source("data/reporting/Diagnostics.kt")
        assertTrue(
            "paste includes identity loads and per-profile avatar presence/decode outcomes",
            diagnostics.contains("IdentityPreload.line(app)") &&
                diagnostics.contains("avatarLine()") &&
                diagnostics.contains("url(len=") &&
                diagnostics.contains("data(len=") &&
                diagnostics.contains("AvatarRenderDiagnostics.line()")
        )
    }

    @Test
    fun `named-main first touch is non-blocking now that the Robolectric exemption is closed`() = runBlocking {
        val storeName = "identity_named_main_${System.nanoTime()}"
        context.getSharedPreferences(storeName, Context.MODE_PRIVATE).edit()
            .putString("viewer", "kenny")
            .commit()

        val previousName = Thread.currentThread().name
        Thread.currentThread().name = "main"
        try {
            val store = Prefs.instance(context, storeName)
            // First touch returns the default immediately (no blocking decode),
            // exactly as on a production main thread.
            assertNull(store.getString("viewer", null))
            // The identity gate joins the store before composition elsewhere.
            assertTrue(store.awaitLoaded())
            assertTrue(Prefs.isLoaded(context, storeName))
            assertEquals("kenny", store.getString("viewer", null))
        } finally {
            Thread.currentThread().name = previousName
        }
    }

    @Test
    fun `forced-unloaded create changes nothing locally or in the blob`() {
        val profilesFile = File(File(context.filesDir, "datastore"), "kbstream_profiles.preferences_pb")
        assertFalse("fixture: fresh profiles store must not exist", profilesFile.exists())
        com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext = null
        try {
            val created = ProfileManager.create(context, "Kid", 0)
            assertNull("unloaded create must be refused", created)
            assertTrue("no local profiles file may be created", !profilesFile.exists())
            assertTrue("no blob may be published while unloaded", ProfileManager.profilesSyncBlob(context).isEmpty())
        } finally {
            com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext = null
        }
    }

    @Test
    fun `identity preload joins onboarding and profiles before use`() {
        val profileJson = "[{\"id\":\"p1\",\"name\":\"Kenny\",\"avatarIndex\":1}]"
        context.getSharedPreferences(OnboardingPrefs.STORE_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("complete", true)
            .commit()
        context.getSharedPreferences(ProfileManager.PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString("profiles_json", profileJson)
            .putString("active_profile_id", "p1")
            .commit()

        IdentityPreload.resetForTest()
        assertTrue(IdentityPreload.join(context))
        assertTrue(Prefs.isLoaded(context, OnboardingPrefs.STORE_NAME))
        assertTrue(Prefs.isLoaded(context, ProfileManager.PREFS_NAME))
        assertEquals("true", OnboardingPrefs.rawWord(context))
        assertTrue(ProfileManager.hasProfiles(context))
        val line = IdentityPreload.line(context)
        assertTrue("line names identity gate: $line", line.contains("identity: joined=true"))
        assertTrue("line lists per-store loaded/loadms: $line", line.contains("loaded:true/loadms:"))
        assertTrue("line lists onboarding raw: $line", line.contains("onboarding raw="))
        assertTrue("line lists profiles init/after: $line", line.contains("profiles init=") && line.contains("after="))
    }

    @Test
    fun `a failed identity store never counts as READY and recheck waits for an in-flight join`() {
        assertTrue(
            "all loaded and non-failed stores are READY",
            IdentityPreload.allStoresReady(
                listOf(
                    IdentityPreload.StoreEntry("onboarding", loaded = true, failed = false, loadMs = 1L),
                    IdentityPreload.StoreEntry("profiles", loaded = true, failed = false, loadMs = 1L)
                )
            )
        )
        assertFalse(
            "loaded-with-failed is not READY",
            IdentityPreload.allStoresReady(
                listOf(
                    IdentityPreload.StoreEntry("onboarding", loaded = true, failed = false, loadMs = 1L),
                    IdentityPreload.StoreEntry("profiles", loaded = true, failed = true, loadMs = 1L)
                )
            )
        )
        assertFalse(
            "empty entries are not READY",
            IdentityPreload.allStoresReady(emptyList())
        )
        val source = source("data/sync/IdentityPreload.kt")
        val recheck = source.substringAfter("fun recheckLoaded(")
            .substringBefore("fun join(")
        assertTrue("recheck refuses while a join generation is active", recheck.contains("if (joining) return false"))
        assertTrue("recheck preserves every identity store entry", recheck.contains("PinVault.STORE") && recheck.contains("SyncKeyRing.PRELOAD_STORES"))
        assertTrue("join publishes READY from allStoresReady", source.contains("val allLoaded = allStoresReady(joinedEntries)"))
    }
}
