/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback

import paige.navic.database.entity.QueueSong
import paige.navic.domain.model.queue.QueueState

data class SavedQueueSnapshot(
	val queue: QueueState,
	val currentIndex: Int,
	val progress: Float,
	val isPaused: Boolean,
	val currentSong: QueueSong?,
	val isQueueModified: Boolean = false
)
