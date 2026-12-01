/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.core

import androidx.compose.runtime.Immutable
import paige.navic.database.entity.QueueSong

@Immutable
data class SavedQueueSnapshot(
	val songs: List<QueueSong>,
	val activeIndex: Int,
	val progress: Float,
	val isPaused: Boolean,
	val isShuffleEnabled: Boolean,
	val currentSong: QueueSong?
)
