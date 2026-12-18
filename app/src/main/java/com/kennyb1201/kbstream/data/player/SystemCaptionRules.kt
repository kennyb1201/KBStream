package com.kennyb1201.kbstream.data.player

/**
 * Pure mappings for system caption settings and descriptive-audio selection
 * (Batch M, fifth sweep). Android's CaptioningManager is read by the UI layer;
 * the rules here stay JVM-testable.
 */
object SystemCaptionRules {

    /** CaptioningManager font scale -> the app's 0 small / 1 normal / 2 large step. */
    fun sizeIndexFor(fontScale: Float): Int = when {
        fontScale <= 0.85f -> 0
        fontScale >= 1.25f -> 2
        else -> 1
    }

    /** CaptioningManager edge type -> the app's background step (0 none, 1 semi, 2 solid). */
    fun backgroundIndexFor(edgeType: Int): Int = when (edgeType) {
        0 -> 0
        1 -> 2
        else -> 1
    }

    /**
     * Choose the audio track index. Language rules always outrank the
     * descriptive-audio preference: a matching-language AD track wins only
     * when one exists; otherwise the first matching-language track wins. A
     * manual pick (remembered signature or explicit selection) is handled by
     * the caller before this rule runs.
     */
    fun preferredAudioIndex(
        languages: List<String?>,
        labels: List<String?>,
        preferredLanguage: String,
        preferDescriptive: Boolean,
        matches: (String?, String) -> Boolean = { tag, want ->
            tag != null && tag.equals(want, ignoreCase = true)
        }
    ): Int? {
        if (languages.isEmpty()) return null
        val langMatches = languages.indices.filter { i ->
            matches(languages[i], preferredLanguage)
        }
        val pool = if (langMatches.isNotEmpty()) langMatches else languages.indices.toList()
        if (preferDescriptive) {
            val ad = pool.firstOrNull { i -> isDescriptiveLabel(labels.getOrNull(i)) }
            if (ad != null) return ad
        }
        return pool.firstOrNull()
    }

    /** Labels that mark an audio-description track. */
    fun isDescriptiveLabel(label: String?): Boolean {
        val words = label?.lowercase()?.split(' ', '-', '_', '(', ')', ',') ?: return false
        return words.any { it == "descriptive" || it == "description" || it == "ad" || it == "sdh" && false } ||
            label?.lowercase()?.contains("audio description") == true
    }
}
