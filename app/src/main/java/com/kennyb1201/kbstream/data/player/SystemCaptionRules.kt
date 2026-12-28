package com.kennyb1201.kbstream.data.player

/**
 * Pure mappings for system caption settings and descriptive-audio selection
 * (Batch M, fifth sweep). Android's CaptioningManager is read by the UI layer;
 * the rules here stay JVM-testable.
 */
object SystemCaptionRules {

    /** CaptioningManager font scale -> 0 small / 1 normal / 2 large / 3 XL. */
    fun sizeIndexFor(fontScale: Float): Int = when {
        fontScale <= 0.85f -> 0
        fontScale >= 1.6f -> 3
        fontScale >= 1.25f -> 2
        else -> 1
    }

    /**
     * CaptionStyle edge type -> the app's edge step (0 none, 1 outline,
     * 2 shadow). Android's values are EDGE_TYPE_NONE=0, OUTLINE=1,
     * DROP_SHADOW=2, RAISED=3, DEPRESSED=4: raised/depressed are outlined
     * glyph treatments, not backgrounds.
     */
    fun edgeIndexFor(edgeType: Int): Int = when (edgeType) {
        1, 3, 4 -> 1
        2 -> 2
        else -> 0
    }

    /**
     * CaptionStyle edge type -> a sensible background step when the platform
     * did not expose an explicit background colour.
     */
    fun backgroundIndexFor(edgeType: Int): Int = when (edgeType) {
        0 -> 0
        1, 2, 3, 4 -> 1
        else -> 0
    }

    /**
     * Android's accessibility_captioning_typeface values -> 0 default,
     * 1 serif, 2 mono. 1 is monospace, 2 is serif; casual (3) falls back to
     * the default preset rather than inventing a face the app does not ship.
     */
    fun typefaceIndexFor(systemValue: Int): Int = when (systemValue) {
        2 -> 1
        1 -> 2
        else -> 0
    }

    /**
     * Choose the audio track index among MAIN audio tracks only (Batch G4).
     * Language rules always outrank the descriptive-audio preference: an
     * AD/commentary track never auto-arms, even when preferDescriptive is set
     * (the setting can still taint/allow a manual pick elsewhere). The first
     * matching-language main track wins; commentary-only and AD-only files
     * answer null so the caller keeps its default/honest-none path. A manual
     * pick (remembered signature or explicit selection) is handled by the
     * caller before this rule runs.
     */
    fun preferredAudioIndex(
        languages: List<String?>,
        labels: List<String?>,
        preferredLanguage: String,
        @Suppress("UNUSED_PARAMETER") preferDescriptive: Boolean,
        matches: (String?, String) -> Boolean = { tag, want ->
            tag != null && tag.equals(want, ignoreCase = true)
        }
    ): Int? {
        if (languages.isEmpty() || preferredLanguage.isBlank()) return null
        val langMatches = languages.indices.filter { i ->
            isMainAudioLabel(labels.getOrNull(i)) &&
                matches(languages[i], preferredLanguage)
        }
        if (langMatches.isEmpty()) return null
        return langMatches.firstOrNull()
    }

    /** Labels that mark an audio-description track. */
    fun isDescriptiveLabel(label: String?): Boolean {
        val words = label?.lowercase()
            ?.split(' ', '-', '_', '(', ')', '[', ']', ',', ':', '|', '/')
            ?: return false
        return words.any { it == "descriptive" || it == "description" || it == "ad" } ||
            label?.lowercase()?.contains("audio description") == true
    }

    /** Labels that mark a commentary audio track (Batch G4 fence). */
    fun isCommentaryLabel(label: String?): Boolean {
        val lower = label?.lowercase() ?: return false
        val words = lower.split(' ', '-', '_', '(', ')', '[', ']', ',', ':', '|', '/')
        return words.any { it == "commentary" || it == "commentaries" } ||
            lower.contains("director's commentary") ||
            lower.contains("directors commentary")
    }

    /** Main audio only: neither commentary nor audio-description (G4). */
    fun isMainAudioLabel(label: String?): Boolean =
        !isDescriptiveLabel(label) && !isCommentaryLabel(label)
}
