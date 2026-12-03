/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import paige.navic.database.entity.toDomainSong
import paige.navic.domain.manager.session.account.AccountStore
import paige.navic.ui.core.PlayerUiState
import paige.navic.util.Logger

class PlayerStateRepository(
	private val preferences: DataStore<Preferences>,
	private val songRepository: SongRepository,
	accountStore: AccountStore
) {
	// scoped per account, legacy accounts keep the unprefixed key
	private val key = stringPreferencesKey("${accountStore.keyPrefix}player_state")

	private val json = Json {
		ignoreUnknownKeys = true
	}

	// cheap state, no songs resolved
	internal suspend fun getSavedState(): SavedPlayerState {
		val encoded = preferences.data.first()[key] ?: return SavedPlayerState()
		return try {
			json.decodeFromString<SavedPlayerState>(encoded)
		} catch (ex: SerializationException) {
			Logger.e("PlayerStateRepository", "failed to deserialise state", ex)
			SavedPlayerState()
		} catch (ex: Exception) {
			Logger.e("PlayerStateRepository", "failed to read state", ex)
			SavedPlayerState()
		}
	}

	suspend fun getState(): PlayerUiState = try {
		resolve(getSavedState())
	} catch (ex: Exception) {
		Logger.e("PlayerStateRepository", "failed to read state", ex)
		PlayerUiState()
	}

	suspend fun setState(value: PlayerUiState) {
		try {
			preferences.edit { it[key] = json.encodeToString(value.toSavedState()) }
		} catch (ex: SerializationException) {
			Logger.e("PlayerStateRepository", "failed to serialise state", ex)
		} catch (ex: Exception) {
			Logger.e("PlayerStateRepository", "failed to save state", ex)
		}
	}

	private suspend fun resolve(saved: SavedPlayerState): PlayerUiState {
		val songs = songRepository
			.getQueueSongsByIds(saved.queueIds.distinct())
			.associateBy { it.id }
		val restored = saved.remapToExisting(songs.keys)
		val queue = restored.queueIds.map { songs.getValue(it) }

		return PlayerUiState(
			queue = queue,
			currentSong = queue.getOrNull(restored.currentIndex)?.toDomainSong(),
			currentIndex = restored.currentIndex,
			isPaused = restored.isPaused,
			isShuffleEnabled = restored.isShuffleEnabled,
			shuffleOrder = restored.shuffleOrder,
			repeatMode = restored.repeatMode,
			progress = restored.progress,
			preservePitch = restored.preservePitch,
			playbackSpeed = restored.playbackSpeed,
			playbackBitrate = restored.playbackBitrate,
			playbackBitDepth = restored.playbackBitDepth,
			playbackSampleRate = restored.playbackSampleRate,
			playbackMimeType = restored.playbackMimeType,
			isTranscode = restored.isTranscode
		)
	}
}

// drops ids that no longer exist and keeps the current index and order in sync
internal fun SavedPlayerState.remapToExisting(existing: Set<String>): SavedPlayerState {
	val queueIds = ArrayList<String>(this.queueIds.size)
	val remap = HashMap<Int, Int>()
	this.queueIds.forEachIndexed { oldIndex, id ->
		if (id in existing) {
			remap[oldIndex] = queueIds.size
			queueIds += id
		}
	}
	return copy(
		queueIds = queueIds,
		currentIndex = remap[currentIndex] ?: -1,
		shuffleOrder = shuffleOrder.mapNotNull(remap::get)
			.takeIf { it.size == queueIds.size }
			.orEmpty()
	)
}

private fun PlayerUiState.toSavedState() = SavedPlayerState(
	queueIds = queue.map { it.id },
	currentIndex = currentIndex,
	positionMs = currentSong?.duration?.let { (progress * it.inWholeMilliseconds).toLong() } ?: 0L,
	isPaused = isPaused,
	isShuffleEnabled = isShuffleEnabled,
	shuffleOrder = shuffleOrder,
	repeatMode = repeatMode,
	progress = progress,
	preservePitch = preservePitch,
	playbackSpeed = playbackSpeed,
	playbackBitrate = playbackBitrate,
	playbackBitDepth = playbackBitDepth,
	playbackSampleRate = playbackSampleRate,
	playbackMimeType = playbackMimeType,
	isTranscode = isTranscode
)

@Serializable
internal data class SavedPlayerState(
	val queueIds: List<String> = emptyList(),
	val currentIndex: Int = -1,
	val positionMs: Long = 0L,
	val isPaused: Boolean = false,
	val isShuffleEnabled: Boolean = false,
	val shuffleOrder: List<Int> = emptyList(),
	val repeatMode: Int = 0,
	val progress: Float = 0f,
	val preservePitch: Boolean = true,
	val playbackSpeed: Float = 1.0f,
	val playbackBitrate: Int? = null,
	val playbackBitDepth: Int? = null,
	val playbackSampleRate: Int? = null,
	val playbackMimeType: String? = null,
	val isTranscode: Boolean = false
)
