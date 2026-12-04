/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.playlist.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.lifecycle.compose.dropUnlessResumed
import kotlinx.coroutines.launch
import paige.navic.R
import paige.navic.core.navigation.LocalNavStack
import paige.navic.core.navigation.Screen
import paige.navic.domain.model.DomainPlaylist
import paige.navic.ui.component.layout.ArtGridItem

@Composable
fun PlaylistListScreenGridItem(
	modifier: Modifier = Modifier,
	playlist: DomainPlaylist,
	onLongClick: () -> Unit
) {
	val backStack = LocalNavStack.current
	val scope = rememberCoroutineScope()

	ArtGridItem(
		modifier = modifier,
		onClick = dropUnlessResumed {
			scope.launch {
				backStack.add(Screen.CollectionDetail(playlist.id))
			}
		},
		onLongClick = onLongClick,
		coverArtId = playlist.coverArtId,
		coverVersion = playlist.modifiedAt.toEpochMilliseconds().toString(),
		title = playlist.name ?: "[unknown playlist]",
		subtitle = buildString {
			append(
				pluralStringResource(
					R.plurals.count_songs,
					playlist.songCount,
					playlist.songCount
				)
			)
			playlist.comment?.let {
				append("\n${it}\n")
			}
		},
		starred = playlist.starredAt != null
	)
}
