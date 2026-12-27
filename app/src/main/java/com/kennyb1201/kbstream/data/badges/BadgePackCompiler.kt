package com.kennyb1201.kbstream.data.badges

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

/**
 * The pack caps (spec F4), applied at import and again at load.
 *
 * The thresholds are deliberately generous: they sit far above legitimate
 * KB-compatible packs, so a normal pack is never cut, and only a pack that
 * cannot be matched within a bounded time is refused. When a pack is over a
 * cap the import FAILS with a message; a pack already stored is not partially
 * applied - badge work is skipped and the fact is reported in diagnostics.
 */
internal object BadgePackLimits {
    const val MAX_PACK_BYTES = 512 * 1024
    const val MAX_PACK_FILTERS = 500
    const val MAX_ENABLED_FILTERS = 300
    const val MAX_PATTERN_CHARS = 500
}

/**
 * Pack parsing, normalization and compile, without Android.
 *
 * Split out of [StreamBadgeEngine] so the caps and the compiled-filter cache
 * key have JVM coverage: the engine adds prefs and threading, and the facts
 * worth pinning are "what counts as oversized" and "what a fingerprint
 * identifies".
 */
internal object BadgePackCompiler {

    /** What a stored pack compiles to. `oversized` = skipped for a cap, not a parse error. */
    class Compiled(
        val filters: List<BadgeFilter>,
        val oversized: Boolean
    )

    private val moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val packAdapter = moshi.adapter(StreamBadgePack::class.java)

    /**
     * Why an import must be refused, or null when the pack is inside the caps
     * (or is not valid JSON at all - that is [normalize]'s answer, not a cap).
     */
    fun rejection(json: String): String? {
        if (json.toByteArray(Charsets.UTF_8).size > BadgePackLimits.MAX_PACK_BYTES) {
            return "Badge pack is too large (max 512 KB)"
        }
        val pack = runCatching { packAdapter.fromJson(json) }.getOrNull() ?: return null
        if (pack.filters.size > BadgePackLimits.MAX_PACK_FILTERS) {
            return "Badge pack has too many filters (max 500)"
        }
        val enabled = pack.filters.filter { it.isEnabled != false }
        if (enabled.size > BadgePackLimits.MAX_ENABLED_FILTERS) {
            return "Badge pack enables too many filters (max 300)"
        }
        if (enabled.any { pattern(it).length > BadgePackLimits.MAX_PATTERN_CHARS }) {
            return "Badge pack has a pattern longer than 500 characters"
        }
        return null
    }

    /** Parse + normalize a pack JSON: drops filters without name/pattern/valid regex. */
    fun normalize(json: String): String? {
        if (rejection(json) != null) return null
        val pack = runCatching { packAdapter.fromJson(json) }.getOrNull() ?: return null
        val usable = pack.filters.filter { filter ->
            val name = filter.name?.trim().orEmpty()
            val pattern = pattern(filter)
            name.isNotBlank() && pattern.isNotBlank() &&
                runCatching { Regex(pattern) }.isSuccess
        }
        if (usable.isEmpty()) return null
        return runCatching { packAdapter.toJson(pack.copy(filters = usable)) }.getOrNull()
    }

    /**
     * Compile the stored JSON into matchable filters.
     *
     * A pack over a cap, an invalid payload and an empty store all compile to
     * no filters: the sources still load and play, the badges are simply
     * absent. Only a cap violation sets `oversized`, so diagnostics can tell
     * "this pack was refused" from "there is no pack".
     */
    fun compile(json: String?): Compiled {
        if (json.isNullOrBlank()) return Compiled(emptyList(), oversized = false)
        if (rejection(json) != null) return Compiled(emptyList(), oversized = true)
        val pack = runCatching { packAdapter.fromJson(json) }.getOrNull()
            ?: return Compiled(emptyList(), oversized = false)
        val filters = pack.filters.mapNotNull { filter ->
            if (filter.isEnabled == false) return@mapNotNull null
            // SourcePicker Batch D2: a pack regex never mints a Cached chip.
            // The proven TorBox chip is the only Cached claim paint accepts.
            val badgeName = filter.name?.trim().orEmpty()
            if (badgeName.equals("Cached", ignoreCase = true)) return@mapNotNull null
            val pattern = pattern(filter)
            val regex = runCatching {
                Regex(pattern, RegexOption.IGNORE_CASE)
            }.getOrNull() ?: return@mapNotNull null
            BadgeFilter(
                regex = regex,
                // Proven once per compile (spec 2026-12-11, F3), never per row.
                required = BadgePrefilter.requiredLiteral(pattern),
                badge = StreamBadge(
                    name = filter.name?.trim().orEmpty(),
                    imageURL = filter.imageURL.orEmpty(),
                    tagColor = filter.tagColor.orEmpty(),
                    tagStyle = filter.tagStyle.orEmpty(),
                    textColor = filter.textColor.orEmpty(),
                    borderColor = filter.borderColor.orEmpty()
                )
            )
        }
        return Compiled(filters, oversized = false)
    }

    private fun pattern(filter: StreamBadgeFilter): String =
        filter.pattern?.trim().orEmpty()
}
