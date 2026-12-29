package com.kennyb1201.kbstream.data.kb

import com.kennyb1201.kbstream.data.OrderedRailPublisher
import com.kennyb1201.kbstream.data.addon.AddonManager
import com.kennyb1201.kbstream.data.addon.AddonRepository
import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.crew.canonicalCrewJob
import com.kennyb1201.kbstream.data.crew.isWriterFamilyJob
import com.kennyb1201.kbstream.data.tmdb.TmdbCollectionPart
import com.kennyb1201.kbstream.data.tmdb.TmdbDiscoverItem
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.personCreditIdentityKey
import com.kennyb1201.kbstream.data.trakt.TraktListEntry
import com.kennyb1201.kbstream.data.trakt.fanartUrl
import com.kennyb1201.kbstream.data.trakt.posterUrl
import com.kennyb1201.kbstream.data.trakt.TraktListRefParser
import com.kennyb1201.kbstream.data.trakt.TraktRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext

/** One compile, not one per catalog item (see [MetaPreview.toContentItem]). */
private val YEAR_REGEX = Regex("\\b(?:19|20)\\d{2}\\b")

/** A full TMDB discover/list page: the source's answer that more may exist. */
private const val KB_RAIL_PAGE_SIZE = 20

/**
 * One folder load's answer: the rails that landed, plus whether EVERY source
 * failed (spec 2026-11-30, audit L4).
 *
 * [allSourcesFailed] is the one thing the rails cannot say. A failing source
 * degrades to no rail by design (see [KBContentLoader.loadFolderRails]), so a
 * fully-offline folder and a folder whose sources legitimately answered nothing
 * BOTH arrive with zero rails - and only the first is a load failure that
 * deserves the RETRY the folder's error card already carries. A source that
 * answered an empty list is not counted: an empty TMDB list is an empty folder,
 * not an outage.
 */
data class KBFolderRails(
    val rails: List<KBRail>,
    val allSourcesFailed: Boolean,
    /** Source labels whose read failed while other sources answered (F3/F6). */
    val failedSources: List<String> = emptyList()
)

/**
 * Loads the content behind KB folder sources and normalizes it to
 * [KBContentItem] rows. The two source providers map to:
 *
 *  - "tmdb": KB's TMDB catalog filter builder. [KBSource.tmdbSourceType]
 *    disambiguates DISCOVER (filters dict -> /discover), LIST (tmdbId ->
 *    /list/{id}), COLLECTION (tmdbId -> /collection/{id} parts), COMPANY and
 *    NETWORK (tmdbId -> with_companies / with_networks discover).
 *  - "addon": an installed Stremio addon catalog (addonId + catalogId + type).
 *  - "trakt": a Trakt user list, read through the account connected in
 *    Settings. The source names the list as a URL, a path, or a bare id (see
 *    [TraktListRefParser]); without a connected account it degrades to an
 *    empty rail like any other source that cannot answer.
 *
 * Any other provider degrades to an empty rail.
 *
 * All source kinds for a folder load in parallel; a failing source degrades
 * to an empty rail instead of failing the folder. Each rail is handed to the
 * caller's `onRail` the moment it is ready (see [loadFolderRails]), in the
 * folder's source order rather than the order the sources happen to finish.
 */
@Singleton
class KBContentLoader @Inject constructor(
    private val tmdbRepository: TmdbRepository,
    private val addonRepository: AddonRepository,
    private val traktRepository: TraktRepository,
    private val addonManager: AddonManager
) {

    companion object {
        private const val TMDB_POSTER_BASE = "https://image.tmdb.org/t/p/w500"
        private const val TMDB_BACKDROP_BASE = "https://image.tmdb.org/t/p/w1280"
        /** Bounded parallel source fan-out (Drilldowns G4). */
        const val SOURCE_FAN_OUT = 4
    }

    /**
     * Every source of a folder, in parallel, in the folder's source order.
     *
     * [onRail] is optional and, when given, is handed each rail as soon as that
     * rail's source has answered instead of leaving the whole folder behind the
     * slowest source. A folder is a fan-out over many kinds of source - TMDB
     * discover queries, TMDB lists, collections, addon catalogs - and those are
     * not uniformly fast: the one that runs last is routinely the one that
     * decided when anything appeared at all. Rails are announced in source
     * order (see [OrderedRailPublisher]), so a rail that is still loading never
     * lets a later one jump above it and shift the rows under the viewer, and a
     * source that comes back empty is stepped over without holding up the ones
     * behind it.
     */
    suspend fun loadFolderRails(
        folder: KBFolder,
        onRail: (suspend (rail: KBRail) -> Unit)? = null
    ): KBFolderRails =
        withContext(Dispatchers.IO) {
            val sources = dedupeSources(
                folder.sources.ifEmpty { folder.catalogSources.map { it.toSource() } }
            )
            // Rail source ids are Lazy keys on both layouts. Exports can carry
            // two distinct sources that share an explicit id; keep both rails
            // and give the later one a unique id so composition cannot throw
            // (Drilldowns A6).
            val usedRailIds = HashSet<String>()
            val sourceRailIds = sources.mapIndexed { index, source ->
                val base = source.id ?: "${folder.id}:$index"
                if (usedRailIds.add(base)) base else "$base#$index"
            }

            supervisorScope {
                val rails = arrayOfNulls<KBRail>(sources.size)
                // What each source DID, not just what it returned: a failure and
                // an empty answer both leave no rail, and the folder's copy
                // depends on telling them apart (see [KBFolderRails]).
                val outcomes = arrayOfNulls<KBSourceOutcome>(sources.size)
                val publisher = onRail?.let { announce ->
                    OrderedRailPublisher<KBRail>(sources.size) { _, rail -> announce(rail) }
                }
                // Sources are independent, but a folder can carry many: cap
                // the simultaneous fetch walk so one large export cannot fire
                // a burst of requests at once (Drilldowns G4). Rails still
                // publish as each source answers, before slower ones finish.
                val fanOut = Semaphore(permits = SOURCE_FAN_OUT)

                sources.mapIndexed { index, source ->
                    async {
                        val answer = fanOut.withPermit { loadSource(source) }
                        outcomes[index] =
                            if (answer is SourceAnswer.Failed) {
                                KBSourceOutcome.FAILED
                            } else {
                                KBSourceOutcome.LOADED
                            }
                        // One card per (type, id) before publish: repeated
                        // source answers and multi-role credits would otherwise
                        // repeat a keyed tile (Drilldowns A6), while keeping a
                        // same-id movie/series pair distinct.
                        val items = filterByHomeAvailability(answer.items)
                            .distinctBy { "${it.type.lowercase()}:${it.id}" }
                        if (items.isEmpty()) {
                            publisher?.report(index, null)
                        } else {
                            val rail = KBRail(
                                sourceId = sourceRailIds[index],
                                title = railTitleFor(source, folder.title),
                                providerLabel = source.providerLabel(),
                                items = items,
                                // Raw source page fullness, not the filtered item
                                // count (Drilldowns F1).
                                hasMore = answer.items.size >= KB_RAIL_PAGE_SIZE
                            )
                            rails[index] = rail
                            publisher?.report(index, rail)
                        }
                    }
                }
                    .awaitAll()

                KBFolderRails(
                    rails = rails.filterNotNull(),
                    allSourcesFailed = allKbSourcesFailed(outcomes.filterNotNull()),
                    failedSources = sources.filterIndexed { index, source ->
                        outcomes.getOrNull(index) == KBSourceOutcome.FAILED
                    }.map { source -> source.displayLabel() }
                )
            }
        }

    /**
     * Remove repeated sources inside a folder. Real exports (incl. the
     * davecollections builder) emit the SAME source twice for the two
     * sort directions — e.g. both "top 10 ... week" twin rows — and one
     * profile in the wild carried the same tmdbId twice per movie
     * collection folder (2,198 duplicate entries in one file). Duplicates
     * render as literally identical rails side by side, which reads as
     * "this collection isn't working". Key on every field that addresses
     * the content: provider + tmdb id/source type, addon id/catalog id,
     * plus name/title/sortBy/filters so differently-tuned
     * discover rows ("Recent" vs "Popular") stay distinct.
     */
    private fun dedupeSources(sources: List<KBSource>): List<KBSource> {
        if (sources.size < 2) return sources
        val seen = HashSet<String>()
        return sources.filter { source ->
            seen.add(
                buildString {
                    append(source.provider?.lowercase()).append('|')
                    append(source.tmdbSourceType?.uppercase()).append('|')
                    append(source.tmdbId).append('|')
                    append(source.addonId).append('|')
                    append(source.catalogId).append('|')
                    append(source.type?.lowercase()).append('|')
                    append(source.genre).append('|')
                    append(source.mediaType?.uppercase()).append('|')
                    append(source.name).append('|')
                    append(source.title).append('|')
                    append(source.sortBy).append('|')
                    append(source.sortHow).append('|')
                    append(source.filters)
                }
            )
        }
    }

    /**
     * Rail title matching Home's "AddonName · CatalogName" format, falling back
     * to the FOLDER's title before the add-on's name (spec 2026-11-30, F2.2).
     *
     * KB exports often omit source.name, which previously left addon rails
     * titled with the generic provider label ("Add-on"); those resolve the
     * addon manifest's catalog display name instead. What they fell back to
     * after THAT was the add-on's own name - and a folder built only from
     * `catalogSources` carries no name/title on its sources, so the add-on name
     * was the only title on a FOLLOW_LAYOUT page. [folderTitle] is the
     * collection's own name, and it now sits ahead of the add-on's.
     */
    private fun railTitleFor(source: KBSource, folderTitle: String): String {
        source.name?.takeIf { it.isNotBlank() }?.let { return it }
        source.title?.takeIf { it.isNotBlank() }?.let { return it }

        if (source.provider?.lowercase() != "addon") {
            return source.providerLabel()
        }

        val addonId = source.addonId
        val catalogId = source.catalogId
        val type = normalizeAddonType(source.type)

        val addon = addonId?.let { id ->
            addonManager
                .getInstalledAddons()
                .firstOrNull { it.id == id }
                ?.takeIf { installed -> installed.enabled }
        }
        val catalog = addon?.let { installed ->
            catalogId?.let { cid ->
                installed.catalogs.firstOrNull {
                    it.id == cid &&
                        (type == null || it.type.equals(type, ignoreCase = true))
                }
            }
        }

        // The order lives in one pure rule (see [kbAddonRailTitle]): source
        // name, source title, catalog name, the FOLDER title, the add-on name,
        // then the generic provider label.
        return kbAddonRailTitle(
            catalogName = catalog?.displayName,
            folderTitle = folderTitle,
            addonName = addon?.displayName,
            fallback = source.providerLabel()
        )
    }

    /**
     * The app-wide digital-release filter, applied to one rail's rows. Add-on
     * catalog pages carry IMDb/detail ids and TMDB discover rows carry a bare
     * TMDB id; [TmdbRepository.filterByHomeAvailabilityById] resolves either, so
     * a not-yet-at-home movie is hidden in a KB folder exactly as it is on a
     * Home rail. No-ops when the Settings switch is off.
     */
    private suspend fun filterByHomeAvailability(
        items: List<KBContentItem>
    ): List<KBContentItem> =
        tmdbRepository.filterByHomeAvailabilityById(
            items = items,
            id = { item -> item.id },
            type = { item -> item.type }
        )

    /**
     * One source's answer, with the failure arm kept apart from the empty one.
     *
     * `getOrDefault(emptyList())` used to collapse both into "no items", which
     * is what made a fully-offline folder report itself as an empty collection
     * (spec 2026-11-30, audit L4). An unknown provider or an unusable source
     * entry still reads as an EMPTY answer, not a failure: nothing threw.
     */
    private suspend fun loadSource(source: KBSource): SourceAnswer =
        runCatching {
            when (source.provider?.lowercase()) {
                "tmdb" -> loadTmdbSource(source)
                "addon" -> loadAddonSource(source)
                "trakt" -> loadTraktSource(source)
                else -> emptyList()
            }
        }.fold(
            onSuccess = { SourceAnswer.Loaded(it) },
            onFailure = { SourceAnswer.Failed }
        )

    // ------------------------------------------------------------------
    // TMDB sources
    // ------------------------------------------------------------------

    private suspend fun loadTmdbSource(source: KBSource): List<KBContentItem> {
        val mediaType = normalizeMediaType(source.mediaType)
        return when (source.tmdbSourceType?.uppercase()) {
            "LIST" ->
                source.tmdbId?.let { listId ->
                    tmdbRepository.getKBListItems(listId)?.map { it.toContentItem(null) }
                }

            "COLLECTION" ->
                source.tmdbId?.let { collectionId ->
                    tmdbRepository.getKBCollectionItems(collectionId)
                        ?.map { it.toContentItem() }
                }

            "COMPANY" ->
                source.tmdbId?.let { companyId ->
                    val filters = (source.filters ?: KBFilters())
                        .copy(withCompanies = companyId.toString())
                    tmdbRepository.discoverKB(
                        mediaType = mediaType ?: "movie",
                        sortBy = kbMostVotedSort(source.sortBy) ?: "popularity.desc",
                        filters = kbDiscoverFilters(source.sortBy, filters, mediaType)
                    )?.map { it.toContentItem(mediaType) }
                }

            "NETWORK" ->
                source.tmdbId?.let { networkId ->
                    val filters = (source.filters ?: KBFilters())
                        .copy(withNetworks = networkId.toString())
                    tmdbRepository.discoverKB(
                        mediaType = "tv",
                        sortBy = kbMostVotedSort(source.sortBy) ?: "popularity.desc",
                        filters = kbDiscoverFilters(source.sortBy, filters, "tv")
                    )?.map { it.toContentItem("tv") }
                }

            // PERSON = the person's acting credits; DIRECTOR = credits where
            // they crewed as "Director"; WRITER = crew jobs in the writing
            // family (Writer, Screenplay, Story). All come from the
            // combined_credits append on /person/{id}, ordered by popularity
            // like KB. WRITER was previously unmapped, so writer rails
            // from exported profiles came back empty.
            "PERSON", "DIRECTOR", "WRITER" ->
                source.tmdbId?.let { personId ->
                    tmdbRepository.getPerson(personId)?.let { person ->
                        val credits = person.combinedCredits ?: return@let emptyList()
                        val rows = when (source.tmdbSourceType?.uppercase()) {
                            "DIRECTOR" ->
                                credits.crew.filter { canonicalCrewJob(it.job) == "Director" }
                            "WRITER" ->
                                credits.crew.filter { isWriterFamilyJob(it.job) }
                            else -> credits.cast
                        }
                        // Actor Batch H5: one card per (canonical mediaType, id)
                        // like the Actor rails, so a multi-role/multi-job title
                        // never paints twice on a KB PERSON/DIRECTOR/WRITER rail.
                        rows
                            .sortedByDescending { it.popularity ?: 0.0 }
                            .distinctBy { it.personCreditIdentityKey() }
                            .map { it.toContentItem() }
                    }
                }

            // KB's default: DISCOVER — and any unknown/absent tmdbSourceType
            // with a filters dict behaves like discover too.
            else ->
                tmdbRepository.discoverKB(
                    mediaType = mediaType ?: "movie",
                    sortBy = kbMostVotedSort(source.sortBy) ?: "popularity.desc",
                    filters = kbDiscoverFilters(source.sortBy, source.filters, mediaType)
                )?.map { it.toContentItem(mediaType) }
        } ?: emptyList()
    }

    private fun TmdbDiscoverItem.toContentItem(mediaType: String?): KBContentItem {
        // Normalize to the app's item vocabulary: TMDB calls it "tv" but
        // every other source kind (addon, credits, collections) and
        // the rail-type display use "series". Without this, discover rails
        // showed "Tv" while addon rails showed "Series".
        val resolvedType = when (mediaType?.lowercase()) {
            "series", "show", "tv" -> "series"
            else -> mediaType?.lowercase() ?: inferMediaTypeFromDates()
        }
        return KBContentItem(
            id = id.toString(),
            type = resolvedType,
            title = title ?: name,
            posterUrl = posterPath?.takeIf { it.isNotBlank() }
                ?.let { TMDB_POSTER_BASE + it },
            backdropUrl = backdropPath?.takeIf { it.isNotBlank() }
                ?.let { TMDB_BACKDROP_BASE + it },
            year = releaseDate?.take(4)?.takeIf { it.isNotBlank() }
                ?: firstAirDate?.take(4)?.takeIf { it.isNotBlank() },
            rating = voteAverage,
            tmdbId = id,
            overview = null
        )
    }

    private fun TmdbDiscoverItem.inferMediaTypeFromDates(): String =
        if (firstAirDate != null) "series" else "movie"

    private fun com.kennyb1201.kbstream.data.tmdb.TmdbPersonCredit.toContentItem(): KBContentItem {
        val isTv = mediaType.equals("tv", ignoreCase = true) ||
            (title.isNullOrBlank() && !name.isNullOrBlank())
        return KBContentItem(
            id = id.toString(),
            type = if (isTv) "series" else "movie",
            title = title ?: name,
            posterUrl = posterPath?.takeIf { it.isNotBlank() }
                ?.let { TMDB_POSTER_BASE + it },
            backdropUrl = null,
            year = releaseDate?.take(4)?.takeIf { it.isNotBlank() }
                ?: firstAirDate?.take(4)?.takeIf { it.isNotBlank() },
            rating = voteAverage,
            tmdbId = id
        )
    }

    private fun TmdbCollectionPart.toContentItem(): KBContentItem =
        KBContentItem(
            id = id.toString(),
            type = "movie",
            title = title ?: name,
            posterUrl = posterPath?.takeIf { it.isNotBlank() }
                ?.let { TMDB_POSTER_BASE + it },
            backdropUrl = null,
            year = releaseDate?.take(4)?.takeIf { it.isNotBlank() },
            rating = voteAverage,
            tmdbId = id,
            overview = null
        )

    // ------------------------------------------------------------------
    // Trakt list sources
    // ------------------------------------------------------------------

    /**
     * A Trakt list, addressed by whatever the KB export put in the source.
     *
     * A list item carries its Trakt, TMDB and IMDb ids together, so the rail's
     * rows are keyed like every other rail here (TMDB id first). Artwork comes
     * from Trakt's own images because a list read has no TMDB poster path; it
     * is the only field this mapping cannot derive from the ids.
     */
    private suspend fun loadTraktSource(source: KBSource): List<KBContentItem> {
        val ref = TraktListRefParser.fromSource(
            listOf(
                source.catalogId,
                source.id,
                source.addonId
            )
        ) ?: return emptyList()

        if (!traktRepository.isConfigured() || !traktRepository.hasToken()) return emptyList()

        // No item cap: the repository pages the whole list (and spends its
        // rate budget one page at a time), so a 500-title list is 500 rows.
        val items = traktRepository.listItems(ref)
            .mapNotNull { entry -> entry.toContentItem() }

        return applyKidsCeiling(items)
    }

    /**
     * The kids ceiling, on the one provider branch that has no repository call
     * to filter it. Uses the shared meta filter rather than a second rule, so a
     * Trakt row is hidden under exactly the ceiling that hides the same title
     * on a Home or Search rail.
     */
    private suspend fun applyKidsCeiling(items: List<KBContentItem>): List<KBContentItem> {
        if (items.isEmpty()) return items
        val metas = items.map { item ->
            MetaPreview(
                id = item.id,
                type = item.type,
                name = item.title.orEmpty(),
                poster = item.posterUrl,
                background = item.backdropUrl,
                description = item.overview,
                releaseInfo = item.year
            )
        }
        val allowed = tmdbRepository.kidsFilterMetas(metas)
            .mapTo(HashSet()) { meta -> meta.id }
        return items.filter { item -> item.id in allowed }
    }

    private fun TraktListEntry.toContentItem(): KBContentItem? {
        val ids = media.ids
        val tmdbId = ids?.tmdb
        val imdbId = ids?.imdb?.takeIf { it.startsWith("tt") }
        // TMDB id first: the detail route resolves a numeric id directly, and
        // it is the form every other rail on this screen carries.
        val id = tmdbId?.toString() ?: imdbId ?: ids?.slug ?: return null
        return KBContentItem(
            id = id,
            type = if (isMovie) "movie" else "series",
            title = media.title,
            posterUrl = media.images.posterUrl(),
            backdropUrl = media.images.fanartUrl(),
            year = media.year?.toString(),
            rating = null,
            tmdbId = tmdbId,
            overview = null
        )
    }

    // ------------------------------------------------------------------
    // Stremio addon catalog sources
    // ------------------------------------------------------------------

    private suspend fun loadAddonSource(source: KBSource): List<KBContentItem> {
        val addonId = source.addonId ?: return emptyList()
        val catalogId = source.catalogId ?: return emptyList()
        // The request type must be the ADDON'S OWN declared type — exports
        // mirror the manifest verbatim, and addons key their handlers on it.
        // Mapping "tv" (IPTV/Live-TV genre catalogs) to "series" made every
        // such rail request /catalog/series/… and come back empty.
        val type = normalizeAddonType(source.type)
            ?: return emptyList()

        val addon = addonManager.getInstalledAddons()
            .firstOrNull { it.id == addonId && it.enabled }
            ?: return emptyList()

        val catalog: List<MetaPreview> = loadAllAddonPages(
            baseUrl = addon.manifestUrl,
            type = type,
            catalogId = catalogId
        )

        // The kids ceiling, on the provider branch that had none.
        //
        // Every TMDB rail on this screen is filtered in the data layer by the
        // repository call that fetched it, so a kids profile could not see an
        // over-ceiling title there - but an ADDON catalog comes back from a
        // third party as raw metas and was mapped straight to rows, which made
        // this the one provider hole in the screen. Same call the Home addon
        // rails and Search make, so the same title is hidden here as there (a
        // catalog meta is keyed by its own IMDB / "tmdb:" id, which is what
        // [TmdbRepository.kidsFilterMetas] resolves). A no-op for a profile with
        // no ceiling, and an id the ceiling cannot resolve is kept only on the
        // loosest (PG-13) ceiling and dropped on the strict ones - the shared
        // rule, not a second one invented here.
        val metas = tmdbRepository.kidsFilterMetas(catalog)

        return metas.map { meta ->
            meta.toContentItem()
        }
    }

    /**
     * Every page of an add-on catalog, with no item cap.
     *
     * Stremio catalogs page by `skip`; the loader used to read page 1 only and
     * then throw away everything past row 40, so a "/collection" rail built
     * from an add-on silently showed a fraction of the catalog. This walks the
     * pages until the add-on returns nothing new.
     *
     * Two things keep that from becoming a load problem:
     *
     *  - **One page at a time.** Pages are requested sequentially and the
     *    repository's catalog cache is reused for repeats, so opening the same
     *    folder twice costs no extra requests and no burst is ever fired at one
     *    add-on.
     *  - **Duplicate detection is the terminator.** An add-on that ignores
     *    `skip` (or a cache that returns the same page) stops the walk on its
     *    first repeated page instead of looping. An empty page is the normal
     *    end.
     */
    private suspend fun loadAllAddonPages(
        baseUrl: String,
        type: String,
        catalogId: String
    ): List<MetaPreview> {
        val rows = mutableListOf<MetaPreview>()
        val seen = HashSet<String>()
        var skip = 0
        while (true) {
            val page = addonRepository.getCatalog(
                baseUrl = baseUrl,
                type = type,
                catalogId = catalogId,
                skip = skip
            )
            if (page.isEmpty()) break
            var added = 0
            page.forEach { meta ->
                if (seen.add(meta.id)) {
                    rows += meta
                    added += 1
                }
            }
            if (added == 0) break
            skip += page.size
        }
        return rows
    }

    private fun MetaPreview.toContentItem(): KBContentItem =
        KBContentItem(
            id = id,
            type = when (type.lowercase()) {
                "series", "tv" -> "series"
                "movie" -> "movie"
                // Never coerce an unknown add-on type (for example a live
                // "channel") to a movie: the detail route refuses it honestly.
                else -> type.lowercase()
            },
            title = name,
            posterUrl = poster,
            backdropUrl = background,
            year = releaseInfo?.let { YEAR_REGEX.find(it)?.value },
            rating = imdbRating?.toDoubleOrNull(),
            tmdbId = null,
            overview = description
        )

    private fun normalizeMediaType(raw: String?): String? =
        when (raw?.uppercase()) {
            "MOVIE" -> "movie"
            "TV" -> "tv"
            else -> null
        }

    /**
     * Request type for an addon catalog: the raw manifest type, lowercased.
     * NEVER normalize "tv" to "series" here — the catalog path must match
     * what the addon declared ("tv" is how IPTV addons type their channel
     * catalogs; "all" is a real merged-catalog type in the AIOStreams
     * family). Display typing happens later via toContentItem.
     */
    private fun normalizeAddonType(raw: String?): String? {
        val value = raw?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
            ?: return null
        return value
    }
}

/**
 * One source's answer inside a folder load: the rows it gave, or the fact that
 * it threw (spec 2026-11-30, audit L4).
 *
 * Private to this file: the folder's caller only needs the per-folder summary
 * ([KBFolderRails.allSourcesFailed]), while the loader needs the difference.
 */
private sealed interface SourceAnswer {

    val items: List<KBContentItem>

    data class Loaded(override val items: List<KBContentItem>) : SourceAnswer

    data object Failed : SourceAnswer {
        // A failed source contributes no rows, exactly as it did when the
        // failure was collapsed into an empty list.
        override val items: List<KBContentItem> get() = emptyList()
    }
}
