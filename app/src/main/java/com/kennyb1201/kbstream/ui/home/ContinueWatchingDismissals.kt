package com.kennyb1201.kbstream.ui.home

/**
 * What a card's dismissals say about it on this publish.
 *
 * The rule used to be one key per dismissal ([upNextShowKey]) checked against
 * one key per card, so a card carrying an id flavor the dismissal was not
 * recorded under passed straight through. A next-up card is REBUILT from the
 * kept completed-episode rows on every Home build, and those rows can carry
 * the other flavor, so "Remove from Continue Watching" did not hold for
 * exactly the cards it was needed for. [upNextDismissalKeys] is both sides
 * now: the write records every strong key the card knows, and this checks the
 * card's keys against the stored set.
 */
internal enum class ContinueWatchingDismissalOutcome {

    /** No stored dismissal matched: the card is untouched. */
    NONE,

    /** A dismissal matched and is newer than the card: the card stays off. */
    HIDDEN,

    /**
     * A dismissal matched but the card carries watch activity newer than it:
     * the card comes back and every matched key was cleared, so a second
     * rebuild is not filtered again.
     */
    REARMED
}

/**
 * Decides one card against the stored dismissals, clearing it when the
 * dismissal is superseded.
 *
 * [dismissalKeys] is the card's own key set ([upNextDismissalKeys]) - never a
 * single key, so a dismissal recorded under one id flavor still matches a card
 * built under another. When more than one key matches (a dismissal written
 * after this rule learns both forms, or a pre-fix single-key dismissal next to
 * a newer one) the NEWEST timestamp decides: the card is fresh only if it is
 * newer than every dismissal aimed at it, which is the rule the single-key
 * lookup already applied.
 *
 * Re-arming clears ALL matched keys, not just the newest: leaving the older
 * one behind would re-hide the card on the very next rebuild - the bug this is
 * fixing, one publish later.
 */
internal fun continueWatchingDismissalOutcome(
    dismissalKeys: Set<String>,
    dismissals: MutableMap<String, Long>,
    recencyTimestamp: Long,
    onRearm: (Set<String>) -> Unit = {},
    onMigrate: (fromKey: String, toKey: String, dismissedAt: Long) -> Unit = { _, _, _ -> }
): ContinueWatchingDismissalOutcome {

    if (dismissalKeys.isEmpty() || dismissals.isEmpty()) {
        return ContinueWatchingDismissalOutcome.NONE
    }

    var newestDismissedAt =
        Long.MIN_VALUE

    var matchedAny =
        false

    val matchedKeys =
        ArrayList<String>(dismissalKeys.size)

    for (key in dismissalKeys) {

        var dismissedAt = dismissals[key]
        if (dismissedAt == null) {
            // Batch C5: migrate a stored pre-namespace bare key only when this
            // card proves its TMDB namespace (the namespaced key is this
            // card's own `...:tmdb:<n>` key). A bare key is never matched to
            // simkl/tvdb/trakt numeric namespaces, so a colliding twin stays
            // untouched.
            val legacy = legacyBareKeyForTmdbKey(key)
            if (legacy != null) {
                val legacyAt = dismissals[legacy]
                val typeLegacy = legacyTypeUnknownTwin(legacy)
                val legacyUnknownAt =
                    typeLegacy?.let { unknownKey -> dismissals[unknownKey] }
                val migratedFrom = when {
                    legacyAt != null -> legacy
                    legacyUnknownAt != null -> typeLegacy
                    else -> null
                }
                val migratedAt = legacyAt ?: legacyUnknownAt
                if (migratedFrom != null && migratedAt != null) {
                    dismissals.remove(migratedFrom)
                    val existing = dismissals[key] ?: 0L
                    if (migratedAt > existing) dismissals[key] = migratedAt
                    dismissedAt = maxOf(existing, migratedAt)
                    onMigrate(migratedFrom, key, migratedAt)
                } else {
                    dismissedAt = null
                }
            } else {
                dismissedAt = null
            }
        }
        if (dismissedAt == null) continue

        matchedAny = true

        matchedKeys.add(key)

        if (dismissedAt > newestDismissedAt) {
            newestDismissedAt = dismissedAt
        }
    }

    if (!matchedAny) {
        return ContinueWatchingDismissalOutcome.NONE
    }

    if (recencyTimestamp <= newestDismissedAt) {
        return ContinueWatchingDismissalOutcome.HIDDEN
    }

    matchedKeys.forEach { key -> dismissals.remove(key) }
    // Batch C1: tell the caller which keys were cleared so a re-arm tombstone
    // can travel to sibling devices and survive their older dismissal blob.
    onRearm(matchedKeys.toSet())

    return ContinueWatchingDismissalOutcome.REARMED
}

/**
 * Batch C5: the pre-namespace bare key a namespaced TMDB key can migrate
 * from. Only a canonical TMDB parent key maps; simkl/tvdb/trakt keys never do.
 */
internal fun legacyBareKeyForTmdbKey(key: String): String? {
    val parts = key.split(':')
    if (parts.size != 4 || parts[0] != "parent") return null
    if (parts[2] != "tmdb") return null
    val type = parts[1].takeIf { it == "series" || it == "movie" } ?: return null
    val id = parts[3].takeIf { it.isNotBlank() && it.all(Char::isDigit) } ?: return null
    return "parent:$type:$id"
}

/** Old type-unknown keys defaulted to series (Batch A3) and may migrate too. */
internal fun legacyTypeUnknownTwin(bareKey: String): String? {
    val parts = bareKey.split(':')
    if (parts.size != 3 || parts[0] != "parent" || parts[1] != "series") return null
    return "parent:unknown:${parts[2]}"
}
