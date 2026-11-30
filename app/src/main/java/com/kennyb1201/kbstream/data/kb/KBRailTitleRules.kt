package com.kennyb1201.kbstream.data.kb

/**
 * What an ADDON rail is called when the export does not name it (spec
 * 2026-11-30, F2.2).
 *
 * `railTitleFor` used to fall back `source.name` → `source.title` → the addon
 * manifest's catalog `displayName` → **the addon's name**, and a folder built
 * only from `catalogSources` always takes that last step, because
 * `KBCatalogSource.toSource()` carries no name or title. With FOLLOW_LAYOUT
 * (the default) rendering no folder title of its own, the addon name was the
 * only title on the page - "aiometadata" where the collection's name belonged.
 *
 * The folder's own title now sits between the catalog name and the addon name:
 * the rail says which catalog it is, and only a folder with no title of its own
 * ever shows the addon's name alone. The `"Addon · Catalog"` form still wins
 * when a catalog name differs from the addon's - it is informative as a RAIL
 * label, and the page header now carries the collection name, so the two no
 * longer compete.
 *
 * Pure, so the order is testable without an add-on manager.
 */
internal fun kbAddonRailTitle(
    catalogName: String?,
    folderTitle: String?,
    addonName: String?,
    fallback: String
): String {
    val catalog = catalogName?.takeIf { it.isNotBlank() }
    val folder = folderTitle?.takeIf { it.isNotBlank() }
    val addon = addonName?.takeIf { it.isNotBlank() }

    if (catalog != null && addon != null && !addon.equals(catalog, ignoreCase = true)) {
        return "$addon · $catalog"
    }
    // The catalog's own name, then the collection's, then the addon's.
    return catalog ?: folder ?: addon ?: fallback
}
