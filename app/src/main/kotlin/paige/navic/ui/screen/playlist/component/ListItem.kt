/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.playlist.component

import androidx.compose.foundation.layout.size
import androidx.compose.material3.ListItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.core.navigation.LocalNavStack
import paige.navic.core.navigation.Screen
import paige.navic.core.ui.component.MarqueeText
import paige.navic.domain.model.DomainPlaylist
import paige.navic.preferences.PreferenceManager
import paige.navic.ui.component.common.CoverArt
import paige.navic.ui.util.appendBulletPoint

@Composable
fun PlaylistListScreenListItem(
	modifier: Modifier = Modifier,
	playlist: DomainPlaylist,
	onLongClick: () -> Unit
) {
	val backStack = LocalNavStack.current
	val preferenceManager = koinInject<PreferenceManager>()
	val scope = rememberCoroutineScope()

	ListItem(
		modifier = modifier,
		leadingContent = {
			CoverArt(
				coverArtId = playlist.coverArtId,
				coverVersion = playlist.modifiedAt.toEpochMilliseconds().toString(),
				modifier = Modifier.size(50.dp),
				shape = preferenceManager.coverArtShape.decreasedShape
			)
		},
		content = { MarqueeText(playlist.name ?: "[unknown playlist]") },
		supportingContent = {
			MarqueeText(
				text = buildAnnotatedString {
					append(
						pluralStringResource(
							R.plurals.count_songs,
							playlist.songCount,
							playlist.songCount
						)
					)
					playlist.comment?.let {
						appendBulletPoint()
						append(it)
					}
				}
			)
		},
		onClick = dropUnlessResumed {
			scope.launch {
				backStack.add(Screen.CollectionDetail(playlist.id))
			}
		},
		onLongClick = onLongClick
	)
}
