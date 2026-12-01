/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.starred.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.database.entity.DownloadStatus
import paige.navic.designsystem.theme.defaultFont
import paige.navic.domain.manager.session.DownloadManager
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.supportsDownloads
import paige.navic.domain.manager.ui.SnackBarManager
import paige.navic.domain.model.DomainSong
import paige.navic.domain.model.settings.DownloadDeletionType
import paige.navic.icons.Icons
import paige.navic.icons.filled.Play
import paige.navic.icons.filled.Star
import paige.navic.icons.outlined.Close
import paige.navic.icons.outlined.Delete
import paige.navic.icons.outlined.Download
import paige.navic.icons.outlined.DownloadOff
import paige.navic.icons.outlined.Shuffle
import paige.navic.playback.PlayerRepository
import paige.navic.ui.component.dialog.DeleteDownloadTarget
import paige.navic.ui.component.dialog.rememberDownloadDeletionHandler

@Composable
fun StarredHeaderHero(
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
		.collectAsStateWithLifecycle(initialValue = DownloadStatus.NOT_DOWNLOADED)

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

					val songsText = if (songCount > 0) pluralStringResource(R.plurals.count_songs, songCount, songCount) else null
					val albumsText = if (albumCount > 0) pluralStringResource(R.plurals.count_albums, albumCount, albumCount) else null
					val playlistsLabel = stringResource(R.string.title_playlists).lowercase()
					val artistsLabel = stringResource(R.string.title_artists).lowercase()

					val summaryText = remember(
						songCount,
						albumCount,
						playlistCount,
						artistCount,
						songsText,
						albumsText,
						playlistsLabel,
						artistsLabel
					) {
						listOfNotNull(
							songsText,
							albumsText,
							if (playlistCount > 0) "$playlistCount $playlistsLabel" else null,
							if (artistCount > 0) "$artistCount $artistsLabel" else null
						).joinToString(" • ")
					}

					Text(
						text = summaryText.ifEmpty { stringResource(R.string.info_no_starred) },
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
						imageVector = Icons.Filled.Play,
						contentDescription = null,
						modifier = Modifier
							.size(22.dp)
							.padding(end = 2.dp)
					)
					Text(
						text = stringResource(R.string.action_play),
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
						imageVector = Icons.Outlined.Shuffle,
						contentDescription = null,
						modifier = Modifier
							.size(22.dp)
							.padding(end = 2.dp)
					)
					Text(
						text = stringResource(R.string.action_shuffle),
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
										contentDescription = stringResource(R.string.action_cancel),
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
