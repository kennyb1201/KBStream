package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.player.HearingPreferenceRules
import com.kennyb1201.kbstream.data.player.LanguageMatch

/**
 * Batch G: the one ranking table every embedded-subtitle pass reads.
 *
 * ExoPlayer's initial choice, the bridge's signature fallback, and MPV's
 * ranked pick all ask this object for the same key, so the same file gives the
 * same answer on both engines. The key orders:
 *
 *  1. the preferred language bucket, then untagged; foreign-tagged tracks are
 *     not eligible at all (G1: foreign fallback is nothing, not wrong language);
 *  2. honest kinds (regular / SDH) according to the hearing preference,
 *     before forced tracks, before tainted kinds (commentary / MT / AI);
 *  3. text before bitmap inside each honest kind and each other class;
 *  4. file/proof order as the stable tie-break (handled by the callers).
 *
 * [kindRank] is the smaller table used by the search auto-pick and addon offer
 * ordering: 0 preferred honest kind, 1 other honest kind, 2 forced, 3 tainted.
 */
internal data class SubtitleRankKey(
    val base: Int,
    val bitmap: Int,
    val detail: Int
) : Comparable<SubtitleRankKey> {
    override fun compareTo(other: SubtitleRankKey): Int =
        compareValuesBy(this, other, { it.base }, { it.bitmap }, { it.detail })
}

internal object SubtitleRankingTable {

    /** Classify a track's kind evidence under [preference]. */
    fun kindClass(
        forced: Boolean,
        kinds: Set<String>,
        preference: String
    ): Int = when {
        // Commentary/MT/AI never masquerade as the plain translation or as
        // plain SDH, even when the title also says SDH.
        SubtitleKindRules.COMMENTARY in kinds ||
            SubtitleKindRules.MT in kinds ||
            SubtitleKindRules.AI in kinds -> TAINTED
        SubtitleKindRules.SDH in kinds -> SDH
        // An SDH-named track keeps its SDH identity even if the forced flag is
        // also set (the existing container-flag distrust).
        forced || SubtitleKindRules.FORCED in kinds -> FORCED
        else -> REGULAR
    }

    /** Smaller is better: preferred honest kind, other honest kind, forced, tainted. */
    fun kindRank(
        forced: Boolean,
        kinds: Set<String>,
        preference: String = HearingPreferenceRules.PREFER_REGULAR
    ): Int = when (kindClass(forced, kinds, preference)) {
        SDH -> when {
            HearingPreferenceRules.prefersSdh(preference) -> 0
            HearingPreferenceRules.prefersRegular(preference) -> 1
            else -> 0
        }
        REGULAR -> when {
            HearingPreferenceRules.prefersRegular(preference) -> 0
            HearingPreferenceRules.prefersSdh(preference) -> 1
            else -> 0
        }
        FORCED -> 2
        else -> 3
    }

    fun kindRank(
        forced: Boolean = false,
        title: String? = null,
        preference: String = HearingPreferenceRules.PREFER_REGULAR
    ): Int = kindRank(forced, SubtitleKindRules.of(title).toSet(), preference)

    /**
     * The full parity key for one candidate. Null means the candidate is
     * tagged for another language and must not be auto-armed.
     *
     * A blank [preferredLanguage] is the "bucket already selected" mode used
     * by pure callers that pass one language bucket at a time; all candidates
     * are then treated as preferred.
     */
    fun rankKey(
        language: String?,
        preferredLanguage: String,
        forced: Boolean,
        kinds: Set<String>,
        bitmap: Boolean,
        preference: String = HearingPreferenceRules.PREFER_REGULAR
    ): SubtitleRankKey? {
        val preferred = LanguageMatch.canonical(preferredLanguage)
        val bucket: Int = if (preferred == null) {
            0
        } else {
            when {
                LanguageMatch.matches(preferredLanguage, language) -> 0
                LanguageMatch.canonical(language) == null -> 1
                else -> return null
            }
        }
        val cls = kindClass(forced, kinds, preference)
        val bitmapRank = if (bitmap) 1 else 0
        return when (cls) {
            SDH, REGULAR -> SubtitleRankKey(
                base = bucket,
                bitmap = bitmapRank,
                detail = kindRank(forced, kinds, preference)
            )
            FORCED -> SubtitleRankKey(base = 2, bitmap = bitmapRank, detail = bucket)
            else -> SubtitleRankKey(base = 3, bitmap = bitmapRank, detail = bucket)
        }
    }

    fun rankKey(
        language: String?,
        preferredLanguage: String,
        forced: Boolean = false,
        title: String? = null,
        bitmap: Boolean = false,
        preference: String = HearingPreferenceRules.PREFER_REGULAR
    ): SubtitleRankKey? = rankKey(
        language = language,
        preferredLanguage = preferredLanguage,
        forced = forced,
        kinds = SubtitleKindRules.of(title).toSet(),
        bitmap = bitmap,
        preference = preference
    )

    // Kind classes, kept as ints so the object stays allocation-free on the
    // cue-path callers (no enum values boxed per track).
    private const val SDH = 0
    private const val REGULAR = 1
    private const val FORCED = 2
    private const val TAINTED = 3
}
