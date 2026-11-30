/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.album.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import paige.navic.di.LocalNavStack
import paige.navic.domain.model.DomainAlbum
import paige.navic.icons.Icons
import paige.navic.icons.filled.Star
import paige.navic.preferences.PreferenceManager
import paige.navic.ui.component.common.CoverArt
import paige.navic.ui.component.common.MarqueeText
import paige.navic.ui.navigation.Screen
import paige.navic.ui.util.appendBulletPoint

@Composable
fun AlbumListScreenListItem(
	modifier: Modifier = Modifier,
	album: DomainAlbum,
	onLongClick: () -> Unit
) {
	val backStack = LocalNavStack.current
	val preferenceManager = koinInject<PreferenceManager>()
	val scope = rememberCoroutineScope()

	ListItem(
		modifier = modifier,
		leadingContent = {
			CoverArt(
				coverArtId = album.coverArtId,
				modifier = Modifier.size(50.dp),
				shape = preferenceManager.coverArtShape.decreasedShape
			)
		},
		content = {
			Row(
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(4.dp),
			) {
				MarqueeText(
					text = album.name ?: "[unknown album]"
				)
				if (album.starredAt != null) {
					Icon(
						Icons.Filled.Star,
						null,
						modifier = Modifier.size(16.dp)
					)
				}
			}
		},
		supportingContent = {
			MarqueeText(
				buildAnnotatedString {
					append(album.artistName)
					album.year?.let {
						appendBulletPoint()
						append("$it")
					}
				}
			)
		},
		onClick = dropUnlessResumed {
			scope.launch {
				backStack.add(Screen.CollectionDetail(album.id))
			}
		},
		onLongClick = onLongClick
	)
}
