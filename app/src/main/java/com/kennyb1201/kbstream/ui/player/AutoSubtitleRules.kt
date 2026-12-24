package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.addon.SubtitleEntry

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
        preferredLanguage: String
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
        // ...and among the rows that qualify, downloads still decide, which is
        // what "preferring a language match, then downloads" has always meant:
        // the old shape returned the FIRST match in API order, so a barely
        // downloaded row could beat a well-used one sitting below it.
        return eligible.maxByOrNull { it.downloads }
    }

    /**
     * G5: matching addon offers ordered best-first for an external hand-off.
     *
     * A stated language is still a requirement (only matching offers are
     * returned), but inside that set the best offer leads: an exact language
     * tag first, then the track kind the app prefers (SDH, regular, forced,
     * commentary, machine-translated). Callers walk the list so one failed
     * download falls through to the next matching offer.
     */
    fun rankAddonOffers(
        offers: List<SubtitleEntry>,
        preferredLanguage: String
    ): List<SubtitleEntry> {
        val target = preferredLanguage.trim().lowercase()
        if (target.isEmpty()) return emptyList()
        return offers
            .filter { addonSubtitleMatchesLanguage(it.lang, preferredLanguage) }
            .sortedWith(
                compareBy<SubtitleEntry>(
                    { offer -> offerKindRank(offer) },
                    { offer -> languageRank(offer.lang, target) }
                )
            )
    }

    private fun languageRank(tag: String?, target: String): Int {
        val offer = tag?.trim()?.lowercase().orEmpty()
        return when {
            offer == target -> 0
            offer.isNotEmpty() && target.startsWith("$offer-") -> 1
            else -> 2
        }
    }

    private fun offerKindRank(offer: SubtitleEntry): Int {
        val kinds = SubtitleKindRules.of(offer.label, offer.url)
        return when {
            SubtitleKindRules.SDH in kinds -> 0
            SubtitleKindRules.FORCED in kinds -> 2
            SubtitleKindRules.COMMENTARY in kinds -> 3
            SubtitleKindRules.MT in kinds -> 4
            else -> 1
        }
    }

    /**
     * The language's two-letter stem, lowercased: "en", "en-US" and "English"
     * all read as "en". Null for a blank or single-letter tag, which cannot be
     * compared meaningfully.
     */
    private fun languagePrefix(raw: String?): String? =
        raw?.trim()?.lowercase()?.take(2)?.takeIf { it.length == 2 && it.all(Char::isLetter) }
}
