/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.artist.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.icons.Icons
import paige.navic.icons.brand.LastFM
import paige.navic.preferences.PreferenceManager
import paige.navic.ui.component.common.CoverArt
import paige.navic.ui.component.sheet.ModalBottomSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistBioSheet(
	artistName: String,
	coverArtId: String?,
	biography: String?,
	lastFmUrl: String?,
	presented: Boolean,
	onDismissRequest: () -> Unit
) {
	if (!presented || biography.isNullOrBlank()) return
	val uriHandler = LocalUriHandler.current
	val preferenceManager = koinInject<PreferenceManager>()

	ModalBottomSheet(
		onDismissRequest = onDismissRequest,
		sheetTitle = artistName
	) {
		Column(
			modifier = Modifier
				.fillMaxWidth()
				.padding(horizontal = 20.dp)
				.padding(bottom = 24.dp)
				.verticalScroll(rememberScrollState()),
			verticalArrangement = Arrangement.spacedBy(16.dp)
		) {
			Row(
				modifier = Modifier.fillMaxWidth(),
				horizontalArrangement = Arrangement.spacedBy(16.dp),
				verticalAlignment = Alignment.CenterVertically
			) {
				CoverArt(
					coverArtId = coverArtId,
					modifier = Modifier.size(64.dp),
					shape = preferenceManager.artistImageShape.decreasedShape
				)
				Column(
					verticalArrangement = Arrangement.spacedBy(4.dp)
				) {
					Text(
						text = artistName,
						style = MaterialTheme.typography.titleLarge.copy(
							fontWeight = FontWeight.Bold
						),
						color = MaterialTheme.colorScheme.onSurface
					)
					Surface(
						shape = MaterialTheme.shapes.small,
						color = MaterialTheme.colorScheme.secondaryContainer
					) {
						Text(
							text = stringResource(R.string.title_artist),
							style = MaterialTheme.typography.labelSmall,
							color = MaterialTheme.colorScheme.onSecondaryContainer,
							modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
						)
					}
				}
			}

			Surface(
				modifier = Modifier.fillMaxWidth(),
				shape = MaterialTheme.shapes.extraLarge,
				color = MaterialTheme.colorScheme.surfaceContainerLow
			) {
				Text(
					text = biography,
					style = MaterialTheme.typography.bodyMedium.copy(
						lineHeight = 22.sp
					),
					color = MaterialTheme.colorScheme.onSurfaceVariant,
					modifier = Modifier.padding(20.dp)
				)
			}

			if (!lastFmUrl.isNullOrBlank()) {
				FilledTonalButton(
					onClick = { uriHandler.openUri(lastFmUrl) },
					modifier = Modifier.fillMaxWidth(),
					shape = MaterialTheme.shapes.large
				) {
					Row(
						horizontalArrangement = Arrangement.spacedBy(8.dp),
						verticalAlignment = Alignment.CenterVertically
					) {
						Icon(
							imageVector = Icons.Brand.LastFM,
							contentDescription = null,
							modifier = Modifier.size(18.dp)
						)
						Text(stringResource(R.string.action_view_on_lastfm))
					}
				}
			}
		}
	}
}
