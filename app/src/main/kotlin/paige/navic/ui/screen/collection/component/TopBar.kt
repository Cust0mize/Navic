/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.collection.component

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.dropUnlessResumed
import kotlinx.collections.immutable.toPersistentList
import paige.navic.R
import paige.navic.core.navigation.LocalNavStack
import paige.navic.core.navigation.Screen
import paige.navic.core.ui.component.StarredTitle
import paige.navic.core.ui.component.toolbar.NestedTopBar
import paige.navic.core.ui.component.toolbar.TopBarButton
import paige.navic.domain.model.DomainAlbum
import paige.navic.domain.model.DomainAlbumInfo
import paige.navic.domain.model.DomainSongCollection
import paige.navic.icons.Icons
import paige.navic.icons.outlined.MoreVert
import paige.navic.ui.component.sheet.CollectionSheet
import paige.navic.ui.screen.playlist.dialog.PlaylistUpdateDialog

@Composable
fun CollectionDetailScreenTopBar(
	collection: DomainSongCollection?,
	albumInfo: DomainAlbumInfo?,
	titleAlpha: Float,
	onSetShareId: (shareId: String?) -> Unit,
	onUploadCover: (() -> Unit)? = null,
	onRemoveCover: (() -> Unit)? = null,
	onPlayNext: () -> Unit,
	onAddToQueue: () -> Unit,
	rating: Int?,
	onSetRating: ((Int) -> Unit)?,
	starred: Boolean?,
	onSetStarred: ((Boolean) -> Unit)? = null,
	refreshCollection: () -> Unit
) {
	var playlistDialogShown by rememberSaveable { mutableStateOf(false) }
	val backStack = LocalNavStack.current

	NestedTopBar(
		title = {
			StarredTitle(
				starred = starred == true,
				modifier = Modifier.alpha(titleAlpha)
			) {
				Text(
					text = collection?.name.orEmpty(),
					maxLines = 1,
					overflow = TextOverflow.Ellipsis,
					modifier = Modifier.weight(1f, fill = false)
				)
			}
		},
		actions = {
			Box {
				var expanded by rememberSaveable { mutableStateOf(false) }
				TopBarButton(onClick = {
					expanded = true
					refreshCollection()
				}) {
					Icon(
						Icons.Outlined.MoreVert,
						stringResource(R.string.action_more)
					)
				}
				if (expanded && collection != null) {
					CollectionSheet(
						onDismissRequest = { expanded = false },
						collection = collection,
						albumInfo = albumInfo,
						onShare = { onSetShareId(collection.id) },
						onUploadCover = onUploadCover,
						onRemoveCover = onRemoveCover,
						onPlayNext = onPlayNext,
						onAddToQueue = onAddToQueue,
						onAddAllToPlaylist = { playlistDialogShown = true },
						onViewArtist =
							if (collection is DomainAlbum)
								dropUnlessResumed { backStack.add(Screen.ArtistDetail(collection.artistId)) }
							else null,
						rating = rating,
						onSetRating = onSetRating,
						starred = starred,
						onSetStarred = if (onSetStarred != null && starred != null) {
							{ onSetStarred(!starred) }
						} else null
					)
				}
			}
		}
	)

	if (playlistDialogShown) {
		PlaylistUpdateDialog(
			songIds = collection?.songs.orEmpty().map { it.id }.toPersistentList(),
			onDismissRequest = { playlistDialogShown = false }
		)
	}
}
