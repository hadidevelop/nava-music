package com.navamusic.app.data

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import kotlinx.coroutines.flow.Flow

// Pages over a list already in memory (the library is read once from
// MediaStore and kept; a phone can hold well over 5,000 songs). Rows are
// handed to the list a page at a time around what is on screen, so opening
// or re-sorting a long list does not build every row's state at once.
class ListPagingSource<T : Any>(private val items: List<T>) : PagingSource<Int, T>() {
    override val jumpingSupported get() = true

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, T> {
        val start = when (params) {
            is LoadParams.Prepend -> (params.key - params.loadSize).coerceAtLeast(0)
            else -> (params.key ?: 0).coerceIn(0, items.size)
        }
        val end = when (params) {
            is LoadParams.Prepend -> params.key.coerceAtMost(items.size)
            else -> (start + params.loadSize).coerceAtMost(items.size)
        }
        return LoadResult.Page(
            data = items.subList(start, end),
            prevKey = if (start > 0) start else null,
            nextKey = if (end < items.size) end else null,
            itemsBefore = start,
            itemsAfter = items.size - end,
        )
    }

    override fun getRefreshKey(state: PagingState<Int, T>): Int? =
        state.anchorPosition?.let { (it - state.config.initialLoadSize / 2).coerceAtLeast(0) }

    companion object {
        const val PAGE = 60

        fun config() = PagingConfig(pageSize = PAGE, prefetchDistance = PAGE / 2, initialLoadSize = PAGE * 2, enablePlaceholders = true, jumpThreshold = PAGE * 3)

        fun <T : Any> pager(items: List<T>): Flow<PagingData<T>> = Pager(config()) { ListPagingSource(items) }.flow
    }
}
