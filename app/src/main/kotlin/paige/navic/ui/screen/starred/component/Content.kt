/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.starred.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.paging.compose.LazyPagingItems
import kotlinx.collections.immutable.toImmutableList
import paige.navic.R
import paige.navic.core.navigation.LocalNavStack
import paige.navic.core.navigation.Screen
import paige.navic.database.entity.QueueSong
import paige.navic.domain.model.DomainAlbum
import paige.navic.domain.model.DomainAlbumListType
import paige.navic.domain.model.DomainArtist
import paige.navic.domain.model.DomainArtistListType
import paige.navic.domain.model.DomainPlaylist
import paige.navic.domain.model.DomainSong
import paige.navic.domain.model.settings.ListViewMode
import paige.navic.ui.component.common.ContentUnavailable
import paige.navic.ui.component.layout.ArtCarousel
import paige.navic.ui.component.layout.ArtCarouselItem
import paige.navic.ui.component.layout.ArtGridPlaceholder

@Composable
fun StarredScreenContent(
	innerPadding: PaddingValues,
	isLoading: Boolean = false,
	allStarredSongs: List<QueueSong> = emptyList(),
	allStarredSongIds: List<String> = emptyList(),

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

	var selectedTab by rememberSaveable { mutableStateOf(StarredFilterTab.ALL) }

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
			space = 16.dp,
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
					start = innerPadding.calculateStartPadding(layoutDirection),
					end = innerPadding.calculateEndPadding(layoutDirection),
					bottom = innerPadding.calculateBottomPadding()
				),
			horizontalAlignment = Alignment.CenterHorizontally,
			verticalArrangement = Arrangement.spacedBy(16.dp)
		) {
			StarredHeaderHero(
				songCount = songCount,
				albumCount = albumCount,
				playlistCount = playlistCount,
				artistCount = artistCount,
				allStarredSongs = allStarredSongs,
				allStarredSongIds = allStarredSongIds
			)

			StarredFilterChips(
				selectedTab = selectedTab,
				onSelectTab = { selectedTab = it },
				songCount = songCount,
				albumCount = albumCount,
				playlistCount = playlistCount,
				artistCount = artistCount
			)

			if ((selectedTab == StarredFilterTab.ALL || selectedTab == StarredFilterTab.SONGS) && songCount > 0 && songs != null) {
				StarredTopSongsList(
					songs = songs,
					onSongSelected = onSelectSong
				)
			}

			if ((selectedTab == StarredFilterTab.ALL || selectedTab == StarredFilterTab.ALBUMS) && albumCount > 0 && albums != null) {
				ArtCarousel(
					title = stringResource(R.string.title_albums),
					items = albums.itemSnapshotList.items.toImmutableList(),
					destination = Screen.AlbumList(true, DomainAlbumListType.AlphabeticalByArtist)
				) { album ->
					ArtCarouselItem(
						coverArtId = album.coverArtId,
						title = album.name ?: "[unknown album]",
						subtitle = album.artistName,
						contentDescription = null,
						onSelect = { onSelectAlbum(album) },
						onClick = dropUnlessResumed {
							backStack.add(Screen.CollectionDetail(album.id))
						}
					)
				}
			}

			if ((selectedTab == StarredFilterTab.ALL || selectedTab == StarredFilterTab.PLAYLISTS) && playlistCount > 0 && playlists != null) {
				ArtCarousel(
					title = stringResource(R.string.title_playlists),
					items = playlists.itemSnapshotList.items.toImmutableList(),
					destination = Screen.PlaylistList(true)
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
						}
					)
				}
			}

			if ((selectedTab == StarredFilterTab.ALL || selectedTab == StarredFilterTab.ARTISTS) && artistCount > 0 && artists != null) {
				ArtCarousel(
					title = stringResource(R.string.title_artists),
					items = artists.itemSnapshotList.items.toImmutableList(),
					destination = Screen.ArtistList(true, DomainArtistListType.AlphabeticalByName)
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
						}
					)
				}
			}
		}
	}
}
