/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.artist.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.collections.immutable.toPersistentList
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.core.ui.component.StarredTitle
import paige.navic.core.ui.component.toolbar.NestedTopBar
import paige.navic.core.ui.component.toolbar.TopBarButton
import paige.navic.domain.model.state.UiState
import paige.navic.icons.Icons
import paige.navic.icons.outlined.MoreVert
import paige.navic.playback.PlayerRepository
import paige.navic.ui.component.sheet.ArtistSheet
import paige.navic.ui.screen.artist.viewmodel.ArtistState
import paige.navic.ui.screen.playlist.dialog.PlaylistUpdateDialog

@Composable
fun ArtistDetailScreenTopBar(
	scrolled: Boolean,
	artistState: UiState<ArtistState>,
	starred: Boolean? = null,
	onSetStarred: ((Boolean) -> Unit)? = null,
	onRefreshMetadata: (() -> Unit)? = null,
) {
	val state = (artistState as? UiState.Success)?.data
	val alpha by animateFloatAsState(
		if (scrolled) 1f else 0f
	)

	val player = koinInject<PlayerRepository>()

	var playlistDialogShown by rememberSaveable { mutableStateOf(false) }

	if (state != null) {
		NestedTopBar(
			colors = TopAppBarDefaults.topAppBarColors(
				containerColor = MaterialTheme.colorScheme.surface.copy(alpha = alpha)
			),
			title = {
				AnimatedVisibility(
					scrolled,
					enter = scaleIn() + fadeIn(),
					exit = scaleOut() + fadeOut()
				) {
					StarredTitle(starred = starred == true) {
						Text(
							text = state.artist.name,
							maxLines = 1,
							overflow = TextOverflow.Ellipsis,
							modifier = Modifier.weight(1f, fill = false)
						)
					}
				}
			},
			actions = {
				Box {
					var expanded by remember { mutableStateOf(false) }
					TopBarButton(onClick = { expanded = true }) {
						Icon(
							imageVector = Icons.Outlined.MoreVert,
							contentDescription = stringResource(R.string.action_more)
						)
					}
					if (expanded) {
						ArtistSheet(
							onDismissRequest = { expanded = false },
							artist = state.artist,
							onPlayNext = {
								state.albums.reversed().forEach { album ->
									player.playNext(album)
								}
							},
							onAddToQueue = {
								state.albums.forEach { album ->
									player.appendQueue(album)
								}
							},
							onAddAllToPlaylist = {
								playlistDialogShown = true
							},
							starred = starred,
							onSetStarred = onSetStarred,
							onRefreshMetadata = onRefreshMetadata
						)
					}
				}
			}
		)
		if (playlistDialogShown) {
			PlaylistUpdateDialog(
				songIds = state.albums.flatMap { album -> album.songs.map { it.id } }
					.toPersistentList(),
				onDismissRequest = { playlistDialogShown = false }
			)
		}
	} else {
		NestedTopBar(title = {})
	}
}
