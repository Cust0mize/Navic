/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.collections.immutable.toImmutableList
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import paige.navic.R
import paige.navic.core.common.util.toSummaryString
import paige.navic.core.navigation.LocalNavStack
import paige.navic.core.navigation.Screen
import paige.navic.core.ui.component.toolbar.NestedTopBar
import paige.navic.designsystem.theme.NavicTheme
import paige.navic.domain.model.DomainAlbumListType
import paige.navic.domain.model.DomainArtist
import paige.navic.domain.model.DomainSongListType
import paige.navic.domain.model.settings.StatsCalculationMode
import paige.navic.icons.Icons
import paige.navic.icons.filled.Headphones
import paige.navic.icons.filled.Star
import paige.navic.icons.outlined.Check
import paige.navic.icons.outlined.MoreVert
import paige.navic.icons.outlined.Note
import paige.navic.preferences.PreferenceManager
import paige.navic.ui.component.layout.ArtCarousel
import paige.navic.ui.component.layout.ArtCarouselItem
import paige.navic.ui.component.layout.RootBottomBarSpace
import paige.navic.ui.component.layout.RootTopBar
import paige.navic.ui.component.sheet.ArtistSheet
import paige.navic.ui.screen.stats.component.StatSummaryCard
import paige.navic.ui.screen.stats.component.TopArtistItem
import paige.navic.ui.screen.stats.viewmodel.StatisticsViewModel

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun StatisticsScreen(
	nested: Boolean = false
) {
	val preferenceManager = koinInject<PreferenceManager>()
	val viewModel = koinViewModel<StatisticsViewModel>()
	val state by viewModel.state.collectAsStateWithLifecycle()
	val starredSongs by viewModel.starredSongs.collectAsStateWithLifecycle()
	val backStack = LocalNavStack.current
	val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

	var selectedArtist by remember { mutableStateOf<DomainArtist?>(null) }

	val topBarActions: @Composable RowScope.() -> Unit = {
		Box {
			var menuExpanded by rememberSaveable { mutableStateOf(false) }
			IconButton(onClick = { menuExpanded = true }) {
				Icon(
					imageVector = Icons.Outlined.MoreVert,
					contentDescription = stringResource(R.string.option_stats_calculation)
				)
			}
			DropdownMenu(
				expanded = menuExpanded,
				onDismissRequest = { menuExpanded = false }
			) {
				StatsCalculationMode.entries.forEach { mode ->
					val isSelected = preferenceManager.statsCalculationMode == mode
					DropdownMenuItem(
						text = {
							val text = when (mode) {
								StatsCalculationMode.Duration -> stringResource(R.string.option_stats_duration)
								StatsCalculationMode.PlayCount -> stringResource(R.string.option_stats_play_count)
							}
							Text(
								text = text,
								fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
							)
						},
						trailingIcon = {
							if (isSelected) {
								Icon(
									imageVector = Icons.Outlined.Check,
									contentDescription = null
								)
							}
						},
						onClick = {
							preferenceManager.statsCalculationMode = mode
							menuExpanded = false
						}
					)
				}
			}
		}
	}

	NavicTheme {
		Scaffold(
			topBar = {
				if (!nested) {
					RootTopBar(
						title = { Text(stringResource(R.string.title_statistics)) },
						scrollBehavior = scrollBehavior,
						actions = topBarActions
					)
				} else {
					NestedTopBar(
						title = { Text(stringResource(R.string.title_statistics)) },
						actions = topBarActions
					)
				}
			},
			bottomBar = { RootBottomBarSpace() }
		) { contentPadding ->
			if (state.isLoading) {
				Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
					CircularProgressIndicator()
				}
			} else {
				LazyVerticalGrid(
					modifier = Modifier
						.fillMaxSize()
						.let {
							if (!nested) it.nestedScroll(scrollBehavior.nestedScrollConnection) else it
						},
					contentPadding = contentPadding,
					columns = GridCells.Fixed(2),
					horizontalArrangement = Arrangement.spacedBy(8.dp)
				) {
					item(span = { GridItemSpan(maxLineSpan) }) {
						val color = MaterialTheme.colorScheme.primary
						val contentColor = MaterialTheme.colorScheme.onPrimary
						StatSummaryCard(
							color = color,
							contentColor = contentColor,
							horizontal = true,
							label = stringResource(R.string.info_total_listening_time),
							value = state.totalDuration.toSummaryString(),
							icon = {
								Surface(
									color = contentColor,
									contentColor = color,
									shape = MaterialShapes.Cookie9Sided.toShape()
								) {
									Icon(
										imageVector = Icons.Filled.Headphones,
										contentDescription = null,
										modifier = Modifier
											.padding(16.dp)
											.size(32.dp)
									)
								}
							},
							modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
						)
					}

					item {
						val color = MaterialTheme.colorScheme.primaryContainer
						val contentColor = MaterialTheme.colorScheme.onPrimaryContainer
						StatSummaryCard(
							color = color,
							contentColor = contentColor,
							label = stringResource(R.string.info_total_plays),
							value = state.totalPlays.toString(),
							icon = {
								Surface(
									color = contentColor,
									contentColor = color,
									shape = MaterialShapes.Clover4Leaf.toShape()
								) {
									Icon(
										imageVector = Icons.Outlined.Note,
										contentDescription = null,
										modifier = Modifier.padding(12.dp)
									)
								}
							},
							modifier = Modifier.padding(start = 16.dp)
						)
					}

					item {
						val color = MaterialTheme.colorScheme.onTertiaryContainer
						val contentColor = MaterialTheme.colorScheme.tertiaryContainer
						StatSummaryCard(
							color = color,
							contentColor = contentColor,
							label = stringResource(R.string.info_starred_songs),
							value = starredSongs.count().toString(),
							icon = {
								Surface(
									color = contentColor,
									contentColor = color,
									shape = MaterialShapes.VerySunny.toShape()
								) {
									Icon(
										imageVector = Icons.Filled.Star,
										contentDescription = null,
										modifier = Modifier.padding(12.dp)
									)
								}
							},
							modifier = Modifier.padding(end = 16.dp)
						)
					}

					if (state.topArtists.isNotEmpty()) {
						item(span = { GridItemSpan(maxLineSpan) }) {
							Text(
								text = stringResource(R.string.title_top_artists),
								style = MaterialTheme.typography.titleMediumEmphasized,
								fontWeight = FontWeight(600),
								modifier = Modifier
									.heightIn(min = 32.dp)
									.padding(top = 12.dp, start = 16.dp)
									.semantics { heading() }
							)
						}
					}
					items(
						items = state.topArtists,
						key = { it.artist.id },
						span = { GridItemSpan(maxLineSpan) }
					) { stats ->
						val isDurationMode =
							preferenceManager.statsCalculationMode == StatsCalculationMode.Duration
						val maxVal = if (isDurationMode) {
							state.topArtists.firstOrNull()?.listeningTime?.inWholeMilliseconds?.toFloat()
								?: 1f
						} else {
							state.topArtists.firstOrNull()?.playCount?.toFloat() ?: 1f
						}
						val currentVal = if (isDurationMode) {
							stats.listeningTime.inWholeMilliseconds.toFloat()
						} else {
							stats.playCount.toFloat()
						}
						val ratio = if (maxVal > 0f) {
							(currentVal / maxVal).coerceIn(0f, 1f)
						} else 0f
						TopArtistItem(
							stats = stats,
							ratio = ratio,
							onClick = { backStack.add(Screen.ArtistDetail(stats.artist.id)) },
							onLongClick = { selectedArtist = stats.artist }
						)
					}

					item(span = { GridItemSpan(maxLineSpan) }) {
						ArtCarousel(
							title = stringResource(R.string.title_top_albums),
							items = state.topAlbums.toImmutableList(),
							destination = Screen.AlbumList(true, DomainAlbumListType.Frequent)
						) { album ->
							ArtCarouselItem(
								coverArtId = album.album.coverArtId,
								title = album.album.name ?: "[unknown album]",
								subtitle = album.album.artistName,
								playCount = album.playCount,
								duration = album.listeningTime,
								contentDescription = null,
								onClick = {
									backStack.add(Screen.CollectionDetail(album.album.id))
								}
							)
						}
					}

					item(span = { GridItemSpan(maxLineSpan) }) {
						ArtCarousel(
							title = stringResource(R.string.title_top_songs),
							items = state.topSongs.toImmutableList(),
							destination = Screen.SongList(true, DomainSongListType.FrequentlyPlayed)
						) { song ->
							ArtCarouselItem(
								coverArtId = song.song.coverArtId,
								title = song.song.title,
								subtitle = song.song.artistName,
								playCount = song.playCount,
								duration = song.listeningTime,
								contentDescription = null,
								onClick = {
									backStack.add(
										Screen.SongDetailScreen(
											song.song.id,
											song.song.coverArtId
										)
									)
								}
							)
						}
					}
				}
			}
		}

		selectedArtist?.let {
			ArtistSheet(
				onDismissRequest = { selectedArtist = null },
				artist = it
			)
		}
	}
}
