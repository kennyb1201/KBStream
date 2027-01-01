package com.kennyb1201.kbstream.ui.detail

import com.kennyb1201.kbstream.data.tmdb.TmdbLanguage
import com.kennyb1201.kbstream.data.tmdb.TmdbReview

/**
 * G1: review bodies arrive with lightweight markup from TMDB/Trakt. The rail
 * paints plain text, so tags and bold markers must never leak into the card or
 * the full-review dialog. Spoiler bodies are still gated by the card itself;
 * this cleaner only removes markup syntax and keeps the words inside.
 */
internal fun cleanReviewText(raw: String): String {
    if (raw.isEmpty()) return raw
    var text = raw
        // Spoiler wrappers are formatting, never visible syntax.
        .replace(Regex("(?i)\\[spoiler(?:=[^\\]]*)?\\]"), "")
        .replace(Regex("(?i)\\[/spoiler\\]"), "")
        // Common BBCode/HTML emphasis wrappers.
        .replace(Regex("(?i)\\[/?(?:b|i|u|s|quote|url(?:=[^\\]]*)?)\\]"), "")
        .replace(Regex("(?i)</?(?:b|i|u|strong|em|blockquote)>"), "")
    // Paired **bold** becomes bold-free clean text; stray markers are dropped.
    text = text.replace(Regex("\\*\\*(.+?)\\*\\*"), "$1").replace("**", "")
    text = text.replace(Regex("__(.+?)__"), "$1").replace("__", "")
    return text
}

/** G2: true when the rail paints the labelled English fallback rows. */
internal fun reviewLanguageIsEnglishFallback(reviews: List<TmdbReview>): Boolean =
    reviews.any { it.language.equals("en", ignoreCase = true) }

/** A2: foreign language label when detection is confident and not the app language. */
internal fun reviewForeignLanguageLabel(
    review: TmdbReview,
    targetLanguage: String = TmdbLanguage.reviewLanguageCode()
): String? = ReviewLanguageRules.foreignLanguageLabel(review, targetLanguage)

/** G1: source attribution plus likes/replies, all carried by [TmdbReview]. */
internal fun reviewMetaParts(review: TmdbReview): List<String> {
    val parts = ArrayList<String>()
    val sources = ReviewRailRules.sourcesOf(review)
    if (sources.isNotEmpty()) parts += sources.joinToString(" · ")
    if (review.likes > 0) parts += "♥ ${review.likes}"
    if (review.replies > 0) parts += "↩ ${review.replies}"
    return parts
}
