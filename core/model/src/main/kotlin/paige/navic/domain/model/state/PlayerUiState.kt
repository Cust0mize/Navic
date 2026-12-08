/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.model.state

import paige.navic.domain.model.DomainSong
import paige.navic.domain.model.DomainSongCollection

enum class PlaybackSource {
	Streaming,
	Cached,
	Downloaded
}

data class PlayerUiState(
	val currentSong: DomainSong? = null,
	val currentCollection: DomainSongCollection? = null,
	val currentIndex: Int = -1,
	val isPaused: Boolean = false,
	val repeatMode: Int = 0,
	val progress: Float = 0f,
	val isLoading: Boolean = false,
	val preservePitch: Boolean = true,
	val playbackSpeed: Float = 1.0f,
	val playbackBitrate: Int? = null,
	val playbackBitDepth: Int? = null,
	val playbackSampleRate: Int? = null,
	val playbackMimeType: String? = null,
	val playbackSource: PlaybackSource = PlaybackSource.Streaming,
	val isTranscode: Boolean = false,
	val isQueueModified: Boolean = false
)
