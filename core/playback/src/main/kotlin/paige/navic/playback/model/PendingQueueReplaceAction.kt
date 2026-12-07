/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.model

import paige.navic.database.entity.QueueSong
import paige.navic.domain.model.DomainRadio
import paige.navic.domain.model.DomainSongCollection

sealed interface PendingQueueReplaceAction {
	data class SongList(
		val songs: List<QueueSong>,
		val startIndex: Int = 0
	) : PendingQueueReplaceAction

	data class Collection(
		val collection: DomainSongCollection,
		val startIndex: Int = 0
	) : PendingQueueReplaceAction

	data class InstantMix(
		val seed: QueueSong
	) : PendingQueueReplaceAction

	data class Radio(
		val radio: DomainRadio
	) : PendingQueueReplaceAction
}
