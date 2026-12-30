package com.kennyb1201.kbstream.ui.home

import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.kennyb1201.kbstream.data.addon.MetaPreview
import kotlinx.coroutines.CancellationException

/**
 * One fetched page of a catalog: the items that survived filtering, and how
 * many items the source actually served.
 *
 * The two differ because `skip` addresses the *source* catalog, not the
 * filtered list: an upcoming/kids filter can drop entries, so the next offset
 * has to advance by what the addon returned, or the next page would re-request
 * ground the filter already threw away.
 */
data class CatalogGridPage(
    val items: List<MetaPreview>,
    val fetchedCount: Int
)

/**
 * Offset-keyed [PagingSource] behind the "Open in Grid" full-catalog screen.
 *
 * Identity is (mediaType, id), so the same numeric id on a movie and a series
 * are two different tiles (Drilldowns F1). Hidden titles are skipped by the
 * source as well as by the grid: a page whose entries are ALL filtered or
 * already-seen walks on to the next source page instead of ending the list
 * (Drilldowns F2), so deeper titles stay reachable without UNHIDE ALL.
 */
class CatalogGridPagingSource(
    private val seed: List<MetaPreview>,
    private val startOffset: Int,
    private val maxItems: Int = Int.MAX_VALUE,
    /** False when the catalog is already exhausted: [seed] is all there is. */
    private val moreAvailable: Boolean = true,
    /** Hidden-title predicate; the grid still applies its reactive filter too. */
    private val isHidden: (MetaPreview) -> Boolean = { false },
    private val loadPage: suspend (skip: Int) -> CatalogGridPage
) : PagingSource<Int, MetaPreview>() {

    private companion object {
        /** Bound one load's walk over filtered/duplicate pages. */
        const val MAX_FILTERED_PAGE_WALK = 20
    }

    private val seenIds = HashSet<String>()

    /** The offset the next page must be fetched from. */
    private var nextSkip = startOffset

    private var firstLoad = true

    /** A grid opened from its rail's identity never refreshes in place. */
    override fun getRefreshKey(state: PagingState<Int, MetaPreview>): Int? = null

    private fun identityOf(meta: MetaPreview): String =
        "${meta.type.lowercase()}:${meta.id}"

    override suspend fun load(
        params: LoadParams<Int>
    ): LoadResult<Int, MetaPreview> {

        return try {

            // A catalog whose rail already reported the end has nothing left
            // to page: show what the rail had and stop. This is the only place
            // that rule lives - the caller passes the flag rather than
            // routing around the source.
            if (!moreAvailable) {
                return LoadResult.Page(
                    data = seed.filter {
                        !isHidden(it) && seenIds.add(identityOf(it))
                    },
                    prevKey = null,
                    nextKey = null
                )
            }

            if (firstLoad && seed.isNotEmpty()) {
                firstLoad = false
                val seedFresh = seed.filter {
                    !isHidden(it) && seenIds.add(identityOf(it))
                }
                if (seedFresh.isNotEmpty() || seenIds.size >= maxItems) {
                    return LoadResult.Page(
                        data = seedFresh,
                        prevKey = null,
                        nextKey = nextKeyFrom(seenIds.size)
                    )
                }
                // Seed was all hidden/duplicate: fall through and walk the
                // source pages instead of returning an empty final page.
            }

            firstLoad = false

            var skip = params.key ?: nextSkip

            repeat(MAX_FILTERED_PAGE_WALK) {
                if (seenIds.size >= maxItems) return endOfList()

                val fetched = loadPage(skip)
                if (fetched.fetchedCount <= 0) {
                    return endOfList()
                }

                nextSkip = skip + fetched.fetchedCount
                val fresh = fetched.items.filter {
                    !isHidden(it) && seenIds.add(identityOf(it))
                }
                if (fresh.isNotEmpty()) {
                    return LoadResult.Page(
                        data = fresh,
                        prevKey = null,
                        nextKey = nextKeyFrom(seenIds.size)
                    )
                }
                // Every row on this source page was filtered out or already
                // seen; advance to the next source page rather than ending.
                skip = nextSkip
            }
            // The bounded walk ran out before the source proved its end: never
            // report a false END. Surface a retryable error instead; Paging3
            // keeps the loaded pages and lets the grid retry this load.
            LoadResult.Error(
                IllegalStateException(
                    "all-filtered page walk capped after $MAX_FILTERED_PAGE_WALK pages"
                )
            )
        } catch (
            e: CancellationException
        ) {
            throw e
        } catch (e: Exception) {
            LoadResult.Error(e)
        }
    }

    private fun nextKeyFrom(loadedItems: Int): Int? =
        if (loadedItems < maxItems) nextSkip else null

    private fun endOfList(): LoadResult.Page<Int, MetaPreview> =
        LoadResult.Page(data = emptyList(), prevKey = null, nextKey = null)
}
