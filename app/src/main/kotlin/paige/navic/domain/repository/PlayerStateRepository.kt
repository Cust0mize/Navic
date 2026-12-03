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
import paige.navic.domain.manager.session.account.AccountStore
import paige.navic.ui.core.PlayerUiState
import paige.navic.util.Logger

class PlayerStateRepository(
	private val preferences: DataStore<Preferences>,
	accountStore: AccountStore
) {
	// scoped per account, legacy accounts keep the unprefixed key
	private val key = stringPreferencesKey("${accountStore.keyPrefix}player_state")

	private val json = Json {
		ignoreUnknownKeys = true
	}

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
		getSavedState().toUiState()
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
}

private fun SavedPlayerState.toUiState() = PlayerUiState(
	currentIndex = currentIndex,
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

private fun PlayerUiState.toSavedState() = SavedPlayerState(
	currentIndex = currentIndex,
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
	val currentIndex: Int = -1,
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
