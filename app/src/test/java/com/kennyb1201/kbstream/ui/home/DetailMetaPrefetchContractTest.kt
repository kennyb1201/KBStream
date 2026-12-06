package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Home warms Detail's meta for the card the walk rests on (2026-12-06).
 *
 * Nuvio 1.2.0-beta.5 ships the same idea as "prefetch detail meta without
 * delaying the hero". A focus handler fires on every D-pad step, so the value is
 * in what it refuses to do: no request until the walk has settled, only for the
 * title still under focus, once per title per window, and only the one Meta
 * add-on Detail would probe first.
 *
 * It must also stay a *warm* rather than a second source of truth: the page's
 * own probe is untouched, so a slow or wrong prefetch can only cost a request,
 * never change what Detail shows.
 */
class DetailMetaPrefetchContractTest {

    private fun main(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private val home by lazy {
        File(main(), "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt").readText()
    }
    private val detail by lazy {
        File(main(), "com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt").readText()
    }

    private val prefetch by lazy {
        home.substringAfter("private fun prefetchDetailMeta(")
            .substringBefore("private var lastDetailPrefetchKey")
    }

    @Test
    fun `the focus hook asks for it`() {
        val warmHeroFocus = home.substringAfter("fun warmHeroFocus(")
            .substringBefore("private fun prefetchDetailMeta(")
        assertTrue(
            "every hero focus arrival runs it, before the rail-tile early return",
            warmHeroFocus.indexOf("prefetchDetailMeta(item)") in
                1 until warmHeroFocus.indexOf("if (warmEpisodeRowNeighbours(item)) return")
        )
    }

    @Test
    fun `it waits for the walk to settle, then checks the walk is still there`() {
        assertTrue(prefetch.contains("delay(detailPrefetchSettleMs)"))
        assertTrue(
            "a card that lost focus does not prefetch",
            prefetch.contains("lastDetailPrefetchKey = key") &&
                prefetch.contains("if (lastDetailPrefetchKey != key) return@launch")
        )
        assertTrue(
            "and the settle window is a real delay, not a magic inline number",
            home.contains("private val detailPrefetchSettleMs = 350L")
        )
    }

    @Test
    fun `it is bounded per title and per map`() {
        assertTrue(
            "once per title per window",
            prefetch.contains("detailPrefetchStamps[key]?.let { at ->") &&
                prefetch.contains("if (now - at < detailPrefetchTtlMs) return")
        )
        assertTrue(
            "and the stamp map has a ceiling",
            prefetch.contains("if (detailPrefetchStamps.size > detailPrefetchMax)")
        )
    }

    @Test
    fun `it asks the same add-on and the same cache key Detail asks`() {
        assertTrue(
            "the candidate order is Detail's own",
            prefetch.contains("addonManager.orderMetaAddonsForId(addons, id, type)") &&
                detail.contains("addonManager.orderMetaAddonsForId(addons, id, normalizedType)")
        )
        assertTrue(
            "one candidate, the first, not the whole fan-out",
            prefetch.contains(".getOrNull()?.firstOrNull() ?: return@launch")
        )
        assertTrue(
            "and the read is the cached repository call Detail makes",
            prefetch.contains("candidate.manifestUrl.substringBeforeLast(\"/manifest.json\")") &&
                prefetch.contains("repository.getMeta(baseUrl, type, id)")
        )
    }
}
