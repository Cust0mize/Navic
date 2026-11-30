/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.library.dialog

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import paige.navic.domain.model.DomainAlbum
import paige.navic.domain.model.DomainArtist
import paige.navic.domain.model.DomainPlaylist
import paige.navic.domain.model.DomainSong

sealed interface LibraryDialog {
	data class Share(val id: String) : LibraryDialog
	data class DeletePlaylist(val id: String) : LibraryDialog
	data class CreatePlaylist(
		val songIds: ImmutableList<String> = persistentListOf()
	) : LibraryDialog

	data class AddToPlaylist(
		val songIds: ImmutableList<String>,
		val excludePlaylistId: String? = null
	) : LibraryDialog

	data class AlbumSheet(val album: DomainAlbum) : LibraryDialog
	data class PlaylistSheet(val playlist: DomainPlaylist) : LibraryDialog
	data class ArtistSheet(val artist: DomainArtist) : LibraryDialog
	data class SongSheet(val song: DomainSong) : LibraryDialog
	data class QueueDuplicate(val song: DomainSong, val playNext: Boolean) : LibraryDialog
}
