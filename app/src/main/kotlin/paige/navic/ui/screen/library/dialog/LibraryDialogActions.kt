/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.library.dialog

data class LibraryDialogActions(
	val setAlbumStarred: ((String, Boolean) -> Unit)? = null,
	val setAlbumRating: ((String, Int) -> Unit)? = null,
	val setArtistStarred: ((String, Boolean) -> Unit)? = null,
	val playArtistNext: ((String) -> Unit)? = null,
	val addArtistToQueue: ((String) -> Unit)? = null,
	val setSongStarred: ((String, Boolean) -> Unit)? = null,
	val setSongRating: ((String, Int) -> Unit)? = null,
	val setPlaylistStarred: ((String, Boolean) -> Unit)? = null,
	val refreshPlaylists: (() -> Unit)? = null
)
