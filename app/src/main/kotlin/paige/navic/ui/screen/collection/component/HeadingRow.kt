/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.collection.component

import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import paige.navic.R
import paige.navic.designsystem.theme.defaultFont
import paige.navic.di.LocalNavStack
import paige.navic.di.LocalSharedTransitionScope
import paige.navic.domain.model.DomainAlbum
import paige.navic.domain.model.DomainPlaylist
import paige.navic.domain.model.DomainSongCollection
import paige.navic.icons.Icons
import paige.navic.icons.filled.Star
import paige.navic.ui.component.common.CoverArt
import paige.navic.ui.navigation.Screen
import paige.navic.ui.util.EmphasizedDecelerateEasing

@Composable
fun CollectionDetailScreenHeadingRow(
	collection: DomainSongCollection,
	titleAlpha: Float
) {
	val backStack = LocalNavStack.current
	val sharedTransitionKey = "${collection.id}-cover"
	with(LocalSharedTransitionScope.current) {
		CoverArt(
			coverArtId = collection.coverArtId,
			coverVersion = (collection as? DomainPlaylist)
				?.modifiedAt
				?.toEpochMilliseconds()
				?.toString(),
			contentDescription = collection.name,
			modifier = Modifier
				.widthIn(0.dp, 420.dp)
				.padding(horizontal = 64.dp)
				.aspectRatio(1f)
				.sharedElement(
					sharedContentState = this@with.rememberSharedContentState(sharedTransitionKey),
					boundsTransform = BoundsTransform { _, _ ->
						tween(
							durationMillis = 500,
							easing = EmphasizedDecelerateEasing
						)
					},
					animatedVisibilityScope = LocalNavAnimatedContentScope.current
				)
				.alpha(titleAlpha),
			crossfadeMs = 0,
			onClick = collection.coverArtId?.let { coverArtId ->
				dropUnlessResumed {
					backStack.add(Screen.ImageView(
						coverArtId = coverArtId,
						title = collection.name ?: "[unknown album]",
						sharedTransitionKey = sharedTransitionKey
					))
				}
			}
		)
		Column(
			modifier = Modifier
				.padding(horizontal = 31.dp)
				.padding(top = 10.dp, bottom = 8.dp)
				.alpha(titleAlpha),
			horizontalAlignment = Alignment.CenterHorizontally
		) {
			Row(
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(4.dp),
			) {
				Text(
					text = collection.name ?: "[unknown album]",
					style = MaterialTheme.typography.headlineSmall,
					textAlign = TextAlign.Center,
					modifier = Modifier
				)
				if ((collection as? DomainAlbum)?.starredAt != null) {
					Icon(
						Icons.Filled.Star,
						null,
						modifier = Modifier.size(16.dp)
					)
				}
			}
			val subtitle = when (collection) {
				is DomainAlbum -> collection.displayArtist ?: collection.artistName
				is DomainPlaylist -> collection.comment
			}
			subtitle?.let { subtitle ->
				Text(
					text = subtitle,
					color = MaterialTheme.colorScheme.primary,
					modifier = Modifier
						.clickable(
							enabled = collection is DomainAlbum,
							onClick = dropUnlessResumed {
								(collection as? DomainAlbum)?.artistId?.let { id ->
									backStack.add(Screen.ArtistDetail(id))
								}
							}
						)
						.sizeIn(maxWidth = 300.dp),
					style = MaterialTheme.typography.bodyMedium,
					fontFamily = defaultFont(grade = 100, round = 100f),
					overflow = TextOverflow.Ellipsis,
					maxLines = 1
				)
			}
			Text(
				text = if (collection is DomainAlbum)
					"${collection.genre ?: stringResource(R.string.info_unknown_genre)} • ${
						collection.year ?: stringResource(
							R.string.info_unknown_year
						)
					}"
				else stringResource(R.string.subtitle_playlist),
				color = MaterialTheme.colorScheme.onSurfaceVariant,
				style = MaterialTheme.typography.bodySmall,
				fontFamily = defaultFont(grade = 100, round = 100f),
				overflow = TextOverflow.Ellipsis,
				maxLines = 1
			)
		}
	}
}
