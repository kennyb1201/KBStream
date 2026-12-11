package com.kennyb1201.kbstream.data.badges

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The badge prefilter is only allowed to skip a filter that cannot match (spec
 * 2026-12-11, F3).
 *
 * The pack in the field had 171 filters; skipping the ones whose literal is
 * absent is how the 13.1 s match became a few hundred `contains` calls. But a
 * skipped filter is a badge silently missing, so the contract is one-way: when
 * the prefilter claims a literal, EVERY matching row must contain it. The
 * property test below checks exactly that against real regexes.
 */
class BadgePrefilterTest {

    @Test
    fun `an anchored literal is the required literal`() {
        assertEquals("hdhub", BadgePrefilter.requiredLiteral("^hdhub"))
        assertEquals("amzn", BadgePrefilter.requiredLiteral("\\bAMZN\\b"))
        assertEquals("web-dl", BadgePrefilter.requiredLiteral("^Web-DL"))
    }

    @Test
    fun `an optional branch contributes no required literal`() {
        // `(TB)?` can be skipped, so `tb` is not required - but `plus` after it
        // still is, and claiming it is what the prefilter must do.
        assertEquals("plus", BadgePrefilter.requiredLiteral("(TB)?plus"))
        // A group boundary ends a run, so the required text after it is the
        // longer provable one.
        assertEquals("plus", BadgePrefilter.requiredLiteral("(TB)plus"))
        // A pattern whose ONLY literal sits in an optional group has none.
        assertNull(BadgePrefilter.requiredLiteral("(hdhub)?"))
    }

    @Test
    fun `a top-level alternation answers null`() {
        assertNull(BadgePrefilter.requiredLiteral("hdhub|amzn|torrentio"))
        // A group's own alternation is fine when the surrounding literal is
        // required: the literal outside the group is still certain.
        assertEquals("release", BadgePrefilter.requiredLiteral("release (hd|sd)"))
    }

    @Test
    fun `classes, dots and character escapes break the run`() {
        assertNull(BadgePrefilter.requiredLiteral("^.{0,4}$"))
        assertNull(BadgePrefilter.requiredLiteral("[A-Z]{3}"))
        assertEquals("1080p", BadgePrefilter.requiredLiteral("1080p\\s"))
    }

    @Test
    fun `a short literal is not worth a lookup`() {
        assertNull(BadgePrefilter.requiredLiteral("^ab"))
        assertNull(BadgePrefilter.requiredLiteral("x"))
    }

    @Test
    fun `a malformed pattern answers null rather than a guess`() {
        assertNull(BadgePrefilter.requiredLiteral("(unclosed"))
        assertNull(BadgePrefilter.requiredLiteral("[unclosed"))
        assertNull(BadgePrefilter.requiredLiteral("trailing\\"))
    }

    /**
     * The property the pack depends on: for every row a filter MATCHES, the
     * claimed literal is present. A counterexample here is a badge that would
     * have been skipped.
     */
    @Test
    fun `a claimed literal is present in every row the pattern matches`() {
        val patterns = listOf(
            "^hdhub",
            "\\bAMZN\\b",
            "^Web-DL",
            "\\[TB\\+?\\]",
            "release (hd|sd)",
            "1080p",
            "^hdhub.*1080p",
            "(TB)?plus",
            "torrentio",
            "^\\[?4k\\]?",
            "hdr(10)?",
            "dovi|dolby vision",
            "^🚀",
            "cloudnestra",
            "\\bAU\\b"
        )
        val rows = listOf(
            "hdhub 1080p AMZN WEB-DL",
            "[TB+] release hd 4k hdr",
            "torrentio cloudnestra AU",
            "🚀 hdhub 2160p dovi",
            "amzn plus release sd",
            "nothing relevant here",
            "1080P HDR10 DOLBY VISION",
            "[4k] release hd"
        )
        patterns.forEach { pattern ->
            val regex = Regex(pattern, RegexOption.IGNORE_CASE)
            val required = BadgePrefilter.requiredLiteral(pattern)
            if (required == null) return@forEach
            rows.forEach { row ->
                if (regex.containsMatchIn(row)) {
                    assertTrue(
                        "prefilter '$required' would skip a matching row for /$pattern/: $row",
                        row.lowercase().contains(required)
                    )
                }
            }
        }
    }
}
