package com.kennyb1201.kbstream.ui.history

/**
 * Batch I3: pure TalkBack descriptions for Continue Watching and History cards.
 *
 * Each element is announced once: the title, the (spoiler-masked) episode, the
 * resume position, time left and state. Callers pass already-localized labels
 * so this helper cannot leak an English word into es/de/ja.
 */
internal object HistoryTalkBack {

    fun join(vararg parts: String?): String =
        parts.asSequence()
            .mapNotNull { it?.trim()?.takeIf { value -> value.isNotEmpty() } }
            .distinct()
            .joinToString(", ")

    fun cardDescription(
        title: String,
        episodeLabel: String?,
        episodeTitle: String?,
        positionLabel: String?,
        timeLeftLabel: String?,
        stateLabel: String?,
        spoilerFree: Boolean
    ): String = join(
        title,
        episodeLabel,
        episodeTitle.takeUnless { spoilerFree },
        positionLabel,
        timeLeftLabel,
        stateLabel
    )

    fun historyEntryDescription(
        title: String,
        episodeLabel: String?,
        episodeTitle: String?,
        positionLabel: String?,
        timeLeftLabel: String?,
        dateLabel: String?,
        stateLabel: String?,
        spoilerFree: Boolean
    ): String = join(
        title,
        episodeLabel,
        episodeTitle.takeUnless { spoilerFree },
        positionLabel,
        timeLeftLabel,
        dateLabel,
        stateLabel
    )
}
