/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.library.dialog

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import kotlinx.collections.immutable.toImmutableList
import org.koin.compose.koinInject
import paige.navic.core.navigation.LocalNavStack
import paige.navic.core.navigation.Screen
import paige.navic.database.entity.DownloadStatus
import paige.navic.database.entity.toQueueSong
import paige.navic.domain.manager.session.DownloadManager
import paige.navic.playback.PlayerRepository
import paige.navic.preferences.PreferenceManager
import paige.navic.ui.component.dialog.DeletionDialog
import paige.navic.ui.component.dialog.DeletionTarget
import paige.navic.ui.component.dialog.QueueDuplicateDialog
import paige.navic.ui.component.dialog.ShareSheet
import paige.navic.ui.component.sheet.ArtistSheet
import paige.navic.ui.component.sheet.CollectionSheet
import paige.navic.ui.component.sheet.SongSheet
import paige.navic.ui.screen.playlist.dialog.PlaylistCreateDialog
import paige.navic.ui.screen.playlist.dialog.PlaylistUpdateDialog

@Composable
fun LibraryDialogHost(
	dialog: LibraryDialog?,
	onDismiss: () -> Unit,
	onShow: (LibraryDialog) -> Unit,
	actions: LibraryDialogActions = LibraryDialogActions()
) {
	// sheets call their action and then dismiss; keep the chained dialog alive
	var chaining by remember(dialog) { mutableStateOf(false) }
	if (dialog == null) return

	val player = koinInject<PlayerRepository>()
	val preferenceManager = koinInject<PreferenceManager>()
	val downloadManager = koinInject<DownloadManager>()
	val backStack = LocalNavStack.current

	val allDownloads by downloadManager.allDownloads.collectAsStateWithLifecycle(
		initialValue = emptyList()
	)
	val downloadsMap = remember(allDownloads) { allDownloads.associateBy { it.songId } }

	val show: (LibraryDialog) -> Unit = {
		chaining = true
		onShow(it)
	}
	val dismiss: () -> Unit = {
		if (chaining) chaining = false else onDismiss()
	}

	when (dialog) {
		is LibraryDialog.AlbumSheet -> CollectionSheet(
			onDismissRequest = dismiss,
			collection = dialog.album,
			onShare = { show(LibraryDialog.Share(dialog.album.id)) },
			onPlayNext = { player.playNext(dialog.album) },
			onAddToQueue = { player.appendQueue(dialog.album) },
			onAddAllToPlaylist = {
				show(
					LibraryDialog.AddToPlaylist(
						dialog.album.songs.map { it.id }.toImmutableList()
					)
				)
			},
			onViewArtist = dropUnlessResumed {
				backStack.add(Screen.ArtistDetail(dialog.album.artistId))
			},
			starred = dialog.album.starredAt != null,
			onSetStarred = actions.setAlbumStarred?.let { action ->
				{ starred -> action(dialog.album.id, starred) }
			},
			rating = dialog.album.userRating ?: 0,
			onSetRating = actions.setAlbumRating?.let { action ->
				{ rating -> action(dialog.album.id, rating) }
			}
		)

		is LibraryDialog.PlaylistSheet -> CollectionSheet(
			onDismissRequest = dismiss,
			collection = dialog.playlist,
			onShare = { show(LibraryDialog.Share(dialog.playlist.id)) },
			onPlayNext = { player.playNext(dialog.playlist) },
			onAddToQueue = { player.appendQueue(dialog.playlist) },
			onAddAllToPlaylist = {
				show(
					LibraryDialog.AddToPlaylist(
						dialog.playlist.songs.map { it.id }.toImmutableList()
					)
				)
			},
			starred = dialog.playlist.starredAt != null,
			onSetStarred = actions.setPlaylistStarred?.let { action ->
				{ starred -> action(dialog.playlist.id, starred) }
			},
			onDelete = { show(LibraryDialog.DeletePlaylist(dialog.playlist.id)) }
		)

		is LibraryDialog.ArtistSheet -> ArtistSheet(
			onDismissRequest = dismiss,
			artist = dialog.artist,
			onPlayNext = actions.playArtistNext?.let { action -> { action(dialog.artist.id) } },
			onAddToQueue = actions.addArtistToQueue?.let { action -> { action(dialog.artist.id) } },
			starred = dialog.artist.starredAt != null,
			onSetStarred = actions.setArtistStarred?.let { action ->
				{ starred -> action(dialog.artist.id, starred) }
			}
		)

		is LibraryDialog.SongSheet -> {
			val song = dialog.song
			SongSheet(
				onDismissRequest = dismiss,
				song = song,
				starred = song.starredAt != null,
				onSetStarred = actions.setSongStarred?.let { action ->
					{ starred -> action(song.id, starred) }
				},
				onShare = { show(LibraryDialog.Share(song.id)) },
				onPlayNext = {
					if (player.checkDuplicate(song.id, preferenceManager)) {
						show(LibraryDialog.QueueDuplicate(song, playNext = true))
					} else {
						player.playNextSingle(song.toQueueSong())
					}
				},
				onAddToQueue = {
					if (player.checkDuplicate(song.id, preferenceManager)) {
						show(LibraryDialog.QueueDuplicate(song, playNext = false))
					} else {
						player.addToQueueSingle(song.toQueueSong())
					}
				},
				onInstantMix = { player.playInstantMix(song.toQueueSong()) },
				onTrackInfo = dropUnlessResumed {
					backStack.add(Screen.SongDetailScreen(song.id, song.coverArtId))
				},
				onViewAlbum = song.albumId?.let { albumId ->
					dropUnlessResumed { backStack.add(Screen.CollectionDetail(albumId)) }
				},
				onViewArtist = dropUnlessResumed {
					backStack.add(Screen.ArtistDetail(song.artistId))
				},
				onAddToPlaylist = {
					show(LibraryDialog.AddToPlaylist(listOf(song.id).toImmutableList()))
				},
				onSetRating = actions.setSongRating?.let { action ->
					{ rating -> action(song.id, rating) }
				},
				downloadStatus = downloadsMap[song.id]?.status ?: DownloadStatus.NOT_DOWNLOADED,
				onDownload = { downloadManager.downloadSong(song.id) },
				onCancelDownload = { downloadManager.cancelDownload(song.id) }
			)
		}

		is LibraryDialog.Share -> ShareSheet(
			id = dialog.id,
			onDismissRequest = onDismiss
		)

		is LibraryDialog.DeletePlaylist -> DeletionDialog(
			target = DeletionTarget.Playlist(dialog.id),
			onDismissRequest = onDismiss,
			onRefresh = actions.refreshPlaylists
		)

		is LibraryDialog.CreatePlaylist -> PlaylistCreateDialog(
			songIds = dialog.songIds,
			onDismissRequest = onDismiss,
			onRefresh = { actions.refreshPlaylists?.invoke() }
		)

		is LibraryDialog.AddToPlaylist -> PlaylistUpdateDialog(
			songIds = dialog.songIds,
			playlistToExclude = dialog.excludePlaylistId,
			onDismissRequest = onDismiss
		)

		is LibraryDialog.QueueDuplicate -> QueueDuplicateDialog(
			song = dialog.song,
			onDismissRequest = onDismiss,
			onConfirm = {
				if (dialog.playNext) {
					player.playNextSingle(dialog.song.toQueueSong())
				} else {
					player.addToQueueSingle(dialog.song.toQueueSong())
				}
			}
		)
	}
}
