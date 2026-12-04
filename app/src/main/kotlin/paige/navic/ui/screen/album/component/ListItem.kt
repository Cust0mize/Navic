/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.album.component

import androidx.compose.foundation.layout.size
import androidx.compose.material3.ListItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import paige.navic.core.navigation.LocalNavStack
import paige.navic.core.navigation.Screen
import paige.navic.core.ui.component.MarqueeText
import paige.navic.core.ui.component.StarredTitle
import paige.navic.domain.model.DomainAlbum
import paige.navic.preferences.PreferenceManager
import paige.navic.ui.component.common.CoverArt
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
			StarredTitle(starred = album.starredAt != null) {
				MarqueeText(
					text = album.name ?: "[unknown album]",
					modifier = Modifier.weight(1f)
				)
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
