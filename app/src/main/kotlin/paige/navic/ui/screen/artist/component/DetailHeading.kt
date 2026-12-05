/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.artist.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import paige.navic.R
import paige.navic.core.ui.component.MarqueeText
import paige.navic.core.ui.component.StarredTitle
import paige.navic.icons.Icons
import paige.navic.icons.outlined.ChevronForward
import paige.navic.ui.component.common.CoverArt
import paige.navic.ui.screen.artist.truncateText

@Composable
fun ArtistDetailScreenHeading(
	artistName: String,
	starred: Boolean,
	coverArtId: String?,
	subtitle: String?,
	innerPadding: PaddingValues,
	scrolled: Boolean,
	onReadMoreClick: (() -> Unit)? = null
) {
	val layoutDirection = LocalLayoutDirection.current
	val progress by animateFloatAsState(if (scrolled) 0f else 1f)
	BoxWithConstraints(
		modifier = Modifier.fillMaxWidth()
	) {
		Box(
			modifier = Modifier
				.fillMaxWidth()
				.height((400.dp / (maxWidth / 300.dp)) + innerPadding.calculateTopPadding())
				.background(MaterialTheme.colorScheme.surfaceContainer)
		) {
			CoverArt(
				coverArtId = coverArtId,
				modifier = Modifier.fillMaxSize(),
				shape = RectangleShape,
				square = false
			)
			Box(
				modifier = Modifier
					.fillMaxSize()
					.background(
						Brush.linearGradient(
							0.025f to MaterialTheme.colorScheme.background,
							1.0f to Color.Transparent,
							start = Offset(0f, Float.POSITIVE_INFINITY),
							end = Offset(0f, 0f)
						)
					)
			)

			Column(
				modifier = Modifier
					.align(Alignment.BottomStart)
					.padding(horizontal = 20.dp)
					.padding(start = innerPadding.calculateStartPadding(layoutDirection))
					.padding(end = innerPadding.calculateEndPadding(layoutDirection)),
				verticalArrangement = Arrangement.spacedBy(8.dp)
			) {
				subtitle?.takeIf { it.isNotBlank() }?.let { bioText ->
					val isLongBio = bioText.length > 150 || bioText.contains("\n")
					val previewText = if (isLongBio) truncateText(bioText, 150) else bioText

					Column(
						modifier = Modifier
							.fillMaxWidth()
							.widthIn(max = 500.dp),
						verticalArrangement = Arrangement.spacedBy(4.dp)
					) {
						Text(
							text = previewText,
							style = MaterialTheme.typography.bodySmall,
							color = MaterialTheme.colorScheme.onSurface,
							maxLines = 3,
							overflow = TextOverflow.Ellipsis
						)
						if (isLongBio && onReadMoreClick != null) {
							Surface(
								onClick = onReadMoreClick,
								shape = MaterialTheme.shapes.extraLarge,
								color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f),
								contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
								modifier = Modifier.align(Alignment.End)
							) {
								Row(
									modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
									horizontalArrangement = Arrangement.spacedBy(4.dp),
									verticalAlignment = Alignment.CenterVertically
								) {
									Text(
										text = stringResource(R.string.action_more),
										style = MaterialTheme.typography.labelSmall,
										fontWeight = FontWeight.Bold
									)
									Icon(
										imageVector = Icons.Outlined.ChevronForward,
										contentDescription = null,
										modifier = Modifier.size(14.dp)
									)
								}
							}
						}
					}
				}
				StarredTitle(
					starred = starred,
					modifier = Modifier
						.fillMaxWidth()
						.alpha(progress)
						.scale(progress)
				) {
					MarqueeText(
						text = artistName,
						style = MaterialTheme.typography.displaySmall.copy(
							fontWeight = FontWeight.Bold,
						),
						modifier = Modifier.weight(1f)
					)
				}
			}
		}
	}
}
