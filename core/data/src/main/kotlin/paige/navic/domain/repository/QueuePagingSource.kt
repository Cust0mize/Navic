/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.repository

import androidx.paging.PagingSource
import androidx.paging.PagingState
import paige.navic.database.entity.QueueSong
import kotlin.coroutines.cancellation.CancellationException

// ids carry the queue order and may repeat, so pages are rebuilt by id instead of
// relying on the order the database returns
class QueuePagingSource(
	private val ids: List<String>,
	private val fetchByIds: suspend (List<String>) -> List<QueueSong>
) : PagingSource<Int, QueueSong>() {

	override fun getRefreshKey(state: PagingState<Int, QueueSong>): Int? =
		state.anchorPosition?.let { anchor ->
			state.closestPageToPosition(anchor)?.prevKey?.plus(state.config.pageSize)
				?: state.closestPageToPosition(anchor)?.nextKey?.minus(state.config.pageSize)
		}

	override suspend fun load(params: LoadParams<Int>): LoadResult<Int, QueueSong> {
		val start = (params.key ?: 0).coerceIn(0, ids.size)
		val end = (start + params.loadSize).coerceAtMost(ids.size)
		val pageIds = ids.subList(start, end)

		return try {
			val byId = fetchByIds(pageIds.distinct()).associateBy { it.id }
			LoadResult.Page(
				data = pageIds.mapNotNull(byId::get),
				prevKey = if (start > 0) maxOf(0, start - params.loadSize) else null,
				nextKey = if (end < ids.size) end else null
			)
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			LoadResult.Error(e)
		}
	}
}
