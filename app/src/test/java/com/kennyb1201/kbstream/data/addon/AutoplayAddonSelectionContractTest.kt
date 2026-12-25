package com.kennyb1201.kbstream.data.addon

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which add-ons auto-play may ask (spec 2026-12-14, F1/F2).
 *
 * Kenny's ask: a Settings selection of All or individual add-ons, for autoplay
 * only; the manual source list unchanged. The rules are pure
 * ([AutoplayAddonPool]) and tested by behaviour below; the wiring that has to
 * honour them - the collection's pool filter, the diagnostics word, the replay
 * refusal, the two Settings rows and the sync scope - is pinned at the bottom.
 */
class AutoplayAddonSelectionContractTest {

    private data class Row(val manifestUrl: String, val name: String, val customName: String? = null)

    private fun keyOf(row: Row): String = AutoplayAddonPool.keyOf(row.manifestUrl)

    /** Four installs: two AIOStreams configs (same manifest id, different URLs). */
    private val rows = listOf(
        Row("https://aiostreams.example/one/manifest.json", "AIOStreams"),
        Row("https://aiostreams.example/two/manifest.json", "AIOStreams"),
        Row("https://pengu.example/manifest.json", "PenguPlay"),
        Row("https://flix.example/manifest.json", "FlixStreams")
    )

    private val aiostreamsOne = keyOf(rows[0])
    private val aiostreamsTwo = keyOf(rows[1])
    private val pengu = keyOf(rows[2])

    // ── F1: the selection's own rules ──────────────────────────────────────

    @Test
    fun `default All asks every add-on, byte for byte`() {
        val stored = AutoplayAddonPool.read(mode = null, storedKeys = null)
        assertEquals("nothing stored is All", AutoplayAddonPool.MODE_ALL, stored.mode)
        assertFalse(stored.isCustom)
        assertEquals(
            "the pool is the installed list itself - same size, same order",
            rows,
            AutoplayAddonPool.pool(rows, stored, ::keyOf)
        )
        assertEquals("All", AutoplayAddonPool.valueLabel(stored))
        assertEquals("all", AutoplayAddonPool.poolWord(stored, rows.size))
    }

    @Test
    fun `a custom selection asks only the ticked installs`() {
        val selection = AutoplayAddonPool.read(
            mode = AutoplayAddonPool.MODE_CUSTOM,
            keys = listOf(aiostreamsOne, aiostreamsTwo)
        )
        assertEquals(
            "PenguPlay and FlixStreams are not auto-picked",
            listOf(rows[0], rows[1]),
            AutoplayAddonPool.pool(rows, selection, ::keyOf)
        )
        assertEquals("Custom (2)", AutoplayAddonPool.valueLabel(selection))
        assertEquals("custom(2)", AutoplayAddonPool.poolWord(selection, 2))
    }

    @Test
    fun `two installs of one add-on are separate rows`() {
        val selection = AutoplayAddonPool.read(
            mode = AutoplayAddonPool.MODE_CUSTOM,
            keys = listOf(aiostreamsTwo)
        )
        assertEquals(
            "the second AIOStreams config is its own install",
            listOf(rows[1]),
            AutoplayAddonPool.pool(rows, selection, ::keyOf)
        )
    }

    @Test
    fun `a rename never moves a tick`() {
        val selection = AutoplayAddonPool.read(
            mode = AutoplayAddonPool.MODE_CUSTOM,
            keys = listOf(pengu)
        )
        val renamed = rows.map { row ->
            if (keyOf(row) == pengu) row.copy(name = "Pengu", customName = "Pengu (my name)") else row
        }
        assertEquals(
            "the key is the install, so the row is still ticked",
            listOf(renamed[2]),
            AutoplayAddonPool.pool(renamed, selection, ::keyOf)
        )
    }

    @Test
    fun `the master row turns All off into every row ticked, and back`() {
        val custom = AutoplayAddonPool.withMaster(rows.map(::keyOf), on = false)
        assertEquals(AutoplayAddonPool.MODE_CUSTOM, custom.mode)
        assertEquals(
            "off is Custom with everything ticked, so the viewer unticks what they do not want",
            rows.map(::keyOf).toSet(),
            custom.keys
        )
        assertTrue(custom.isCustom)
        assertFalse(
            "and turning it back on is All again, not 'all ticked'",
            AutoplayAddonPool.withMaster(rows.map(::keyOf), on = true).isCustom
        )
    }

    @Test
    fun `unticking while All means Custom without that row`() {
        val after = AutoplayAddonPool.withRow(
            selection = AutoplayAddonPool.ALL,
            rowKeys = rows.map(::keyOf),
            key = pengu,
            ticked = false
        )
        assertTrue(after.isCustom)
        assertFalse("the row that was unticked is out", pengu in after.keys)
        assertTrue("and every other row is still in", aiostreamsOne in after.keys)
    }

    @Test
    fun `the last untick returns to All, and the copy says so`() {
        var selection = AutoplayAddonPool.ALL
        rows.forEach { row ->
            selection = AutoplayAddonPool.withRow(
                selection = selection,
                rowKeys = rows.map(::keyOf),
                key = keyOf(row),
                ticked = false
            )
        }
        assertFalse("never an empty custom pool", selection.isCustom)
        assertEquals("All", AutoplayAddonPool.valueLabel(selection))
        assertEquals(
            "autoplay always has a pool to ask",
            rows,
            AutoplayAddonPool.pool(rows, selection, ::keyOf)
        )

        val dialog = source(DIALOG)
        assertTrue(
            "and the panel says which way it goes",
            dialog.contains("R.string.autoplay_addons_footer")
        )
    }

    @Test
    fun `a new install joins All and waits unticked under Custom`() {
        val newRow = Row("https://new.example/manifest.json", "NewAddon")
        val installed = rows + newRow
        val all = AutoplayAddonPool.read(null, null)
        assertEquals(
            "under All a new add-on is included with no press",
            installed,
            AutoplayAddonPool.pool(installed, all, ::keyOf)
        )
        val custom = AutoplayAddonPool.read(
            mode = AutoplayAddonPool.MODE_CUSTOM,
            keys = listOf(aiostreamsOne)
        )
        assertEquals(
            "under Custom it is unticked until the viewer ticks it",
            listOf(rows[0]),
            AutoplayAddonPool.pool(installed, custom, ::keyOf)
        )
    }

    @Test
    fun `a stale key names nothing, and a reinstall follows the install identity`() {
        val selection = AutoplayAddonPool.read(
            mode = AutoplayAddonPool.MODE_CUSTOM,
            keys = listOf(pengu, "https://gone.example/manifest.json")
        )
        assertEquals(
            "the uninstalled key is ignored, not fatal - the selection still asks PenguPlay",
            listOf(rows[2]),
            AutoplayAddonPool.pool(rows, selection, ::keyOf)
        )
        val reinstalled = rows + Row(rows[2].manifestUrl, "PenguPlay")
        assertEquals(
            "the same manifest URL IS the same install, so its tick survives",
            listOf(rows[2], reinstalled[4]),
            AutoplayAddonPool.pool(reinstalled, selection, ::keyOf)
        )
        val reinstalledElsewhere = rows + Row("https://pengu.example/v2/manifest.json", "PenguPlay")
        assertEquals(
            "a new URL is a new install, and comes up unticked",
            listOf(rows[2]),
            AutoplayAddonPool.pool(reinstalledElsewhere, selection, ::keyOf)
        )
    }

    @Test
    fun `the stored form round-trips and is stable`() {
        val selection = AutoplayAddonPool.read(
            mode = AutoplayAddonPool.MODE_CUSTOM,
            keys = listOf(aiostreamsTwo, aiostreamsOne)
        )
        val stored = AutoplayAddonPool.encode(selection)
        assertEquals(
            "sorted, one per line: the blob value does not change with tick order",
            listOf(aiostreamsOne, aiostreamsTwo).sorted().joinToString("\n"),
            stored
        )
        assertEquals(selection, AutoplayAddonPool.read(AutoplayAddonPool.MODE_CUSTOM, stored))
    }

    @Test
    fun `a custom mode with no keys is All`() {
        val selection = AutoplayAddonPool.read(AutoplayAddonPool.MODE_CUSTOM, emptyList())
        assertFalse("a pref that names nothing cannot strand a press", selection.isCustom)
        assertEquals("All", AutoplayAddonPool.valueLabel(selection))
    }

    // ── F2: the replay rule ───────────────────────────────────────────────

    @Test
    fun `a replay from an add-on outside the pool resolves fresh`() {
        val custom = AutoplayAddonPool.read(
            mode = AutoplayAddonPool.MODE_CUSTOM,
            keys = listOf(aiostreamsOne, aiostreamsTwo)
        )
        val selectedNames = listOf("AIOStreams")
        assertTrue(
            "a row from a selected add-on still replays",
            AutoplayAddonPool.replayAllowed("AIOStreams", custom, selectedNames)
        )
        assertFalse(
            "a row remembered from PenguPlay must not start under Custom",
            AutoplayAddonPool.replayAllowed("PenguPlay", custom, selectedNames)
        )
        assertFalse(
            "an unknown label cannot be proven to belong to the pool",
            AutoplayAddonPool.replayAllowed(null, custom, selectedNames)
        )
        assertFalse(
            "nor a blank one",
            AutoplayAddonPool.replayAllowed("  ", custom, selectedNames)
        )
        assertTrue(
            "under All nothing changes at all",
            AutoplayAddonPool.replayAllowed("PenguPlay", AutoplayAddonPool.ALL, emptyList())
        )
        assertTrue(
            "and a custom name on the selected install is its own name too",
            AutoplayAddonPool.replayAllowed("Pengu's AIO", custom, listOf("AIOStreams", "Pengu's AIO"))
        )
    }

    // ── F2: the wiring the rules above are worth nothing without ───────────

    @Test
    fun `autoplay's pool is filtered, and the picker's is not`() {
        val viewModel = source(STREAMS_VIEW_MODEL)
        val start = viewModel.indexOf("val everyStreamAddon =")
        val pool = viewModel.indexOf("AutoplayAddonPool.pool(", start)
        val empty = viewModel.indexOf("if (everyStreamAddon.isEmpty())", start)
        assertTrue("the filter exists", start > 0 && pool > start)
        assertTrue(
            "it is decided at collection start, before the debrid set and the walk",
            pool in start until empty
        )
        assertTrue(
            "and only the autoplay route is narrowed",
            viewModel.substring(start, pool).contains("if (firstResultGraceMs != null)")
        )
        assertTrue(
            "the picker (and Play Manually) keeps every enabled stream add-on",
            viewModel.substring(pool, empty).contains("} else {\n                everyStreamAddon\n            }")
        )
    }

    @Test
    fun `the press names its pool, counts only`() {
        val viewModel = source(STREAMS_VIEW_MODEL)
        assertTrue(
            "the collection line carries the pool word",
            viewModel.contains("pool = AutoplayAddonPool.poolWord(")
        )
        val quality = source(AUTO_PLAY_QUALITY)
        assertTrue(
            "and the line prints it",
            quality.contains("torboxKey=\$torboxKey \" +\n        \"pool=\$pool probe=\$probe family=\$family demoted=\$demoted\"")
        )
        assertFalse(
            "no add-on name or URL may reach it",
            quality.substringAfter("pool: String = \"all\"")
                .substringBefore("/**")
                .contains("manifestUrl")
        )
    }

    @Test
    fun `a replayed link answers to the same selection`() {
        val main = source(MAIN)
        assertTrue(
            "the replay is refused when its add-on is outside the pool",
            main.contains("AutoplayAddonPool.replayAllowed(")
        )
        assertTrue(
            "and the refusal is a resolve, in the same takeUnless as the debrid rule",
            main.contains("PlayedLinkDebridRules.shouldResolveFresh(") &&
                main.contains(") || !AutoplayAddonPool.replayAllowed(")
        )
        assertTrue(
            "a paste can say which refusal fired",
            main.contains("came from an add-on outside the autoplay ") &&
                main.contains("selection; resolving")
        )
    }

    @Test
    fun `both Settings pages carry the row, and the index can find it`() {
        val tv = source(SETTINGS_TV)
        val phone = source(SETTINGS_PHONE)
        assertTrue(
            "the TV row sits directly under Auto-select",
            tv.indexOf("Autoplay Add-ons") > tv.indexOf("Auto-select Stream") ||
                tv.indexOf("R.string.settings_autoplay_add_ons") > tv.indexOf(
                    "R.string.settings_auto_select_stream"
                )
        )
        assertTrue("and opens the shared checklist", tv.contains("AutoplayAddonsDialog("))
        assertTrue(
            "the phone row names its value, and what that value does",
            // The copy became one phone-sized sentence on 0.9.920: the value
            // leads, then what it means. The pin follows the wording it now
            // carries; the rule is unchanged - the row must say its setting.
            (phone.contains("label = \"Autoplay add-ons\"") ||
                phone.contains("R.string.autoplay_addons_title")) &&
                (phone.contains("\$autoplayAddonsValue - autoplay asks only these; the source ") ||
                    phone.contains("R.string.settings_autoplay_addons_summary"))
        )
        assertTrue("and opens the same one", phone.contains("AutoplayAddonsDialog("))
        assertTrue(
            "settings search finds it by the words a viewer would try",
            source(SETTINGS_SEARCH).contains("autoplay auto play addons add-ons addon sources")
        )
    }

    @Test
    fun `the selection is per profile and synced`() {
        val prefs = source(APP_PREFERENCES)
        assertTrue(
            "two keys: All and Custom-with-everything-ticked are different answers",
            prefs.contains("KEY_AUTOPLAY_ADDON_MODE = \"autoplay_addon_mode\"") &&
                prefs.contains("KEY_AUTOPLAY_ADDON_KEYS = \"autoplay_addon_keys\"")
        )
        assertTrue(
            "stored through the profile-scoped store and published on a change",
            prefs.contains("fun setAutoplayAddonSelection(") &&
                prefs.substringAfter("fun setAutoplayAddonSelection(")
                    .substringBefore("// ── Stream ranker").contains("syncDisplayPrefsBlob(context)")
        )
        val sync = source(SYNC_PAYLOAD)
        assertTrue(
            "and the sync blob carries both",
            sync.contains("\"autoplay_addon_mode\",") && sync.contains("\"autoplay_addon_keys\",")
        )
    }

    // ── helpers ────────────────────────────────────────────────────────────

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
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

    private val sourceRoot: File by lazy { findSourceRoot() }

    private companion object {
        const val STREAMS_VIEW_MODEL = "com/kennyb1201/kbstream/ui/streams/StreamsViewModel.kt"
        const val AUTO_PLAY_QUALITY = "com/kennyb1201/kbstream/domain/streamengine/AutoPlayQuality.kt"
        const val MAIN = "com/kennyb1201/kbstream/MainActivity.kt"
        const val DIALOG = "com/kennyb1201/kbstream/ui/settings/AutoplayAddonsDialog.kt"
        const val SETTINGS_TV = "com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt"
        const val SETTINGS_PHONE = "com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt"
        const val SETTINGS_SEARCH = "com/kennyb1201/kbstream/ui/settings/SettingsSearch.kt"
        const val APP_PREFERENCES = "com/kennyb1201/kbstream/data/settings/AppPreferences.kt"
        const val SYNC_PAYLOAD = "com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt"
    }
}
