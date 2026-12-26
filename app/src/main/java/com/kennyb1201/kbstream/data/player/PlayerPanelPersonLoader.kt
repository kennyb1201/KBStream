package com.kennyb1201.kbstream.data.player

import android.content.Context
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.tmdb.TmdbPersonCredit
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

/** One ranked known-for candidate, kept with its id so any current title can be excluded. */
internal data class PlayerPanelKnownForCandidate(
    val tmdbId: Int,
    val title: String
)

internal const val MAX_PANEL_PERSON_KNOWN_FOR = 3

/**
 * Actor Batch H5 (Player A3 remainder): the cache stores the ranked candidate
 * pool, never a card already filtered for one playback title. The current
 * title is removed here, at read time, in every slot, so reusing a cached card
 * on another title can never leak that title back into Known for.
 */
internal fun knownForExcluding(
    candidates: List<PlayerPanelKnownForCandidate>,
    currentTitleId: Int?,
    currentTitleName: String?
): List<String> {
    val currentName = currentTitleName?.trim()?.takeIf { it.isNotBlank() }
    return candidates.asSequence()
        .filterNot { candidate ->
            (currentTitleId != null && candidate.tmdbId == currentTitleId) ||
                (currentName != null && candidate.title.equals(currentName, ignoreCase = true))
        }
        .map { it.title }
        .distinct()
        .take(MAX_PANEL_PERSON_KNOWN_FOR)
        .toList()
}

/** Process-session cache so re-focusing a person is instant and fetch-free. */
object PlayerPanelPersonStore {
    private const val MAX_ENTRIES = 64

    private data class Key(
        val personId: Int,
        val profileId: String,
        val kidsMaxAge: Int?,
        val language: String
    )

    private data class CachedPerson(
        val card: PlayerPanelPersonCard,
        val knownForCandidates: List<PlayerPanelKnownForCandidate>
    )

    private val entries = object : LinkedHashMap<Key, CachedPerson>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, CachedPerson>) =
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
    fun get(
        personId: Int,
        scope: PlayerPanelPersonScope = PlayerPanelPersonScope("", null, ""),
        currentTitleId: Int? = null,
        currentTitleName: String? = null
    ): PlayerPanelPersonCard? {
        val cached = entries[Key(personId, scope.profileId, scope.kidsMaxAge, scope.language)]
            ?: return null
        return cached.card.copy(
            knownFor = knownForExcluding(
                cached.knownForCandidates,
                currentTitleId,
                currentTitleName
            )
        )
    }

    @Synchronized
    fun put(
        card: PlayerPanelPersonCard,
        scope: PlayerPanelPersonScope = PlayerPanelPersonScope("", null, ""),
        knownForCandidates: List<PlayerPanelKnownForCandidate> = emptyList()
    ) {
        val candidates = knownForCandidates.ifEmpty {
            card.knownFor.map { title -> PlayerPanelKnownForCandidate(0, title) }
        }
        entries[Key(card.personId, scope.profileId, scope.kidsMaxAge, scope.language)] =
            CachedPerson(card, candidates)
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
 * switch repaints. Actor Batch H5: the cached candidates are filtered for the
 * current title on every read, not once when the card was first cached.
 */
suspend fun loadPlayerPanelPersonCard(
    repository: TmdbRepository,
    personId: Int,
    currentTitleId: Int? = null,
    currentTitleName: String? = null,
    context: Context? = null
): PlayerPanelPersonCard? {
    val scope = PlayerPanelPersonStore.scope(context)
    PlayerPanelPersonStore.get(personId, scope, currentTitleId, currentTitleName)?.let { return it }
    val person = runCatching { repository.getPerson(personId) }.getOrNull() ?: return null
    val candidates = (person.combinedCredits?.cast.orEmpty() + person.combinedCredits?.crew.orEmpty())
        .mapNotNull { credit: TmdbPersonCredit ->
            val title = (credit.title ?: credit.name)?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            credit to title
        }
        .sortedWith(
            compareByDescending<Pair<TmdbPersonCredit, String>> { it.first.popularity ?: 0.0 }
                .thenByDescending { it.first.voteCount ?: 0 }
        )
        // Keep one extra candidate: excluding the playing title must still
        // leave three known-for titles for every possible current title.
        .map { (credit, title) -> PlayerPanelKnownForCandidate(credit.id, title) }
        .distinctBy { it.title }
        .take(MAX_PANEL_PERSON_KNOWN_FOR + 1)
    val card = PlayerPanelPersonCard(
        personId = personId,
        name = person.name,
        role = null,
        knownFor = knownForExcluding(candidates, currentTitleId, currentTitleName),
        bio = boundedPersonBio(person.biography),
        meta = runCatching { person.metaLine() }.getOrNull()?.takeIf { it.isNotBlank() }
    )
    PlayerPanelPersonStore.put(
        card = card,
        scope = scope,
        knownForCandidates = candidates
    )
    return PlayerPanelPersonStore.get(personId, scope, currentTitleId, currentTitleName) ?: card
}
