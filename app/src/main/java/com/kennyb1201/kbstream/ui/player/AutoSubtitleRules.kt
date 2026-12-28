package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.addon.SubtitleEntry
import com.kennyb1201.kbstream.data.player.HearingPreferenceRules
import com.kennyb1201.kbstream.data.player.LanguageMatch
import kotlin.math.abs

/**
 * Which OpenSubtitles hit to attach when subtitles are fetched automatically.
 *
 * The search already asks the API for the preferred language, so the ideal case
 * is a page of hits all in that language and the pick is simply the best one by
 * how many people downloaded it. This still guards the two ways that fails
 * quietly: the API returns some rows tagged for another language (its language
 * filter is a hint, not a promise), and a query with no language preference has
 * nothing to match. Preferring a language match, then downloads, keeps a
 * mis-tagged row from being drawn over the picture in the wrong language when a
 * right one was sitting below it.
 *
 * Pure, so the choice is unit tested rather than discovered on the TV.
 */
/** F3: one offer with its addon source order and discovery ordinal. */
private data class SourcedOffer(
    val offer: SubtitleEntry,
    val sourceIndex: Int,
    val ordinal: Int
)

internal object AutoSubtitleRules {

    /**
     * The hit to attach, or null when there is nothing to attach.
     *
     * [preferredLanguage] is the same BCP-47 tag the player's preferred
     * subtitle language holds; a blank one means "no preference", and then the
     * most-downloaded hit wins.
     */
    fun pick(
        results: List<SubtitleSearchResult>,
        preferredLanguage: String,
        expectedFps: Double? = null,
        expectedRelease: String? = null,
        /** G3: prefer-SDH / prefer-regular / none; default prefer regular. */
        hearingPreference: String = HearingPreferenceRules.DEFAULT
    ): SubtitleSearchResult? {
        if (results.isEmpty()) return null
        val want = languagePrefix(preferredLanguage)
        // A stated preference is a REQUIREMENT, not a hint. Falling back to the
        // most-downloaded hit drew a foreign track over the picture - the one
        // visible wrong thing an automatic fetch can do, and the viewer's only
        // clue was the subtitles themselves. Attaching nothing hides nothing:
        // the picker still lists every row the search returned. (No preference
        // at all keeps the old rule: the most downloaded row wins.)
        val eligible = if (want == null) {
            results
        } else {
            results.filter { languagePrefix(it.language) == want }
        }
        // Forced, machine-translated and AI-translated rows never auto-win.
        // When they are the only rows, the answer is nothing: the picker still
        // lists them for a hand pick.
        val selectable = eligible.filter { result ->
            val kinds = SubtitleKindRules.ofResult(result)
            SubtitleKindRules.FORCED !in kinds &&
                SubtitleKindRules.MT !in kinds &&
                SubtitleKindRules.AI !in kinds
        }
        if (selectable.isEmpty()) return null
        // Kind first through the shared ranking table (G3/G5): regular vs SDH
        // follows the hearing preference, and SDH+commentary / SDH+MT fall to
        // the tainted class so they can never win the SDH step. Then release/
        // fps sync, then downloads. A bare download count used to let a
        // mismatched sync beat the file that actually fit the video.
        return selectable.maxWithOrNull(
            compareBy<SubtitleSearchResult> { result ->
                val kinds = SubtitleKindRules.ofResult(result)
                -SubtitleRankingTable.kindRank(
                    forced = SubtitleKindRules.FORCED in kinds,
                    kinds = kinds.toSet(),
                    preference = hearingPreference
                )
            }
                .thenBy { result -> syncScore(result, expectedFps, expectedRelease) }
                .thenBy { result -> result.downloads }
        )
    }

    private fun syncScore(
        result: SubtitleSearchResult,
        expectedFps: Double?,
        expectedRelease: String?
    ): Int {
        var score = 0
        if (fpsMatches(expectedFps, result.fps)) score += 1
        if (releaseMatches(expectedRelease, result.release)) score += 1
        return score
    }

    private fun fpsMatches(expected: Double?, actual: Double?): Boolean {
        if (expected == null || actual == null) return false
        val a = FrameRateMatch.normalise(expected) ?: expected
        val b = FrameRateMatch.normalise(actual) ?: actual
        if (!a.isFinite() || !b.isFinite() || a <= 0.0 || b <= 0.0) return false
        val largest = maxOf(a, b)
        return abs(a - b) / largest <= 0.005
    }

    private fun releaseMatches(expected: String?, actual: String?): Boolean {
        val want = normalizeRelease(expected)
        val got = normalizeRelease(actual)
        if (want.isEmpty() || got.isEmpty()) return false
        return want == got || want.contains(got) || got.contains(want)
    }

    private fun normalizeRelease(raw: String?): String =
        raw.orEmpty().lowercase().filter { it.isLetterOrDigit() }

    /**
     * G5: matching addon offers ordered best-first for an external hand-off.
     *
     * A stated language is still a requirement (only matching offers are
     * returned), but inside that set the best offer leads: an exact language
     * tag first, then the track kind through the shared table (G3: regular/SDH
     * by hearing preference, then forced, then commentary/MT/AI). Callers walk
     * the list so one failed download falls through to the next matching offer.
     */
    fun rankAddonOffers(
        offers: List<SubtitleEntry>,
        preferredLanguage: String,
        hearingPreference: String = HearingPreferenceRules.DEFAULT
    ): List<SubtitleEntry> {
        val target = preferredLanguage.trim().lowercase()
        if (target.isEmpty()) return emptyList()
        return offers
            .filter { addonSubtitleMatchesLanguage(it.lang, preferredLanguage) }
            .distinctBy { offer -> offerIdentity(offer) }
            .sortedWith(
                compareBy<SubtitleEntry>(
                    { offer -> offerKindRank(offer, hearingPreference) },
                    { offer -> languageRank(offer.lang, target) }
                )
            )
    }

    /**
     * F3: merge per-addon discovery lists without letting the first addon flood
     * the picker. Every addon keeps at most [perAddonCap] rows, duplicates are
     * collapsed by subtitle identity (not URL), and ordering is language match,
     * then kind (regular before SDH before forced/commentary/MT/AI), then addon
     * source order. [preferredLanguage] blank keeps all rows in kind/source order.
     * G3: [hearingPreference] chooses regular-vs-SDH; default prefer regular.
     */
    internal fun mergeAddonOffers(
        perAddonOffers: List<List<SubtitleEntry>>,
        preferredLanguage: String,
        perAddonCap: Int = 10,
        maxOffers: Int = 20,
        hearingPreference: String = HearingPreferenceRules.DEFAULT
    ): List<SubtitleEntry> {
        val sourced = mutableListOf<SourcedOffer>()
        perAddonOffers.forEachIndexed { sourceIndex, offers ->
            val seenByAddon = HashSet<String>()
            var kept = 0
            for (offer in offers) {
                if (kept >= perAddonCap) break
                if (!seenByAddon.add(offerIdentity(offer))) continue
                sourced += SourcedOffer(offer, sourceIndex, sourced.size)
                kept++
            }
        }
        val wanted = preferredLanguage.trim()
        return sourced
            .sortedWith(
                compareBy<SourcedOffer>(
                    { row -> addonLanguageMatchRank(row.offer, wanted) },
                    { row -> offerKindRank(row.offer, hearingPreference) },
                    { row -> row.sourceIndex },
                    { row -> row.ordinal }
                )
            )
            .distinctBy { row -> offerIdentity(row.offer) }
            .take(maxOffers)
            .map { row -> row.offer }
    }

    /**
     * Identity of a subtitle offer, independent of which mirror URL serves it.
     * An addon-declared id is authoritative; without one, language + label +
     * kind is the best identity the Stremio entry carries.
     */
    internal fun offerIdentity(offer: SubtitleEntry): String {
        val lang = offer.lang?.trim()?.lowercase().orEmpty()
        val id = offer.id?.trim()?.lowercase().orEmpty()
        if (id.isNotEmpty()) return "id:$id|lang:$lang"
        val kinds = SubtitleKindRules.of(offer.label, offer.url).joinToString("+")
        val label = offer.label?.trim()?.lowercase().orEmpty()
        return "lang:$lang|label:$label|kind:$kinds"
    }

    private fun addonLanguageMatchRank(offer: SubtitleEntry, wanted: String): Int {
        if (wanted.isEmpty()) return 0
        if (addonSubtitleMatchesLanguage(offer.lang, wanted)) return 0
        val tag = offer.lang?.trim().orEmpty()
        if (tag.isEmpty() || LanguageMatch.canonical(tag) == null) return 1
        return 2
    }

    private fun languageRank(tag: String?, target: String): Int {
        val offer = tag?.trim()?.lowercase().orEmpty()
        val want = target.trim().lowercase()
        val offerCanonical = LanguageMatch.canonical(tag)
        val wantCanonical = LanguageMatch.canonical(target)
        return when {
            offerCanonical == null || wantCanonical == null -> 2
            offer == want -> 0
            offerCanonical == wantCanonical -> 1
            else -> 2
        }
    }

    private fun offerKindRank(
        offer: SubtitleEntry,
        hearingPreference: String = HearingPreferenceRules.DEFAULT
    ): Int {
        val kinds = SubtitleKindRules.of(offer.label, offer.url)
        return SubtitleRankingTable.kindRank(
            forced = SubtitleKindRules.FORCED in kinds,
            kinds = kinds.toSet(),
            preference = hearingPreference
        )
    }

    /**
     * Canonical language stem (BWF/F3): "eng" and "en-US" both read as "en",
     * "spa" as "es", "zh-Hans" as "zh". Null for blank/undetermined tags.
     */
    private fun languagePrefix(raw: String?): String? = LanguageMatch.canonical(raw)
}
