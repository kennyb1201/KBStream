package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The HDR chrome dim became a setting, off by default (spec 2026-12-08, F7
 * follow-up).
 *
 * The behaviour itself is [PlayerHdrDimTest]'s: the pure rule takes the switch
 * and OFF means no dim. What cannot be tested there is the wiring around it -
 * a default that is really false on an install that used to dim, a setter that
 * publishes to the profile's display blob, both engines asking the same
 * question, and a row on each settings page that has a search entry. Each of
 * those fails silently, as a setting that does nothing or a switch no query can
 * find, so they are pinned by reading the source here.
 */
class HdrChromeDimSettingContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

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

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    /** The block between two anchors, both of which must exist. */
    private fun between(source: String, start: String, end: String): String {
        val from = source.indexOf(start)
        assertTrue("missing anchor: $start", from >= 0)
        val to = source.indexOf(end, from)
        assertTrue("missing anchor: $end after $start", to > from)
        return source.substring(from, to)
    }

    private fun squash(text: String): String = text.replace(Regex("\\s+"), " ")

    /**
     * From [start] to the next declaration after it.
     *
     * The two engines do not keep the same neighbours around `applyHdrDim`, so
     * an end anchor from one file's layout would not exist in the other's wall
     * of functions.
     */
    private fun bodyAfter(source: String, start: String): String {
        val from = source.indexOf(start)
        assertTrue("missing anchor: $start", from >= 0)
        val bodyStart = from + start.length
        val next = source.indexOf("private fun ", bodyStart)
        val nextPublic = source.indexOf("fun ", bodyStart + 1)
        val end = listOf(next, nextPublic).filter { it > bodyStart }.minOrNull() ?: source.length
        return source.substring(from, end)
    }

    private fun appPrefs(): String = source(PREFS)

    private fun accessors(): String = between(
        appPrefs(),
        "fun getHdrChromeDim(",
        "// ── Default aspect ratio"
    )

    private companion object {
        const val PREFS = "com/kennyb1201/kbstream/data/settings/AppPreferences.kt"
        const val SYNC = "com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt"
        const val EXO = "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt"
        const val MPV = "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt"
        const val TV_SETTINGS = "com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt"
        const val PHONE_SETTINGS = "com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt"
        const val SEARCH = "com/kennyb1201/kbstream/ui/settings/SettingsSearch.kt"
        const val LABEL = "Dim Controls on HDR"
        const val LABEL_KEY = "R.string.settings_dim_controls_on_hdr"
        const val KEY = "hdr_chrome_dim"
    }

    // ── Default off ───────────────────────────────────────────────────────

    @Test
    fun `the setting reads false when nothing has been written`() {
        val accessors = squash(accessors())
        assertTrue(
            "the getter has to default to false, or an install that dimmed " +
                "since F7 would keep dimming after the update",
            accessors.contains(
                "fun getHdrChromeDim(context: Context): Boolean = prefs(context)" +
                    ".getBoolean(KEY_HDR_CHROME_DIM, false)"
            )
        )
        assertTrue(
            "and the key is the pref name the sync blob publishes",
            appPrefs().contains("private const val KEY_HDR_CHROME_DIM = \"$KEY\"")
        )
    }

    @Test
    fun `nothing migrates an existing install onto the dim`() {
        // A migration that set the key true for anyone who has been dimming
        // would contradict the field verdict ("off by default" for everyone).
        // The only two places the key may be named are its declaration and the
        // sync key list; a third is a writer nobody asked for.
        val mentions = File(sourceRoot, "").walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { file ->
                val text = file.readText()
                text.contains("\"$KEY\"") || text.contains("KEY_HDR_CHROME_DIM")
            }
            .map { it.name }
            .toSet()
        assertEquals(
            "the key is written somewhere besides the pref declaration, sync list " +
                "and backup allowlist, which is how a default would stop being off",
            setOf("AppPreferences.kt", "SyncPrefsPayload.kt", "BackupDocument.kt"),
            mentions
        )
        assertFalse(
            "no putBoolean may turn the dim on for an existing install",
            squash(accessors()).contains("putBoolean(KEY_HDR_CHROME_DIM, true)")
        )
    }

    // ── It persists and syncs like the rest of player chrome ──────────────

    @Test
    fun `the setter saves the value and publishes the display blob`() {
        val accessors = squash(accessors())
        assertTrue(
            "the setter must store the value",
            accessors.contains("prefs(context).edit().putBoolean(KEY_HDR_CHROME_DIM, enabled).apply()")
        )
        assertTrue(
            "and push it, the way every other synced display pref does: " +
                "without this the switch is per-device",
            accessors.contains("syncDisplayPrefsBlob(context)")
        )
    }

    @Test
    fun `the sync blob carries the key`() {
        val keys = between(
            source(SYNC),
            "internal val SYNCED_PREF_KEYS = setOf(",
            "internal val TV_SCOPED_SYNC_KEYS"
        )
        assertTrue(
            "SYNCED_PREF_KEYS must carry \"$KEY\", so the row follows the profile " +
                "instead of just this screen",
            keys.contains("\"$KEY\"")
        )
    }

    // ── Both engines ask the setting ──────────────────────────────────────

    @Test
    fun `both engines gate the dim on the setting`() {
        listOf(EXO to "Exo", MPV to "mpv").forEach { (path, engine) ->
            val apply = bodyAfter(source(path), "private fun applyHdrDim(")
            assertTrue(
                "the $engine engine's applyHdrDim must hand PlayerHdrDim the setting - " +
                    "otherwise that engine dims even with it off",
                squash(apply).contains("dimEnabled = AppPreferences.getHdrChromeDim(this)")
            )
            assertTrue(
                "and it still has to be the pure rule that decides",
                squash(apply).contains("PlayerHdrDim.shouldDim(")
            )
        }
    }

    // ── The row exists on both pages and can be found ─────────────────────

    @Test
    fun `both settings pages draw the row`() {
        listOf(TV_SETTINGS, PHONE_SETTINGS).forEach { path ->
            val text = squash(source(path))
            assertTrue(
                "$path has no \"$LABEL\" row, so the setting exists with no way to turn it on",
                text.contains(LABEL_KEY)
            )
            assertTrue(
                "$path's row must write through the setter",
                text.contains("AppPreferences.setHdrChromeDim(context, it)")
            )
        }
    }

    @Test
    fun `the row is in the settings search index`() {
        val search = squash(source(SEARCH))
        assertTrue(
            "no index entry carries \"$LABEL\", so the row is drawn but unfindable",
            search.contains("\"$LABEL\"")
        )
        assertTrue(
            "and it has to be the Playback pane's entry, where the row lives",
            search.contains("SettingSearchEntry( \"playback.dim-hdr-controls\", SettingsPane.PLAYBACK, \"$LABEL\",")
        )
    }
}
