package com.kennyb1201.kbstream.data.player

import android.content.Context
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.metaLine

/**
 * Profile/kids/language scope for the focused-person card cache (Player A3).
 *
 * Person cards carry known-for titles and a language-dependent meta line, so
 * one person id alone is not a safe cache key: an adult card would paint on a
 * kids profile, and a card built in English would survive an app-language
 * switch. Every key includes all three facts.
 */
data class PlayerPanelPersonScope(
    val profileId: String,
    val kidsMaxAge: Int?,
    val language: String
)

/** Process-session cache so re-focusing a person is instant and fetch-free. */
object PlayerPanelPersonStore {
    private const val MAX_ENTRIES = 64

    private data class Key(
        val personId: Int,
        val profileId: String,
        val kidsMaxAge: Int?,
        val language: String
    )

    private val entries = object : LinkedHashMap<Key, PlayerPanelPersonCard>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, PlayerPanelPersonCard>) =
            size > MAX_ENTRIES
    }

    /** The active profile's cache scope, or a conservative global scope. */
    fun scope(context: Context?): PlayerPanelPersonScope {
        if (context == null) return PlayerPanelPersonScope("", null, "")
        val appContext = context.applicationContext ?: context
        val profileId = ProfileStorage.activeProfileId(appContext).orEmpty()
        val active = ProfileManager.activeProfile.value
            ?: ProfileManager.profiles.value.firstOrNull { it.id == profileId }
        return PlayerPanelPersonScope(
            profileId = profileId,
            kidsMaxAge = active?.kidsMaxAge,
            language = AppLanguage.selected(appContext)
        )
    }

    @Synchronized
    fun get(personId: Int, scope: PlayerPanelPersonScope = PlayerPanelPersonScope("", null, "")): PlayerPanelPersonCard? =
        entries[Key(personId, scope.profileId, scope.kidsMaxAge, scope.language)]

    @Synchronized
    fun put(card: PlayerPanelPersonCard, scope: PlayerPanelPersonScope = PlayerPanelPersonScope("", null, "")) {
        entries[Key(card.personId, scope.profileId, scope.kidsMaxAge, scope.language)] = card
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }
}

/** Batch D: one bounded bio snippet, sentence-safe, never over 280 chars. */
internal fun boundedPersonBio(raw: String?): String? {
    val clean = raw?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (clean.length <= 280) return clean
    val window = clean.take(281)
    val sentenceEnd = window.lastIndexOfAny(charArrayOf('.', '!', '?'))
    if (sentenceEnd >= 80) return window.take(sentenceEnd + 1).trim()
    val cutoff = window.lastIndexOf(' ')
    return clean.take(if (cutoff > 0) cutoff else 280).trimEnd() + "…"
}

/**
 * Batch D loader shared by both engines: `getPerson` is already memory-cached
 * and applies the kids ceiling to combined credits at the source. Known-for is
 * derived from combined credits, excluding the title playing now.
 *
 * Player A3: the cache is scoped by profile, kids ceiling and app language, so
 * a card built for an adult never shows on a kids profile and an app-language
 * switch repaints.
 */
suspend fun loadPlayerPanelPersonCard(
    repository: TmdbRepository,
    personId: Int,
    currentTitleId: Int? = null,
    currentTitleName: String? = null,
    context: Context? = null
): PlayerPanelPersonCard? {
    val scope = PlayerPanelPersonStore.scope(context)
    PlayerPanelPersonStore.get(personId, scope)?.let { return it }
    val person = runCatching { repository.getPerson(personId) }.getOrNull() ?: return null
    val credits = (person.combinedCredits?.cast.orEmpty() + person.combinedCredits?.crew.orEmpty())
        .filter { credit ->
            val title = (credit.title ?: credit.name)?.trim().orEmpty()
            title.isNotBlank() &&
                (currentTitleId == null || credit.id != currentTitleId) &&
                (currentTitleName.isNullOrBlank() || !title.equals(currentTitleName.trim(), ignoreCase = true))
        }
        .sortedWith(
            compareByDescending<com.kennyb1201.kbstream.data.tmdb.TmdbPersonCredit> { it.popularity ?: 0.0 }
                .thenByDescending { it.voteCount ?: 0 }
        )
        .mapNotNull { (it.title ?: it.name)?.trim()?.takeIf { s -> s.isNotBlank() } }
        .distinct()
        .take(3)
    val card = PlayerPanelPersonCard(
        personId = personId,
        name = person.name,
        role = null,
        knownFor = credits,
        bio = boundedPersonBio(person.biography),
        meta = runCatching { person.metaLine() }.getOrNull()?.takeIf { it.isNotBlank() }
    )
    PlayerPanelPersonStore.put(card, scope)
    return card
}
