package com.kennyb1201.kbstream.data.iptv

import java.util.Locale

/**
 * Resolves Xtream-style catch-up (DVR) URL templates against a program's
 * air window. Providers advertise a template on the M3U entry
 * (`catchup="..."` / `catchup-source="..."`) with placeholder tokens that
 * get substituted with the requested broadcast's times.
 *
 * Supported token families (the de-facto provider set):
 *  - ${'$'}{start} ${'$'}{timestamp} {utc} ${'$'}{b}   -> program start, epoch SECONDS
 *  - ${'$'}{end} {utcend} ${'$'}{e}                    -> program end, epoch SECONDS
 *  - ${'$'}{offset:N} / ${'$'}{offset:-N}              -> now +/- N seconds
 *  - (b)N                                              -> now - N seconds
 *  - ${'$'}{yyyy} ${'$'}{mm} ${'$'}{dd} ${'$'}{hh} ${'$'}{MM} ${'$'}{ss} -> date pieces of the START time (UTC)
 *
 * Returns null when the template carries no recognized token — substituting
 * nothing would produce a URL that does not actually point at the requested
 * broadcast, so the caller must treat the channel as non-catchup instead.
 *
 * It also returns null when a placeholder SURVIVES substitution. A template
 * mixing a supported token with one from a family not listed above (Xtream
 * panels also use `{lutc}`, `{duration}`, `{Y}`/`{H}` …) would otherwise
 * produce a plausible-looking URL with the token still embedded, which fails
 * server-side or silently returns the wrong broadcast. Declining the template
 * costs the catch-up entry; serving it costs a dead stream.
 */
object CatchupUrls {

    fun build(
        template: String,
        startUtcMillis: Long,
        endUtcMillis: Long,
        nowUtcMillis: Long = System.currentTimeMillis()
    ): String? {
        if (template.isBlank()) return null

        val dollar = "$"
        val startSec = startUtcMillis / 1000L
        val endSec = endUtcMillis / 1000L
        var out = template

        // Start-time tokens (epoch seconds).
        out = out
            .replace("$dollar{start}", startSec.toString())
            .replace("$dollar{timestamp}", startSec.toString())
            .replace("{utc}", startSec.toString())
            .replace("$dollar{b}", startSec.toString())

        // End-time tokens (epoch seconds).
        out = out
            .replace("$dollar{end}", endSec.toString())
            .replace("{utcend}", endSec.toString())
            .replace("$dollar{e}", endSec.toString())

        // Relative offsets from now, in seconds.
        //
        // Audit B4: the numbers in these tokens come from a PROVIDER-SUPPLIED
        // template, and `toLong()` on a 20+-digit one threw out of build(). The
        // repository's mapNotNull turned that into "this channel has no
        // catch-up", so one malformed template silently emptied every program
        // in the section; and a near-Long.MAX offset wrapped around to a
        // garbage timestamp that produced a plausible-looking dead URL. An
        // offset this code cannot read, or that overflows the epoch, is a
        // template it cannot serve - decline it like any other unreadable
        // token, which is the same answer an unknown placeholder gets below.
        var declined = false

        fun shifted(bySeconds: Long): String? =
            try {
                Math.addExact(nowUtcMillis / 1000L, bySeconds).toString()
            } catch (_: ArithmeticException) {
                null
            }

        out = Regex(Regex.escape("$dollar") + "\\{offset:(-?\\d+)}").replace(out) { match ->
            val at = match.groupValues[1].toLongOrNull()?.let { shifted(it) }
            if (at == null) declined = true
            at ?: match.value
        }
        out = Regex("\\(b\\)(\\d+)").replace(out) { match ->
            val at = match.groupValues[1].toLongOrNull()?.let { shifted(-it) }
            if (at == null) declined = true
            at ?: match.value
        }
        if (declined) return null

        // Formatted date pieces of the program start (UTC — providers that
        // use these tokens index their DVR by UTC broadcast time).
        //
        // Locale.US, NOT the device locale: `String.format` with the default
        // locale renders digits in the locale's own numbering system, so a
        // phone set to Arabic/Hindi/Persian produced a URL with non-ASCII
        // numerals and catch-up failed against a server that indexes by
        // digits. The codebase pins Locale.US for this everywhere else
        // (EpgImportWatchdog does the same for its stamps).
        val start = java.time.Instant.ofEpochMilli(startUtcMillis)
            .atZone(java.time.ZoneOffset.UTC)
        out = out
            .replace("$dollar{yyyy}", String.format(Locale.US, "%04d", start.year))
            .replace("$dollar{mm}", String.format(Locale.US, "%02d", start.monthValue))
            .replace("$dollar{dd}", String.format(Locale.US, "%02d", start.dayOfMonth))
            .replace("$dollar{hh}", String.format(Locale.US, "%02d", start.hour))
            .replace("$dollar{MM}", String.format(Locale.US, "%02d", start.minute))
            .replace("$dollar{ss}", String.format(Locale.US, "%02d", start.second))

        if (out == template) return null
        // Any leftover {placeholder} means a token family we do not speak.
        if (LEFTOVER_PLACEHOLDER.containsMatchIn(out)) return null
        // Batch D1: catch-up URLs share the http/https asset allowlist.
        if (!IptvUrlPolicy.allowsCatchupUrl(out)) return null
        return out
    }

    /**
     * The closing brace is escaped on purpose: ICU (Android's regex engine)
     * rejects a bare `}` as rule syntax, and this pattern is built in an object
     * initializer, so an unescaped one is a fatal crash on the first catch-up
     * URL rather than a template that quietly declines. See
     * [IcuSafeRegexContractTest].
     */
    private val LEFTOVER_PLACEHOLDER = Regex("""\{[^{}]+\}""")

    /** How many days of DVR the channel advertises (0 = unknown/unlimited). */
    fun daysSupported(catchupDays: String?): Int =
        catchupDays?.trim()?.toIntOrNull()?.coerceAtLeast(0) ?: 0

    /** True when the given program's start is within the channel's DVR window. */
    fun withinDvrWindow(
        catchupDays: String?,
        programStartUtcMillis: Long,
        nowUtcMillis: Long = System.currentTimeMillis()
    ): Boolean {
        val days = daysSupported(catchupDays)
        if (days <= 0) return true // no advertised window — let the provider decide
        return nowUtcMillis - programStartUtcMillis <= days * 86_400_000L
    }
}
