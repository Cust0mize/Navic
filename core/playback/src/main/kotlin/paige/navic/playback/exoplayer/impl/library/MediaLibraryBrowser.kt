/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.exoplayer.impl.library

import androidx.media3.common.MediaItem
import com.google.common.collect.ImmutableList

interface MediaLibraryBrowser {
	suspend fun getItem(id: String): MediaItem?
	suspend fun getChildren(parentId: String, limit: Int): ImmutableList<MediaItem>
	suspend fun expand(mediaId: String): List<MediaItem>
	suspend fun search(query: String, limit: Int): ImmutableList<MediaItem>
	suspend fun searchCount(query: String): Int

	companion object {
		const val ROOT_ID = "root"
	}
}
