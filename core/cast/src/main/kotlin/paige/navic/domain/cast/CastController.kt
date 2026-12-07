/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.cast

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

/**
 * fans discovery and playback out to the available cast transports so the rest
 * of the app only deals with one device list and one connection.
 */
class CastController(
	private val managers: List<CastManager>,
	private val probes: List<CastProbe> = emptyList()
) {
	private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
	private val activeManager = MutableStateFlow<CastManager?>(null)

	val remoteActions = MutableSharedFlow<CastRemoteAction>(extraBufferCapacity = 16)

	init {
		managers.forEach { manager ->
			manager.setRemoteActionHandler { action -> remoteActions.tryEmit(action) }
		}
	}

	val devices: StateFlow<List<CastDevice>> = combine(
		managers.map { it.devices }
	) { lists: Array<List<CastDevice>> -> lists.flatMap { it }.withoutAirPlay1Duplicates() }
		.stateIn(scope, SharingStarted.Eagerly, emptyList())

	@OptIn(ExperimentalCoroutinesApi::class)
	val connectionState: StateFlow<CastConnectionState> = activeManager
		.flatMapLatest { it?.connectionState ?: flowOf(CastConnectionState.Disconnected) }
		.stateIn(scope, SharingStarted.Eagerly, CastConnectionState.Disconnected)

	@OptIn(ExperimentalCoroutinesApi::class)
	val playbackState: StateFlow<CastPlaybackState> = activeManager
		.flatMapLatest { it?.playbackState ?: flowOf(CastPlaybackState()) }
		.stateIn(scope, SharingStarted.Eagerly, CastPlaybackState())

	val isCasting: Boolean
		get() = activeManager.value?.connectionState?.value is CastConnectionState.Connected

	val preferredLocalAddress: String?
		get() = activeManager.value?.preferredLocalAddress

	fun startDiscovery() {
		managers.forEach { it.startDiscovery() }
		probes.forEach { it.start() }
	}

	fun stopDiscovery() {
		managers.forEach { it.stopDiscovery() }
		probes.forEach { it.stop() }
	}

	fun connect(device: CastDevice, password: String? = null) {
		val manager = managers.firstOrNull { manager ->
			manager.devices.value.any { it.id == device.id }
		} ?: return

		managers.forEach { if (it !== manager) it.disconnect() }
		// connect first so the state flow never exposes a stale disconnected
		// state for the new manager, which would stop the local player
		manager.connect(device, password)
		activeManager.value = manager
	}

	fun disconnect() {
		activeManager.value?.disconnect()
		activeManager.value = null
	}

	fun hasSavedSecrets(): Boolean = managers.any { it.hasSavedSecrets() }

	fun forgetSavedSecrets() = managers.forEach { it.forgetSavedSecrets() }

	suspend fun playUrl(
		url: String,
		contentType: String,
		title: String?,
		artist: String?,
		album: String?,
		coverUrl: String?,
		resumePositionSeconds: Double
	) = activeManager.value?.playUrl(
		url,
		contentType,
		title,
		artist,
		album,
		coverUrl,
		resumePositionSeconds
	)

	suspend fun setNextUrl(
		url: String?,
		contentType: String?,
		title: String?,
		artist: String?,
		album: String?,
		coverUrl: String?
	) = activeManager.value?.setNextUrl(url, contentType, title, artist, album, coverUrl)

	fun play() = activeManager.value?.play()
	fun pause() = activeManager.value?.pause()
	fun stop() = activeManager.value?.stop()
	fun seekTo(positionSeconds: Double) = activeManager.value?.seekTo(positionSeconds)
	fun setVolume(volume: Double) = activeManager.value?.setVolume(volume)
}
