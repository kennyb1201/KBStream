package com.kennyb1201.kbstream.data.iptv

import com.kennyb1201.kbstream.data.format.DateFormats

/**
 * What Playlist Setup says about the guide's freshness, in the one screen that
 * already owns IMPORT GUIDE.
 *
 * The field complaint behind it is not "the guide went stale" but "nothing said
 * so": a background pass that imported nothing, or one source that kept failing
 * while its siblings kept the window ahead, only ever appeared in logcat. The
 * viewer found out by opening the guide and seeing nothing. So the two facts a
 * person can act on are published here — which source last succeeded and when,
 * and whether the background refresh has given up — next to the button that
 * fixes both.
 *
 * No push notification and no Home banner: the recovery is a button on this
 * screen, so this is where the state belongs.
 */
internal data class GuideRefreshStatus(
    /** Newest program end the live guide holds; null when it holds none. */
    val endsAtMs: Long? = null,
    /** The source that imported most recently, by URL, or null for none. */
    val lastGoodSource: String? = null,
    /** When [lastGoodSource] imported, epoch millis; null for never. */
    val lastGoodAtMs: Long? = null,
    /** Whether the background refresh has hit its run of empty passes. */
    val failing: Boolean = false,
    /** Typed storage reason (`reserve`, `sqlite-full`) when the last pass failed storage. */
    val storageFailure: String? = null,
    /** How many guide sources this profile has configured. */
    val sourceCount: Int = 0,
    /**
     * Per-source last-landed stamps for the CONFIGURED sources only.
     *
     * Batch B5: a removed source's stamp stays in the store as history until
     * the next cleanup, so the headline line must pick from this filtered map
     * rather than from every stamp the profile ever recorded.
     */
    val sourceStamps: Map<String, Long> = emptyMap()
) {

    /**
     * The per-source last-good line, e.g.
     *
     *     Guide last imported from epg.kanya.io/us/guide.xml.gz Oct 25, 12:04 PM
     *
     * Empty when the profile has no guide sources (there is nothing to say) and
     * when no import has ever landed here ("not imported on this device yet" on
     * a profile that HAS sources — the difference between a profile nobody
     * configured and a device that never fetched).
     */
    fun lastGoodLabel(use24Hour: Boolean): String = when {
        sourceCount == 0 -> ""
        lastGoodSource.isNullOrBlank() || lastGoodAtMs == null || lastGoodAtMs <= 0L ->
            IptvText.refreshNotImported()
        else -> {
            val label = sourceLabel(lastGoodSource)
            if (label.isBlank()) ""
            else IptvText.refreshLastImported(
                label,
                DateFormats.time(lastGoodAtMs, DateFormats.monthDayClock(use24Hour))
            )
        }
    }

    /** The [sourceLabel] of the last good source, or blank when there is none. */
    fun sourceLabel(): String = lastGoodSource?.let(::sourceLabel) ?: ""

    /**
     * The per-source status line, reusing [lastGoodLabel]'s existing copy. A
     * source that has not landed on this device yet reports the same honest
     * "not imported" line as the headline.
     */
    fun sourceStatusLabel(url: String, use24Hour: Boolean): String =
        GuideRefreshStatus(
            sourceCount = 1,
            lastGoodSource = url,
            lastGoodAtMs = sourceStamps[url] ?: sourceStamps.entries
                .firstOrNull { (key, _) -> key.trim().equals(url.trim(), ignoreCase = true) }
                ?.value
                ?: 0L
        ).lastGoodLabel(use24Hour)

    companion object {
        /**
         * The "refresh is failing" state, shown in the danger colour beside the
         * IMPORT GUIDE button.
         *
         * "IMPORT GUIDE retries now" is the actionable half on purpose: the
         * button forces a fresh fetch and skips the stall cooldown, so it is
         * genuinely the recovery rather than a repeat of what just failed.
         */
        val FAILING_LABEL: String get() = IptvText.refreshFailing()

        /** Reuses the existing storage-failure copy with the typed reason. */
        fun failureLabel(reason: String?): String =
            if (reason.isNullOrBlank()) FAILING_LABEL
            else IptvText.importStorageFailed(reason)

        /**
         * The URL as much of it as a setup row can show: the HOST ONLY.
         *
         * Batch A1: scheme, userinfo, path, query and fragment are all dropped.
         * Xtream-style providers carry the account's username and password in
         * the `/live/<user>/<pass>/` path or the query string, so the path is
         * credential material too. The host is the one safe label every setup
         * paint (rows, subtitle, refresh status, confirm copy) reuses, and the
         * length is capped so it cannot push other text off a row.
         */
        fun sourceLabel(url: String): String {
            val trimmed = url.trim()
            if (trimmed.equals(XumoGuide.SOURCE_KEY, ignoreCase = true)) return IptvText.freeTvName()
            // Batch G4: a local imported file is named by its safe file label.
            if (IptvLocalImportRules.isLocalKey(trimmed)) {
                return IptvLocalImportRules.labelOf(trimmed).take(SOURCE_LABEL_MAX_CHARS)
            }
            val bare = trimmed.substringAfter("://", missingDelimiterValue = trimmed)
            val authority = bare.substringBefore('/').substringBefore('?').substringBefore('#')
            // `user:pass@host` - the credentials are not part of the host.
            val host = authority.substringAfterLast('@').trim()
            return host.take(SOURCE_LABEL_MAX_CHARS)
        }

        /** Capped length of a [sourceLabel]; visible for the tests that pin it. */
        internal const val SOURCE_LABEL_MAX_CHARS = 56
    }
}
