package com.kennyb1201.kbstream.ui.home

import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.kennyb1201.kbstream.data.addon.MetaPreview
import kotlinx.coroutines.CancellationException

/**
 * Single-page [PagingSource] behind the pinned-list grid route (Drilldowns F3).
 *
 * A pinned list is already fully loaded and filtered, but re-opening it from a
 * restored route can FAIL to read the list. Seeding an empty grid made that
 * read failure look like "Nothing to show"; going through a PagingSource lets
 * the grid's existing error card + lazyItems.retry() surface the failure and
 * retry the loader in place.
 */
class PinnedListGridPagingSource(
    private val load: suspend () -> List<MetaPreview>
) : PagingSource<Int, MetaPreview>() {

    override fun getRefreshKey(state: PagingState<Int, MetaPreview>): Int? = null

    override suspend fun load(
        params: LoadParams<Int>
    ): LoadResult<Int, MetaPreview> {
        return try {
            LoadResult.Page(
                data = load(),
                prevKey = null,
                nextKey = null
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LoadResult.Error(e)
        }
    }
}
