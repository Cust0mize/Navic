/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import kotlinx.coroutines.flow.first
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import paige.navic.R
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.SyncManager
import paige.navic.domain.model.DomainAlbumListType
import paige.navic.domain.model.DomainArtistListType
import paige.navic.domain.server.SyncProgressMessage
import paige.navic.playback.PlayerRepository
import paige.navic.ui.component.common.SyncProgressBar
import paige.navic.ui.component.layout.PullToRefreshBox
import paige.navic.ui.component.layout.RootBottomBarSpace
import paige.navic.ui.component.layout.RootTopBar
import paige.navic.ui.core.UiState
import paige.navic.ui.navigation.PersistentViewModelStoreOwner
import paige.navic.ui.screen.album.viewmodel.AlbumListViewModel
import paige.navic.ui.screen.artist.viewmodel.ArtistListViewModel
import paige.navic.ui.screen.genre.viewmodel.GenreListViewModel
import paige.navic.ui.screen.library.component.LibraryScreenContent
import paige.navic.ui.screen.library.dialog.LibraryDialog
import paige.navic.ui.screen.library.dialog.LibraryDialogActions
import paige.navic.ui.screen.library.dialog.LibraryDialogHost
import paige.navic.ui.screen.library.dialog.LibraryDialogViewModel
import paige.navic.ui.screen.playlist.viewmodel.PlaylistListViewModel
import paige.navic.ui.screen.stats.viewmodel.StatisticsViewModel
import paige.navic.ui.viewmodel.RootViewModel

@Composable
fun LibraryScreen() {
	val persistentViewModelStoreOwner = koinInject<PersistentViewModelStoreOwner>()
	val sessionManager = koinInject<SessionManager>()

	val albumsViewModel = koinViewModel<AlbumListViewModel>(
		key = "libraryAlbums",
		parameters = { parametersOf(DomainAlbumListType.Recent) },
		viewModelStoreOwner = persistentViewModelStoreOwner
	)
	val albumsState by albumsViewModel.uiState.collectAsStateWithLifecycle()
	val albumsLazyItems = albumsState.data?.items?.collectAsLazyPagingItems() ?: return

	val playlistsViewModel = koinViewModel<PlaylistListViewModel>(
		viewModelStoreOwner = persistentViewModelStoreOwner
	)
	val playlistsState by playlistsViewModel.uiState.collectAsStateWithLifecycle()
	val playlistsLazyItems = playlistsState.data?.items?.collectAsLazyPagingItems() ?: return

	val artistsViewModel = koinViewModel<ArtistListViewModel>(
		key = "libraryArtists",
		parameters = { parametersOf(DomainArtistListType.AlphabeticalByName) },
		viewModelStoreOwner = persistentViewModelStoreOwner
	)
	val artistsState by artistsViewModel.uiState.collectAsStateWithLifecycle()
	val artistsLazyItems = artistsState.data?.items?.collectAsLazyPagingItems() ?: return

	val genresViewModel = koinViewModel<GenreListViewModel>(
		viewModelStoreOwner = persistentViewModelStoreOwner
	)
	val genresState by genresViewModel.uiState.collectAsStateWithLifecycle()
	val genresLazyItems = genresState.data?.collectAsLazyPagingItems() ?: return

	val dialogViewModel = koinViewModel<LibraryDialogViewModel>()
	val dialog by dialogViewModel.dialog.collectAsStateWithLifecycle()

	val statsViewModel = koinViewModel<StatisticsViewModel>(
		viewModelStoreOwner = persistentViewModelStoreOwner
	)
	val statsState by statsViewModel.state.collectAsStateWithLifecycle()

	val syncManager = koinInject<SyncManager>()
	val syncState by syncManager.syncState.collectAsStateWithLifecycle()
	val listsLoading = albumsState is UiState.Loading ||
		playlistsState is UiState.Loading ||
		artistsState is UiState.Loading ||
		genresState is UiState.Loading

	val player = koinInject<PlayerRepository>()

	val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

	LaunchedEffect(syncState.isSyncing) {
		if (!syncState.isSyncing) {
			val indexer = sessionManager.indexer

			if (indexer != null) {
				indexer.index().first { it.message == SyncProgressMessage.Finished }
			} else {
				albumsViewModel.refreshAlbums(false)
				playlistsViewModel.refreshPlaylists(false)
				artistsViewModel.refreshArtists(false)
				genresViewModel.refreshGenres(false)
			}
		}
	}

	val gridState = rememberLazyGridState()
	val rootViewModel = koinViewModel<RootViewModel>()
	LaunchedEffect(Unit) {
		rootViewModel.events.collect { event ->
			if (event is RootViewModel.Event.ScrollToTop) {
				gridState.animateScrollToItem(0)
			}
		}
	}

	Scaffold(
		topBar = {
			RootTopBar(
				{
					Text(stringResource(R.string.title_library))
				}, scrollBehavior
			)
			SyncProgressBar(
				modifier = Modifier.systemBarsPadding(),
				visible = syncState.isSyncing || listsLoading,
				progress = if (syncState.isSyncing) {
					syncState.progress.takeIf { it > 0f }
				} else {
					null
				}
			)
		},
		bottomBar = { RootBottomBarSpace() }
	) { innerPadding ->
		Box(
			modifier = Modifier
				.fillMaxSize()
				.padding(top = innerPadding.calculateTopPadding())
				.background(MaterialTheme.colorScheme.surface)
		) {
			PullToRefreshBox(
				modifier = Modifier.fillMaxSize(),
				finished = !listsLoading,
				onRefresh = {
					albumsViewModel.refreshAlbums(true)
					playlistsViewModel.refreshPlaylists(true)
					artistsViewModel.refreshArtists(true)
					genresViewModel.refreshGenres(true)
				},
				key = listOf(albumsState, playlistsState, artistsState, genresState)
			) {
				LibraryScreenContent(
					state = gridState,
					scrollBehavior = scrollBehavior,
					innerPadding = innerPadding,

					albumsState = albumsLazyItems,
					onSelectAlbum = { dialogViewModel.show(LibraryDialog.AlbumSheet(it)) },

					artistsState = artistsLazyItems,
					onSelectArtist = { dialogViewModel.show(LibraryDialog.ArtistSheet(it)) },

					playlistsState = playlistsLazyItems,
					onSelectPlaylist = { dialogViewModel.show(LibraryDialog.PlaylistSheet(it)) },

					genresState = genresLazyItems,
					statsState = statsState
				)
			}
		}
	}

	LibraryDialogHost(
		dialog = dialog,
		onDismiss = dialogViewModel::dismiss,
		onShow = dialogViewModel::show,
		actions = LibraryDialogActions(
			setAlbumStarred = { id, starred -> albumsViewModel.starAlbum(id, starred) },
			setAlbumRating = { id, rating -> albumsViewModel.setRating(id, rating) },
			setArtistStarred = { id, starred -> artistsViewModel.starArtist(id, starred) },
			playArtistNext = { artistsViewModel.playArtistAlbumsNext(player, it) },
			addArtistToQueue = { artistsViewModel.addArtistAlbumsToQueue(player, it) },
			refreshPlaylists = { playlistsViewModel.refreshPlaylists(true) }
		)
	)
}
