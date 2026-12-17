package com.kennyb1201.kbstream.data.sync

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phone Detail trailer prefs and the billboard's own delay/mute in the sync
 * payload (spec 2026-12-17).
 *
 * Source-reading like the other sync contracts: the builder and applier need a
 * Context, so what is pinned here is the allow-list, the form-factor scopes and
 * the per-key merge shape that keeps an old client from erasing a new phone's
 * Detail picks.
 */
class DetailTrailerSyncContractTest {

    private val payload: String by lazy { read(SYNC_PAYLOAD) }
    private val prefs: String by lazy { read(APP_PREFERENCES) }

    private fun setBody(name: String): String =
        payload.substringAfter("internal val $name = setOf(")
            .substringBefore(")")

    @Test
    fun `Detail keys are synced and phone-scoped, hero autoplay and delay are TV-scoped`() {
        val synced = payload.substringAfter("internal val SYNCED_PREF_KEYS = setOf(")
            .substringBefore("internal val EXCLUDED_PREF_KEYS")
        listOf(
            "detail_trailer_autoplay",
            "detail_trailer_delay_ms",
            "hero_trailer_autoplay",
            "hero_trailer_delay_ms",
            "hero_trailer_muted",
            "home_billboard_trailer_delay_ms",
            "home_billboard_trailer_muted"
        ).forEach { key ->
            assertTrue("$key must be in SYNCED_PREF_KEYS", synced.contains("\"$key\""))
        }

        val tvScoped = setBody("TV_SCOPED_SYNC_KEYS")
        listOf(
            "hero_trailer_autoplay",
            "hero_trailer_delay_ms",
            "home_billboard_trailer_delay_ms",
            "home_billboard_trailer_muted"
        ).forEach { key ->
            assertTrue("$key must be TV-scoped", tvScoped.contains("\"$key\""))
        }
        assertFalse("hero_trailer_muted stays unscoped", tvScoped.contains("\"hero_trailer_muted\""))
        assertFalse("Detail keys are not TV-scoped", tvScoped.contains("\"detail_trailer_autoplay\""))
        assertFalse("Detail keys are not TV-scoped", tvScoped.contains("\"detail_trailer_delay_ms\""))

        val phoneScoped = setBody("PHONE_SCOPED_SYNC_KEYS")
        listOf("detail_trailer_autoplay", "detail_trailer_delay_ms").forEach { key ->
            assertTrue("$key must be phone-scoped", phoneScoped.contains("\"$key\""))
        }
        assertFalse("hero mute is not phone-scoped", phoneScoped.contains("\"hero_trailer_muted\""))
        assertFalse("hero autoplay is not phone-scoped", phoneScoped.contains("\"hero_trailer_autoplay\""))
        assertFalse("billboard delay is not phone-scoped", phoneScoped.contains("\"home_billboard_trailer_delay_ms\""))
    }

    @Test
    fun `builder and applier gate both scopes on the form factor`() {
        val builder = payload.substringAfter("fun buildDisplayPrefs(context: Context): JsonObject")
            .substringBefore("fun buildAddons(")
        assertTrue(
            "builder omits TV-scoped keys on a phone",
            builder.contains("if (key in TV_SCOPED_SYNC_KEYS &&") &&
                builder.contains("!com.kennyb1201.kbstream.FormFactor.isTv")
        )
        assertTrue(
            "builder omits phone-scoped keys on a TV",
            builder.contains("if (key in PHONE_SCOPED_SYNC_KEYS &&") &&
                builder.contains("com.kennyb1201.kbstream.FormFactor.isTv")
        )
        assertTrue(
            "builder emits only stored values, never a Detail default",
            builder.contains("all[key]") &&
                !builder.contains("getDetailTrailerAutoplay") &&
                !builder.contains("getDetailTrailerDelayMs")
        )

        val apply = payload.substringAfter("private fun applyDisplayPrefs(")
            .substringBefore("private suspend fun applyAddons(")
        assertTrue(
            "apply drops TV-scoped keys on a phone",
            apply.contains("if (key in PrefsPayloadBuilder.TV_SCOPED_SYNC_KEYS &&") &&
                apply.contains("!com.kennyb1201.kbstream.FormFactor.isTv")
        )
        assertTrue(
            "apply drops phone-scoped keys on a TV",
            apply.contains("if (key in PrefsPayloadBuilder.PHONE_SCOPED_SYNC_KEYS &&") &&
                apply.contains("com.kennyb1201.kbstream.FormFactor.isTv")
        )
    }

    @Test
    fun `old-client compatibility is per-key and unknown-key filtered`() {
        val apply = payload.substringAfter("private fun applyDisplayPrefs(")
            .substringBefore("private suspend fun applyAddons(")
        assertTrue(
            "an old build drops keys outside its own SYNCED_PREF_KEYS",
            apply.contains("if (key !in PrefsPayloadBuilder.SYNCED_PREF_KEYS) return@forEach")
        )
        assertTrue(
            "a blob with no stamp for a key is no opinion, so pinned Detail values survive",
            apply.contains("if (editsAt == null) return@forEach")
        )
        assertTrue(
            "the per-key merge compares the remote stamp to the local one",
            apply.contains("DisplayPrefsRules.remoteWins(editsAt, localTimestamps[key] ?: 0L)")
        )
    }

    @Test
    fun `Detail and billboard getters inherit at read time with a contains check`() {
        val detailAutoplay = prefs.substringAfter("fun getDetailTrailerAutoplay(")
            .substringBefore("fun setDetailTrailerAutoplay(")
        assertTrue(detailAutoplay.contains("p.contains(KEY_DETAIL_TRAILER_AUTOPLAY)"))
        assertTrue(detailAutoplay.contains("getHeroTrailerAutoplay(context)"))

        val detailDelay = prefs.substringAfter("fun getDetailTrailerDelayMs(")
            .substringBefore("fun setDetailTrailerDelayMs(")
        assertTrue(detailDelay.contains("p.contains(KEY_DETAIL_TRAILER_DELAY_MS)"))
        assertTrue(detailDelay.contains("getHeroTrailerDelayMs(context)"))

        val billboardDelay = prefs.substringAfter("fun getHomeBillboardTrailerDelayMs(")
            .substringBefore("fun setHomeBillboardTrailerDelayMs(")
        assertTrue(billboardDelay.contains("p.contains(KEY_BILLBOARD_TRAILER_DELAY_MS)"))
        assertTrue(billboardDelay.contains("getHeroTrailerDelayMs(context)"))
        assertFalse(billboardDelay.contains("getDetailTrailerDelayMs"))

        val billboardMuted = prefs.substringAfter("fun getHomeBillboardTrailerMuted(")
            .substringBefore("fun setHomeBillboardTrailerMuted(")
        assertTrue(billboardMuted.contains("p.contains(KEY_BILLBOARD_TRAILER_MUTED)"))
        assertTrue(billboardMuted.contains("getHeroTrailerMuted(context)"))
    }

    @Test
    fun `every new setter syncs the display blob`() {
        listOf(
            "setDetailTrailerAutoplay",
            "setDetailTrailerDelayMs",
            "setHomeBillboardTrailerDelayMs",
            "setHomeBillboardTrailerMuted"
        ).forEach { setter ->
            val body = prefs.substringAfter("fun $setter(")
                .substringBefore("}")
            assertTrue("$setter must call syncDisplayPrefsBlob", body.contains("syncDisplayPrefsBlob(context)"))
        }
    }

    private fun read(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, relative)
                    assertTrue("source missing: $file", file.isFile)
                    return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private companion object {
        const val SYNC_PAYLOAD = "com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt"
        const val APP_PREFERENCES = "com/kennyb1201/kbstream/data/settings/AppPreferences.kt"
    }
}
