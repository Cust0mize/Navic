/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.artist.component

import androidx.compose.foundation.layout.size
import androidx.compose.material3.ListItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.core.navigation.LocalNavStack
import paige.navic.core.navigation.Screen
import paige.navic.core.ui.component.MarqueeText
import paige.navic.domain.model.DomainArtist
import paige.navic.preferences.PreferenceManager
import paige.navic.ui.component.common.CoverArt

@Composable
fun ArtistListScreenListItem(
	modifier: Modifier = Modifier,
	artist: DomainArtist,
	onLongClick: () -> Unit
) {
	val preferenceManager = koinInject<PreferenceManager>()
	val scope = rememberCoroutineScope()
	val backStack = LocalNavStack.current

	ListItem(
		modifier = modifier,
		leadingContent = {
			CoverArt(
				coverArtId = artist.coverArtId,
				modifier = Modifier.size(50.dp),
				shape = preferenceManager.coverArtShape.decreasedShape
			)
		},
		content = { MarqueeText(artist.name) },
		supportingContent = {
			MarqueeText(
				pluralStringResource(
					R.plurals.count_albums,
					artist.albumCount,
					artist.albumCount
				)
			)
		},
		onClick = dropUnlessResumed {
			scope.launch {
				backStack.add(Screen.ArtistDetail(artist.id))
			}
		},
		onLongClick = onLongClick
	)
}
