/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.queue.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.cachedIn
import paige.navic.domain.manager.session.DownloadManager
import paige.navic.domain.repository.QueueRepository

class QueueViewModel(
	downloadManager: DownloadManager,
	queueRepository: QueueRepository
) : ViewModel() {
	val downloadedSongs = downloadManager.downloadedSongs
	val queue = queueRepository.pagingData.cachedIn(viewModelScope)
}
