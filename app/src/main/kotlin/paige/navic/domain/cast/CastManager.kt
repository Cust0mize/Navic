/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.cast

import kotlinx.coroutines.flow.StateFlow

data class CastDevice(
	val id: String,
	val name: String,
	val protocol: String
)

sealed interface CastConnectionState {
	data object Disconnected : CastConnectionState
	data class Connecting(val deviceId: String, val name: String) : CastConnectionState
	data class Connected(val deviceId: String, val name: String) : CastConnectionState
	data class Error(val message: String) : CastConnectionState
}

enum class CastStatus { Idle, Buffering, Playing, Paused }

data class CastPlaybackState(
	val status: CastStatus = CastStatus.Idle,
	val positionSeconds: Double = 0.0,
	val durationSeconds: Double = 0.0,
	val volume: Double = 1.0,
	// bumped when a track plays through to its natural end, a stop must not bump it
	val completionCount: Int = 0,
	// what the renderer reports playing, so it can advance on its own
	val trackUri: String? = null
)

// renderers echo the uri back, sometimes re-encoded, so compare the resource not the string
internal fun sameMediaUrl(first: String?, second: String?): Boolean {
	if (first == null || second == null) return false
	if (first == second) return true
	val firstId = uriParam(first, "id") ?: return false
	return firstId == uriParam(second, "id")
}

private fun uriParam(url: String, name: String): String? = url
	.substringAfter('?', "")
	.split('&')
	.firstOrNull { it.startsWith("$name=") }
	?.substringAfter('=')
	?.takeIf { it.isNotEmpty() }

interface CastManager {
	val devices: StateFlow<List<CastDevice>>
	val connectionState: StateFlow<CastConnectionState>
	val playbackState: StateFlow<CastPlaybackState>
	val preferredLocalAddress: String?

	fun startDiscovery()
	fun stopDiscovery()
	fun connect(device: CastDevice)
	fun disconnect()

	suspend fun playUrl(
		url: String,
		contentType: String,
		title: String?,
		artist: String?,
		album: String?,
		coverUrl: String?,
		resumePositionSeconds: Double
	)

	// hands the item after the current one to the renderer so its own next
	// button works; null clears whatever was preloaded
	suspend fun setNextUrl(
		url: String?,
		contentType: String?,
		title: String?,
		artist: String?,
		album: String?,
		coverUrl: String?
	) {
	}

	fun play()
	fun pause()
	fun stop()
	fun seekTo(positionSeconds: Double)
	fun setVolume(volume: Double)
}
