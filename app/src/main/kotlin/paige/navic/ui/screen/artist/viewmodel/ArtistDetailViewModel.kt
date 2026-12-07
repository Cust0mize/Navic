/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.artist.viewmodel

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import paige.navic.core.common.util.Logger
import paige.navic.database.dao.AlbumDao
import paige.navic.database.dao.ArtistDao
import paige.navic.database.entity.toQueueSong
import paige.navic.database.mapper.toDomainModel
import paige.navic.domain.manager.session.connectivity.ReachabilityFlow
import paige.navic.domain.model.DomainAlbum
import paige.navic.domain.model.DomainArtist
import paige.navic.domain.model.DomainSong
import paige.navic.domain.model.state.UiState
import paige.navic.domain.repository.AlbumRepository
import paige.navic.domain.repository.ArtistRepository
import paige.navic.domain.repository.DbRepository
import paige.navic.domain.repository.SongRepository
import paige.navic.playback.PlayerRepository

@Immutable
data class ArtistState(
	val artist: DomainArtist,
	val albums: List<DomainAlbum>,
	val topSongs: List<DomainSong>,
	val appearsOnSongs: List<DomainSong> = emptyList(),
	val similarArtists: List<DomainArtist> = emptyList()
)

class ArtistDetailViewModel(
	private val artistId: String,
	private val repository: DbRepository,
	private val artistRepository: ArtistRepository,
	private val songRepository: SongRepository,
	private val albumRepository: AlbumRepository,
	private val artistDao: ArtistDao,
	private val albumDao: AlbumDao,
	reachability: ReachabilityFlow
) : ViewModel() {
	val artistState: StateFlow<UiState<ArtistState>>
		field = MutableStateFlow<UiState<ArtistState>>(UiState.Loading())

	val starred: StateFlow<Boolean>
		field = MutableStateFlow(false)

	private val _isFetchingMetadata = MutableStateFlow(false)
	val isFetchingMetadata: StateFlow<Boolean> = _isFetchingMetadata.asStateFlow()

	val isReachable = reachability.isReachable

	val scrollState = ScrollState(initial = 0)

	init {
		loadArtistData()
	}

	private fun loadArtistData() {
		viewModelScope.launch {
			try {
				val artistEntity = artistDao.getArtistById(artistId)
					?: throw Exception("Artist not found in database")
				val domainArtist = artistEntity.toDomainModel()

				var albumsWithSongs =
					albumDao.getAlbumsByArtist(artistId).firstOrNull() ?: emptyList()

				if (albumsWithSongs.isEmpty()) {
					albumsWithSongs =
						albumDao.getAlbumsByArtistName(domainArtist.name).firstOrNull()
							?: emptyList()
				}

				val domainAlbums = albumsWithSongs.map { it.toDomainModel() }
				val mainAlbumIds = domainAlbums.map { it.id }

				val appearsOnSongs = songRepository.getAppearsOnSongsForArtist(
					artistId = artistId,
					artistName = domainArtist.name,
					excludedAlbumIds = mainAlbumIds
				)

				val allArtistSongs = (albumsWithSongs.flatMap { it.songs }
					.map { it.toDomainModel() } + appearsOnSongs)
					.distinctBy { it.id }

				val domainSongs = allArtistSongs
					.sortedByDescending { it.playCount }
					.take(12)

				val initialSimilarArtists = domainArtist.similarArtistIds.mapNotNull { id ->
					artistDao.getArtistById(id)?.toDomainModel()
				}

				starred.value = artistRepository.isArtistStarred(domainArtist.id)

				artistState.value = UiState.Success(
					ArtistState(
						artist = domainArtist,
						albums = domainAlbums,
						topSongs = domainSongs,
						appearsOnSongs = appearsOnSongs,
						similarArtists = initialSimilarArtists
					)
				)

				_isFetchingMetadata.value = true
				try {
					repository.fetchArtistMetadata(artistId)
						.onSuccess { updatedArtist ->
							val currentState = (artistState.value as? UiState.Success)?.data
							if (currentState != null) {

								val updatedSimilarArtists =
									updatedArtist.similarArtistIds.mapNotNull { id ->
										artistDao.getArtistById(id)?.toDomainModel()
									}

								artistState.value = UiState.Success(
									currentState.copy(
										artist = updatedArtist,
										similarArtists = updatedSimilarArtists
									)
								)
							}
						}
						.onFailure { error ->
							Logger.e("ArtistDetailViewModel", "Failed to fetch artist metadata", error)
						}
				} finally {
					_isFetchingMetadata.value = false
				}
			} catch (e: Exception) {
				artistState.value = UiState.Error(e)
			}
		}
	}

	fun starSong(songId: String, starred: Boolean) {
		viewModelScope.launch {
			runCatching {
				if (starred) songRepository.starSong(songId) else songRepository.unstarSong(songId)
				loadArtistData()
			}
		}
	}

	fun rateSong(songId: String, rating: Int) {
		viewModelScope.launch {
			runCatching {
				songRepository.rateSong(songId, rating)
				loadArtistData()
			}
		}
	}

	fun starArtist(isStarred: Boolean) {
		val artist = (artistState.value as? UiState.Success)?.data?.artist ?: return
		viewModelScope.launch {
			runCatching {
				if (isStarred) {
					artistRepository.starArtist(artist.id)
				} else {
					artistRepository.unstarArtist(artist.id)
				}
				starred.value = isStarred
			}
		}
	}

	fun starAlbum(albumId: String, starred: Boolean) {
		viewModelScope.launch {
			runCatching {
				if (starred) {
					albumRepository.starAlbum(albumId)
				} else {
					albumRepository.unstarAlbum(albumId)
				}
				loadArtistData()
			}
		}
	}

	fun rateAlbum(albumId: String, rating: Int) {
		viewModelScope.launch {
			runCatching {
				albumRepository.rateAlbum(albumId, rating)
				loadArtistData()
			}
		}
	}

	fun playArtistAlbums(player: PlayerRepository) {
		val songs = (artistState.value as? UiState.Success)?.data
			?.albums?.flatMap { it.songs }
			?: return

		if (songs.isEmpty()) return
		player.playNow(songs.map { it.toQueueSong() })
	}

	fun playArtistAlbumsShuffled(player: PlayerRepository) {
		val songs = (artistState.value as? UiState.Success)?.data
			?.albums?.flatMap { it.songs }
			?: return

		if (songs.isEmpty()) return
		player.playNow(songs.shuffled().map { it.toQueueSong() })
	}

	fun refreshArtistMetadata() {
		viewModelScope.launch {
			_isFetchingMetadata.value = true
			try {
				repository.fetchArtistMetadata(artistId, force = true)
					.onSuccess { updatedArtist ->
						val currentState = (artistState.value as? UiState.Success)?.data
						if (currentState != null) {
							val updatedSimilarArtists = updatedArtist.similarArtistIds.mapNotNull { id ->
								artistDao.getArtistById(id)?.toDomainModel()
							}
							artistState.value = UiState.Success(
								currentState.copy(
									artist = updatedArtist,
									similarArtists = updatedSimilarArtists
								)
							)
						}
					}
					.onFailure { error ->
						Logger.e("ArtistDetailViewModel", "Failed to refresh artist metadata", error)
					}
			} finally {
				_isFetchingMetadata.value = false
			}
		}
	}
}
