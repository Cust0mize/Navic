/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.server

import kotlinx.coroutines.flow.Flow

enum class SyncProgressMessage {
	Indexing,
	Saved,
	Finished
}

data class LibraryIndexProgress(
	val progress: Float,
	val message: SyncProgressMessage
)

enum class EntitySyncStatus {
	ALBUM,
	SONG,
	PLAYLIST,
	ARTIST,
	GENRE,
	RADIO
}

data class EntitySyncProgress(
	val amount: Int = 0,
	val total: Int? = null
) {
	val fraction: Float?
		get() = total?.takeIf { it > 0 }
			?.let { (amount.toFloat() / it).coerceIn(0f, 1f) }
}

sealed interface SyncProgressStatus {
	data object Idle : SyncProgressStatus

	data class Running(
		val entity: EntitySyncStatus,
		val message: SyncProgressMessage,
		val progress: EntitySyncProgress = EntitySyncProgress()
	) : SyncProgressStatus

	data object Completed : SyncProgressStatus

	data class Failed(
		val entity: EntitySyncStatus?,
		val throwable: Throwable
	) : SyncProgressStatus
}

interface LibraryIndexer {
	fun index(): Flow<LibraryIndexProgress>
}
