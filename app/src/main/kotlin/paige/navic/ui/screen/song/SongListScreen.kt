/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.song

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import paige.navic.R
import paige.navic.R.string.info_no_songs
import paige.navic.core.navigation.PersistentViewModelStoreOwner
import paige.navic.core.ui.component.toolbar.NestedTopBar
import paige.navic.database.entity.toQueueSong
import paige.navic.domain.manager.session.DownloadManager
import paige.navic.domain.manager.ui.SnackBarManager
import paige.navic.domain.model.DomainSong
import paige.navic.domain.model.DomainSongListType
import paige.navic.domain.model.settings.ListViewMode
import paige.navic.domain.model.state.UiState
import paige.navic.domain.model.toDomainFilters
import paige.navic.icons.Icons
import paige.navic.icons.filled.Play
import paige.navic.icons.outlined.Shuffle
import paige.navic.playback.PlayerRepository
import paige.navic.preferences.PreferenceManager
import paige.navic.ui.component.common.ContentUnavailable
import paige.navic.ui.component.layout.ArtGridPlaceholder
import paige.navic.ui.component.layout.RootBottomBarSpace
import paige.navic.ui.component.layout.RootTopBar
import paige.navic.ui.screen.library.dialog.LibraryDialog
import paige.navic.ui.screen.library.dialog.LibraryDialogActions
import paige.navic.ui.screen.library.dialog.LibraryDialogHost
import paige.navic.ui.screen.library.dialog.LibraryDialogViewModel
import paige.navic.ui.screen.song.component.SongListScreenItem
import paige.navic.ui.screen.song.component.SongListScreenSortButton
import paige.navic.ui.screen.song.viewmodel.SongListViewModel
import paige.navic.ui.viewmodel.RootViewModel

@Composable
fun SongListScreen(
	nested: Boolean,
	listType: DomainSongListType? = null,
	filters: Int? = null
) {
	val viewModel = koinViewModel<SongListViewModel>(
		key = listType.toString(),
		parameters = { parametersOf(listType, filters?.toDomainFilters()) },
		viewModelStoreOwner = if (nested) {
			LocalViewModelStoreOwner.current!!
		} else {
			koinInject<PersistentViewModelStoreOwner>()
		}
	)
	val preferenceManager = koinInject<PreferenceManager>()
	val player = koinInject<PlayerRepository>()
	val snackBarManager = koinInject<SnackBarManager>()
	val scope = rememberCoroutineScope()
	val dialogViewModel = koinViewModel<LibraryDialogViewModel>()
	val dialog by dialogViewModel.dialog.collectAsStateWithLifecycle()
	val state by viewModel.uiState.collectAsStateWithLifecycle()
	val lazyPagingItems = state.data?.items?.collectAsLazyPagingItems()
	val downloadManager = koinInject<DownloadManager>()

	val selectedSorting by viewModel.selectedSorting.collectAsStateWithLifecycle()
	val selectedReversed by viewModel.selectedReversed.collectAsStateWithLifecycle()
	val selectedFilters by viewModel.selectedFilters.collectAsStateWithLifecycle()
	val allDownloads by downloadManager.allDownloads.collectAsStateWithLifecycle(
		initialValue = emptyList()
	)

	val queueSong: (DomainSong, Boolean) -> Unit = { song, playNext ->
		if (player.checkDuplicate(song.id, preferenceManager)) {
			dialogViewModel.show(LibraryDialog.QueueDuplicate(song, playNext))
		} else if (playNext) {
			player.playNextSingle(song.toQueueSong())
		} else {
			player.addToQueueSingle(song.toQueueSong())
		}
	}

	val playSongs: (String?, Boolean?) -> Unit = { startId, shuffle ->
		scope.launch(Dispatchers.Main) {
			val songs = viewModel.getQueueSongsForPlayback()
			if (songs.isEmpty()) {
				snackBarManager.notify(info_no_songs)
			} else {
				shuffle?.let { player.setShuffle(it) }
				val startIndex = if (shuffle == true) {
					songs.indices.random()
				} else {
					startId
						?.let { id -> songs.indexOfFirst { it.id == id } }
						?.takeIf { it >= 0 }
						?: 0
				}
				player.playNow(songs, startIndex)
			}
		}
	}

	val playAll: (Boolean) -> Unit = { shuffle ->
		if (player.shouldConfirmQueueReplace() || player.isCasting) {
			playSongs(null, shuffle)
		} else {
			scope.launch(Dispatchers.Main) {
				val seed = viewModel.getPlaybackSeed(shuffle)
				if (seed == null) {
					playSongs(null, shuffle)
				} else {
					player.setShuffle(shuffle)
					val token = player.playNowImmediate(seed)
					if (token < 0) {
						playSongs(null, shuffle)
					} else {
						val songs = viewModel.getQueueSongsForPlayback()
						if (songs.isNotEmpty()) {
							player.completeLazyQueue(token, songs, seed.id)
						}
					}
				}
			}
		}
	}

	val playSong: (DomainSong) -> Unit = { song ->
		if (player.shouldConfirmQueueReplace() || player.isCasting) {
			playSongs(song.id, null)
		} else {
			val token = player.playNowImmediate(song.toQueueSong())
			if (token < 0) {
				playSongs(song.id, null)
			} else {
				scope.launch(Dispatchers.Main) {
					val songs = viewModel.getQueueSongsForPlayback()
					if (songs.isNotEmpty()) {
						player.completeLazyQueue(token, songs, song.id)
					}
				}
			}
		}
	}

	val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

	val actions: @Composable RowScope.() -> Unit = {
		SongListScreenSortButton(
			nested = nested,
			selectedSorting = selectedSorting,
			onSetSorting = { viewModel.setSorting(it) },
			selectedReversed = selectedReversed,
			onSetReversed = { viewModel.setReversed(it) },
			selectedFilters = selectedFilters,
			onToggleFilter = { viewModel.toggleFilter(it) }
		)
	}

	val rootViewModel = koinViewModel<RootViewModel>()
	val listState = rememberLazyListState()
	LaunchedEffect(Unit) {
		rootViewModel.events.collect { event ->
			if (event is RootViewModel.Event.ScrollToTop) {
				listState.animateScrollToItem(0)
			}
		}
	}

	val downloadsMap = remember(allDownloads) { allDownloads.associateBy { it.songId } }

	Scaffold(
		topBar = {
			Column(
				modifier = Modifier.background(
					brush = Brush.verticalGradient(
						colorStops = arrayOf(
							0.7f to MaterialTheme.colorScheme.background,
							0.95f to MaterialTheme.colorScheme.background.copy(alpha = 0.95f),
							1f to Color.Transparent
						)
					)
				),
			) {
				if (!nested) {
					RootTopBar(
						title = { Text(stringResource(R.string.title_songs)) },
						scrollBehavior = scrollBehavior,
						actions = actions
					)
				} else {
					NestedTopBar(
						title = { Text(stringResource(R.string.title_songs)) },
						actions = actions
					)
				}
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.padding(
							PaddingValues(
								start = 16.dp,
								end = 16.dp,
								top = 4.dp,
								bottom = 16.dp
							)
						),
					horizontalArrangement = Arrangement.spacedBy(8.dp)
				) {
					Button(
						modifier = Modifier
							.weight(1f)
							.height(42.dp),
						onClick = { playAll(false) }
					) {
						Icon(Icons.Filled.Play, null, Modifier.size(20.dp))
						Spacer(Modifier.width(8.dp))
						Text(stringResource(R.string.action_play))
					}
					OutlinedButton(
						modifier = Modifier
							.weight(1f)
							.height(42.dp),
						onClick = { playAll(true) }
					) {
						Icon(Icons.Outlined.Shuffle, null, Modifier.size(20.dp))
						Spacer(Modifier.width(8.dp))
						Text(stringResource(R.string.action_shuffle))
					}
				}
			}
		},
		bottomBar = { RootBottomBarSpace() }
	) { innerPadding ->
		val isLoading =
			state is UiState.Loading || lazyPagingItems?.loadState?.refresh is LoadState.Loading
		val itemCount = lazyPagingItems?.itemCount ?: 0

		LazyColumn(
			modifier = (if (!nested)
				Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
			else Modifier)
				.fillMaxWidth(),
			contentPadding = innerPadding,
			verticalArrangement = if (itemCount == 0 && !isLoading)
				Arrangement.Center
			else Arrangement.spacedBy(12.dp),
			state = listState
		) {
			if (itemCount > 0 && lazyPagingItems != null) {
				items(itemCount) { index ->
					val song = lazyPagingItems[index] ?: return@items

					val download = downloadsMap[song.id]
					SongListScreenItem(
						modifier = Modifier.animateItem(),
						song = song,
						onClick = { playSong(song) },
						onLongClick = {
							dialogViewModel.show(LibraryDialog.SongSheet(song))
						},
						onPlayNext = { queueSong(song, true) },
						onAddToQueue = { queueSong(song, false) },
						download = download
					)
				}
			} else if (isLoading) {
				items(10) {
					ArtGridPlaceholder(viewMode = ListViewMode.List)
				}
			} else {
				item {
					ContentUnavailable(
						label = stringResource(info_no_songs)
					)
				}
			}
		}

	}

	LibraryDialogHost(
		dialog = dialog,
		onDismiss = dialogViewModel::dismiss,
		onShow = dialogViewModel::show,
		actions = LibraryDialogActions(
			setSongStarred = { id, starred -> viewModel.starSong(id, starred) },
			setSongRating = { id, rating -> viewModel.rateSong(id, rating) }
		)
	)
}
