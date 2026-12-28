package com.kennyb1201.kbstream.data.player

/**
 * Batch G: the viewer's hearing-impaired subtitle preference.
 *
 * The default is [PREFER_REGULAR]: SDH is opt-in, not an automatic upgrade.
 * [PREFER_SDH] is the explicit opt-in, and [NONE] leaves the two honest kinds
 * equal (file order decides). Forced tracks never win over a regular track
 * under any of the three.
 *
 * Stored as a short string so it syncs as a primitive profile preference like
 * the subtitle language and mode. Unknown values degrade to the default.
 */
object HearingPreferenceRules {

    const val PREFER_SDH = "prefer_sdh"
    const val PREFER_REGULAR = "prefer_regular"
    const val NONE = "none"

    const val DEFAULT = PREFER_REGULAR

    /** The settings row/choices. Copy debt is named into Batch I. */
    val OPTIONS: List<Pair<String, String>> = listOf(
        "Prefer SDH" to PREFER_SDH,
        "Prefer regular" to PREFER_REGULAR,
        "None" to NONE
    )

    fun normalize(value: String?): String = when (value?.trim()?.lowercase().orEmpty()) {
        PREFER_SDH, "sdh", "prefer-sdh" -> PREFER_SDH
        PREFER_REGULAR, "regular", "prefer-regular" -> PREFER_REGULAR
        NONE, "off", "auto" -> NONE
        else -> DEFAULT
    }

    fun prefersSdh(value: String?): Boolean = normalize(value) == PREFER_SDH

    fun prefersRegular(value: String?): Boolean = normalize(value) == PREFER_REGULAR

    fun label(value: String?): String {
        val normalized = normalize(value)
        return OPTIONS.firstOrNull { it.second == normalized }?.first ?: "Prefer regular"
    }
}
