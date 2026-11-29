package com.kennyb1201.kbstream.data.mal

/**
 * The pure rules a MAL list write obeys (spec 2026-11-29, F1).
 *
 * MAL is the one tracker whose vocabulary KBStream already speaks: its statuses
 * are `watching`, `completed`, `on_hold`, `dropped` and `plan_to_watch`, which is
 * why the read legs parse them without a translation table (`MalLegs.parseEntry`).
 * The write side is the same fact backwards - [statusFor] is an identity map -
 * and the only rule with a decision in it is [progressStatus].
 *
 * Pure, and beside the client rather than inside it: the values are what the
 * tests pin, and the client only carries them.
 */
internal object MalWriteRules {

    /** MAL's five statuses, spelled as MAL spells them. */
    private val MAL_STATUSES =
        setOf("watching", "completed", "on_hold", "dropped", "plan_to_watch")

    /**
     * KBStream's title status → MAL's.
     *
     * The identity map, trimmed and lowercased: an unrecognised status answers
     * null, which means "send no status" - never a guess. That is what keeps this
     * leg from inventing a `plan_to_watch` for a status someone adds elsewhere.
     */
    fun statusFor(appStatus: String?): String? =
        appStatus?.trim()?.lowercase()?.takeIf { it in MAL_STATUSES }

    /**
     * The status a progress write carries.
     *
     * Reaching the episode total completes the title; anything short of it keeps
     * the entry `watching`. A show whose total is unknown (a continuing series, a
     * title with no metadata) is never completed because its count was missing -
     * the same rule AniList's and Kitsu's legs apply, in MAL's spelling.
     *
     * MAL has no separate "add to list": the progress PATCH creates the entry
     * when the viewer has none, so a first episode needs no existence check.
     */
    fun progressStatus(progress: Int, totalEpisodes: Int?): String {
        val total = totalEpisodes ?: return "watching"
        if (total <= 0) return "watching"
        return if (progress >= total) "completed" else "watching"
    }
}
