/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.queue.viewmodel

import androidx.lifecycle.ViewModel
import paige.navic.domain.manager.session.DownloadManager

class QueueViewModel(
	downloadManager: DownloadManager
) : ViewModel() {
	val downloadedSongs = downloadManager.downloadedSongs
}
