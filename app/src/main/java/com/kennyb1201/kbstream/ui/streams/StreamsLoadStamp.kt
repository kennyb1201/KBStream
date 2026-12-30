package com.kennyb1201.kbstream.ui.streams

/**
 * SourcePicker Batch C1/C2: what makes a retained picker load safe to reuse.
 *
 * The load-skip key used to be the target alone (`contentType:streamId`), so
 * changing the profile, app language, ranker settings, enabled add-on set,
 * badge pack or TorBox key, or simply coming back to the picker after the
 * repository's two-minute link-freshness bound, painted the old answer as if
 * it were current. The stamp names every input that changes what the picker
 * should paint; the age bound makes the retained list expire on the same order
 * as the repository's `STREAMS_CACHE_TTL_MS`.
 */
internal object StreamsLoadStamp {

    /**
     * C2: named link-freshness bound (matching the repository's 2-minute TTL).
     * A retained list at or past this age is never painted as current.
     */
    const val MAX_AGE_MS = 2 * 60 * 1000L

    /** Stable, credential-free stamp for every paint input (C1). */
    fun of(
        profileId: String,
        appLanguage: String,
        contentLanguage: String,
        useRanker: Boolean,
        dvCompatMode: Int,
        cachedOnly: Boolean,
        cloudRows: Boolean,
        autoPlayQuality: Int,
        bingeGroupPrefer: Boolean,
        bingeGroupReuse: Boolean,
        preferredAudioLanguage: String,
        preferredSubtitleLanguage: String,
        preferDescriptiveAudio: Boolean,
        enabledAddons: String,
        badgePack: String,
        torboxKeyPresent: Boolean,
        // Batch D4: the ranker's DV verdict also reads these two display facts;
        // a learned passthrough failure must invalidate a retained picker list.
        dvDisplaySupports: Boolean = true,
        dvPassthroughFailedAt: Long = 0L
    ): String = listOf(
        "profile=$profileId",
        "language=$appLanguage",
        "contentLanguage=$contentLanguage",
        "ranker=$useRanker",
        "dvCompat=$dvCompatMode",
        "dvDisplay=$dvDisplaySupports",
        "dvFailedAt=$dvPassthroughFailedAt",
        "cachedOnly=$cachedOnly",
        "cloudRows=$cloudRows",
        "autoPlayQuality=$autoPlayQuality",
        "bingePrefer=$bingeGroupPrefer",
        "bingeReuse=$bingeGroupReuse",
        "preferredAudio=$preferredAudioLanguage",
        "preferredSubtitle=$preferredSubtitleLanguage",
        "descriptiveAudio=$preferDescriptiveAudio",
        "addons=$enabledAddons",
        "badgePack=$badgePack",
        "torboxKey=$torboxKeyPresent"
    ).joinToString("|")

    /**
     * True only when the retained state is for this exact target, was fetched
     * under this exact stamp, and is younger than [maxAgeMs]. Unchanged inputs
     * still skip; any changed input or an expired/unknown timestamp reloads.
     */
    fun canReuse(
        targetKey: String,
        loadedKey: String?,
        loadedStamp: String?,
        currentStamp: String,
        loadedAtMs: Long,
        nowMs: Long,
        maxAgeMs: Long = MAX_AGE_MS
    ): Boolean {
        if (loadedKey != targetKey) return false
        if (loadedStamp == null || loadedStamp != currentStamp) return false
        if (loadedAtMs <= 0L) return false
        val ageMs = nowMs - loadedAtMs
        return ageMs in 0 until maxAgeMs
    }
}
