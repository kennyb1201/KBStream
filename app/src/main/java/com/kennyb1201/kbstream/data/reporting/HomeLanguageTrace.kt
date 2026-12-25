package com.kennyb1201.kbstream.data.reporting

/**
 * Per-surface language verdict diagnostics (2026-12-25, Batch C).
 *
 * The English-only filter drops foreign originals on the billboard and addon
 * catalog rails behind the first paint. The next field report must show which
 * surface dropped what without guessing, so each rail leaves one line naming
 * the surface and its `droppedForeign=N` count. Top Today is reported as exempt
 * (`droppedForeign=exempt`) because its ranked feed is never filtered (Kenny,
 * 2026-12-25).
 *
 * One latest line per surface, bounded so a large set of addon catalogs cannot
 * crowd the diagnostics paste. Titles and ids only; no credentials.
 */
internal object HomeLanguageTrace {

    const val MAX_SURFACES = 160

    private val lock = Any()
    private val perSurface = LinkedHashMap<String, String>()

    fun recordBillboard(droppedForeign: Int, pages: Int): String {
        val line = "lang.rail: surface=billboard droppedForeign=$droppedForeign " +
            "pages=$pages"
        put("billboard", line)
        return line
    }

    fun recordAddonCatalog(
        addonName: String,
        catalogId: String,
        railKey: String,
        droppedForeign: Int
    ): String {
        val line = "lang.rail: surface=addonCatalog addon=$addonName " +
            "catalog=$catalogId rail=$railKey droppedForeign=$droppedForeign"
        put("catalog:$railKey", line)
        return line
    }

    fun recordAddonGrid(
        addonName: String,
        catalogId: String,
        droppedForeign: Int
    ): String {
        val line = "lang.rail: surface=addonGrid addon=$addonName " +
            "catalog=$catalogId droppedForeign=$droppedForeign"
        put("grid:$addonName::$catalogId", line)
        return line
    }

    fun recordTopTodayExempt(catalogId: String): String {
        val line = "lang.rail: surface=topToday catalog=$catalogId " +
            "droppedForeign=exempt reason=ranking-exemption"
        put("topToday:$catalogId", line)
        return line
    }

    /** Latest line per surface, in first-seen surface order. */
    fun lines(): List<String> = synchronized(lock) { perSurface.values.toList() }

    internal fun clearForTest() {
        synchronized(lock) { perSurface.clear() }
    }

    private fun put(key: String, line: String) {
        synchronized(lock) {
            perSurface.remove(key)
            perSurface[key] = line
            while (perSurface.size > MAX_SURFACES) {
                val eldest = perSurface.keys.iterator()
                if (!eldest.hasNext()) break
                eldest.next()
                eldest.remove()
            }
        }
    }
}
