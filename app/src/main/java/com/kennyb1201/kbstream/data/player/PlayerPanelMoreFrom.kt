package com.kennyb1201.kbstream.data.player

import com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.tmdb.TmdbPersonCredit
import com.kennyb1201.kbstream.data.tmdb.TmdbPersonDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.ui.actor.eligibleCredits
import com.kennyb1201.kbstream.ui.actor.filmographyDate
import com.kennyb1201.kbstream.ui.actor.filmographyRanking
import com.kennyb1201.kbstream.ui.actor.filmographyTitle
import java.util.Comparator
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

internal const val MAX_MORE_FROM_PEOPLE = 6
internal const val MAX_MORE_FROM_TITLES = 12

/** Writer-family jobs the current writer's other titles may come from. */
private val WRITING_FAMILY_JOBS = setOf(
    "writer",
    "screenplay",
    "story",
    "screenstory",
    "teleplay",
    "story by",
    "screenplay by",
    "written by"
)

internal data class MoreFromPerson(
    val id: Int,
    val name: String,
    val isDirector: Boolean,
    val isWriter: Boolean
)

internal data class MoreFromTitleIdentity(
    val mediaType: String,
    val tmdbId: Int? = null,
    val titleName: String? = null
)

/**
 * Director/writer people from the panel crew, deduped by person id in crew
 * order and capped as whole people: a dropped person contributes no titles.
 */
internal fun selectMoreFromPeople(crew: List<PlayerPanelCrew>): List<MoreFromPerson> {
    val byId = LinkedHashMap<Int, MoreFromPerson>()
    for (member in crew) {
        if (member.id <= 0) continue
        val canonical = member.jobs.mapNotNull { canonicalPanelCrewJob(it) }
        val isDirector = canonical.any { it.equals("Director", ignoreCase = true) }
        val isWriter = canonical.any { it.equals("Writer", ignoreCase = true) }
        if (!isDirector && !isWriter) continue
        val existing = byId[member.id]
        byId[member.id] = if (existing == null) {
            MoreFromPerson(member.id, member.name.trim(), isDirector, isWriter)
        } else {
            existing.copy(
                name = existing.name.ifBlank { member.name.trim() },
                isDirector = existing.isDirector || isDirector,
                isWriter = existing.isWriter || isWriter
            )
        }
    }
    return byId.values.take(MAX_MORE_FROM_PEOPLE)
}

internal fun moreFromTitleIdentity(panel: PlayerPanelData): MoreFromTitleIdentity {
    val isMovie = panel.isMovie || panel.type.equals("movie", ignoreCase = true)
    return MoreFromTitleIdentity(
        mediaType = if (isMovie) "movie" else "tv",
        tmdbId = panel.tmdbId?.takeIf { it > 0 },
        titleName = panel.title?.trim()?.takeIf { it.isNotBlank() }
    )
}

/**
 * Pure More From selector: director-only / writer-only role scoping, current
 * title excluded by mediaType+id (name fallback only when id is unknown),
 * one tile per title with credit lines merged, ranked by the actor page's
 * filmography comparator and capped at 12 titles.
 */
internal fun selectMoreFromCrew(
    crew: List<PlayerPanelCrew>,
    fetchedPeople: Map<Int, TmdbPersonDetail>,
    current: MoreFromTitleIdentity,
    onlyShowLanguage: String? = null,
    hiddenTitleKeys: Set<String> = emptySet()
): List<PlayerPanelRecommendation> {
    val people = selectMoreFromPeople(crew)
    if (people.isEmpty()) return emptyList()

    val contributions = mutableListOf<MoreFromContribution>()
    for (person in people) {
        val detail = fetchedPeople[person.id] ?: continue
        val personName = detail.name.trim().ifBlank { person.name.trim() }
        if (personName.isBlank()) continue
        val credits = detail.combinedCredits?.crew.orEmpty().eligibleCredits()
        for (credit in credits) {
            val title = credit.filmographyTitle().trim()
            if (title.isBlank()) continue
            if (credit.matchesCurrentTitle(current)) continue
            if (!onlyShowLanguage.isNullOrBlank() && !credit.originalLanguage.equals(onlyShowLanguage, ignoreCase = true)) continue
            val creditType = if (credit.mediaType.equals("movie", ignoreCase = true)) "movie" else "series"
            if (hiddenTitleKeys.isNotEmpty() &&
                com.kennyb1201.kbstream.data.library.HiddenTitles.hides(
                    hiddenTitleKeys,
                    creditType,
                    title,
                    yearOf(credit.filmographyDate()),
                    "tmdb:${credit.id}"
                )
            ) continue
            val job = credit.job?.trim().orEmpty()
            val isDirectorCredit = person.isDirector && job.equals("Director", ignoreCase = true)
            val isWriterCredit = person.isWriter &&
                (job.lowercase(Locale.US) in WRITING_FAMILY_JOBS || isWriterFamilyJob(job))
            if (!isDirectorCredit && !isWriterCredit) continue
            contributions += MoreFromContribution(
                personId = person.id,
                personName = personName,
                credit = credit,
                isDirector = isDirectorCredit,
                isWriter = isWriterCredit
            )
        }
    }
    if (contributions.isEmpty()) return emptyList()

    val grouped = LinkedHashMap<String, MutableList<MoreFromContribution>>()
    for (contribution in contributions) {
        val key = contribution.credit.mediaType.orEmpty().lowercase(Locale.US) +
            ":" + contribution.credit.id
        grouped.getOrPut(key) { mutableListOf() }.add(contribution)
    }

    val ranking = filmographyRanking()
    val ranked = grouped.values.map { group ->
        val representative = group.map { it.credit }.sortedWith(ranking).first()
        val mergedCredits = ArrayList<PlayerPanelMoreFromCredit>()
        for (person in people) {
            val own = group.filter { it.personId == person.id }
            if (own.isEmpty()) continue
            val name = own.first().personName
            if (own.any { it.isDirector }) {
                mergedCredits += PlayerPanelMoreFromCredit(
                    personId = person.id,
                    personName = name,
                    isDirector = true
                )
            }
            if (own.any { it.isWriter }) {
                mergedCredits += PlayerPanelMoreFromCredit(
                    personId = person.id,
                    personName = name,
                    isWriter = true
                )
            }
        }
        RankedMoreFrom(
            recommendation = PlayerPanelRecommendation(
                id = representative.id,
                title = representative.filmographyTitle().trim(),
                mediaType = if (representative.mediaType.equals("movie", ignoreCase = true)) {
                    "movie"
                } else {
                    "series"
                },
                posterUrl = posterUrl(representative.posterPath),
                year = yearOf(representative.filmographyDate()),
                rating = representative.voteAverage?.takeIf { it > 0.0 },
                credits = mergedCredits
            ),
            representative = representative
        )
    }
    return ranked
        .sortedWith(
            Comparator<RankedMoreFrom> { a, b ->
                ranking.compare(a.representative, b.representative)
            }
        )
        .take(MAX_MORE_FROM_TITLES)
        .map { it.recommendation }
}

private data class MoreFromContribution(
    val personId: Int,
    val personName: String,
    val credit: TmdbPersonCredit,
    val isDirector: Boolean,
    val isWriter: Boolean
)

private data class RankedMoreFrom(
    val recommendation: PlayerPanelRecommendation,
    val representative: TmdbPersonCredit
)

private fun TmdbPersonCredit.matchesCurrentTitle(current: MoreFromTitleIdentity): Boolean {
    val media = mediaType?.trim()?.lowercase(Locale.US) ?: return false
    if (media != current.mediaType) return false
    val id = current.tmdbId?.takeIf { it > 0 }
    if (id != null) return this.id == id
    val currentName = current.titleName?.trim()?.takeIf { it.isNotBlank() } ?: return false
    return filmographyTitle().trim().equals(currentName, ignoreCase = true)
}

/**
 * Shared engine loader. The repository's [TmdbRepository.getPerson] applies
 * the active profile's kids ceiling and Hide Unreleased filtering to a copy at
 * the source; this loader never touches the person-card store, so a profile
 * switch re-derives the row.
 */
suspend fun loadMoreFromCrew(
    repository: TmdbRepository,
    panelData: PlayerPanelData,
    onlyShowLanguage: String? = null,
    hiddenTitleKeys: Set<String> = emptySet()
): List<PlayerPanelRecommendation> = loadMoreFromCrew(
    fetchPerson = { personId -> repository.getPerson(personId) },
    panelData = panelData,
    onlyShowLanguage = onlyShowLanguage,
    hiddenTitleKeys = hiddenTitleKeys
)

internal suspend fun loadMoreFromCrew(
    fetchPerson: suspend (Int) -> TmdbPersonDetail?,
    panelData: PlayerPanelData,
    onlyShowLanguage: String? = null,
    hiddenTitleKeys: Set<String> = emptySet()
): List<PlayerPanelRecommendation> {
    val people = selectMoreFromPeople(panelData.crew)
    if (people.isEmpty()) {
        traceMoreFrom(0, 0, "none")
        return emptyList()
    }
    val fetched: Map<Int, TmdbPersonDetail> = coroutineScope {
        people.map { person ->
            async(Dispatchers.IO) {
                runCatchingCancellable { fetchPerson(person.id) }
                    .getOrNull()
                    ?.let { person.id to it }
            }
        }.awaitAll().filterNotNull().toMap()
    }
    val titles = selectMoreFromCrew(
        crew = panelData.crew,
        fetchedPeople = fetched,
        current = moreFromTitleIdentity(panelData),
        onlyShowLanguage = onlyShowLanguage,
        hiddenTitleKeys = hiddenTitleKeys
    )
    val outcome = when {
        fetched.isEmpty() -> "failed"
        titles.isEmpty() -> "empty"
        else -> "ok"
    }
    traceMoreFrom(people.size, titles.size, outcome)
    return titles
}

private fun traceMoreFrom(people: Int, titles: Int, outcome: String) {
    val line = "PANEL_MORE_FROM: people=$people titles=$titles outcome=$outcome"
    PlaybackSessionTrace.note(line)
    runCatching { android.util.Log.i("KBStreamPanelMoreFrom", line) }
}
