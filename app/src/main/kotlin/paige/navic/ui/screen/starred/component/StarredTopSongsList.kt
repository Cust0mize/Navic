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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.paging.compose.LazyPagingItems
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.database.entity.toQueueSong
import paige.navic.di.LocalNavStack
import paige.navic.domain.manager.session.DownloadManager
import paige.navic.domain.manager.session.connectivity.ReachabilityFlow
import paige.navic.domain.model.DomainFilter
import paige.navic.domain.model.DomainSong
import paige.navic.domain.model.toBitmask
import paige.navic.playback.PlayerRepository
import paige.navic.ui.component.common.SongRow
import paige.navic.ui.navigation.Screen

@Composable
fun StarredTopSongsList(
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
									player.playNow(pagedSongs.map { it.toQueueSong() }, index)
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
