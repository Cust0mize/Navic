/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.genre

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import paige.navic.database.entity.toQueueSong
import paige.navic.domain.manager.session.DownloadManager
import paige.navic.domain.model.DomainAlbumListType
import paige.navic.domain.model.DomainSongListType
import paige.navic.playback.PlayerRepository
import paige.navic.ui.component.layout.NestedTopBar
import paige.navic.ui.component.layout.PullToRefreshBox
import paige.navic.ui.component.layout.RootBottomBarSpace
import paige.navic.ui.core.UiState
import paige.navic.ui.screen.album.viewmodel.AlbumListViewModel
import paige.navic.ui.screen.genre.component.GenreDetailScreenContent
import paige.navic.ui.screen.library.dialog.LibraryDialog
import paige.navic.ui.screen.library.dialog.LibraryDialogActions
import paige.navic.ui.screen.library.dialog.LibraryDialogHost
import paige.navic.ui.screen.library.dialog.LibraryDialogViewModel
import paige.navic.ui.screen.song.viewmodel.SongListViewModel

@Composable
fun GenreDetailScreen(
	genreName: String
) {
	val player = koinInject<PlayerRepository>()
	val downloadManager = koinInject<DownloadManager>()
	val dialogViewModel = koinViewModel<LibraryDialogViewModel>()
	val dialog by dialogViewModel.dialog.collectAsStateWithLifecycle()

	val songsViewModel = koinViewModel<SongListViewModel>(
		key = "genre_detail_songs_$genreName",
		parameters = { parametersOf(DomainSongListType.ByGenre(genreName)) }
	)
	val songsState by songsViewModel.uiState.collectAsStateWithLifecycle()
	val songsLazyItems = songsState.data?.items?.collectAsLazyPagingItems() ?: return

	val albumsViewModel = koinViewModel<AlbumListViewModel>(
		key = "genre_detail_albums_$genreName",
		parameters = { parametersOf(DomainAlbumListType.ByGenre(genreName)) }
	)
	val albumsState by albumsViewModel.uiState.collectAsStateWithLifecycle()
	val albumsLazyItems = albumsState.data?.items?.collectAsLazyPagingItems() ?: return

	val allDownloads by downloadManager.allDownloads.collectAsStateWithLifecycle(
		initialValue = emptyList()
	)
	val isReachable by songsViewModel.isReachable.collectAsStateWithLifecycle()

	Scaffold(
		topBar = { NestedTopBar({ Text(genreName) }) },
		bottomBar = { RootBottomBarSpace() }
	) { innerPadding ->
		PullToRefreshBox(
			modifier = Modifier
				.padding(top = innerPadding.calculateTopPadding())
				.background(MaterialTheme.colorScheme.surface),
			finished = albumsState !is UiState.Loading &&
				songsState !is UiState.Loading,
			onRefresh = {
				albumsViewModel.refreshAlbums(true)
				songsViewModel.refreshSongs(true)
			},
			key = listOf(albumsState, songsState)
		) {
			GenreDetailScreenContent(
				genreName = genreName,
				innerPadding = innerPadding,
				isOnline = isReachable,

				songs = songsLazyItems,
				allDownloads = allDownloads,
				onSelectSong = { dialogViewModel.show(LibraryDialog.SongSheet(it)) },
				onPlaySong = { index ->
					player.playNow(songsLazyItems.itemSnapshotList.items.map { it.toQueueSong() }, index)
				},

				albumsState = albumsLazyItems,
				onSelectAlbum = { dialogViewModel.show(LibraryDialog.AlbumSheet(it)) },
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
			setSongStarred = { id, starred -> songsViewModel.starSong(id, starred) },
			setSongRating = { id, rating -> songsViewModel.rateSong(id, rating) }
		)
	)
}
