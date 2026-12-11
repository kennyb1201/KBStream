package com.kennyb1201.kbstream.data.badges

/**
 * The cheap test that runs before a badge regex (spec 2026-12-11, F3).
 *
 * The pack in the field had 171 filters and every one ran a full regex over up to
 * four candidate fields per row: 40 rows cost 13.1 s of matching on a TV. Most of
 * those patterns are anchored on a literal - `AMZN`, `TB+`, `hdhub` - and a row
 * that does not contain that literal cannot match at all. One lowercased
 * `contains` per filter is orders of magnitude cheaper than the regex it
 * replaces.
 *
 * The rule has to be CONSERVATIVE, because a skipped filter is a badge silently
 * missing. [requiredLiteral] answers null whenever it cannot PROVE that one
 * literal substring must appear in every match; null means "run the regex
 * exactly as before". The proof:
 *
 *  - a top-level `|` answers null (each branch could need its own literal);
 *  - a literal character is required only when nothing can skip it: no optional
 *    quantifier (`?`, `*`, `{0,…}`) follows it, and no open group is optional;
 *  - a class, `.`, a `\d`-style escape, a backreference, a lookaround or an
 *    anchor breaks the literal run;
 *  - the longest surviving run must be at least [MIN_LITERAL] characters.
 *
 * Pure and total: a malformed or unusual pattern answers null.
 */
internal object BadgePrefilter {

    /** Shorter runs cost more to look up than they save. */
    const val MIN_LITERAL = 3

    /**
     * A lowercase substring every match of [pattern] must contain, or null when
     * that cannot be proven.
     */
    fun requiredLiteral(pattern: String): String? {
        val text = pattern.trim()
        if (text.isEmpty()) return null
        val optionalGroups = optionalGroups(text) ?: return null
        val openGroups = ArrayDeque<Int>()
        var openOptional = 0
        val runs = ArrayList<String>()
        var run = StringBuilder()
        fun flush() {
            // A run's own edges are not part of what proves the match: a space
            // before a group or a class is required, but a literal without it is
            // the tighter statement.
            val text = run.toString().trim()
            if (text.length >= MIN_LITERAL) runs += text
            run = StringBuilder()
        }
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == '\\' -> {
                    i++
                    if (i >= text.length) return null
                    val next = text[i]
                    if (next.isLetterOrDigit()) {
                        // \d \w \s \b \uXXXX: text the literal cannot name.
                        flush()
                    } else {
                        if (openOptional == 0 && !optionalAfter(text, i + 1)) {
                            run.append(next.lowercaseChar())
                        } else {
                            flush()
                        }
                    }
                    i++
                }
                c == '[' -> {
                    flush()
                    val end = classEnd(text, i) ?: return null
                    i = end + 1
                }
                c == '(' -> {
                    flush()
                    openGroups.addLast(i)
                    if (i in optionalGroups) openOptional++
                    i++
                }
                c == ')' -> {
                    flush()
                    val opened = openGroups.removeLastOrNull() ?: return null
                    if (opened in optionalGroups) openOptional--
                    i++
                }
                c == '|' -> {
                    // A top-level branch may need its own literal; inside a group
                    // the branch text is not required, but the run BEFORE the
                    // group still is.
                    if (openGroups.isEmpty()) return null
                    flush()
                    i++
                }
                c == '.' || c == '^' || c == '$' -> {
                    flush()
                    i++
                }
                c == '*' || c == '+' || c == '?' || c == '{' -> {
                    // The atom before this quantifier was already appended; a
                    // quantifier that may match zero times makes it optional.
                    val after = afterQuantifier(text, i)
                    // Required only for `+` and `{n,}` with n > 0. Anything the
                    // scanner cannot read is treated as skippable, which keeps
                    // the rule conservative: it may run more regexes, never
                    // fewer.
                    if (after.second != Quantifier.REQUIRED && run.isNotEmpty()) {
                        run.deleteCharAt(run.length - 1)
                    }
                    flush()
                    i = after.first
                }
                c.isLetterOrDigit() || c == ' ' || c == '-' || c == '_' || c == ':' || c == '/' -> {
                    if (openOptional == 0 && !optionalAfter(text, i + 1)) {
                        run.append(c.lowercaseChar())
                    } else {
                        flush()
                    }
                    i++
                }
                else -> {
                    flush()
                    i++
                }
            }
        }
        flush()
        return runs.maxByOrNull { it.length }
    }

    /**
     * The indices of `(` whose whole group is skippable, or null when the
     * pattern's parentheses do not balance.
     */
    private fun optionalGroups(text: String): Set<Int>? {
        val stack = ArrayDeque<Int>()
        val closes = HashMap<Int, Int>()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == '\\' -> i++
                c == '[' -> {
                    val end = classEnd(text, i) ?: return null
                    i = end
                }
                c == '(' -> stack.addLast(i)
                c == ')' -> {
                    val open = stack.removeLastOrNull() ?: return null
                    closes[open] = i
                }
            }
            i++
        }
        if (stack.isNotEmpty()) return null
        return closes.filterValues { close -> optionalAfter(text, close + 1) }
            .keys
    }

    /**
     * True when the quantifier starting at [index] is not provably required.
     *
     * An unreadable quantifier counts as not required, so a literal is never
     * trusted on a pattern this scanner does not fully understand.
     */
    private fun optionalAfter(text: String, index: Int): Boolean =
        afterQuantifier(text, index).second != Quantifier.REQUIRED

    /**
     * The quantifier at [index]: where the pattern text resumes after it, and
     * whether it can match zero times.
     */
    private fun afterQuantifier(text: String, index: Int): Pair<Int, Quantifier> {
        if (index >= text.length) return index to Quantifier.REQUIRED
        return when (text[index]) {
            '?', '*' -> index + 1 to Quantifier.OPTIONAL
            '+' -> index + 1 to Quantifier.REQUIRED
            '{' -> {
                val close = text.indexOf('}', index)
                if (close < 0) return text.length to Quantifier.UNKNOWN
                val first = text.substring(index + 1, close)
                    .substringBefore(',').trim().toIntOrNull()
                    ?: return close + 1 to Quantifier.UNKNOWN
                close + 1 to if (first <= 0) Quantifier.OPTIONAL else Quantifier.REQUIRED
            }
            else -> index to Quantifier.REQUIRED
        }
    }

    /** The index of the `]` that closes the class starting at [start], or null. */
    private fun classEnd(text: String, start: Int): Int? {
        var i = start + 1
        // A `]` in the first position is a literal member, not a close.
        if (i < text.length && text[i] == '^') i++
        if (i < text.length && text[i] == ']') i++
        while (i < text.length) {
            if (text[i] == '\\') {
                i += 2
                continue
            }
            if (text[i] == ']') return i
            i++
        }
        return null
    }

    private enum class Quantifier { REQUIRED, OPTIONAL, UNKNOWN }
}
