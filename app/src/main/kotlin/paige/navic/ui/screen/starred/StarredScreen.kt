/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.starred

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import paige.navic.R
import paige.navic.core.ui.component.PullToRefreshBox
import paige.navic.core.ui.component.toolbar.NestedTopBar
import paige.navic.domain.model.DomainAlbumListType
import paige.navic.domain.model.DomainArtistListType
import paige.navic.domain.model.DomainFilter
import paige.navic.domain.model.DomainPlaylistListType
import paige.navic.domain.model.DomainSongListType
import paige.navic.domain.model.state.UiState
import paige.navic.domain.repository.SongRepository
import paige.navic.playback.PlayerRepository
import paige.navic.ui.component.layout.RootBottomBarSpace
import paige.navic.ui.screen.album.viewmodel.AlbumListViewModel
import paige.navic.ui.screen.artist.viewmodel.ArtistListViewModel
import paige.navic.ui.screen.library.dialog.LibraryDialog
import paige.navic.ui.screen.library.dialog.LibraryDialogActions
import paige.navic.ui.screen.library.dialog.LibraryDialogHost
import paige.navic.ui.screen.library.dialog.LibraryDialogViewModel
import paige.navic.ui.screen.playlist.viewmodel.PlaylistListViewModel
import paige.navic.ui.screen.song.viewmodel.SongListViewModel
import paige.navic.ui.screen.starred.component.StarredScreenContent

@Composable
fun StarredScreen() {
	val songsViewModel = koinViewModel<SongListViewModel>(
		key = "starredSongs",
		parameters = {
			parametersOf(
				DomainSongListType.FrequentlyPlayed,
				setOf(DomainFilter.Starred)
			)
		}
	)
	val songsState by songsViewModel.uiState.collectAsStateWithLifecycle()
	val songsLazyItems = songsState.data?.items?.collectAsLazyPagingItems()

	val albumsViewModel = koinViewModel<AlbumListViewModel>(
		parameters = {
			parametersOf(
				DomainAlbumListType.AlphabeticalByArtist,
				setOf(DomainFilter.Starred)
			)
		}
	)
	val albumsState by albumsViewModel.uiState.collectAsStateWithLifecycle()
	val albumsLazyItems = albumsState.data?.items?.collectAsLazyPagingItems()

	val playlistsViewModel = koinViewModel<PlaylistListViewModel>(
		parameters = {
			parametersOf(
				DomainPlaylistListType.Name,
				setOf(DomainFilter.Starred)
			)
		}
	)
	val playlistsState by playlistsViewModel.uiState.collectAsStateWithLifecycle()
	val playlistsLazyItems = playlistsState.data?.items?.collectAsLazyPagingItems()

	val artistsViewModel = koinViewModel<ArtistListViewModel>(
		parameters = {
			parametersOf(
				DomainArtistListType.AlphabeticalByName,
				setOf(DomainFilter.Starred)
			)
		}
	)
	val artistsState by artistsViewModel.uiState.collectAsStateWithLifecycle()
	val artistsLazyItems = artistsState.data?.items?.collectAsLazyPagingItems()

	val dialogViewModel = koinViewModel<LibraryDialogViewModel>()
	val dialog by dialogViewModel.dialog.collectAsStateWithLifecycle()

	val songRepository = koinInject<SongRepository>()
	val allStarredSongs by songRepository.getAllStarredSongs()
		.collectAsStateWithLifecycle(initialValue = emptyList())
	val allStarredSongIds by songRepository.getAllStarredSongIds()
		.collectAsStateWithLifecycle(initialValue = emptyList())

	val player = koinInject<PlayerRepository>()

	Scaffold(
		topBar = { NestedTopBar({ Text(stringResource(R.string.title_starred)) }) },
		bottomBar = { RootBottomBarSpace() }
	) { innerPadding ->
		val isLoading = songsState is UiState.Loading ||
			albumsState is UiState.Loading ||
			playlistsState is UiState.Loading ||
			artistsState is UiState.Loading ||
			songsLazyItems?.loadState?.refresh is LoadState.Loading ||
			albumsLazyItems?.loadState?.refresh is LoadState.Loading ||
			playlistsLazyItems?.loadState?.refresh is LoadState.Loading ||
			artistsLazyItems?.loadState?.refresh is LoadState.Loading

		PullToRefreshBox(
			modifier = Modifier
				.padding(top = innerPadding.calculateTopPadding())
				.background(MaterialTheme.colorScheme.surface),
			finished = !isLoading,
			onRefresh = {
				albumsViewModel.refreshAlbums(true)
				playlistsViewModel.refreshPlaylists(true)
				artistsViewModel.refreshArtists(true)
				songsViewModel.refreshSongs(true)
			},
			key = listOf(albumsState, playlistsState, artistsState, songsState)
		) {
			StarredScreenContent(
				innerPadding = innerPadding,
				isLoading = isLoading,
				allStarredSongs = allStarredSongs,
				allStarredSongIds = allStarredSongIds,

				songs = songsLazyItems,
				onSelectSong = { dialogViewModel.show(LibraryDialog.SongSheet(it)) },

				albums = albumsLazyItems,
				onSelectAlbum = { dialogViewModel.show(LibraryDialog.AlbumSheet(it)) },

				playlists = playlistsLazyItems,
				onSelectPlaylist = { dialogViewModel.show(LibraryDialog.PlaylistSheet(it)) },

				artists = artistsLazyItems,
				onSelectArtist = { dialogViewModel.show(LibraryDialog.ArtistSheet(it)) },
			)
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
			setSongStarred = { id, starred -> songsViewModel.starSong(id, starred) },
			setSongRating = { id, rating -> songsViewModel.rateSong(id, rating) },
			setPlaylistStarred = { id, starred -> playlistsViewModel.starPlaylist(id, starred) }
		)
	)
}
