/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.starred.component

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.paging.compose.LazyPagingItems
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.database.entity.DownloadStatus
import paige.navic.designsystem.theme.defaultFont
import paige.navic.di.LocalNavStack
import paige.navic.domain.manager.session.DownloadManager
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.connectivity.ReachabilityFlow
import paige.navic.domain.manager.session.supportsDownloads
import paige.navic.domain.manager.ui.SnackBarManager
import paige.navic.domain.model.DomainAlbum
import paige.navic.domain.model.DomainAlbumListType
import paige.navic.domain.model.DomainArtist
import paige.navic.domain.model.DomainArtistListType
import paige.navic.domain.model.DomainFilter
import paige.navic.domain.model.DomainPlaylist
import paige.navic.domain.model.DomainSong
import paige.navic.domain.model.settings.DownloadDeletionType
import paige.navic.domain.model.settings.ListViewMode
import paige.navic.domain.model.toBitmask
import paige.navic.icons.Icons
import paige.navic.icons.filled.Play
import paige.navic.icons.filled.Star
import paige.navic.icons.outlined.Album
import paige.navic.icons.outlined.Artist
import paige.navic.icons.outlined.Check
import paige.navic.icons.outlined.Close
import paige.navic.icons.outlined.Delete
import paige.navic.icons.outlined.Download
import paige.navic.icons.outlined.DownloadOff
import paige.navic.icons.outlined.LibraryMusic
import paige.navic.icons.outlined.PlaylistPlay
import paige.navic.icons.outlined.Shuffle
import paige.navic.playback.PlayerRepository
import paige.navic.ui.component.common.ContentUnavailable
import paige.navic.ui.component.common.SongRow
import paige.navic.ui.component.dialog.DeleteDownloadTarget
import paige.navic.ui.component.dialog.rememberDownloadDeletionHandler
import paige.navic.ui.component.layout.ArtCarousel
import paige.navic.ui.component.layout.ArtCarouselItem
import paige.navic.ui.component.layout.ArtGridPlaceholder
import paige.navic.ui.navigation.Screen

private enum class StarredFilterTab {
	ALL, SONGS, ALBUMS, PLAYLISTS, ARTISTS
}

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

	var selectedTab by rememberSaveable { mutableStateOf(StarredFilterTab.ALL) }

	val songCount = songs?.itemCount ?: 0
	val albumCount = albums?.itemCount ?: 0
	val playlistCount = playlists?.itemCount ?: 0
	val artistCount = artists?.itemCount ?: 0
	val totalCount = songCount + albumCount + playlistCount + artistCount

	val allStarredSongs = remember(
		songs?.itemSnapshotList?.items,
		albums?.itemSnapshotList?.items,
		playlists?.itemSnapshotList?.items
	) {
		val fromSongs = songs?.itemSnapshotList?.items.orEmpty()
		val fromAlbums = albums?.itemSnapshotList?.items.orEmpty().flatMap { it.songs }
		val fromPlaylists = playlists?.itemSnapshotList?.items.orEmpty().flatMap { it.songs }
		(fromSongs + fromAlbums + fromPlaylists).distinctBy { it.id }
	}

	val allStarredSongIds = remember(allStarredSongs) {
		allStarredSongs.map { it.id }
	}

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
				TopSongsList(
					songs = songs,
					onSongSelected = onSelectSong
				)
			}

			if ((selectedTab == StarredFilterTab.ALL || selectedTab == StarredFilterTab.ALBUMS) && albumCount > 0 && albums != null) {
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
						}
					)
				}
			}

			if ((selectedTab == StarredFilterTab.ALL || selectedTab == StarredFilterTab.PLAYLISTS) && playlistCount > 0 && playlists != null) {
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
						}
					)
				}
			}

			if ((selectedTab == StarredFilterTab.ALL || selectedTab == StarredFilterTab.ARTISTS) && artistCount > 0 && artists != null) {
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
						}
					)
				}
			}
		}
	}
}

@Composable
private fun StarredHeaderHero(
	songCount: Int,
	albumCount: Int,
	playlistCount: Int,
	artistCount: Int,
	allStarredSongs: List<DomainSong>,
	allStarredSongIds: List<String>
) {
	val player = koinInject<PlayerRepository>()
	val snackBarManager = koinInject<SnackBarManager>()
	val downloadManager = koinInject<DownloadManager>()
	val sessionManager = koinInject<SessionManager>()
	val downloadDeletionHandler = rememberDownloadDeletionHandler()
	val scope = rememberCoroutineScope()

	val downloadStatus by downloadManager
		.getCollectionDownloadStatus(allStarredSongIds)
		.collectAsState(initial = DownloadStatus.NOT_DOWNLOADED)

	val hasSongs = allStarredSongs.isNotEmpty()
	val supportsDownloads = sessionManager.supportsDownloads()

	Card(
		modifier = Modifier
			.fillMaxWidth()
			.padding(horizontal = 16.dp, vertical = 4.dp),
		shape = MaterialTheme.shapes.extraLarge,
		colors = CardDefaults.cardColors(
			containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
		)
	) {
		Column(
			modifier = Modifier.padding(20.dp),
			verticalArrangement = Arrangement.spacedBy(16.dp)
		) {
			Row(
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(16.dp)
			) {
				Surface(
					shape = CircleShape,
					color = MaterialTheme.colorScheme.primaryContainer,
					contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
					modifier = Modifier.size(56.dp)
				) {
					Box(contentAlignment = Alignment.Center) {
						Icon(
							imageVector = Icons.Filled.Star,
							contentDescription = null,
							modifier = Modifier.size(30.dp)
						)
					}
				}

				Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
					Text(
						text = stringResource(R.string.title_starred),
						style = MaterialTheme.typography.headlineSmall,
						fontWeight = FontWeight.Bold,
						color = MaterialTheme.colorScheme.onSurface
					)

					val summaryParts = buildList {
						if (songCount > 0) add(pluralStringResource(R.plurals.count_songs, songCount, songCount))
						if (albumCount > 0) add(pluralStringResource(R.plurals.count_albums, albumCount, albumCount))
						if (playlistCount > 0) add("$playlistCount ${stringResource(R.string.title_playlists).lowercase()}")
						if (artistCount > 0) add("$artistCount ${stringResource(R.string.title_artists).lowercase()}")
					}

					Text(
						text = if (summaryParts.isNotEmpty()) summaryParts.joinToString(" • ") else stringResource(R.string.info_no_starred),
						style = MaterialTheme.typography.bodyMedium,
						color = MaterialTheme.colorScheme.onSurfaceVariant
					)
				}
			}

			HorizontalDivider(
				color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
			)

			Row(
				modifier = Modifier.fillMaxWidth(),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(10.dp)
			) {
				val buttonShape = CircleShape
				val buttonHeight = 44.dp

				Button(
					modifier = Modifier
						.weight(1f)
						.height(buttonHeight),
					onClick = {
						player.setShuffle(false)
						player.playNow(allStarredSongs)
					},
					shape = buttonShape,
					enabled = hasSongs
				) {
					Icon(
						Icons.Filled.Play,
						null,
						modifier = Modifier
							.size(22.dp)
							.padding(end = 2.dp)
					)
					Text(
						stringResource(R.string.action_play),
						maxLines = 1,
						autoSize = TextAutoSize.StepBased(
							minFontSize = 1.sp,
							maxFontSize = 15.sp
						),
						fontWeight = FontWeight.SemiBold,
						fontFamily = defaultFont(round = 100f)
					)
				}

				OutlinedButton(
					modifier = Modifier
						.weight(1f)
						.height(buttonHeight),
					onClick = {
						player.setShuffle(true)
						player.playNow(allStarredSongs, allStarredSongs.indices.random())
					},
					shape = buttonShape,
					enabled = hasSongs
				) {
					Icon(
						Icons.Outlined.Shuffle,
						null,
						modifier = Modifier
							.size(22.dp)
							.padding(end = 2.dp)
					)
					Text(
						stringResource(R.string.action_shuffle),
						maxLines = 1,
						autoSize = TextAutoSize.StepBased(
							minFontSize = 1.sp,
							maxFontSize = 15.sp
						),
						fontWeight = FontWeight.SemiBold,
						fontFamily = defaultFont(round = 100f)
					)
				}

				if (supportsDownloads) {
					val starredTitle = stringResource(R.string.title_starred)
					OutlinedButton(
						modifier = Modifier.size(width = 52.dp, height = buttonHeight),
						onClick = {
							scope.launch {
								when (downloadStatus) {
									DownloadStatus.NOT_DOWNLOADED, DownloadStatus.FAILED -> {
										downloadManager.downloadCollection(allStarredSongIds)
										snackBarManager.notify(R.string.notice_download_started)
									}

									DownloadStatus.DOWNLOADING -> {
										downloadManager.cancelCollectionDownload(allStarredSongIds)
									}

									DownloadStatus.DOWNLOADED -> {
										downloadDeletionHandler.requestDelete(
											target = DeleteDownloadTarget.Collection(
												name = starredTitle,
												songIds = allStarredSongIds,
												type = DownloadDeletionType.PLAYLIST
											),
											notifySnackBar = true
										)
									}
								}
							}
						},
						shape = buttonShape,
						enabled = allStarredSongIds.isNotEmpty() ||
							(downloadStatus == DownloadStatus.DOWNLOADED || downloadStatus == DownloadStatus.DOWNLOADING),
						contentPadding = PaddingValues(0.dp)
					) {
						when (downloadStatus) {
							DownloadStatus.DOWNLOADING -> {
								Box(contentAlignment = Alignment.Center) {
									CircularProgressIndicator(
										modifier = Modifier.size(24.dp),
										strokeWidth = 2.dp,
										color = MaterialTheme.colorScheme.primary
									)
									Icon(
										imageVector = Icons.Outlined.Close,
										contentDescription = "Cancel",
										modifier = Modifier.size(12.dp),
										tint = MaterialTheme.colorScheme.primary
									)
								}
							}

							DownloadStatus.DOWNLOADED -> {
								Icon(
									imageVector = Icons.Outlined.Delete,
									contentDescription = stringResource(R.string.action_delete_download),
									modifier = Modifier.size(24.dp),
									tint = MaterialTheme.colorScheme.primary
								)
							}

							DownloadStatus.FAILED -> {
								Icon(
									imageVector = Icons.Outlined.DownloadOff,
									contentDescription = stringResource(R.string.info_download_failed),
									modifier = Modifier.size(24.dp),
									tint = MaterialTheme.colorScheme.error
								)
							}

							else -> {
								Icon(
									imageVector = Icons.Outlined.Download,
									contentDescription = null,
									modifier = Modifier.size(24.dp)
								)
							}
						}
					}
				}
			}
		}
	}
}

@Composable
private fun StarredFilterChips(
	selectedTab: StarredFilterTab,
	onSelectTab: (StarredFilterTab) -> Unit,
	songCount: Int,
	albumCount: Int,
	playlistCount: Int,
	artistCount: Int
) {
	Row(
		modifier = Modifier
			.fillMaxWidth()
			.horizontalScroll(rememberScrollState())
			.padding(horizontal = 16.dp),
		horizontalArrangement = Arrangement.spacedBy(8.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		StarredFilterTab.entries.forEach { tab ->
			val (label, count, icon) = when (tab) {
				StarredFilterTab.ALL -> Triple(stringResource(R.string.action_see_all), 0, null)
				StarredFilterTab.SONGS -> Triple(stringResource(R.string.title_songs), songCount, Icons.Outlined.LibraryMusic)
				StarredFilterTab.ALBUMS -> Triple(stringResource(R.string.title_albums), albumCount, Icons.Outlined.Album)
				StarredFilterTab.PLAYLISTS -> Triple(stringResource(R.string.title_playlists), playlistCount, Icons.Outlined.PlaylistPlay)
				StarredFilterTab.ARTISTS -> Triple(stringResource(R.string.title_artists), artistCount, Icons.Outlined.Artist)
			}

			if (tab == StarredFilterTab.ALL || count > 0) {
				val isSelected = tab == selectedTab
				FilterChip(
					modifier = Modifier.animateContentSize(),
					selected = isSelected,
					onClick = { onSelectTab(tab) },
					label = {
						Text(
							text = if (count > 0) "$label ($count)" else label,
							maxLines = 1
						)
					},
					leadingIcon = {
						if (isSelected) {
							Icon(
								imageVector = Icons.Outlined.Check,
								contentDescription = null,
								modifier = Modifier.size(FilterChipDefaults.IconSize)
							)
						} else if (icon != null) {
							Icon(
								imageVector = icon,
								contentDescription = null,
								modifier = Modifier.size(FilterChipDefaults.IconSize)
							)
						}
					},
					shape = MaterialTheme.shapes.small
				)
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
			stringResource(R.string.title_songs),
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
