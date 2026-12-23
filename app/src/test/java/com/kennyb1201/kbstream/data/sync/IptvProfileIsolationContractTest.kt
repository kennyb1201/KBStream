package com.kennyb1201.kbstream.data.sync

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** H4: H1 reminders and H2 selection merges stay inside the profile stores. */
class IptvProfileIsolationContractTest {

    private val payload: String by lazy {
        val relative = "com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt"
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        var found: File? = null
        while (dir != null && found == null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/$relative")
                if (candidate.isFile) found = candidate
            }
            dir = dir.parentFile
        }
        requireNotNull(found) { "source missing: $relative" }.readText()
    }

    @Test
    fun `build reads the active profile scoped stores`() {
        val build = payload.substringAfter("fun buildIptv(context: Context): JsonObject")
            .substringBefore("fun iptvEditedAt")
        assertTrue(
            "guide preferences must come from the active profile's scoped store",
            build.contains("scopedPrefs(context, \"iptv_guide_preferences\")")
        )
        assertTrue(
            "H2 selection timestamps are written beside the profile's own sets",
            build.contains("IptvSelectionSync.SET_KEYS.forEach")
        )
    }

    @Test
    fun `apply writes only the payload profile's stores`() {
        val apply = payload.substringAfter("private fun applyIptv(")
            .substringBefore("private fun applyWatchedOverrides(")
        assertTrue(
            "config applies to the payload profile's iptv_prefs",
            apply.contains("profilePrefs(context, \"iptv_prefs\", profileId)")
        )
        assertTrue(
            "guide sets and reminders apply to the payload profile's guide prefs",
            apply.contains("profilePrefs(context, \"iptv_guide_preferences\", profileId)")
        )
        assertTrue(
            "H2 merged selections go through the profile stores only",
            apply.contains("val store = if (key == \"hidden_channel_ids\") prefs else guidePrefs")
        )
    }
}
