/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.model.queue

import paige.navic.database.entity.QueueSong

data class QueueState(
	val ids: List<String> = emptyList(),
	val songsById: Map<String, QueueSong> = emptyMap(),
	val shuffleEnabled: Boolean = false,
	val shuffleOrder: List<Int> = emptyList()
) {
	val size: Int get() = ids.size

	val isShuffled: Boolean get() = shuffleEnabled && shuffleOrder.isValidOrder(size)

	val displayIds: List<String>
		get() = if (isShuffled) shuffleOrder.map(ids::get) else ids

	val songs: List<QueueSong>
		get() = ids.mapNotNull(songsById::get)

	fun displaySongs(): List<QueueSong> = displayIds.mapNotNull(songsById::get)

	fun displayIndex(normalIndex: Int): Int {
		if (!isShuffled) return normalIndex
		val index = shuffleOrder.indexOf(normalIndex)
		return if (index >= 0) index else normalIndex
	}

	fun normalIndex(displayIndex: Int): Int =
		if (isShuffled) shuffleOrder.getOrElse(displayIndex) { displayIndex }
		else displayIndex

	fun songAt(normalIndex: Int): QueueSong? =
		ids.getOrNull(normalIndex)?.let(songsById::get)

	fun songAtDisplay(displayIndex: Int): QueueSong? =
		songAt(normalIndex(displayIndex))
}
