package com.kennyb1201.kbstream.data.kb

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What an unnamed addon rail is called (spec 2026-11-30, F2.2).
 *
 * The reported symptom: an addon-sourced folder's page carried "aiometadata" as
 * its only title. Two things combined - FOLLOW_LAYOUT drew no folder title at
 * all, and this fallback ended at the addon's name because a folder built from
 * `catalogSources` carries no name/title on its sources. The folder's own title
 * now sits between the catalog name and the addon name.
 */
class KBAddonRailTitleTest {

    private fun title(
        catalog: String? = null,
        folder: String? = null,
        addon: String? = null,
        fallback: String = "Add-on"
    ) = kbAddonRailTitle(
        catalogName = catalog,
        folderTitle = folder,
        addonName = addon,
        fallback = fallback
    )

    @Test
    fun `a catalog name wins, combined with the addon's when they differ`() {
        assertEquals(
            "the rail still says which catalog it is - that label is useful and the " +
                "page header now carries the collection's name, so they do not compete",
            "AIOMetadata · Toy Story Collection",
            title(catalog = "Toy Story Collection", folder = "Toy Story", addon = "AIOMetadata")
        )
    }

    @Test
    fun `a catalog equal to the addon name is not doubled`() {
        assertEquals(
            "AIOMetadata",
            title(catalog = "AIOMetadata", folder = "Toy Story", addon = "AIOMetadata")
        )
    }

    @Test
    fun `with no catalog name the folder's title wins over the addon name`() {
        assertEquals("Toy Story", title(catalog = null, folder = "Toy Story", addon = "AIOMetadata"))
        assertEquals(
            "and a blank catalog name counts as no name",
            "Toy Story",
            title(catalog = "   ", folder = "Toy Story", addon = "AIOMetadata")
        )
    }

    @Test
    fun `the addon name is the last resort, and only with no folder title`() {
        assertEquals("AIOMetadata", title(catalog = null, folder = "", addon = "AIOMetadata"))
        assertEquals("AIOMetadata", title(catalog = null, folder = null, addon = "AIOMetadata"))
    }

    @Test
    fun `a folder with no title and a missing addon falls back to the provider label`() {
        assertEquals(
            "no name anywhere: the generic label, never an empty heading",
            "Add-on",
            title(catalog = null, folder = "  ", addon = null)
        )
    }
}
