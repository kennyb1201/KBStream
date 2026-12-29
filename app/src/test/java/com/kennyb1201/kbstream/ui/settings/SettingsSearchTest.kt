package com.kennyb1201.kbstream.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The settings search index and its matching rule.
 *
 * Both halves are pure - the filter is a list function and the index is a
 * declared catalogue - so the rule a viewer depends on ("I typed the word, the
 * row came up") is pinned here rather than on a TV. The screen itself only
 * renders whatever this returns.
 */
class SettingsSearchTest {

    private fun entry(label: String, keywords: String = "") = SettingSearchEntry(
        key = "test.${label.lowercase().replace(' ', '-')}",
        pane = SettingsPane.PLAYBACK,
        label = label,
        keywords = keywords
    )

    @Test
    fun `a blank query finds nothing rather than everything`() {
        val all = listOf(entry("Profiles"), entry("Add-ons"))
        assertTrue(filterSettingsSearch(all, "").isEmpty())
        assertTrue(SettingsSearchIndex.search("").isEmpty())
    }

    @Test
    fun `a whitespace-only query is blank too`() {
        val all = listOf(entry("Profiles"))
        assertTrue(filterSettingsSearch(all, "   ").isEmpty())
        assertTrue(filterSettingsSearch(all, "\t\n").isEmpty())
        // Trimming is not just for the blank check: " backup " has to match.
        assertEquals(1, filterSettingsSearch(listOf(entry("Export Backup")), " backup ").size)
    }

    @Test
    fun `matching is a case-insensitive substring of the label`() {
        val all = listOf(entry("Poster Titles"), entry("Export Backup"))
        assertEquals(listOf("Poster Titles"), filterSettingsSearch(all, "POSTER").map { it.label })
        assertEquals(listOf("Poster Titles"), filterSettingsSearch(all, "ster tit").map { it.label })
        assertEquals(listOf("Export Backup"), filterSettingsSearch(all, "backup").map { it.label })
    }

    @Test
    fun `keywords are searched too, so judder finds the frame-rate switch`() {
        val entries = listOf(
            entry("Match Content Frame Rate", "frame rate refresh hz judder")
        )
        assertEquals(
            listOf("Match Content Frame Rate"),
            filterSettingsSearch(entries, "judder").map { it.label }
        )
    }

    @Test
    fun `a query nothing carries comes back empty`() {
        assertTrue(SettingsSearchIndex.search("zzzznothinghere").isEmpty())
    }

    @Test
    fun `every term the manual pass types lands somewhere`() {
        // The five terms the revamp's verification walks through. If one of
        // them stops resolving, the search the viewer was promised is broken
        // even though every individual entry still looks fine.
        listOf("subtitle", "sync", "addon", "backup", "frame").forEach { term ->
            assertTrue(
                "searching \"$term\" finds nothing",
                SettingsSearchIndex.search(term).isNotEmpty()
            )
        }
    }

    @Test
    fun `a search matching several rows keeps them all`() {
        val hits = SettingsSearchIndex.search("backup")
        assertTrue(
            "both backup rows should come up, not just the first",
            hits.map { it.label }.containsAll(listOf("Export Backup", "Import Backup"))
        )
    }

    @Test
    fun `no two rows share a label, or one would silently shadow the other`() {
        // The rows look themselves up by label, so a duplicate label means the
        // second row can be seen but never found.
        val labels = SettingsSearchIndex.entries.filterNot { it.isSection }.map { it.label }
        assertEquals(
            "duplicate row labels: " + labels.groupBy { it }.filterValues { it.size > 1 }.keys,
            labels.size,
            labels.toSet().size
        )
        val keys = SettingsSearchIndex.entries.map { it.key }
        assertEquals("duplicate index keys", keys.size, keys.toSet().size)
    }

    @Test
    fun `entryForLabel finds a drawn row and nothing for anything else`() {
        assertNotNull(SettingsSearchIndex.entryForLabel("Match Content Frame Rate"))
        assertEquals(
            SettingsPane.INTERFACE,
            SettingsSearchIndex.entryForLabel("Poster Titles")?.pane
        )
        // Diagnostics, prose and headings are not rows; they must miss rather
        // than fall into some default entry.
        assertNull(SettingsSearchIndex.entryForLabel("FRAME RATE DIAGNOSTICS"))
        assertNull(SettingsSearchIndex.entryForLabel(""))
        assertNull(SettingsSearchIndex.entryForLabel("Poster"))
    }

    @Test
    fun `the Dolby Vision profile-5 rewrite is findable, not merely visible`() {
        // It shipped drawn but unindexed: the viewer could reach it only by
        // opening Playback and scrolling to the Dolby Vision cluster, which is
        // the walk search exists to save. Pin the row, the pane it lives in,
        // and the words a viewer would actually reach for - "P5" is jargon.
        val entry = SettingsSearchIndex.entryForLabel("P5 \u2192 HDR10")
        assertNotNull("P5 \u2192 HDR10 is drawn but missing from the index", entry)
        assertEquals(SettingsPane.PLAYBACK, entry?.pane)
        listOf("P5", "dolby", "profile 5", "icctp", "green").forEach { term ->
            assertTrue(
                "searching \"$term\" does not find the P5 \u2192 HDR10 row",
                SettingsSearchIndex.search(term).any { it.label == "P5 \u2192 HDR10" }
            )
        }
    }

    @Test
    fun `the two rail doors moved to their own pane are findable there`() {
        // HOME / COLLECTIONS and CATALOGS left the Add-ons header for Settings'
        // "Collections & Catalogs" pane. Moving a row is exactly the shape of
        // change that leaves the search index pointing at a row no longer drawn
        // - or at the wrong pane - and both fail silently from a couch.
        listOf("Home / Collections" to "collections", "Catalogs" to "builder")
            .forEach { (label, term) ->
                val entry = SettingsSearchIndex.entryForLabel(label)
                assertNotNull("$label is not indexed", entry)
                assertEquals(SettingsPane.COLLECTIONS, entry?.pane)
                assertTrue(
                    "searching \"$term\" does not find $label",
                    SettingsSearchIndex.search(term).any { it.label == label }
                )
            }
    }

    @Test
    fun `the pane sections resolve by key and keep their old names out`() {
        assertEquals(
            SettingsPane.SYNC,
            SettingsSearchIndex.entryFor(SECTION_KEY_PREFIX + "sync-health")?.pane
        )
        assertEquals(
            SettingsPane.ABOUT,
            SettingsSearchIndex.entryFor(SECTION_KEY_PREFIX + "about-updates")?.pane
        )
        // A half-rename would leave the anchor looking for a key that no longer
        // exists, which fails silently at runtime.
        assertNull(SettingsSearchIndex.entryFor("sync.health"))
        assertNull(SettingsSearchIndex.entryFor("about.updates"))
    }

    @Test
    fun `a kids profile finds no TorBox door in settings search`() {
        assertTrue(
            "adult search still finds the TorBox rows",
            SettingsSearchIndex.search("torbox").isNotEmpty()
        )
        assertTrue(
            "kids search returns no TorBox door",
            SettingsSearchIndex.search("torbox", kidsTorboxHidden = true).isEmpty()
        )
    }

    @Test
    fun `only the sections are flagged as sections`() {
        val sections = SettingsSearchIndex.entries.filter { it.isSection }
        assertEquals(
            setOf(SettingsPane.SYNC, SettingsPane.ABOUT),
            sections.map { it.pane }.toSet()
        )
        sections.forEach { assertTrue(it.key.startsWith(SECTION_KEY_PREFIX)) }
        assertTrue(
            SettingsSearchIndex.entries
                .filterNot { it.isSection }
                .none { it.key.startsWith(SECTION_KEY_PREFIX) }
        )
    }

    @Test
    fun `each entry carries its own anchor so a jump flashes exactly one row`() {
        val anchors = SettingsSearchIndex.entries.map { it.anchor }
        assertEquals(
            "two entries sharing an anchor would highlight two rows at once",
            anchors.size,
            anchors.distinct().size
        )
    }

    @Test
    fun `the indexed panes are a deliberate set, not whatever drifted in`() {
        // Rows are bound by label, so a typo'd label does not fail loudly - it
        // just stops being searchable. Pinning the pane set means dropping a
        // whole pane's rows is a decision someone has to make on purpose. The
        // unindexed panes are the ones whose "rows" are chip groups or a single
        // live-status block; an unregistered row simply never appears.
        assertEquals(
            setOf(
                SettingsPane.INTEGRATIONS,
                SettingsPane.COLLECTIONS,
                SettingsPane.PLAYBACK,
                // VIDEO and LANGUAGE joined with the four-minor spec (2026-11-11):
                // every audio-tuning, buffering, picture and language row was
                // drawn but unfindable, which left the pane a viewer opens to fix
                // sound with nothing in the index at all.
                SettingsPane.VIDEO,
                SettingsPane.LANGUAGE,
                SettingsPane.SUBTITLES,
                SettingsPane.INTERFACE,
                SettingsPane.DATA,
                SettingsPane.SYNC,
                SettingsPane.ABOUT
            ),
            // SUBTITLES joined when the language and auto-fetch rows moved in
            // (settings reorg §14.4): a pane that gained the rows a viewer goes
            // looking for stops being "the one with only chip groups".
            SettingsSearchIndex.entries.map { it.pane }.toSet()
        )
    }

    @Test
    fun `each surface hides the rows it does not draw`() {
        // One entry per row, excluded by surface rather than duplicated or
        // renamed (settings reorg §15.2.6/§15.2.7): a result that names a row
        // the current screen does not draw could only switch the pane and jump
        // nowhere.
        // The query is the entry's own label: the filter searches labels and
        // keywords, not keys - the surface rule is what is under test here.
        TV_ONLY_SEARCH_KEYS.forEach { key ->
            val label = SettingsSearchIndex.entryFor(key)?.label
            assertNotNull("$key is not in the index at all", label)
            assertTrue(
                "$key is a TV row, so the phone must not offer it",
                SettingsSearchIndex.search(label!!, mobile = true).none { it.key == key }
            )
            assertNotNull(
                "$key is a TV row, so the TV must offer it",
                SettingsSearchIndex.search(label).firstOrNull { it.key == key }
            )
        }
        MOBILE_ONLY_SEARCH_KEYS.forEach { key ->
            val label = SettingsSearchIndex.entryFor(key)?.label
            assertNotNull("$key is not in the index at all", label)
            assertTrue(
                "$key is a phone row, so the TV must not offer it",
                SettingsSearchIndex.search(label!!).none { it.key == key }
            )
            assertNotNull(
                "$key is a phone row, so the phone must offer it",
                SettingsSearchIndex.search(label, mobile = true).firstOrNull { it.key == key }
            )
        }
    }

    @Test
    fun `the result cap and the flash window are usable numbers`() {
        assertTrue(SETTINGS_SEARCH_MAX_RESULTS > 0)
        assertTrue(SETTINGS_SEARCH_FLASH_MS >= 500L)
    }
}
