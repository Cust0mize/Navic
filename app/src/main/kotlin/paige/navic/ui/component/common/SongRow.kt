/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.component.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.core.ui.component.MarqueeText
import paige.navic.core.ui.component.Waveform
import paige.navic.database.entity.DownloadEntity
import paige.navic.database.entity.DownloadStatus
import paige.navic.domain.manager.session.DownloadManager
import paige.navic.domain.manager.session.connectivity.ReachabilityFlow
import paige.navic.domain.model.DomainExplicitStatus
import paige.navic.domain.model.DomainSong
import paige.navic.domain.model.settings.ExplicitContentPlayback
import paige.navic.icons.Icons
import paige.navic.icons.filled.Star
import paige.navic.icons.outlined.Check
import paige.navic.icons.outlined.DownloadOff
import paige.navic.icons.outlined.Lock
import paige.navic.icons.outlined.Offline
import paige.navic.icons.outlined.SdCardAlert
import paige.navic.playback.PlayerRepository
import paige.navic.preferences.PreferenceManager
import paige.navic.ui.util.InlineExplicitIcon
import paige.navic.ui.util.buildSongInfoString

@Composable
fun SongRow(
	modifier: Modifier = Modifier,
	song: DomainSong,
	onClick: () -> Unit,
	onLongClick: () -> Unit,
	download: DownloadEntity? = null
) {
	val preferenceManager = koinInject<PreferenceManager>()
	val reachability = koinInject<ReachabilityFlow>()
	val isReachable by reachability.isReachable.collectAsStateWithLifecycle()
	val player = koinInject<PlayerRepository>()
	val playerState by player.uiState.collectAsStateWithLifecycle()
	val downloadManager = koinInject<DownloadManager>()
	val unavailableSongs by downloadManager.unavailableSongs.collectAsStateWithLifecycle()

	val isDownloaded = download?.status == DownloadStatus.DOWNLOADED
	val isDownloadUnavailable = isDownloaded && song.id in unavailableSongs
	val isCurrentTrack = playerState.currentSong?.id == song.id
	val isExplicit = song.explicitStatus == DomainExplicitStatus.Explicit
		&& preferenceManager.explicitContentPlayback != ExplicitContentPlayback.Allowed
	val maybeUnavailable = !isReachable && !isDownloaded

	ListItem(
		modifier = modifier
			.width(400.dp)
			.alpha(if (isExplicit) .5f else 1f),
		onClick = onClick,
		onLongClick = onLongClick,
		enabled = !isExplicit,
		verticalAlignment = Alignment.CenterVertically,
		content = {
			Text(
				text = buildAnnotatedString {
					append(song.title)
					if (song.explicitStatus == DomainExplicitStatus.Explicit) {
						append(" ")
						appendInlineContent("InlineExplicitIcon")
					}
				},
				inlineContent = InlineExplicitIcon,
				maxLines = 2
			)
		},
		supportingContent = {
			Column {
				MarqueeText(
					buildSongInfoString(
						song = song,
						showPlayCount = true
					)
				)
				val userRating = song.userRating
				if (userRating != null && userRating != 0) {
					SmallRatingRow(rating = userRating)
				}
			}
		},
		leadingContent = {
			CoverArt(
				coverArtId = song.coverArtId,
				modifier = Modifier.size(50.dp),
				shape = preferenceManager.coverArtShape.decreasedShape
			)
		},
		trailingContent = {
			Row(verticalAlignment = Alignment.CenterVertically) {
				if (song.starredAt != null) {
					Icon(
						Icons.Filled.Star,
						null,
						modifier = Modifier.size(16.dp)
					)
					Spacer(Modifier.width(8.dp))
				}
				if (isExplicit) {
					Icon(
						Icons.Outlined.Lock,
						stringResource(R.string.info_explicit),
						modifier = Modifier.size(20.dp)
					)
					Spacer(Modifier.width(6.dp))
				}
				if (maybeUnavailable) {
					Icon(
						Icons.Outlined.Offline,
						stringResource(R.string.info_not_available_offline),
						modifier = Modifier.size(20.dp)
					)
					Spacer(Modifier.width(6.dp))
				}
				if (download != null && !isCurrentTrack) {
					when (download.status) {
						DownloadStatus.DOWNLOADING -> {
							CircularProgressIndicator(
								progress = { download.progress },
								modifier = Modifier.size(16.dp),
								strokeWidth = 2.dp
							)
							Spacer(Modifier.width(8.dp))
						}

						DownloadStatus.DOWNLOADED -> {
							if (isDownloadUnavailable) {
								Icon(
									Icons.Outlined.SdCardAlert,
									contentDescription = stringResource(R.string.info_download_storage_unavailable),
									modifier = Modifier.size(16.dp),
									tint = MaterialTheme.colorScheme.error
								)
							} else {
								Icon(
									Icons.Outlined.Check,
									contentDescription = stringResource(R.string.info_downloaded),
									modifier = Modifier.size(16.dp),
									tint = MaterialTheme.colorScheme.primary
								)
							}
							Spacer(Modifier.width(8.dp))
						}

						DownloadStatus.FAILED -> {
							Icon(
								Icons.Outlined.DownloadOff,
								contentDescription = stringResource(R.string.info_download_failed),
								modifier = Modifier.size(16.dp),
								tint = MaterialTheme.colorScheme.error
							)
							Spacer(Modifier.width(8.dp))
						}

						else -> {}
					}
				}
				if (isCurrentTrack) {
					Waveform(
						modifier = Modifier.padding(end = 12.dp),
						isPlaying = !playerState.isPaused
					)
				}
			}
		}
	)
}
