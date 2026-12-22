package com.kennyb1201.kbstream.data.player

import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.metaLine

/** Process-session cache so re-focusing a person is instant and fetch-free. */
object PlayerPanelPersonStore {
    private const val MAX_ENTRIES = 64
    private val entries = object : LinkedHashMap<Int, PlayerPanelPersonCard>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, PlayerPanelPersonCard>) =
            size > MAX_ENTRIES
    }

    @Synchronized
    fun get(personId: Int): PlayerPanelPersonCard? = entries[personId]

    @Synchronized
    fun put(card: PlayerPanelPersonCard) {
        entries[card.personId] = card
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
 */
suspend fun loadPlayerPanelPersonCard(
    repository: TmdbRepository,
    personId: Int,
    currentTitleId: Int? = null,
    currentTitleName: String? = null
): PlayerPanelPersonCard? {
    PlayerPanelPersonStore.get(personId)?.let { return it }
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
    PlayerPanelPersonStore.put(card)
    return card
}

