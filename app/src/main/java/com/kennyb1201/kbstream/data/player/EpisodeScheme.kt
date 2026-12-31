package com.kennyb1201.kbstream.data.player

import kotlin.math.roundToInt

/*
 * One file is not one episode.
 *
 * TMDB numbers a show the way it was BROADCAST and the way a viewer thinks of
 * it: Paw Patrol season 1 is 47 eleven-minute segments, CatDog's are 20
 * twenty-two-minute episodes that each hold two eleven-minute halves. The
 * addons that actually carry the files number them the way they were SHIPPED:
 * Paw Patrol ships 26 files that hold two segments each, CatDog ships 11
 * doubles, so its two TMDB episodes live in one file apiece.
 *
 * The app advanced its TMDB episode counter by one per played file - and that
 * arithmetic is internally consistent (labels, watched writes, autoplay
 * handoff and the source matcher all agree), which is exactly why it looked
 * correct while it drifted: file 2 of a segmented show is labelled "E2",
 * filed as E2, and next offers E3 - so a binge on Paw Patrol played files 1, 2,
 * 3 while claiming E1, E2, E3, and every second segment was never marked.
 * By episode 20 the labels named an episode two seasons away.
 *
 * This is the mapping between the two numbers. It is DETECTED rather than
 * configured: when a played file's duration is a multiple of the episode TMDB
 * says it is, the file covers that many TMDB episodes, and the other way round
 * when the file is a fraction of it. No setting, no per-show list to keep.
 *
 * Two signals, in that order, because neither alone is enough. The ratio
 * cannot see a bundle whose metadata row is the bundle too - the addon says
 * "44 minutes" because the file IS 44 minutes, so the ratio is 1.0 and the
 * pair is invisible. The file NAME can: `S01E01E02` says two episodes outright,
 * and it is in the stream title the addon already sends. And the name cannot
 * see a split at all (no release is called `S01E01a`), which is the ratio's
 * case. Neither is trusted past them: nothing is inferred from an episode
 * number the addon wrote next to the file, because how an addon numbers its
 * files is exactly the thing that does not line up.
 *
 * [ONE_TO_ONE] is what every unknown answers, so a session with no duration, no
 * runtime, no filename, a movie or a live channel behaves exactly as it did
 * before.
 */

/** Which way one file and TMDB's episodes divide. */
enum class SchemeKind { ONE_TO_ONE, SEGMENTS_PER_FILE, FILES_PER_EPISODE }

/**
 * How this show's files line up with TMDB's episodes, as detected from the file
 * the viewer actually played.
 *
 * [factor] is how many TMDB episodes a file covers for
 * [SchemeKind.SEGMENTS_PER_FILE] (Paw Patrol at 2), and how many files cover one
 * TMDB episode for [SchemeKind.FILES_PER_EPISODE] (CatDog at 2). It is
 * deliberately capped at 4: past that the "duration" is a bundle, a season
 * dump or a bad metadata row, and following it would be worse than doing
 * nothing.
 */
data class EpisodeScheme(val kind: SchemeKind, val factor: Int) {

    companion object {
        val ONE_TO_ONE = EpisodeScheme(SchemeKind.ONE_TO_ONE, 1)

        /** Same cap the detector applies, so a hand-edited prefs value is bounded too. */
        private const val MAX_DECODED_FACTOR = 4

        /**
         * The fraction of a TMDB runtime a file has to fall below, or above,
         * before the two are read as different episodes at all.
         *
         * The gap is the point. A 22-minute file against a 24-minute TMDB entry
         * is a normal title the app must NOT renumber - a scheme invented there
         * would silently skip every second episode of an ordinary show. Real
         * halves land near 0.5 and real doubles near 2.0, so the two bands are
         * far outside anything this leaves alone.
         */
        private const val UPPER_BOUND = 1.5
        private const val LOWER_BOUND = 0.67
        private const val MAX_FACTOR = 4

        /**
         * Lowest file/runtime fraction a split-episode scheme may commit from.
         *
         * A valid four-part episode's files are about 1/4 of TMDB's runtime.
         * This floor sits below that valid range but above preview clips and
         * short wrong files, so a short file can never teach fe2/fe3/fe4.
         */
        const val MIN_PLAUSIBLE_FILE_FRACTION = 0.20

        /**
         * False when [detected] is a files-per-episode scheme read from a file
         * shorter than any plausible split episode. Unknown durations pass:
         * they cannot prove the file is short, and detection ignores them.
         */
        fun isPlausibleCommit(
            detected: EpisodeScheme,
            fileDurationMs: Long,
            tmdbRuntimeMs: Long
        ): Boolean {
            if (detected.kind != SchemeKind.FILES_PER_EPISODE) return true
            if (fileDurationMs <= 0L || tmdbRuntimeMs <= 0L) return true
            val ratio = fileDurationMs.toDouble() / tmdbRuntimeMs.toDouble()
            return ratio >= MIN_PLAUSIBLE_FILE_FRACTION
        }

        /**
         * Pure detection, from the file's name and its duration.
         *
         * The NAME is read first and answers on its own when it names a run of
         * consecutive episodes (`S01E01E02`, `S01E01-E02` - see
         * [bundledEpisodeCount]), because that is a statement about what is in
         * the file, while the ratio is an inference. It also answers for a file
         * whose duration is not known yet, which is what lets a flagged file be
         * modelled before it starts playing rather than one tick into it.
         *
         * Unknown or non-positive durations then answer [ONE_TO_ONE], which is
         * today's behavior.
         */
        fun detect(
            fileDurationMs: Long,
            tmdbRuntimeMs: Long,
            fileName: String? = null
        ): EpisodeScheme {
            bundledEpisodeCount(fileName)?.let { factor ->
                return EpisodeScheme(SchemeKind.SEGMENTS_PER_FILE, factor)
            }
            if (fileDurationMs <= 0 || tmdbRuntimeMs <= 0) return ONE_TO_ONE
            val ratio = fileDurationMs.toDouble() / tmdbRuntimeMs.toDouble()
            return when {
                ratio >= UPPER_BOUND ->
                    EpisodeScheme(SchemeKind.SEGMENTS_PER_FILE, ratio.roundToInt().coerceIn(2, MAX_FACTOR))

                ratio <= LOWER_BOUND ->
                    EpisodeScheme(
                        SchemeKind.FILES_PER_EPISODE,
                        (1.0 / ratio).roundToInt().coerceIn(2, MAX_FACTOR)
                    )

                else -> ONE_TO_ONE
            }
        }

        /** [encode]'s inverse. Anything unreadable answers [ONE_TO_ONE]. */
        fun decode(raw: String?): EpisodeScheme {
            val value = raw?.trim()?.takeIf { it.length >= 3 } ?: return ONE_TO_ONE
            val factor = value.drop(2).toIntOrNull()?.takeIf { it >= 2 } ?: return ONE_TO_ONE
            return when (value.take(2).lowercase()) {
                "sp" -> EpisodeScheme(
                    SchemeKind.SEGMENTS_PER_FILE,
                    factor.coerceAtMost(MAX_DECODED_FACTOR)
                )

                "fe" -> EpisodeScheme(
                    SchemeKind.FILES_PER_EPISODE,
                    factor.coerceAtMost(MAX_DECODED_FACTOR)
                )

                else -> ONE_TO_ONE
            }
        }
    }

    /** 1-based file index holding TMDB episode [tmdbEp] (1-based). */
    fun fileForTmdbEpisode(tmdbEp: Int): Int = when (kind) {
        SchemeKind.ONE_TO_ONE -> tmdbEp
        SchemeKind.SEGMENTS_PER_FILE -> (tmdbEp - 1) / factor + 1
        SchemeKind.FILES_PER_EPISODE -> (tmdbEp - 1) * factor + 1
    }

    /**
     * The TMDB episodes 1-based file [fileEp] holds — the inverse of
     * [fileForTmdbEpisode], in order.
     *
     * A file is one episode on most shows, a pair (or more) of segments on a
     * segmented one, and one of `factor` halves on a split one, so "does this
     * file hold this episode" is not `file == episode`: it is this set. That
     * question is what the session watchdog asks (see
     * [com.kennyb1201.kbstream.ui.player.PlaybackHistoryIds.playbackSessionLine]),
     * and for a split episode the answer is deliberately several files for one
     * episode — the second half's file number is not the first half's.
     */
    fun tmdbEpisodesOfFile(fileEp: Int): List<Int> = when (kind) {
        SchemeKind.ONE_TO_ONE -> listOf(fileEp)
        SchemeKind.SEGMENTS_PER_FILE ->
            (0 until factor).map { (fileEp - 1) * factor + 1 + it }
        SchemeKind.FILES_PER_EPISODE -> listOf((fileEp - 1) / factor + 1)
    }

    /**
     * The TMDB episodes 1-based file [fileEp] covers, clamped to a season of
     * [maxEpisodes] episodes (null = unknown length).
     *
     * Anchored on the FILE cursor, deliberately - not on a session's TMDB label.
     * The two differ whenever a session is entered at a non-first segment (an
     * episode tap, a Continue Watching resume, a random pick): the stream id
     * carries the FILE number while the launched intent keeps the tapped TMDB
     * number, so reading `label + factor` marked the wrong episodes and pushed
     * the binge onto a label that advanced by the wrong amount.
     * [tmdbEpisodesOfFile] answers from the cursor and cannot drift this way.
     * Never empty: a cursor past the season's end still answers with its own set.
     */
    fun episodesOfFileClamped(fileEp: Int, maxEpisodes: Int?): List<Int> {
        val episodes = tmdbEpisodesOfFile(fileEp)
        val clamped = episodes.filter { maxEpisodes == null || it <= maxEpisodes }
        return clamped.ifEmpty { episodes }
    }

    /**
     * The first TMDB episode 1-based file [fileEp] covers - the label that file
     * is shown and handed off under. Derived from the cursor for the same reason
     * as [episodesOfFileClamped]; the episode after a file is simply the label
     * of the next file.
     */
    fun labelForFile(fileEp: Int): Int = tmdbEpisodesOfFile(fileEp).first()

    /**
     * True when [fileEp] is one of the files that hold TMDB episode [tmdbEp].
     *
     * Under [SchemeKind.FILES_PER_EPISODE] an episode's files are its whole
     * group, so the SECOND half of a split episode answers true for the same
     * episode its first half does - a session that moved to it is mapped
     * correctly, not mismatched.
     */
    fun fileHolds(fileEp: Int, tmdbEp: Int): Boolean =
        fileEp >= 1 && tmdbEp >= 1 && tmdbEp in tmdbEpisodesOfFile(fileEp)

    /**
     * The cursor after a file finished: the next file, and the next TMDB
     * episode to label it with.
     *
     * A degenerate session (no episode number at all) advances both by one,
     * which is the arithmetic that was here before.
     */
    fun advance(fileEp: Int, tmdbEp: Int): Pair<Int, Int> {
        if (fileEp < 1 || tmdbEp < 1) return (fileEp + 1) to (tmdbEp + 1)
        return when (kind) {
            SchemeKind.ONE_TO_ONE -> (fileEp + 1) to (tmdbEp + 1)

            // One file holds `factor` TMDB episodes, so the next file starts
            // `factor` episodes further along.
            SchemeKind.SEGMENTS_PER_FILE -> (fileEp + 1) to (tmdbEp + factor)

            // `factor` files share one TMDB episode: the number only ticks when
            // the next file is the first of its group.
            SchemeKind.FILES_PER_EPISODE -> {
                val nextFile = fileEp + 1
                val nextTmdb = if (nextFile % factor == 1) tmdbEp + 1 else tmdbEp
                nextFile to nextTmdb
            }
        }
    }

    /** The value stored in prefs: "sp2" / "fe3", or null for [ONE_TO_ONE]. */
    fun encode(): String? = when (kind) {
        SchemeKind.ONE_TO_ONE -> null
        SchemeKind.SEGMENTS_PER_FILE -> "sp$factor"
        SchemeKind.FILES_PER_EPISODE -> "fe$factor"
    }
}

/**
 * How many consecutive episodes a file name claims to hold, or null when it
 * claims nothing.
 *
 * The spellings that mean a bundle are `S01E01E02`, `S01E01-E02` and the longer
 * runs of the same shape; an ordinary `S01E01` names one episode and answers
 * null. The run is required to be CONSECUTIVE and start at the named episode,
 * so a name that lists separate files (`S01E01E05`) is read as the list it is
 * and answers null rather than claiming four episodes in one file.
 *
 * The match is anchored on the `S<season>E<episode>` shape rather than on a
 * second number alone, so a quality tag or a year elsewhere in the name cannot
 * invent a pair: `2018 S01E02` still names one episode.
 */
internal fun bundledEpisodeCount(fileName: String?): Int? = bundledEpisodeNumbers(fileName)?.size

/**
 * The consecutive episode numbers a file name's run names, or null when it
 * names no run (or names a LIST of files rather than a bundle).
 *
 * [bundledEpisodeCount] answers "how many", which is all the scheme needs. The
 * scheme COMMIT needs WHICH episodes: a bundle name is trusted over the duration
 * ratio because it is a statement about the file, but `S01E05E06` played in a
 * session labelled E1 is a statement about a different file than the one the
 * session claims (see `RowMediaType.schemeCommitRefusal`).
 */
internal fun bundledEpisodeNumbers(fileName: String?): List<Int>? {
    val text = fileName?.uppercase() ?: return null
    val run = EPISODE_RUN.find(text) ?: return null
    val first = run.groupValues[1].toIntOrNull() ?: return null
    val rest = EPISODE_NUMBER.findAll(run.groupValues[2]).mapNotNull {
        it.value.toIntOrNull()
    }.toList()
    if (rest.isEmpty()) return null
    val numbers = listOf(first) + rest
    // Consecutive only: "S01E01E05" is a list of files, not one file.
    if (numbers.zipWithNext().any { (a, b) -> b != a + 1 }) return null
    return numbers.takeIf { it.size in 2..MAX_BUNDLED_EPISODES }
}

/**
 * `S01E01E02` and `S01E01-E02`, the two ways a release names a bundle, plus
 * longer runs of the same shape. The trailing group also collects the extra
 * `E<number>` tokens, so a four-episode bundle is one match and not the first
 * pair of it.
 */
private val EPISODE_RUN = Regex("S\\d{1,2}E(\\d{1,3})((?:(?:-?E)\\d{1,3})+)\\b")

private val EPISODE_NUMBER = Regex("\\d{1,3}")

/** Same cap [EpisodeScheme.detect] applies: past four, the name is a bundle of a season. */
private const val MAX_BUNDLED_EPISODES = 4
