package com.kennyb1201.kbstream.ui.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Integrations pane's single Public lists section (spec F1).
 *
 * The pane used to answer "where do I browse public lists" three times, in three
 * patterns: Trakt's row ended the Trackers section; MDBList's sat inside API Keys
 * under its key card; BingeCat's was a button buried in its connect page. The fix
 * is one section between Trackers and API Keys, three rows in Library source order
 * (Trakt, MDBList, BingeCat), each opening its existing browser - and nothing else
 * in the pane moved.
 *
 * Pinned by reading the source, like the rest of the settings contracts: this
 * module has no Compose test harness, and every failure here is a silent one (a
 * row in the wrong section, a move that dropped its key gate, a row that opens
 * the wrong browser).
 */
class SettingsPublicListsSectionTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private companion object {
        const val TV = "com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt"
        const val MOBILE = "com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt"
        const val SEARCH = "com/kennyb1201/kbstream/ui/settings/SettingsSearch.kt"
        const val MAIN = "com/kennyb1201/kbstream/MainActivity.kt"
        const val CONNECT =
            "com/kennyb1201/kbstream/ui/bingecat/BingeCatConnectScreen.kt"
    }

    private fun source(relative: String): String {
        val file = File(sourceRoot, relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun String.slice(startMarker: String, endMarker: String): String {
        val start = indexOf(startMarker)
        assertTrue("$startMarker is missing", start >= 0)
        val end = indexOf(endMarker, start)
        assertTrue("$endMarker must follow $startMarker", end > start)
        return substring(start, end)
    }

    private fun String.count(token: String): Int {
        var found = 0
        var from = indexOf(token)
        while (from >= 0) {
            found++
            from = indexOf(token, from + token.length)
        }
        return found
    }

    /** The two files must carry the same section, in the same place. */
    private data class Page(
        val path: String,
        val trackersHeader: String,
        val header: String,
        val apiKeysHeader: String,
        val nextHeader: String
    )

    private val pages = listOf(
        Page(
            TV,
            "SettingsSectionHeader(stringResource(R.string.settings_section_trackers))",
            "SettingsSectionHeader(stringResource(R.string.settings_section_public_lists))",
            "SettingsSectionHeader(stringResource(R.string.settings_section_api_keys))",
            "SettingsSectionHeader(stringResource(R.string.settings_section_torbox_library))"
        ),
        Page(
            MOBILE,
            "SettingsSectionMobile(stringResource(R.string.settings_section_trackers))",
            "SettingsSectionMobile(stringResource(R.string.settings_section_public_lists))",
            "SettingsSectionMobile(stringResource(R.string.settings_section_api_keys))",
            "SettingsSectionMobile(stringResource(R.string.settings_section_torbox_library))"
        )
    )

    @Test
    fun `one Public lists section holds the three rows in Library source order`() {
        pages.forEach { page ->
            val text = source(page.path)
            val section = text.slice(page.header, page.apiKeysHeader)

            listOf("Trakt" to "settings_trakt_public_lists", "MDBList" to "settings_mdblist_public_lists", "BingeCat" to "settings_bingecat_public_lists").forEach { (vendor, key) ->
                val label = "R.string.$key"
                assertEquals(
                    "${page.path}: ${vendor} public lists must be drawn exactly once",
                    1,
                    text.count(label)
                )
                assertTrue(
                    "${page.path}: $label is not inside the Public lists section",
                    section.contains(label)
                )
            }

            val trakt = section.indexOf("\"Trakt public lists\"")
                .takeIf { it >= 0 } ?: section.indexOf("R.string.settings_trakt_public_lists")
            val mdb = section.indexOf("\"MDBList public lists\"")
                .takeIf { it >= 0 } ?: section.indexOf("R.string.settings_mdblist_public_lists")
            val bingecat = section.indexOf("\"BingeCat public lists\"")
                .takeIf { it >= 0 } ?: section.indexOf("R.string.settings_bingecat_public_lists")
            assertTrue(
                "${page.path}: rows must read Trakt, MDBList, BingeCat",
                trakt in 0 until mdb && mdb < bingecat
            )

            // The section sits between the trackers and the keys, not inside
            // either: the old rows must be gone from their old homes.
            val trackers = text.slice(page.trackersHeader, page.header)
            val keys = text.slice(page.apiKeysHeader, page.nextHeader)
            listOf("Trakt", "MDBList", "BingeCat").forEach { vendor ->
                val declaration = "label = \"$vendor public lists\""
                assertFalse(
                    "${page.path}: $declaration is still drawn at the end of Trackers",
                    trackers.contains(declaration)
                )
                assertFalse(
                    "${page.path}: $declaration is still drawn inside API Keys",
                    keys.contains(declaration)
                )
            }
        }
    }

    @Test
    fun `each row opens its own browser`() {
        val tv = source(TV).slice(
            "SettingsSectionHeader(stringResource(R.string.settings_section_public_lists))",
            "SettingsSectionHeader(stringResource(R.string.settings_section_api_keys))"
        )
        assertTrue("Trakt's row must open the trakt vendor", tv.contains("onOpenPublicLists(\"trakt\")"))
        assertTrue("MDBList's row must open the mdblist vendor", tv.contains("onOpenPublicLists(\"mdblist\")"))
        assertTrue(
            "BingeCat's row must open BingeCat's own browser",
            tv.contains("onClick = onOpenBingeCatPublicLists")
        )

        val mobile = source(MOBILE).slice(
            "SettingsSectionMobile(stringResource(R.string.settings_section_public_lists))",
            "SettingsSectionMobile(stringResource(R.string.settings_section_api_keys))"
        )
        assertTrue(mobile.contains("onOpenPublicLists(\"trakt\")"))
        assertTrue(mobile.contains("onOpenPublicLists(\"mdblist\")"))
        assertTrue(mobile.contains("onClick = onOpenBingeCatPublicLists"))
    }

    @Test
    fun `the BingeCat row reuses the connect page's browser, not a new vendor`() {
        val main = source(MAIN)
        val wiring = main.slice("onOpenBingeCatPublicLists = {", "onOpenPublicLists = {")

        assertTrue(
            "the row must enter the browser itself, not the connect page",
            wiring.contains("bingecatPublicListsVm.open()")
        )
        assertTrue(
            "and land on the route that hosts it",
            wiring.contains("screen = Screen.BingeCat(returnTo = Screen.Settings)")
        )
        assertFalse(
            "the Trakt/MDBList browser has two vendors; BingeCat is not a third",
            main.contains("onOpenPublicLists(\"bingecat\")")
        )

        // The connect page keeps its contextual shortcut, and it opens the
        // same activity-scoped browser.
        val connect = source(CONNECT)
        assertTrue(connect.contains("R.string.bingecat_browse_public_lists"))
        assertTrue(connect.contains("{ onBrowsePublicLists() }"))
        assertTrue(
            "the browser the settings row opens is the one the route drives",
            main.contains("onBrowsePublicLists = { publicListsVm.open() }")
        )
    }

    @Test
    fun `the MDBList row keeps its key gate and the key card keeps its home`() {
        val tv = source(TV)
        val section = tv.slice(
            "SettingsSectionHeader(stringResource(R.string.settings_section_public_lists))",
            "SettingsSectionHeader(stringResource(R.string.settings_section_api_keys))"
        )

        assertTrue(
            "the gate is the shared configured check, not a rewrite",
            section.contains("if (MdbListClient.isConfigured(context))")
        )
        assertTrue(
            "with a key: browse Top / Curated / Official",
            section.contains("R.string.settings_browse_mdblists_top_curated_and_official_lists")
        )
        assertTrue(
            "without one: paste a key first",
            section.contains("R.string.settings_paste_an_mdblist_key_first_public_lists")
        )
        assertEquals(
            "the key-gated description must not be duplicated by the move",
            1,
            tv.count("Paste an MDBList key first") + tv.count(
                "R.string.settings_paste_an_mdblist_key_first_public_lists"
            )
        )

        val keys = tv.slice("SettingsSectionHeader(stringResource(R.string.settings_section_api_keys))", "SettingsSectionHeader(stringResource(R.string.settings_section_torbox_library))")
        assertTrue(
            "the MDBList key card stays in API Keys",
            keys.contains("R.string.settings_connects_your_mdblist_com_account_critic_ratings")
        )
        assertTrue("the OMDb key card stays", keys.contains("R.string.settings_omdb_api_key"))
    }

    @Test
    fun `the search index can find all three rows`() {
        val search = source(SEARCH)

        val trakt = search.indexOf("\"integrations.trakt-public-lists\"")
        val mdb = search.indexOf("\"integrations.mdblist-public-lists\"")
        val bingecat = search.indexOf("\"integrations.bingecat-public-lists\"")
        assertTrue("Trakt's row is not searchable", trakt >= 0)
        assertTrue("MDBList's row is not searchable", mdb >= 0)
        assertTrue(
            "BingeCat's new row would be visible but unfindable",
            bingecat >= 0
        )
        assertTrue(
            "index order follows composition order",
            trakt < mdb && mdb < bingecat
        )

        listOf(
            "Trakt" to "trakt",
            "MDBList" to "mdblist",
            "BingeCat" to "bingecat"
        ).forEach { (vendor, keyword) ->
            val entry = search.slice("\"integrations.$keyword-public-lists\"", ")")
            assertTrue(
                "$vendor's entry is not in the Integrations pane",
                entry.contains("SettingsPane.INTEGRATIONS")
            )
            assertTrue(
                "$vendor's entry does not draw the row's own label",
                entry.contains("\"$vendor public lists\"")
            )
            assertTrue(
                "$vendor's entry cannot be found by the words a viewer would type",
                entry.contains("public lists")
            )
        }
    }

    @Test
    fun `Simkl gets no placeholder row`() {
        pages.forEach { page ->
            val section = source(page.path).slice(page.header, page.apiKeysHeader)
            assertFalse(
                "${page.path}: Simkl has no public-list API, so it must not have a row",
                section.contains("Simkl public lists")
            )
        }
        // ...while its tracker row is still there, now naming the connected
        // account (spec 2026-11-14, F1).
        assertTrue(
            source(TV).contains("connectedAsLabel(\"Simkl\", simklAccount)") ||
                source(TV).contains("connectedAsLabel(stringResource(R.string.settings_simkl), simklAccount)")
        )
        assertTrue(
            source(MOBILE).contains("connectedAsLabel(\"Simkl\", simklAccount)") ||
                source(MOBILE).contains("connectedAsLabel(stringResource(R.string.settings_simkl), simklAccount)")
        )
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
}
