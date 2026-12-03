/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.repository

import androidx.paging.PagingData
import kotlinx.coroutines.flow.Flow
import paige.navic.database.dao.PlaylistDao
import paige.navic.database.entity.SyncActionType
import paige.navic.database.mapper.toDomainModel
import paige.navic.database.paging.createPagedFlow
import paige.navic.database.query.toSqlQuery
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.SyncManager
import paige.navic.domain.model.DomainFilter
import paige.navic.domain.model.DomainPlaylist
import paige.navic.domain.model.DomainPlaylistListType
import kotlin.time.Clock

class PlaylistRepository(
	private val playlistDao: PlaylistDao,
	private val syncManager: SyncManager,
	private val dbRepository: DbRepository,
	private val sessionManager: SessionManager,
) {
	private fun getLocalData(
		listType: DomainPlaylistListType,
		reversed: Boolean,
		filters: Set<DomainFilter> = emptySet()
	): Flow<PagingData<DomainPlaylist>> = createPagedFlow(
		isRandom = (listType == DomainPlaylistListType.Random),
		getRandomIds = {
			playlistDao.getPlaylistIdsByQuery(
				listType.toSqlQuery(
					filters = filters,
					idsOnly = true
				)
			)
		},
		getEntityId = { it.playlist.playlistId },
		fetchByIds = playlistDao::getPlaylistsByIds,
		getStandardQuery = {
			playlistDao.getPlaylistsByQuery(
				listType.toSqlQuery(
					reversed,
					filters
				)
			)
		},
		toDomain = { it.toDomainModel() }
	)

	private suspend fun refreshLocalData(
		listType: DomainPlaylistListType,
		reversed: Boolean,
		filters: Set<DomainFilter> = emptySet()
	): Flow<PagingData<DomainPlaylist>> {
		if (sessionManager.server == null) return getLocalData(listType, reversed, filters)
		dbRepository.syncPlaylists().collectOrThrow()
		return getLocalData(listType, reversed, filters)
	}

	suspend fun getPlaylists(
		fullRefresh: Boolean,
		listType: DomainPlaylistListType,
		reversed: Boolean,
		filters: Set<DomainFilter> = emptySet()
	): Flow<PagingData<DomainPlaylist>> {
		val localData = getLocalData(listType, reversed, filters)
		return if (fullRefresh) {
			refreshLocalData(listType, reversed, filters)
		} else {
			localData
		}
	}

	suspend fun isPlaylistStarred(playlistId: String) = playlistDao.isPlaylistStarred(playlistId)

	suspend fun starPlaylist(playlistId: String) {
		playlistDao.updatePlaylistStarredAt(playlistId, Clock.System.now())
		syncManager.enqueueAction(SyncActionType.STAR, playlistId)
	}

	suspend fun unstarPlaylist(playlistId: String) {
		playlistDao.updatePlaylistStarredAt(playlistId, null)
		syncManager.enqueueAction(SyncActionType.UNSTAR, playlistId)
	}
}
