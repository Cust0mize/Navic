/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.playlist

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.animateFloatingActionButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import paige.navic.R
import paige.navic.R.string.info_no_playlists_short
import paige.navic.di.LocalBottomBarScrollManager
import paige.navic.domain.model.DomainSongCollection
import paige.navic.domain.model.settings.BottomBarCollapseMode
import paige.navic.domain.model.settings.ListViewMode
import paige.navic.icons.Icons
import paige.navic.icons.outlined.Add
import paige.navic.icons.outlined.PlaylistAdd
import paige.navic.playback.PlayerRepository
import paige.navic.preferences.PreferenceManager
import paige.navic.ui.component.common.ContentUnavailable
import paige.navic.ui.component.dialog.DeletionDialog
import paige.navic.ui.component.dialog.DeletionTarget
import paige.navic.ui.component.dialog.ShareSheet
import paige.navic.ui.component.layout.ArtGrid
import paige.navic.ui.component.layout.NestedTopBar
import paige.navic.ui.component.layout.PullToRefreshBox
import paige.navic.ui.component.layout.RootBottomBarSpace
import paige.navic.ui.component.layout.RootTopBar
import paige.navic.ui.component.layout.artGridPlaceholder
import paige.navic.ui.core.UiState
import paige.navic.ui.navigation.PersistentViewModelStoreOwner
import paige.navic.ui.screen.playlist.component.PlaylistListScreenGridItem
import paige.navic.ui.screen.playlist.component.PlaylistListScreenListItem
import paige.navic.ui.screen.playlist.component.PlaylistListScreenSortButton
import paige.navic.ui.screen.playlist.dialog.PlaylistCreateDialog
import paige.navic.ui.screen.playlist.viewmodel.PlaylistListViewModel
import paige.navic.ui.util.withoutTop
import paige.navic.ui.viewmodel.RootViewModel

@Composable
fun PlaylistListScreen(
	nested: Boolean = false
) {
	val preferenceManager = koinInject<PreferenceManager>()
	val selectedViewMode = preferenceManager.playlistListViewMode

	val viewModel = koinViewModel<PlaylistListViewModel>(
		viewModelStoreOwner = if (nested) {
			LocalViewModelStoreOwner.current!!
		} else {
			koinInject<PersistentViewModelStoreOwner>()
		}
	)
	val player = koinInject<PlayerRepository>()
	val state by viewModel.uiState.collectAsStateWithLifecycle()
	val lazyPagingItems = state.data?.items?.collectAsLazyPagingItems()
	val selectedSorting by viewModel.selectedSorting.collectAsStateWithLifecycle()
	val selectedReversed by viewModel.selectedReversed.collectAsStateWithLifecycle()
	val selectedFilters by viewModel.selectedFilters.collectAsStateWithLifecycle()

	val scrollManager = LocalBottomBarScrollManager.current

	var shareId by remember { mutableStateOf<String?>(null) }
	var deletionId by remember { mutableStateOf<String?>(null) }
	val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

	var createDialogShown by rememberSaveable { mutableStateOf(false) }
	var fabMenuExpanded by rememberSaveable { mutableStateOf(false) }
	val m3uPicker =
		rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
			uri?.let(viewModel::importM3u)
		}
	val launchM3uPicker = {
		m3uPicker.launch(
			arrayOf(
				"audio/x-mpegurl",
				"audio/mpegurl",
				"application/x-mpegurl",
				"application/vnd.apple.mpegurl",
				"text/plain"
			)
		)
	}

	val gridState = rememberLazyGridState()

	val actions: @Composable RowScope.() -> Unit = {
		PlaylistListScreenSortButton(
			nested = nested,
			selectedSorting = selectedSorting,
			onSetSorting = { viewModel.setSorting(it) },
			selectedReversed = selectedReversed,
			onSetReversed = { viewModel.setReversed(it) },
			selectedViewMode = selectedViewMode,
			onSetViewMode = { preferenceManager.playlistListViewMode = it },
			selectedFilters = selectedFilters,
			onToggleFilter = { viewModel.toggleFilter(it) }
		)
	}

	val rootViewModel = koinViewModel<RootViewModel>()
	LaunchedEffect(Unit) {
		rootViewModel.events.collect { event ->
			if (event is RootViewModel.Event.ScrollToTop) {
				viewModel.gridState.animateScrollToItem(0)
			}
		}
	}

	Scaffold(
		topBar = {
			if (!nested) {
				RootTopBar(
					title = { Text(stringResource(R.string.title_playlists)) },
					scrollBehavior = scrollBehavior,
					actions = actions
				)
			} else {
				NestedTopBar(
					title = { Text(stringResource(R.string.title_playlists)) },
					actions = actions
				)
			}
		},
		floatingActionButton = {
			CreateFloatingActionButton(
				onCreatePlaylist = { createDialogShown = true },
				onLaunchM3uPicker = if (viewModel.canImportM3u) launchM3uPicker else null
			)
		},
		bottomBar = { RootBottomBarSpace() }
	) { innerPadding ->
		val isLoading =
			state is UiState.Loading || lazyPagingItems?.loadState?.refresh is LoadState.Loading
		val itemCount = lazyPagingItems?.itemCount ?: 0

		PullToRefreshBox(
			modifier = Modifier
				.padding(top = innerPadding.calculateTopPadding())
				.background(MaterialTheme.colorScheme.surface),
			finished = !isLoading,
			onRefresh = { viewModel.refreshPlaylists(true) },
			key = state
		) {
			ArtGrid(
				modifier = if (!nested)
					Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
				else Modifier,
				state = gridState,
				contentPadding = innerPadding.withoutTop(),
				verticalArrangement = if (itemCount == 0 && !isLoading) {
					Arrangement.Center
				} else if (selectedViewMode == ListViewMode.List) {
					Arrangement.spacedBy(0.dp)
				} else {
					Arrangement.spacedBy(12.dp)
				},
				selectedViewMode = selectedViewMode
			) {
				if (itemCount > 0 && lazyPagingItems != null) {
					items(itemCount) { index ->
						val playlist = lazyPagingItems[index] ?: return@items

						if (selectedViewMode == ListViewMode.Grid) {
							PlaylistListScreenGridItem(
								modifier = Modifier.animateItem(),
								playlist = playlist,
								selected = playlist == state.data?.selected,
								onSelect = {
									viewModel.selected = playlist
								},
								onDeselect = {
									viewModel.clear()
								},
								onSetShareId = {
									shareId = it
								},
								onSetDeletionId = {
									deletionId = it
								},
								onPlayNext = {
									if (state.data?.selected != null) player.playNext(
										state.data?.selected as DomainSongCollection
									)
								},
								onAddToQueue = {
									if (state.data?.selected != null) player.appendQueue(
										state.data?.selected as DomainSongCollection
									)
								},
							)
						} else {
							PlaylistListScreenListItem(
								modifier = Modifier.animateItem(),
								playlist = playlist,
								selected = playlist == state.data?.selected,
								onSelect = {
									viewModel.selected = playlist
								},
								onDeselect = {
									viewModel.clear()
								},
								onSetShareId = {
									shareId = it
								},
								onSetDeletionId = {
									deletionId = it
								},
								onPlayNext = {
									if (state.data?.selected != null) player.playNext(
										state.data?.selected as DomainSongCollection
									)
								},
								onAddToQueue = {
									if (state.data?.selected != null) player.appendQueue(
										state.data?.selected as DomainSongCollection
									)
								},
							)
						}
					}
				} else if (isLoading) {
					artGridPlaceholder(viewMode = selectedViewMode)
				} else {
					item(span = { GridItemSpan(maxLineSpan) }) {
						ContentUnavailable(
							label = stringResource(info_no_playlists_short)
						)
					}
				}
			}
		}
	}

	ShareSheet(
		id = shareId,
		onDismissRequest = { shareId = null }
	)

	DeletionDialog(
		target = deletionId?.let { DeletionTarget.Playlist(it) },
		onDismissRequest = { deletionId = null },
		onRefresh = { viewModel.refreshPlaylists(true) }
	)

	if (createDialogShown) {
		PlaylistCreateDialog(
			onDismissRequest = { createDialogShown = false },
			onRefresh = { viewModel.refreshPlaylists(true) }
		)
	}
}

@Composable
private fun CreateFloatingActionButton(
	onCreatePlaylist: () -> Unit,
	onLaunchM3uPicker: (() -> Unit)?,
) {
	val scrollManager = LocalBottomBarScrollManager.current
	val preferenceManager = koinInject<PreferenceManager>()
	var fabMenuExpanded by rememberSaveable { mutableStateOf(false) }

	FloatingActionButtonMenu(
		modifier = Modifier.offset(16.dp, 16.dp), // thanks for the hardcoded padding google
		expanded = fabMenuExpanded,
		button = {
			ToggleFloatingActionButton(
				modifier = Modifier.animateFloatingActionButton(
					visible = fabMenuExpanded
						|| !scrollManager.isTriggered
						|| preferenceManager.bottomBarCollapseMode == BottomBarCollapseMode.Never,
					alignment = Alignment.BottomEnd
				),
				checked = fabMenuExpanded,
				onCheckedChange = { fabMenuExpanded = it }
			) {
				val rotation by animateFloatAsState(
					targetValue = if (fabMenuExpanded) 45f else 0f,
					animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()
				)
				val color by animateColorAsState(
					targetValue = if (fabMenuExpanded)
						MaterialTheme.colorScheme.onPrimary
					else MaterialTheme.colorScheme.onPrimaryContainer
				)
				Icon(
					modifier = Modifier
						.size(26.dp)
						.rotate(rotation),
					imageVector = Icons.Outlined.Add,
					contentDescription = stringResource(R.string.title_create_playlist),
					tint = color
				)
			}
		}
	) {
		onLaunchM3uPicker?.let { onLaunchM3uPicker ->
			FloatingActionButtonMenuItem(
				onClick = {
					fabMenuExpanded = false
					onLaunchM3uPicker()
				},
				icon = { Icon(Icons.Outlined.PlaylistAdd, null) },
				text = { Text(stringResource(R.string.action_import_m3u_playlist)) },
			)
		}
		FloatingActionButtonMenuItem(
			onClick = {
				fabMenuExpanded = false
				onCreatePlaylist()
			},
			icon = { Icon(Icons.Outlined.Add, null) },
			text = { Text(stringResource(R.string.title_create_playlist)) },
		)
	}
}
