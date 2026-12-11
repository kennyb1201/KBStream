package com.kennyb1201.kbstream.data.badges

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The badge pack caps and compile (spec F4).
 *
 * The import must refuse an oversized pack with a reason, and a stored pack
 * that bypassed a newer import check must compile to NO filters - sources
 * still load - rather than a partial set nobody was told about. These are
 * pure: no Context and no prefs, so the caps are pinned on the JVM.
 */
class BadgePackCompilerTest {

    private fun pack(vararg filters: String): String =
        """{"filters":[${filters.joinToString(",")}]}"""

    private fun filter(
        name: String = "4K",
        pattern: String = "4k",
        enabled: Boolean? = null
    ): String {
        val enabledField = enabled?.let { ""","isEnabled":$it""" } ?: ""
        return """{"name":"$name","pattern":"$pattern","imageURL":"https://packs/4k.png"$enabledField}"""
    }

    @Test
    fun `a normal pack compiles its enabled filters case-insensitively`() {
        val compiled = BadgePackCompiler.compile(pack(filter(name = "4K", pattern = "4k")))

        assertFalse(compiled.oversized)
        assertEquals(1, compiled.filters.size)
        assertTrue(compiled.filters.single().regex.containsMatchIn("a 4K release"))
    }

    @Test
    fun `a disabled filter is not compiled`() {
        val compiled = BadgePackCompiler.compile(
            pack(
                filter(name = "on", pattern = "on"),
                filter(name = "off", pattern = "off", enabled = false)
            )
        )
        assertEquals(1, compiled.filters.size)
        assertEquals("on", compiled.filters.single().badge.name)
    }

    @Test
    fun `an invalid regex is dropped and the rest still compile`() {
        val compiled = BadgePackCompiler.compile(
            pack(filter(name = "bad", pattern = "("), filter(name = "good", pattern = "good"))
        )
        assertFalse(compiled.oversized)
        assertEquals(listOf("good"), compiled.filters.map { it.badge.name })
    }

    @Test
    fun `an invalid payload compiles to no filters without claiming a cap`() {
        val compiled = BadgePackCompiler.compile("{not json")
        assertEquals(0, compiled.filters.size)
        assertFalse("a parse failure is not an oversized pack", compiled.oversized)
    }

    @Test
    fun `too many filters is refused at import and skipped at load`() {
        val json = pack(*(1..501).map { filter(name = "f$it", pattern = "p$it") }.toTypedArray())

        assertEquals(
            "Badge pack has too many filters (max 500)",
            BadgePackCompiler.rejection(json)
        )
        assertNull(BadgePackCompiler.normalize(json))
        assertTrue(BadgePackCompiler.compile(json).oversized)
        assertEquals(0, BadgePackCompiler.compile(json).filters.size)
    }

    @Test
    fun `too many enabled filters is refused`() {
        val json = pack(
            *(1..301).map { filter(name = "f$it", pattern = "p$it", enabled = true) }
                .toTypedArray()
        )

        assertEquals(
            "Badge pack enables too many filters (max 300)",
            BadgePackCompiler.rejection(json)
        )
    }

    @Test
    fun `an over-long pattern is refused rather than truncated`() {
        val json = pack(filter(pattern = "a".repeat(BadgePackLimits.MAX_PATTERN_CHARS + 1)))

        assertEquals(
            "Badge pack has a pattern longer than 500 characters",
            BadgePackCompiler.rejection(json)
        )
        assertNull("a refused pack must not be saved in a different shape", BadgePackCompiler.normalize(json))
    }

    @Test
    fun `an over-large payload is refused`() {
        val filler = "x".repeat(BadgePackLimits.MAX_PACK_BYTES)
        val json = pack(filter(name = filler, pattern = "4k"))

        assertEquals(
            "Badge pack is too large (max 512 KB)",
            BadgePackCompiler.rejection(json)
        )
        assertTrue(BadgePackCompiler.compile(json).oversized)
    }

    @Test
    fun `an empty store and a blank pack are not oversized`() {
        assertFalse(BadgePackCompiler.compile(null).oversized)
        assertFalse(BadgePackCompiler.compile("   ").oversized)
        assertEquals(0, BadgePackCompiler.compile(null).filters.size)
    }

    @Test
    fun `normalize keeps usable filters and drops the rest`() {
        val normalized = BadgePackCompiler.normalize(
            pack(filter(name = "ok", pattern = "ok"), filter(name = "", pattern = "nope"))
        )
        assertNotNull(normalized)
        assertTrue(normalized!!.contains("\"ok\""))
        assertFalse(normalized.contains("\"nope\""))
    }
}
