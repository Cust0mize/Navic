/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.manager.session

import kotlinx.coroutines.flow.StateFlow
import java.io.File

interface DownloadState {
	val downloadedSongs: StateFlow<Map<String, String>>
	val transcodedDownloads: StateFlow<Set<String>>

	suspend fun getDownloadedFilePath(songId: String): String?
	fun getCoverArtFile(coverArtId: String): File?

	// resolves once the download table has been read at least once
	suspend fun awaitLoaded()
}
