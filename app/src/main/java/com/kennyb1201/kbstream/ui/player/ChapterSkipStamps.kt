package com.kennyb1201.kbstream.ui.player

import java.util.Locale

/**
 * Skip stamps derived from chapter titles (spec 2026-12-08, F4).
 *
 * The skip chain asks four services and sometimes all four miss: an obscure
 * episode, a release nobody has submitted, a movie with no IntroDB row. Its own
 * chapters often say the segment outright - "Intro", "OP 1", "Ending",
 * "Next Episode Preview" - and the container reader now delivers them on both
 * engines, so this is the chain's last source and no new network call.
 *
 * Three rules shape it:
 *
 *  - **A guess, so a button and never a skip.** Matched titles are offered, the
 *    viewer presses them; see [AutoSkipRules.shouldAutoSkip] and
 *    [IntroDbSource.ChapterTitles]. A wrong auto-skip eats story.
 *  - **Last in, first out of precedence.** [mergeIntroDbStamps] keeps the first
 *    source's row per kind, so any real source wins and this only fills kinds
 *    everything else left empty.
 *  - **Bounded.** A chapter titled "Intro" that runs 40 minutes is a mislabeled
 *    chapter or a title over a whole act, not an intro. Every kind has a
 *    plausible ceiling (the file's own duration bounds the end), and anything
 *    outside it emits nothing rather than a button that would skip an episode.
 *
 * Pure on purpose: no player, no container, no Android. The players convert
 * their own [ChapterMark] list into [ChapterTitleSpan]s and hand it in.
 */

/** One chapter, reduced to what a skip stamp needs: where it starts and what it is called. */
internal data class ChapterTitleSpan(val startMs: Long, val title: String?)

/**
 * [this] list with chapter-derived rows appended for the kinds it does not have.
 *
 * The merge is [mergeIntroDbStamps], so this is the last source of the chain
 * with no other rule: a real source's row for a kind always wins, and a
 * chapter only fills what every service missed.
 */
internal fun List<IntroDbStamp>.withChapterStamps(
    chapters: List<ChapterTitleSpan>,
    durationMs: Long
): List<IntroDbStamp> = mergeIntroDbStamps(this, ChapterSkipTitles.stamps(chapters, durationMs))

internal object ChapterSkipTitles {

    /**
     * How long a segment of each kind may plausibly run.
     *
     * Intro/recap/preview are a few minutes at most on any real release, so a
     * quarter of an hour there is a bad chapter, not a segment. Credits are
     * longer - a movie's roll runs ten minutes and more - but a chapter named
     * "Credits" that covers half an hour is a chapter over content.
     */
    private const val SHORT_SEGMENT_CAP_MS = 6L * 60 * 1000
    private const val CREDITS_SEGMENT_CAP_MS = 15L * 60 * 1000
    private const val OUTRO_SEGMENT_CAP_MS = 6L * 60 * 1000

    /**
     * Words that name a segment on their own, matched whole-word against the
     * normalised title.
     *
     * Deliberately absent: `op`, `ed` and `pv`. As words they are far more
     * often an abbreviation inside something else ("The Op", a name), so they
     * are only accepted where the whole title is that token - see
     * [bareKind]. `opening`/`ending` are unambiguous and stay.
     */
    private val wordKinds: List<Pair<String, IntroDbMarkerType>> = listOf(
        "intro" to IntroDbMarkerType.Intro,
        "introduction" to IntroDbMarkerType.Intro,
        "opening" to IntroDbMarkerType.Intro,
        "vorspann" to IntroDbMarkerType.Intro,
        "オープニング" to IntroDbMarkerType.Intro,
        "recap" to IntroDbMarkerType.Recap,
        "previously" to IntroDbMarkerType.Recap,
        "credits" to IntroDbMarkerType.Credits,
        "générique" to IntroDbMarkerType.Credits,
        "generique" to IntroDbMarkerType.Credits,
        "abspann" to IntroDbMarkerType.Credits,
        "ending" to IntroDbMarkerType.Credits,
        "outro" to IntroDbMarkerType.Outro,
        "preview" to IntroDbMarkerType.Preview
    )

    /**
     * The kinds a chapter title can name, or null for a title that names none.
     *
     * Case-insensitive, punctuation-blind and whole-word: "Chapter 1: INTRO",
     * "intro." and "The Opening" all match, while "Introduction to the
     * Case" also matches on `introduction` - the one false positive a chapter
     * title can honestly produce, and why this never auto-skips.
     *
     * A bare `OP`/`ED`/`PV` (optionally numbered: "OP 2", "ED1") is the only
     * accepted abbreviation form, and only when it is the whole title - that is
     * the fansub convention, and it is unambiguous in a way `op` inside a
     * sentence is not.
     */
    /**
     * Position bounds for chapter-guessed stamps: an Intro must sit in the
     * first quarter and Credits/Outro in the second half of the file.
     */
    private fun plausiblePosition(kind: IntroDbMarkerType, startMs: Long, durationMs: Long): Boolean =
        when (kind) {
            IntroDbMarkerType.Intro -> startMs <= durationMs / 4
            IntroDbMarkerType.Credits, IntroDbMarkerType.Outro -> startMs >= durationMs / 2
            else -> true
        }

    fun kind(title: String?): IntroDbMarkerType? {
        val normalized = normalize(title) ?: return null
        // "Post-credits scene" / "After credits" is content the viewer is
        // waiting FOR, not a roll to skip: the word "credits" alone would turn
        // it into a SKIP CREDITS button that eats the scene.
        if (normalized.contains("post credit") || normalized.contains("after credit")) {
            return null
        }
        // E3: "Opening Credits" is the credits, not the intro (it used to win
        // on "opening" because that word came first in the word list).
        if (normalized.contains("opening credit") ||
            normalized.contains("closing credit")
        ) {
            return IntroDbMarkerType.Credits
        }
        bareKind(title.orEmpty())?.let { return it }
        if (normalized.contains("next episode") || normalized.contains("next time")) {
            return IntroDbMarkerType.Preview
        }
        val words = normalized.split(' ').toSet()
        return wordKinds.firstOrNull { (word, _) -> word in words }?.second
    }

    /**
     * `OP`/`ED`/`PV` (and the creditless `NCOP`/`NCED`), optionally numbered, as
     * the WHOLE title - read off the ORIGINAL text, because the convention is
     * uppercase: lowercased, "Ed" (a name) and "op" become the same letters, and
     * matching those would put a SKIP INTRO button on a chapter called "Ed".
     */
    private fun bareKind(raw: String): IntroDbMarkerType? {
        val compact = raw.trim().filterNot { it.isWhitespace() || it in "-_./" }
        val digits = compact.takeLastWhile { it.isDigit() }
        val token = compact.dropLast(digits.length)
        if (token.isEmpty() || token != token.uppercase(Locale.ROOT)) return null
        return when (token) {
            "OP", "NCOP" -> IntroDbMarkerType.Intro
            "ED", "NCED" -> IntroDbMarkerType.Credits
            "PV" -> IntroDbMarkerType.Preview
            else -> null
        }
    }

    /** Lowercase letters/digits, one space between words; null when nothing is left. */
    private fun normalize(title: String?): String? {
        val raw = title?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val out = StringBuilder(raw.length)
        var lastSpace = true
        for (ch in raw) {
            if (ch.isLetterOrDigit()) {
                out.append(ch.lowercase(Locale.ROOT))
                lastSpace = false
            } else if (!lastSpace) {
                out.append(' ')
                lastSpace = true
            }
        }
        val text = out.toString().trim()
        return text.takeIf { it.isNotEmpty() }
    }

    /**
     * Stamps for [chapters]: each matched chapter runs from its own start to the
     * next chapter's start (or the file's end), kept only when it is a plausible
     * segment of that kind.
     *
     * Rejected on purpose:
     *
     *  - a chapter that starts at or past [durationMs];
     *  - a segment with no end: the last chapter with an unknown duration is
     *    open-ended, and an open-ended guess is not a segment this app can
     *    offer (the player would have to invent the end);
     *  - an end that is not after its start (two chapters at the same time);
     *  - a segment longer than its kind's ceiling, and any intro/recap/preview
     *    longer than [SHORT_SEGMENT_CAP_MS];
     *  - a chapter whose title names a kind but whose span lies past the file.
     *
     * Only one row per kind survives: two chapters both called "Opening" would
     * otherwise offer two buttons for one kind, and the merge keeps the first.
     * [IntroDbStamp.startMs] is the chapter's own start, so the button appears
     * where the segment does.
     */
    fun stamps(chapters: List<ChapterTitleSpan>, durationMs: Long): List<IntroDbStamp> {
        if (chapters.isEmpty()) return emptyList()
        val spans = chapters
            .filter { it.startMs >= 0L }
            .sortedBy { it.startMs }
            .distinctBy { it.startMs }

        val out = ArrayList<IntroDbStamp>(spans.size)
        spans.forEachIndexed { index, chapter ->
            val kind = kind(chapter.title) ?: return@forEachIndexed
            if (durationMs > 0L && chapter.startMs >= durationMs) return@forEachIndexed
            if (durationMs > 0L && !plausiblePosition(kind, chapter.startMs, durationMs)) {
                return@forEachIndexed
            }
            val end = spans.getOrNull(index + 1)?.startMs
                ?: durationMs.takeIf { it > 0L }
                ?: return@forEachIndexed
            if (end <= chapter.startMs) return@forEachIndexed
            if (!withinBound(kind, end - chapter.startMs)) return@forEachIndexed
            out += IntroDbStamp(
                startMs = chapter.startMs,
                endMs = end,
                type = kind,
                confidence = null,
                source = IntroDbSource.ChapterTitles
            )
        }
        return out.distinctBy { it.type }
    }

    private fun withinBound(kind: IntroDbMarkerType, lengthMs: Long): Boolean = when (kind) {
        IntroDbMarkerType.Intro,
        IntroDbMarkerType.Recap,
        IntroDbMarkerType.Preview -> lengthMs <= SHORT_SEGMENT_CAP_MS
        IntroDbMarkerType.Credits -> lengthMs <= CREDITS_SEGMENT_CAP_MS
        IntroDbMarkerType.Outro -> lengthMs <= OUTRO_SEGMENT_CAP_MS
        // A chapter cannot name a post-credits scene: "post credits" is content
        // *after* the roll, and only a service that timed it can offer it.
        IntroDbMarkerType.PostCredits -> false
    }
}
