/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.repository

import androidx.paging.PagingData
import kotlinx.coroutines.flow.Flow
import paige.navic.database.dao.SongDao
import paige.navic.database.entity.QueueSong
import paige.navic.database.entity.SyncActionType
import paige.navic.database.mapper.toDomainModel
import paige.navic.database.paging.createPagedFlow
import paige.navic.database.query.toSqlQuery
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.model.DomainFilter
import paige.navic.domain.model.DomainSong
import paige.navic.domain.model.DomainSongListType
import paige.navic.domain.scrobble.ScrobbleService
import paige.navic.domain.sync.SyncActionQueue
import kotlin.random.Random
import kotlin.time.Clock

class SongRepository(
	private val songDao: SongDao,
	private val dbRepository: DbRepository,
	private val syncManager: SyncActionQueue,
	private val sessionManager: SessionManager,
	private val scrobbleService: ScrobbleService
) {
	fun getAllStarredSongs(): Flow<List<QueueSong>> {
		return songDao.getAllStarredSongsFlow()
	}

	fun getAllStarredSongIds(): Flow<List<String>> {
		return songDao.getAllStarredSongIdsFlow()
	}

	suspend fun getSongById(id: String) = songDao.getSongById(id)?.toDomainModel()

	suspend fun getAppearsOnSongsForArtist(
		artistId: String,
		artistName: String,
		excludedAlbumIds: List<String>
	): List<DomainSong> {
		return songDao.getAppearsOnSongsForArtist(artistId, artistName, excludedAlbumIds)
			.map { it.toDomainModel() }
	}

	suspend fun getSimilarSongs(songId: String, count: Int = 50): Result<List<DomainSong>> =
		runCatching {
			sessionManager.server?.getSimilarSongs(songId, count).orEmpty()
		}

	suspend fun getSongsByIds(ids: List<String>) = ids.chunked(500)
		.flatMap { songDao.getSongsByIds(it) }
		.map { it.toDomainModel() }

	suspend fun getQueueSongsByIds(ids: List<String>) = ids.chunked(500)
		.flatMap { songDao.getQueueSongsByIds(it) }

	suspend fun getExistingSongIds(ids: List<String>): Set<String> = ids.chunked(500)
		.flatMap { songDao.getExistingSongIds(it) }
		.toSet()

	suspend fun getQueueSongsForList(
		listType: DomainSongListType,
		reversed: Boolean,
		filters: Set<DomainFilter>,
		randomSeed: Int
	): List<QueueSong> {
		if (listType != DomainSongListType.Random) {
			return songDao.getQueueSongsByQuery(
				listType.toSqlQuery(reversed, filters, queueSongs = true)
			)
		}

		val ids = songDao.getSongIdsByQuery(
			listType.toSqlQuery(filters = filters, idsOnly = true)
		).shuffled(Random(randomSeed))
		val order = ids.withIndex().associate { (index, id) -> id to index }
		return getQueueSongsByIds(ids).sortedBy { order[it.id] ?: Int.MAX_VALUE }
	}

	suspend fun getPlaybackSeed(
		listType: DomainSongListType,
		reversed: Boolean,
		filters: Set<DomainFilter>,
		shuffle: Boolean
	): QueueSong? = songDao.getQueueSongsByQuery(
		listType.toSqlQuery(
			reversed = reversed,
			filters = filters,
			queueSongs = true,
			limit = 1,
			randomOrder = shuffle
		)
	).firstOrNull()

	suspend fun getRandomSongsList(count: Int): List<QueueSong> {
		return songDao.getRandomSongsList(count)
	}

	private fun getLocalData(
		listType: DomainSongListType,
		reversed: Boolean = false,
		filters: Set<DomainFilter> = emptySet(),
		randomSeed: Int? = null
	): Flow<PagingData<DomainSong>> = createPagedFlow(
		isRandom = (listType == DomainSongListType.Random),
		getRandomIds = {
			songDao.getSongIdsByQuery(
				listType.toSqlQuery(
					filters = filters,
					idsOnly = true
				)
			)
		},
		getEntityId = { it.songId },
		fetchByIds = songDao::getSongsByIds,
		getStandardQuery = { songDao.getPagedSongsByQuery(listType.toSqlQuery(reversed, filters)) },
		toDomain = { it.toDomainModel() },
		randomSeed = randomSeed
	)

	private suspend fun refreshLocalData(
		listType: DomainSongListType,
		reversed: Boolean = false,
		filters: Set<DomainFilter> = emptySet(),
		randomSeed: Int? = null
	): Flow<PagingData<DomainSong>> {
		if (sessionManager.server == null) return getLocalData(
			listType,
			reversed,
			filters,
			randomSeed
		)
		dbRepository.syncLibrarySongs().collectOrThrow()
		return getLocalData(listType, reversed, filters, randomSeed)
	}

	suspend fun getSongs(
		fullRefresh: Boolean,
		listType: DomainSongListType,
		reversed: Boolean,
		filters: Set<DomainFilter>,
		randomSeed: Int? = null
	): Flow<PagingData<DomainSong>> {
		val localData = getLocalData(listType, reversed, filters, randomSeed)
		return if (fullRefresh) {
			refreshLocalData(listType, reversed, filters, randomSeed)
		} else {
			localData
		}
	}

	suspend fun isSongStarred(songId: String) = songDao.isSongStarred(songId)
	suspend fun getSongRating(songId: String) = songDao.getSongRating(songId) ?: 0
	suspend fun starSong(songId: String) {
		songDao.updateSongStarredAt(songId, Clock.System.now())
		syncManager.enqueueAction(SyncActionType.STAR, songId)
		scrobbleService.setLoved(songId, loved = true)
	}

	suspend fun unstarSong(songId: String) {
		songDao.updateSongStarredAt(songId, null)
		syncManager.enqueueAction(SyncActionType.UNSTAR, songId)
		scrobbleService.setLoved(songId, loved = false)
	}

	suspend fun rateSong(songId: String, rating: Int) {
		songDao.updateSongRating(songId, rating.takeIf { it > 0 })
		when (rating) {
			0 -> syncManager.enqueueAction(SyncActionType.STAR_0, songId)
			1 -> syncManager.enqueueAction(SyncActionType.STAR_1, songId)
			2 -> syncManager.enqueueAction(SyncActionType.STAR_2, songId)
			3 -> syncManager.enqueueAction(SyncActionType.STAR_3, songId)
			4 -> syncManager.enqueueAction(SyncActionType.STAR_4, songId)
			5 -> syncManager.enqueueAction(SyncActionType.STAR_5, songId)
		}
	}
}
