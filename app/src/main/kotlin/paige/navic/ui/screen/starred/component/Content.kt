/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.starred.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.paging.compose.LazyPagingItems
import kotlinx.collections.immutable.toImmutableList
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.di.LocalNavStack
import paige.navic.domain.manager.session.DownloadManager
import paige.navic.domain.manager.session.connectivity.ReachabilityFlow
import paige.navic.domain.model.DomainAlbum
import paige.navic.domain.model.DomainAlbumListType
import paige.navic.domain.model.DomainArtist
import paige.navic.domain.model.DomainArtistListType
import paige.navic.domain.model.DomainFilter
import paige.navic.domain.model.DomainPlaylist
import paige.navic.domain.model.DomainSong
import paige.navic.domain.model.settings.ListViewMode
import paige.navic.domain.model.toBitmask
import paige.navic.playback.PlayerRepository
import paige.navic.ui.component.common.ContentUnavailable
import paige.navic.ui.component.common.SongRow
import paige.navic.ui.component.layout.ArtCarousel
import paige.navic.ui.component.layout.ArtCarouselItem
import paige.navic.ui.component.layout.ArtGridPlaceholder
import paige.navic.ui.navigation.Screen

@Composable
fun StarredScreenContent(
	innerPadding: PaddingValues,
	isLoading: Boolean = false,

	songs: LazyPagingItems<DomainSong>?,
	onSelectSong: (DomainSong) -> Unit,

	// albums
	albums: LazyPagingItems<DomainAlbum>?,
	onSelectAlbum: (DomainAlbum) -> Unit,

	// playlists
	playlists: LazyPagingItems<DomainPlaylist>? = null,
	onSelectPlaylist: (DomainPlaylist) -> Unit = {},

	// artists
	artists: LazyPagingItems<DomainArtist>?,
	onSelectArtist: (DomainArtist) -> Unit,
) {
	val backStack = LocalNavStack.current

	val layoutDirection = LocalLayoutDirection.current

	val scrollState = rememberScrollState()

	val songCount = songs?.itemCount ?: 0
	val albumCount = albums?.itemCount ?: 0
	val playlistCount = playlists?.itemCount ?: 0
	val artistCount = artists?.itemCount ?: 0
	val totalCount = songCount + albumCount + playlistCount + artistCount

	Column(
		modifier = Modifier
			.fillMaxSize()
			.verticalScroll(state = scrollState),
		verticalArrangement = Arrangement.spacedBy(
			space = 12.dp,
			alignment = if (totalCount == 0 && !isLoading) Alignment.CenterVertically else Alignment.Top
		),
		horizontalAlignment = Alignment.CenterHorizontally,
	) {
		if (totalCount == 0) {
			if (isLoading) {
				Column(
					modifier = Modifier.padding(innerPadding),
					verticalArrangement = Arrangement.spacedBy(12.dp)
				) {
					repeat(8) {
						ArtGridPlaceholder(viewMode = ListViewMode.List)
					}
				}
			} else {
				ContentUnavailable(
					label = stringResource(R.string.info_no_starred)
				)
			}
			return@Column
		}
		Column(
			modifier = Modifier
				.fillMaxWidth()
				.padding(
					start = innerPadding.calculateStartPadding(
						layoutDirection
					)
				)
				.padding(
					end = innerPadding.calculateEndPadding(
						layoutDirection
					)
				)
				.padding(
					bottom = innerPadding.calculateBottomPadding()
				), horizontalAlignment = Alignment.CenterHorizontally
		) {
			if (songCount > 0 && songs != null) {
				TopSongsList(
					songs = songs,
					onSongSelected = onSelectSong
				)
			}
			if (albumCount > 0 && albums != null) {
				ArtCarousel(
					stringResource(R.string.title_albums),
					albums.itemSnapshotList.items.toImmutableList(),
					Screen.AlbumList(true, DomainAlbumListType.AlphabeticalByArtist)
				) { album ->
					ArtCarouselItem(
						coverArtId = album.coverArtId,
						title = album.name ?: "[unknown album]",
						subtitle = album.artistName,
						contentDescription = null,
						onSelect = { onSelectAlbum(album) },
						onClick = dropUnlessResumed {
							backStack.add(Screen.CollectionDetail(album.id))
						})
				}
			}
			if (playlistCount > 0 && playlists != null) {
				ArtCarousel(
					stringResource(R.string.title_playlists),
					playlists.itemSnapshotList.items.toImmutableList(),
					Screen.PlaylistList(true)
				) { playlist ->
					ArtCarouselItem(
						coverArtId = playlist.coverArtId,
						title = playlist.name ?: "[unknown playlist]",
						subtitle = pluralStringResource(
							R.plurals.count_songs, playlist.songCount, playlist.songCount
						),
						contentDescription = null,
						onSelect = { onSelectPlaylist(playlist) },
						onClick = dropUnlessResumed {
							backStack.add(Screen.CollectionDetail(playlist.id))
						})
				}
			}
			if (artistCount == 0 || artists == null) return@Column
			ArtCarousel(
				stringResource(R.string.title_artists),
				artists.itemSnapshotList.items.toImmutableList(),
				Screen.ArtistList(true, DomainArtistListType.AlphabeticalByName)
			) { artist ->
				ArtCarouselItem(
					coverArtId = artist.coverArtId,
					title = artist.name,
					subtitle = pluralStringResource(
						R.plurals.count_albums, artist.albumCount, artist.albumCount
					),
					contentDescription = null,
					onSelect = { onSelectArtist(artist) },
					onClick = dropUnlessResumed {
						backStack.add(Screen.ArtistDetail(artist.id))
					})
			}
		}
	}
}

@Composable
private fun TopSongsList(
	songs: LazyPagingItems<DomainSong>,
	onSongSelected: (DomainSong) -> Unit
) {
	val backStack = LocalNavStack.current

	val reachabilityFlow = koinInject<ReachabilityFlow>()
	val isReachable by reachabilityFlow.isReachable.collectAsStateWithLifecycle()

	val downloadManager = koinInject<DownloadManager>()
	val allDownloads by downloadManager.allDownloads.collectAsStateWithLifecycle(
		initialValue = emptyList()
	)
	val downloadsMap = remember(allDownloads) { allDownloads.associateBy { it.songId } }

	val player = koinInject<PlayerRepository>()
	val playerState by player.uiState.collectAsStateWithLifecycle()

	Row(
		modifier = Modifier
			.heightIn(min = 32.dp)
			.padding(top = 8.dp)
			.padding(horizontal = 16.dp)
			.fillMaxWidth(),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.SpaceBetween
	) {
		Text(
			stringResource(R.string.option_sort_frequent),
			style = MaterialTheme.typography.titleMediumEmphasized,
			fontWeight = FontWeight(600)
		)
		Text(
			stringResource(R.string.action_see_all),
			style = MaterialTheme.typography.labelLarge,
			color = MaterialTheme.colorScheme.primary,
			modifier = Modifier.clickable(onClick = dropUnlessResumed {
				backStack.add(
					Screen.SongList(
						nested = true,
						filters = setOf(DomainFilter.Starred).toBitmask()
					)
				)
			})
		)
	}
	BoxWithConstraints(
		modifier = Modifier.fillMaxWidth()
	) {
		val columnWidth = maxWidth.coerceAtMost(600.dp)

		Row(
			modifier = Modifier
				.fillMaxWidth()
				.horizontalScroll(
					state = rememberScrollState()
				)
		) {
			val pagedSongs = remember(songs) {
				return@remember buildList {
					for (n in 0..<songs.itemCount.coerceAtMost(9)) {
						songs[n]?.let {
							add(it)
						}
					}
				}
			}
			pagedSongs.chunked(3).forEach { chunk ->
				Column(
					modifier = Modifier.width(columnWidth)
				) {
					chunk.forEach { song ->
						val index = pagedSongs.indexOf(song)
						val download = downloadsMap[song.id]
						SongRow(
							modifier = Modifier.fillMaxWidth(),
							song = song,
							onClick = {
								if (playerState.currentSong?.id != song.id) {
									player.playNow(pagedSongs, index)
								} else {
									player.togglePlay()
								}
							},
							onLongClick = { onSongSelected(song) },
							download = download,
							isOnline = isReachable
						)
					}
				}
			}
		}
	}
}
