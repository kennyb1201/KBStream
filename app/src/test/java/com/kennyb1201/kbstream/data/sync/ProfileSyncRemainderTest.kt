package com.kennyb1201.kbstream.data.sync

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import kotlinx.serialization.json.Json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A3/D3 remainder: avatar clear/set adoption survives a sync roundtrip and only
 * the strictly winning field event is recorded.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = ProfileSyncRemainderTest.NoopApplication::class)
class ProfileSyncRemainderTest {

    class NoopApplication : Application()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val profileId = "remainder-profile"
    private val prefs get() = Prefs.file(context, "kbstream_profiles")

    private fun profileJson(url: String? = null): String = Json.encodeToString(
        ProfileManager.Profile.serializer(),
        ProfileManager.Profile(
            id = profileId,
            name = "Remainder",
            customAvatarUrl = url,
            createdAt = 1L
        )
    )

    private fun storedProfile(): ProfileManager.Profile {
        val raw = prefs.getString("profiles_json", null) ?: error("missing profiles_json")
        return Json.decodeFromString(
            kotlinx.serialization.builtins.ListSerializer(ProfileManager.Profile.serializer()),
            raw
        ).first { it.id == profileId }
    }

    private fun blob(
        url: String?,
        updatedAt: Long,
        clearedAt: Long? = null,
        setAt: Long? = null
    ) = buildJsonObject {
        put("updatedAt", updatedAt)
        putJsonArray("profiles") {
            add(buildJsonObject {
                put("id", profileId)
                put("name", "Remainder")
                put("createdAt", 1L)
                if (url != null) put("customAvatarUrl", url)
                put("updatedAtMs", updatedAt)
                clearedAt?.let { put("avatarClearedAtMs", it) }
                setAt?.let { put("avatarSetAtMs", it) }
            })
        }
        putJsonArray("deletedProfiles") {}
    }

    @Before
    fun setUp() {
        ProfileManager.resetForTest()
        prefs.edit().clear().commit()
        com.kennyb1201.kbstream.data.security.PinVault.setReadyForTest(null)
        com.kennyb1201.kbstream.data.security.PinVault.preload(context)
        com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext = null
    }

    @After
    fun tearDown() {
        com.kennyb1201.kbstream.data.security.PinVault.setReadyForTest(null)
        prefs.edit().clear().commit()
        ProfileManager.resetForTest()
    }

    @Test
    fun `a remote avatar clear and later set roundtrip without erasing the clear marker`() {
        val now = System.currentTimeMillis()
        val t1 = now - 5_000L
        val t2 = now - 3_000L
        val t3 = now - 1_000L
        val url = "https://cdn.example.com/a.png"
        prefs.edit()
            .putString("profiles_json", "[${profileJson(url)}]")
            .putLong("profile_edit_at:$profileId", t1)
            .putLong("profile_avatar_set_at:$profileId", t1)
            .commit()

        ProfileManager.applyProfilesPayload(
            context,
            blob(url = null, updatedAt = t2, clearedAt = t2)
        )
        assertNull("remote clear removes the URL", storedProfile().customAvatarUrl)
        assertEquals(t2, prefs.getLong("profile_avatar_cleared_at:$profileId", 0L))
        assertEquals(0L, prefs.getLong("profile_avatar_set_at:$profileId", 0L))
        val blobAfterClear = ProfileManager.profilesSyncBlob(context)
        val clearedRow =
            (blobAfterClear["profiles"] as kotlinx.serialization.json.JsonArray)
                .first().jsonObject
        assertEquals(t2, clearedRow["avatarClearedAtMs"]?.jsonPrimitive?.content?.toLong())
        assertNull(clearedRow["avatarSetAtMs"])

        val newUrl = "https://cdn.example.com/new.png"
        ProfileManager.applyProfilesPayload(
            context,
            blob(url = newUrl, updatedAt = t3, setAt = t3)
        )
        assertEquals(newUrl, storedProfile().customAvatarUrl)
        assertEquals(t3, prefs.getLong("profile_avatar_set_at:$profileId", 0L))
        assertEquals(0L, prefs.getLong("profile_avatar_cleared_at:$profileId", 0L))
        val blobAfterSet = ProfileManager.profilesSyncBlob(context)
        val setRow = (blobAfterSet["profiles"] as kotlinx.serialization.json.JsonArray)
            .first().jsonObject
        assertEquals(t3, setRow["avatarSetAtMs"]?.jsonPrimitive?.content?.toLong())
        assertNull(setRow["avatarClearedAtMs"])
    }

    @Test
    fun `equal and legacy stamps are not adopted as avatar clear markers`() {
        val now = System.currentTimeMillis()
        val stamp = now - 2_000L
        val url = "https://cdn.example.com/a.png"
        prefs.edit()
            .putString("profiles_json", "[${profileJson(url)}]")
            .putLong("profile_edit_at:$profileId", stamp)
            .putLong("profile_avatar_set_at:$profileId", stamp)
            .commit()

        // Legacy payload (no record stamp) cannot erase or adopt against the
        // stamped local record.
        ProfileManager.applyProfilesPayload(
            context,
            blob(url = null, updatedAt = 0L, clearedAt = stamp)
        )
        assertEquals(url, storedProfile().customAvatarUrl)
        assertEquals(0L, prefs.getLong("profile_avatar_cleared_at:$profileId", 0L))
        assertFalse(prefs.contains("profile_avatar_cleared_at:$profileId"))
        assertTrue(prefs.getLong("profile_avatar_set_at:$profileId", 0L) == stamp)
    }

    @Test
    fun `a delayed vault refuses without a stamp and the same blob eventually applies once`() =
        runBlocking {
            val stamp = System.currentTimeMillis() - 1_000L
            val url = "https://cdn.example.com/delayed.png"
            val payload = blob(url = url, updatedAt = stamp)
            com.kennyb1201.kbstream.data.security.PinVault.setReadyForTest(false)
            val revisionBefore = PrefsPayloadApplier.revision.value

            val refused = PrefsPayloadApplier.applyForProfile(
                context,
                null,
                PrefsPayloadBuilder.KEY_PROFILES,
                payload
            )
            assertTrue("unloaded vault refuses", refused.startsWith("refused"))
            assertNull("no local profile is written on refusal", prefs.getString("profiles_json", null))
            assertEquals(
                "a refusal records no applied stamp",
                0L,
                PrefsApplyStamps.applied(context, "global", PrefsPayloadBuilder.KEY_PROFILES)
            )
            assertEquals("a refusal does not tick revision", revisionBefore, PrefsPayloadApplier.revision.value)

            com.kennyb1201.kbstream.data.security.PinVault.setReadyForTest(true)
            val applied = PrefsPayloadApplier.applyForProfile(
                context,
                null,
                PrefsPayloadBuilder.KEY_PROFILES,
                payload
            )
            assertEquals("delayed retry applies", "applied", applied)
            assertEquals(url, storedProfile().customAvatarUrl)
            assertEquals(
                "the same payload stamp is recorded once",
                stamp,
                PrefsApplyStamps.applied(context, "global", PrefsPayloadBuilder.KEY_PROFILES)
            )
            assertEquals("the apply ticks revision once", revisionBefore + 1L, PrefsPayloadApplier.revision.value)

            val replay = PrefsPayloadApplier.applyForProfile(
                context,
                null,
                PrefsPayloadBuilder.KEY_PROFILES,
                payload
            )
            assertEquals("an equal replay is held", "held", replay)
            assertEquals("the held replay does not tick revision", revisionBefore + 1L, PrefsPayloadApplier.revision.value)
        }
}
