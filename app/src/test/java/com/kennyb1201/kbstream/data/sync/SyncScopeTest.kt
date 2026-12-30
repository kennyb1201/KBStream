package com.kennyb1201.kbstream.data.sync

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * What the display-prefs blob covers. A key missing from
 * [PrefsPayloadBuilder.SYNCED_PREF_KEYS] never reaches the builder, so the
 * setter's push is a silent no-op — which is exactly how the subtitle and
 * language settings ended up never syncing while the setters looked wired up.
 *
 * The anime usernames joined the blob on 2026-11-29 (spec E2 of the improvement
 * sweep): the token beside each one already synced, so a second device came up
 * "connected" with its anime legs dormant. Their tests run under Robolectric
 * because the round-trip needs a real prefs store; a no-op [Application] is
 * enough for the same reason the other prefs tests use one — the real one
 * starts background work from onCreate.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = SyncScopeTest.NoopApplication::class)
class SyncScopeTest {

    class NoopApplication : Application()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val store
        get() = Prefs.file(context, ProfileStorage.prefsName(context, DISPLAY_STORE))

    @Before
    fun clearStore() {
        store.edit().clear().commit()
        Prefs.file(context, "kbstream_device_prefs").edit().clear().commit()
    }

    @Test
    fun `subtitle appearance and language prefs sync`() {
        val synced = PrefsPayloadBuilder.SYNCED_PREF_KEYS
        // Subtitle rendering: the user's style choice follows them.
        assertTrue("default_subtitle_size must sync", "default_subtitle_size" in synced)
        assertTrue("default_subtitle_bg must sync", "default_subtitle_bg" in synced)
        // Preferred languages: same expectation on every device.
        assertTrue("preferred_audio_language must sync", "preferred_audio_language" in synced)
        assertTrue("preferred_subtitle_language must sync", "preferred_subtitle_language" in synced)
    }

    @Test
    fun `poster appearance prefs sync`() {
        // The poster corner shape (PosterEdge) is a look preference like the
        // border strength beside it, so both must reach the builder - a key
        // missing here is the silent no-op push this test class exists for.
        val synced = PrefsPayloadBuilder.SYNCED_PREF_KEYS
        assertTrue("poster_edge must sync", "poster_edge" in synced)
        assertTrue("poster_border_strength must sync", "poster_border_strength" in synced)
    }

    @Test
    fun `episode order choices sync per profile`() {
        assertTrue(
            "episode_order_choices must sync (spec 2026-12-16, F4)",
            "episode_order_choices" in PrefsPayloadBuilder.SYNCED_PREF_KEYS
        )
    }

    @Test
    fun `spoiler-free browsing syncs`() {
        // How much of a show's own episode list a viewer wants to see is a
        // viewing preference, so it follows the profile onto the other TV - and
        // a key missing from the allow-list is the silent no-op push this class
        // exists to catch.
        assertTrue(
            "spoiler_free must sync",
            "spoiler_free" in PrefsPayloadBuilder.SYNCED_PREF_KEYS
        )
    }

    @Test
    fun `the custom accent colour syncs with the palette accent`() {
        // A colour mixed on one TV is a viewing preference: the other TV should
        // come up wearing it rather than making the viewer mix it again. The
        // index synced already; this is the colour that index points at, so a
        // key missing from the allow-list is the silent no-op push this class
        // exists to catch - and it would leave the other TV on the default.
        assertTrue(
            "custom_accent_color must sync",
            "custom_accent_color" in PrefsPayloadBuilder.SYNCED_PREF_KEYS
        )
        assertFalse(
            "custom_accent_color must not be excluded",
            "custom_accent_color" in PrefsPayloadBuilder.EXCLUDED_PREF_KEYS
        )
    }

    @Test
    fun `screen-geometry prefs stay on the device`() {
        // Decision (2026-10-20): the right tile size and card shape depend on
        // the screen - a 65" TV and a 6.7" phone want different answers - so
        // these three are screen geometry, not identity. Asserted as ABSENCE
        // because the failure mode of re-adding one is silent: it would look
        // wired up and quietly start reshaping the other device. Poster Size
        // and the two landscape switches still work; they are just local.
        val synced = PrefsPayloadBuilder.SYNCED_PREF_KEYS
        listOf(
            "poster_size",
            "home_landscape_cards",
            "landscape_posters",
            // The phone Detail page's episode layout joined the family on
            // 2026-10-20 for the same reason: how a season is best browsed on
            // a phone says nothing about a television's page, which does not
            // read the key at all.
            "detail_episode_rail"
        ).forEach { key ->
            assertFalse(
                "$key is per-device screen geometry and must not sync",
                key in synced
            )
        }
    }

    @Test
    fun `decoder and playback prefs stay per-device`() {
        // A Fire TV Stick and a projector need different decoders: not one of
        // these may ride the sync payload. The list lives beside the allow-list
        // it guards, so a decoder pref added to the payload is caught here
        // rather than on a device that cannot decode what the other one chose.
        val synced = PrefsPayloadBuilder.SYNCED_PREF_KEYS
        val excluded = PrefsPayloadBuilder.EXCLUDED_PREF_KEYS
        assertTrue("the exclusion list must not be empty", excluded.isNotEmpty())
        excluded.forEach { key ->
            assertFalse("$key must stay local", key in synced)
        }
        // The sample the old test pinned by hand, kept as a canary. It used to
        // name `force_software_decoder`, which was removed from the list with
        // the other dead entries (settings reorg U4): it had no accessor in the
        // app, so it was protecting a key nothing could reach. The canary now sits
        // on a real per-device key.
        assertTrue(
            "enable_tunneling must be excluded",
            "enable_tunneling" in excluded
        )
        assertTrue(
            "max_auto_play_quality must be excluded too: a decode ceiling is " +
                "the box's, not the account's",
            "max_auto_play_quality" in excluded
        )
    }

    @Test
    fun `the MPV video output stays per-device`() {
        // Which video output a box's GPU can put a frame on screen with is a
        // property of that box, exactly like the decoders beside it - and it is
        // the field knob for the 6.51 mpvlibAndroid black screens, so one TV's
        // working configuration must never be armed on a box that stalls with
        // it. A key missing from the exclusion list here is the silently-synced
        // preference this test class exists to catch.
        assertTrue(
            "mpv_vo must be excluded",
            "mpv_vo" in PrefsPayloadBuilder.EXCLUDED_PREF_KEYS
        )
        assertFalse(
            "mpv_vo must not sync",
            "mpv_vo" in PrefsPayloadBuilder.SYNCED_PREF_KEYS
        )
    }

    @Test
    fun `the launch picker switch stays per-device`() {
        // Whether a launch opens on Who's Watching is about how this device is
        // shared, not about the account: turning it off on a phone must not
        // remove the picker from the TV in the living room.
        assertTrue(
            "show_profile_picker must be excluded",
            "show_profile_picker" in PrefsPayloadBuilder.EXCLUDED_PREF_KEYS
        )
        assertFalse(
            "show_profile_picker must not sync",
            "show_profile_picker" in PrefsPayloadBuilder.SYNCED_PREF_KEYS
        )
    }

    @Test
    fun `frame-rate matching stays per-device`() {
        // A TCL panel and a Fire TV Stick do not report the same modes, so a
        // synced choice would have one device asking for a mode the other does
        // not have. The pref is device-local, next to the decoder choices it
        // sits beside rather than with the display preferences.
        assertTrue(
            "match_frame_rate must be excluded",
            "match_frame_rate" in PrefsPayloadBuilder.EXCLUDED_PREF_KEYS
        )
        assertFalse(
            "match_frame_rate must not sync",
            "match_frame_rate" in PrefsPayloadBuilder.SYNCED_PREF_KEYS
        )
        // The refinement beside it (audit AFR S1) answers which of two equally
        // exact rates THIS panel presents properly. One TV's observation must
        // never become another TV's request, so it is device-local too - and a
        // key missing from both lists is the silently-synced preference this
        // class exists to catch.
        assertTrue(
            "prefer_whole_frame_rate must be excluded",
            "prefer_whole_frame_rate" in PrefsPayloadBuilder.EXCLUDED_PREF_KEYS
        )
        assertFalse(
            "prefer_whole_frame_rate must not sync",
            "prefer_whole_frame_rate" in PrefsPayloadBuilder.SYNCED_PREF_KEYS
        )
    }

    @Test
    fun `the sports reminder switch follows the profile, unlike the decoders beside it`() {
        // Settings reorg Q4 (Kenny, 2026-10-28): a viewer who turned game
        // reminders off on the TV does not want the phone buzzing about the same
        // game, so this one joins its three sports siblings in the payload. It is
        // a per-profile viewing choice, not a device capability - which is why it
        // must NOT be excluded, and why the key is pinned in both directions
        // rather than trusted to the block comment that lists it.
        assertTrue(
            "sports_game_reminders must sync",
            "sports_game_reminders" in PrefsPayloadBuilder.SYNCED_PREF_KEYS
        )
        assertFalse(
            "and must not be excluded",
            "sports_game_reminders" in PrefsPayloadBuilder.EXCLUDED_PREF_KEYS
        )
        // The set-valued siblings are normalised through the builder's private
        // SPORTS_SET_KEYS; this one is a Boolean and rides the generic arm, so it
        // is deliberately absent from that set (a Boolean has no StringSet to
        // normalise). Not asserted here because that set is private - the payload
        // test in this file covers what actually leaves the device.
    }

    @Test
    fun `the anime usernames follow the profile, unlike the screen geometry beside them`() {
        // Spec 2026-11-29: the username is the profile's anime identity, not a
        // device capability. The token next to it already synced, so leaving the
        // username local is what made the other device look connected while its
        // legs stayed dormant. Both directions are pinned because either mistake
        // is silent - a key off the allow-list never leaves the device (the
        // no-op push this class exists to catch), and a key on the exclusion
        // list would make the intent read as "device-local" while the allow-list
        // kept publishing it.
        val synced = PrefsPayloadBuilder.SYNCED_PREF_KEYS
        val excluded = PrefsPayloadBuilder.EXCLUDED_PREF_KEYS
        listOf("anilist_username", "kitsu_username").forEach { key ->
            assertTrue(
                "$key carries the anime identity to every device and must sync",
                key in synced
            )
            assertFalse(
                "$key is identity, not a device capability, and must not be excluded",
                key in excluded
            )
        }
    }

    @Test
    fun `the username setters publish the display blob`() {
        // The allow-list alone is not enough: the setters wrote with plain
        // putString and never pushed, so listing the keys without the call is
        // the silent no-op this class was written for. Pinned at source level
        // because the enqueue is a no-op unless the device is signed in and the
        // outbox is a singleton - the same reason the DeviceLocal tests pin
        // their setters this way.
        val source = readAppPreferences()
        listOf(
            "fun setAniListUsername(" to "KEY_ANILIST_USERNAME",
            "fun setKitsuUsername(" to "KEY_KITSU_USERNAME"
        ).forEach { (signature, key) ->
            val body = functionBody(source, signature)
            assertTrue("$signature must write $key: $body", body.contains(key))
            assertTrue(
                "$signature must push the display blob, or the key never leaves: $body",
                body.contains("syncDisplayPrefsBlob(context)")
            )
        }
    }

    @Test
    fun `a cleared username is stored as an empty string, never as a removal`() {
        // A removed key is absent from the payload (the builder only ships keys
        // present in `current`), so a plain clear would leave the sibling's stale
        // name in place forever. The empty string IS the tombstone: it ships like
        // any other string and the getters already read it as absent.
        AppPreferences.setAniListUsername(context, "  kennyb12  ")
        assertEquals(
            "the username is trimmed on the way in",
            "kennyb12",
            AppPreferences.getAniListUsername(context)
        )

        AppPreferences.setAniListUsername(context, "   ")
        assertNull(
            "a blank username reads as forgotten",
            AppPreferences.getAniListUsername(context)
        )
        assertTrue(
            "the key must still be PRESENT after a clear, or the clear never travels",
            store.contains("anilist_username")
        )
        assertEquals(
            "and it carries the empty string",
            "",
            store.getString("anilist_username", null)
        )

        // The Kitsu twin, same rule.
        AppPreferences.setKitsuUsername(context, "kennyb12")
        AppPreferences.setKitsuUsername(context, null)
        assertNull(AppPreferences.getKitsuUsername(context))
        assertTrue(store.contains("kitsu_username"))
        assertEquals("", store.getString("kitsu_username", null))
    }

    @Test
    fun `a username and its clear round-trip through the display blob`() {
        // A device that has synced before: the first build is what establishes
        // the change snapshot, and only a build AFTER it can stamp an edit (an
        // upgrade has no edit history to claim - DisplayPrefsRules.stampChanged).
        PrefsPayloadBuilder.buildDisplayPrefs(context)

        AppPreferences.setAniListUsername(context, "kennyb12")
        val typed = PrefsPayloadBuilder.buildDisplayPrefs(context)
        assertEquals(
            "the username must leave the device, or the sibling's legs stay dormant",
            "kennyb12",
            typed.text("anilist_username")
        )
        val typedStamp = typed.stamp("anilist_username")
        assertTrue(
            "an edit with no per-key stamp is ignored by the receiving device",
            typedStamp > 0L
        )

        // Cleared a moment later, so the clear is a strictly newer edit.
        Thread.sleep(5)
        AppPreferences.setAniListUsername(context, "")
        val cleared = PrefsPayloadBuilder.buildDisplayPrefs(context)
        assertEquals(
            "a clear ships as the empty string - an absent key never reaches the payload",
            "",
            cleared.text("anilist_username")
        )
        assertTrue(
            "the clear must be stamped newer than the value it replaces",
            cleared.stamp("anilist_username") > typedStamp
        )

        // The sibling: a store that still holds the old name, and no edit of its
        // own (no snapshot, no timestamps), exactly a device that adopted the
        // username before this clear was made.
        store.edit().clear().putString("anilist_username", "kennyb12").commit()
        assertEquals("kennyb12", AppPreferences.getAniListUsername(context))
        runBlocking {
            PrefsPayloadApplier.apply(
                context,
                PrefsPayloadBuilder.KEY_DISPLAY_PREFS,
                cleared
            )
        }
        assertNull(
            "cleared on one device must mean cleared on both",
            AppPreferences.getAniListUsername(context)
        )
    }

    @Test
    fun `Batch C3 and F device family never syncs`() {
        // Batch F1: these rows live in the true device store (one answer per
        // box, all profiles). Every key in AppPreferences.DEVICE_PREF_KEYS and
        // the post-F family must be pinned out of sync.
        val excluded = PrefsPayloadBuilder.EXCLUDED_PREF_KEYS
        val synced = PrefsPayloadBuilder.SYNCED_PREF_KEYS
        val deviceFamily = AppPreferences.DEVICE_PREF_KEYS + listOf(
            "dv_convert_p7_to_81",
            "dv_convert_p5_to_81",
            "dv_passthrough_failed_at",
            "prefer_whole_frame_rate",
            "cellular_data_saver",
            "max_auto_play_quality"
        )
        deviceFamily.forEach { key ->
            assertTrue("$key must be in EXCLUDED_PREF_KEYS", key in excluded)
            assertFalse("$key must not be syncable", key in synced)
        }
        // Night Mode is deliberately the one synced audio-tuning key (B6).
        assertTrue("audio_night_mode must stay synced", "audio_night_mode" in synced)
        assertFalse("audio_night_mode must not be excluded", "audio_night_mode" in excluded)
    }

    /** The blob's string for [key], or null when it carries nothing for it. */
    private fun JsonObject.text(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    /** The blob's per-key edit stamp for [key], or 0 when it has none. */
    private fun JsonObject.stamp(key: String): Long =
        ((this[DisplayPrefsRules.TIMESTAMPS_FIELD] as? JsonObject)?.get(key) as? JsonPrimitive)
            ?.content?.toLongOrNull() ?: 0L

    /** A top-level member's body: [signature] up to its 4-space-indented brace. */
    private fun functionBody(source: String, signature: String): String {
        val start = source.indexOf(signature)
        assertTrue("source missing: $signature", start >= 0)
        val brace = source.indexOf('{', start)
        assertTrue("no body for: $signature", brace >= 0)
        val rest = source.substring(brace + 1)
        val end = Regex("\\n {4}\\}").find(rest)?.range?.first ?: rest.length
        return rest.substring(0, end)
    }

    private fun readAppPreferences(): String {
        val source = findSourceRoot()
        val file = File(source, "com/kennyb1201/kbstream/data/settings/AppPreferences.kt")
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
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
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private companion object {
        const val DISPLAY_STORE = "kbstream_player_prefs"
    }
}
