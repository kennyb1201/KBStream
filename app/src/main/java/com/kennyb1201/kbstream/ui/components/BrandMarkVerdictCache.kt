package com.kennyb1201.kbstream.ui.components

/**
 * LRU cache of brand-mark sampling verdicts (spec 2026-12-16, F11a).
 *
 * A verdict is derived from the decoded bitmap: treatment, ink box, and file
 * dimensions. Re-entering a rail re-mounted every card and re-sampled the same
 * URL on the main-thread callback burst, so the verdict is kept per URL and
 * seeded into `remember(url)` on entry. Only a real bitmap answer is cached:
 * the exception/unavailable fallback (`AS_IS`, null ink, 0x0) is never stored,
 * so a later mount can try again once the image actually decodes.
 */
internal object BrandMarkVerdictCache {

    private const val MAX_ENTRIES = 192

    private val entries =
        object : LinkedHashMap<String, BrandMarkSample>(MAX_ENTRIES, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, BrandMarkSample>?
            ): Boolean = size > MAX_ENTRIES
        }

    /** True only when sampling read a real bitmap, not the failure fallback. */
    internal fun cacheable(sample: BrandMarkSample): Boolean =
        sample.imageWidth > 0 && sample.imageHeight > 0

    @Synchronized
    fun get(url: String): BrandMarkSample? = entries[url]

    @Synchronized
    fun put(url: String, sample: BrandMarkSample) {
        if (!cacheable(sample)) return
        entries[url] = sample
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }
}
