/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.artist.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import paige.navic.R
import paige.navic.database.entity.DownloadStatus
import paige.navic.icons.Icons
import paige.navic.icons.filled.Play
import paige.navic.icons.outlined.Close
import paige.navic.icons.outlined.Delete
import paige.navic.icons.outlined.Download
import paige.navic.icons.outlined.DownloadOff
import paige.navic.icons.outlined.Shuffle
import paige.navic.designsystem.theme.defaultFont

@Composable
fun ArtistActionButtons(
	onPlay: () -> Unit,
	onPlayShuffled: () -> Unit,
	onDownload: () -> Unit,
	onCancelDownload: () -> Unit,
	onDeleteDownload: () -> Unit,
	downloadStatus: DownloadStatus,
	playEnabled: Boolean,
	showDownloadButton: Boolean,
	modifier: Modifier = Modifier
) {
	Row(
		modifier = modifier
			.fillMaxWidth()
			.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
		horizontalArrangement = Arrangement.spacedBy(12.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		if (showDownloadButton) {
			ShuffleButton(
				onClick = onPlayShuffled,
				enabled = playEnabled,
				modifier = Modifier.size(width = 52.dp, height = 44.dp)
			)
			PlayButton(
				onClick = onPlay,
				enabled = playEnabled,
				modifier = Modifier
					.weight(1f)
					.height(56.dp)
			)
		} else {
			PlayButton(
				onClick = onPlay,
				enabled = playEnabled,
				modifier = Modifier
					.weight(1f)
					.height(56.dp)
			)
			ShuffleButton(
				onClick = onPlayShuffled,
				enabled = playEnabled,
				modifier = Modifier
					.weight(1f)
					.height(56.dp),
				showLabel = true
			)
		}

		if (showDownloadButton) {
			OutlinedButton(
				modifier = Modifier.size(width = 52.dp, height = 44.dp),
				onClick = {
					when (downloadStatus) {
						DownloadStatus.NOT_DOWNLOADED, DownloadStatus.FAILED -> onDownload()
						DownloadStatus.DOWNLOADING -> onCancelDownload()
						DownloadStatus.DOWNLOADED -> onDeleteDownload()
					}
				},
				shape = CircleShape,
				enabled = when (downloadStatus) {
					DownloadStatus.DOWNLOADING,
					DownloadStatus.DOWNLOADED,
					DownloadStatus.FAILED -> true

					DownloadStatus.NOT_DOWNLOADED -> playEnabled
				},
				contentPadding = PaddingValues(0.dp)
			) {
				when (downloadStatus) {
					DownloadStatus.DOWNLOADING -> {
						Box(contentAlignment = Alignment.Center) {
							CircularProgressIndicator(
								modifier = Modifier.size(24.dp),
								strokeWidth = 2.5.dp,
								color = MaterialTheme.colorScheme.primary
							)
							Icon(
								imageVector = Icons.Outlined.Close,
								contentDescription = stringResource(R.string.action_cancel_download),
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

@Composable
private fun PlayButton(
	onClick: () -> Unit,
	enabled: Boolean,
	modifier: Modifier = Modifier
) {
	Box(
		modifier = modifier
			.clip(CircleShape)
			.background(
				if (enabled) MaterialTheme.colorScheme.primary
				else MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
			)
			.clickable(enabled = enabled) {
				onClick()
			}
			.semantics { role = Role.Button },
		contentAlignment = Alignment.Center
	) {
		Row(
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(3.dp)
		) {
			Icon(
				Icons.Filled.Play,
				contentDescription = null,
				tint = MaterialTheme.colorScheme.onPrimary,
				modifier = Modifier.size(25.dp)
			)
			Text(
				stringResource(R.string.action_play),
				style = MaterialTheme.typography.labelLarge,
				color = MaterialTheme.colorScheme.onPrimary,
				fontWeight = FontWeight.SemiBold,
				fontSize = 16.sp,
				fontFamily = defaultFont(round = 100f)
			)
		}
	}
}

@Composable
private fun ShuffleButton(
	onClick: () -> Unit,
	enabled: Boolean,
	modifier: Modifier = Modifier,
	showLabel: Boolean = false
) {
	OutlinedButton(
		modifier = modifier,
		onClick = onClick,
		shape = CircleShape,
		enabled = enabled,
		contentPadding = PaddingValues(0.dp)
	) {
		if (showLabel) {
			Row(
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(3.dp)
			) {
				Icon(
					imageVector = Icons.Outlined.Shuffle,
					contentDescription = null,
					modifier = Modifier.size(25.dp)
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
		} else {
			Icon(
				imageVector = Icons.Outlined.Shuffle,
				contentDescription = stringResource(R.string.action_shuffle),
				modifier = Modifier.size(22.dp)
			)
		}
	}
}
