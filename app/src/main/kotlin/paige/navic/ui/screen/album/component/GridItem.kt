/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.album.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.dropUnlessResumed
import kotlinx.coroutines.launch
import paige.navic.core.navigation.LocalNavStack
import paige.navic.core.navigation.Screen
import paige.navic.domain.model.DomainAlbum
import paige.navic.ui.component.layout.ArtGridItem

@Composable
fun AlbumListScreenGridItem(
	modifier: Modifier = Modifier,
	album: DomainAlbum,
	onLongClick: () -> Unit
) {
	val backStack = LocalNavStack.current
	val scope = rememberCoroutineScope()

	ArtGridItem(
		modifier = modifier,
		onClick = dropUnlessResumed {
			scope.launch {
				backStack.add(Screen.CollectionDetail(album.id))
			}
		},
		onLongClick = onLongClick,
		coverArtId = album.coverArtId,
		title = album.name ?: "[unknown album]",
		subtitle = album.artistName,
		starred = album.starredAt != null
	)
}
