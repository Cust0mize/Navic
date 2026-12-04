/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.song.viewmodel

import androidx.lifecycle.viewModelScope
import androidx.paging.cachedIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import paige.navic.database.entity.QueueSong
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.SessionState
import paige.navic.domain.manager.ui.SnackBarManager
import paige.navic.domain.model.DomainFilter
import paige.navic.domain.model.DomainSong
import paige.navic.domain.model.DomainSongListType
import paige.navic.domain.model.toBitmask
import paige.navic.domain.model.toDomainFilters
import paige.navic.domain.repository.SongRepository
import paige.navic.preferences.PreferenceManager
import paige.navic.ui.viewmodel.SelectableViewModel
import kotlin.random.Random


class SongListViewModel(
	initialListType: DomainSongListType? = null,
	initialFilters: Set<DomainFilter>? = null,
	private val repository: SongRepository,
	private val sessionManager: SessionManager,
	private val preferenceManager: PreferenceManager,
	snackBarManager: SnackBarManager
) : SelectableViewModel<DomainSong>(snackBarManager) {

	val selectedSorting = MutableStateFlow(initialListType ?: preferenceManager.songSortType)

	val selectedReversed = MutableStateFlow(preferenceManager.songSortReversed)

	val selectedFilters = MutableStateFlow(
		initialFilters ?: preferenceManager.songFilters.toDomainFilters()
	)

	private var shuffleSeed = Random.nextInt()

	init {
		launch {
			sessionManager.sessionState.collect {
				if (it is SessionState.Authenticated) refreshSongs(
					false
				)
			}
		}
	}

	fun refreshSongs(fullRefresh: Boolean) = launch {
		if (selectedSorting.value == DomainSongListType.Random) {
			shuffleSeed = Random.nextInt()
		}
		items = repository.getSongs(
			fullRefresh,
			selectedSorting.value,
			selectedReversed.value,
			selectedFilters.value,
			shuffleSeed
		).cachedIn(viewModelScope)
	}

	suspend fun getQueueSongsForPlayback(): List<QueueSong> = withContext(Dispatchers.IO) {
		repository.getQueueSongsForList(
			selectedSorting.value,
			selectedReversed.value,
			selectedFilters.value,
			shuffleSeed
		)
	}

	suspend fun getPlaybackSeed(shuffle: Boolean): QueueSong? = withContext(Dispatchers.IO) {
		repository.getPlaybackSeed(
			selectedSorting.value,
			selectedReversed.value,
			selectedFilters.value,
			shuffle
		)
	}

	fun starSong(songId: String, isStarred: Boolean) {
		launch {
			if (isStarred) {
				repository.starSong(songId)
			} else {
				repository.unstarSong(songId)
			}
			refreshSongs(false)
		}
	}

	fun rateSong(songId: String, rating: Int) {
		launch {
			repository.rateSong(songId, rating)
		}
	}

	fun setSorting(sorting: DomainSongListType) {
		selectedSorting.value = sorting
		preferenceManager.songSortType = sorting
		refreshSongs(false)
	}

	fun setReversed(reversed: Boolean) {
		selectedReversed.value = reversed
		preferenceManager.songSortReversed = reversed
		refreshSongs(false)
	}

	fun toggleFilter(filter: DomainFilter) {
		val current = selectedFilters.value
		val newFilters = if (current.contains(filter)) {
			current - filter
		} else {
			current + filter
		}
		selectedFilters.value = newFilters
		preferenceManager.songFilters = newFilters.toBitmask()
		refreshSongs(false)
	}
}
