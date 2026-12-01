/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.collection.viewmodel

import android.graphics.Bitmap
import androidx.compose.foundation.lazy.LazyListState
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import paige.navic.R
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.SessionState
import paige.navic.domain.manager.session.connectivity.ReachabilityFlow
import paige.navic.domain.manager.ui.SnackBarManager
import paige.navic.domain.model.DomainAlbum
import paige.navic.domain.model.DomainAlbumInfo
import paige.navic.domain.model.DomainPlaylist
import paige.navic.domain.model.DomainSong
import paige.navic.domain.model.DomainSongCollection
import paige.navic.domain.repository.AlbumRepository
import paige.navic.domain.repository.CollectionRepository
import paige.navic.domain.repository.PlaylistRepository
import paige.navic.domain.repository.SongRepository
import paige.navic.ui.viewmodel.AsyncViewModel
import paige.navic.util.Logger
import java.io.ByteArrayOutputStream

data class CollectionViewState(
	val collection: DomainSongCollection? = null,
	val isCoverAbsent: Boolean = false,
	val starred: Boolean = false,
	val rating: Int = 0,
	val albumInfo: DomainAlbumInfo? = null,
	val selectedSong: DomainSong? = null,
	val selectedIndex: Int? = null,
	val selectedAlbum: DomainAlbum? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class CollectionDetailViewModel(
	private val collectionId: String,
	private val repository: CollectionRepository,
	private val songRepository: SongRepository,
	private val albumRepository: AlbumRepository,
	private val playlistRepository: PlaylistRepository,
	private val sessionManager: SessionManager,
	private val snackBarManager: SnackBarManager,
	reachability: ReachabilityFlow
) : AsyncViewModel<CollectionViewState>(snackBarManager = snackBarManager) {

	init {
		execute {
			CollectionViewState(
				collection = repository.getLocalData(collectionId)
			)
		}
	}

	val listState = LazyListState()

	val isReachable = reachability.isReachable

	val pagedSongs: Flow<PagingData<DomainSong>> = repository
		.getPagedPlaylistSongs(collectionId)
		.cachedIn(viewModelScope)

	val otherAlbums = uiState
		.map { state -> (state.data?.collection as? DomainAlbum) }
		.flatMapLatest { album ->
			album?.let { repository.getOtherAlbums(it.artistId, it.id) } ?: emptyFlow()
		}
		.stateIn(
			scope = viewModelScope,
			started = SharingStarted.Lazily,
			initialValue = emptyList()
		)

	init {
		launch {
			sessionManager.sessionState.collect { if (it is SessionState.Authenticated) refreshCollection(false) }
		}
	}

	fun refreshCollection(fullRefresh: Boolean) = launch {
		val state = withContext(Dispatchers.IO) {
			val collection = repository.getCollection(fullRefresh, collectionId)
			val isCoverAbsent = runCatching {
				sessionManager.playlistCovers?.isImageAbsent(playlistId = collectionId)
			}.getOrNull() ?: false

			val isStarred = when (collection) {
				is DomainAlbum -> albumRepository.isAlbumStarred(collection.id)
				is DomainPlaylist -> playlistRepository.isPlaylistStarred(collection.id)
			}

			if (collection is DomainAlbum) {
				CollectionViewState(
					collection = collection,
					isCoverAbsent = isCoverAbsent,
					starred = isStarred,
					rating = albumRepository.getAlbumRating(collection.id),
					albumInfo = repository.getAlbumInfo(collectionId)
				)
			} else {
				CollectionViewState(
					collection = collection,
					isCoverAbsent = isCoverAbsent,
					starred = isStarred
				)
			}
		}
		setSuccess(state)
	}

	fun selectSong(song: DomainSong, index: Int) = updateData {
		it.copy(
			selectedSong = song,
			selectedIndex = index
		)
	}

	fun selectAlbum(album: DomainAlbum) = updateData {
		it.copy(
			selectedAlbum = album
		)
	}

	fun clearSelection() = updateData {
		it.copy(selectedSong = null, selectedAlbum = null)
	}

	fun uploadPlaylistCover(bitmap: Bitmap) {
		val playlist = data?.collection as? DomainPlaylist ?: return
		launch {
			runCatching {
				val stream = ByteArrayOutputStream()
				bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
				val bytes = stream.toByteArray()
				stream.close()
				sessionManager.playlistCovers?.uploadPlaylistCover(playlist.id, bytes, "image/png")
					?: error("Playlist cover upload is not supported")
			}.onSuccess {
				snackBarManager.notify(R.string.notice_cover_uploaded)
				refreshCollection(true)
			}.onFailure {
				Logger.e("CollectionDetailViewModel", "playlist cover upload failed", it)
				snackBarManager.notify(R.string.notice_cover_upload_failed)
			}
		}
	}

	fun removePlaylistCover() {
		val playlist = data?.collection as? DomainPlaylist ?: return
		launch {
			runCatching {
				sessionManager.playlistCovers?.removePlaylistCover(playlist.id)
					?: error("Playlist cover removal is not supported")
			}.onSuccess {
				snackBarManager.notify(R.string.notice_cover_removed)
				refreshCollection(true)
			}.onFailure {
				Logger.e("CollectionDetailViewModel", "playlist cover removal failed", it)
				snackBarManager.notify(R.string.notice_cover_removal_failed)
			}
		}
	}

	fun removeFromPlaylist() {
		val index = uiState.value.data?.selectedIndex ?: return
		launch {
			repository.removeSongFromPlaylist(collectionId, index)
			snackBarManager.notify(R.string.notice_removed_from_playlist)
			refreshCollection(true)
		}
		clearSelection()
	}

	fun starSelectedSong() = launch {
		val selection = uiState.value.data?.selectedSong ?: return@launch
		songRepository.starSong(selection.id)
		refreshCollection(false)
	}

	fun unstarSelectedSong() = launch {
		val selection = uiState.value.data?.selectedSong ?: return@launch
		songRepository.unstarSong(selection.id)
		refreshCollection(false)
	}

	fun rateSelectedSong(rating: Int) = launch {
		val selection = uiState.value.data?.selectedSong ?: return@launch
		songRepository.rateSong(selection.id, rating)
	}

	fun rateAlbum(newRating: Int) = launch {
		(uiState.value.data?.collection as? DomainAlbum)?.let { album ->
			albumRepository.rateAlbum(album.id, newRating)
		}
	}

	fun starCollection(starred: Boolean) {
		launch {
			val collection = data?.collection ?: return@launch
			when (collection) {
				is DomainAlbum -> {
					if (starred) {
						albumRepository.starAlbum(collection.id)
					} else {
						albumRepository.unstarAlbum(collection.id)
					}
				}
				is DomainPlaylist -> {
					if (starred) {
						playlistRepository.starPlaylist(collection.id)
					} else {
						playlistRepository.unstarPlaylist(collection.id)
					}
				}
			}
			refreshCollection(false)
		}
	}

	fun rateSelectedAlbum(rating: Int) {
		launch {
			data?.selectedAlbum?.let { albumRepository.rateAlbum(it.id, rating) }
		}
	}

	fun starSelectedAlbum(starred: Boolean) {
		launch {
			val album = data?.selectedAlbum ?: return@launch
			if (starred) {
				albumRepository.starAlbum(album.id)
			} else {
				albumRepository.unstarAlbum(album.id)
			}
		}
	}

}
