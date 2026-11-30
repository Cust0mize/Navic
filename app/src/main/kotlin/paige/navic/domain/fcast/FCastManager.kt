/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.fcast

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.fcast.sender_sdk.CastContext
import org.fcast.sender_sdk.CastingDevice
import org.fcast.sender_sdk.DeviceConnectionState
import org.fcast.sender_sdk.DeviceDiscovererEventHandler
import org.fcast.sender_sdk.DeviceEventHandler
import org.fcast.sender_sdk.DeviceInfo
import org.fcast.sender_sdk.KeyEvent
import org.fcast.sender_sdk.LoadRequest
import org.fcast.sender_sdk.LogLevelFilter
import org.fcast.sender_sdk.MediaEvent
import org.fcast.sender_sdk.Metadata
import org.fcast.sender_sdk.NsdDeviceDiscoverer
import org.fcast.sender_sdk.PlaybackState
import org.fcast.sender_sdk.Source
import org.fcast.sender_sdk.initLogger

sealed interface FCastConnectionState {
	data object Disconnected : FCastConnectionState
	data class Connecting(val device: DeviceInfo) : FCastConnectionState
	data class Connected(val device: DeviceInfo) : FCastConnectionState
	data class Error(val message: String) : FCastConnectionState
}

data class FCastPlaybackState(
	val isCasting: Boolean = false,
	val state: PlaybackState = PlaybackState.IDLE,
	val positionSeconds: Double = 0.0,
	val durationSeconds: Double = 0.0,
	val volume: Double = 1.0
)

class FCastManager(
	private val context: Context
) {
	private val scope = CoroutineScope(Dispatchers.Main)

	private val _discoveredDevices = MutableStateFlow<List<DeviceInfo>>(emptyList())
	val discoveredDevices: StateFlow<List<DeviceInfo>> = _discoveredDevices.asStateFlow()

	private val _connectionState = MutableStateFlow<FCastConnectionState>(FCastConnectionState.Disconnected)
	val connectionState: StateFlow<FCastConnectionState> = _connectionState.asStateFlow()

	private val _currentDevice = MutableStateFlow<DeviceInfo?>(null)

	private val _isDiscovering = MutableStateFlow(false)
	val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

	private val _playbackState = MutableStateFlow(FCastPlaybackState())
	val playbackState: StateFlow<FCastPlaybackState> = _playbackState.asStateFlow()

	private val castContext by lazy { CastContext() }
	private var activeCastingDevice: CastingDevice? = null
	private var deviceDiscoverer: NsdDeviceDiscoverer? = null
	private var multicastLock: WifiManager.MulticastLock? = null

	init {
		runCatching {
			initLogger(LogLevelFilter.DEBUG)
		}.onFailure {
			Log.w("FCastManager", "Failed to initialize FCast logger", it)
		}
	}

	fun startDiscovery() {
		if (_isDiscovering.value) return
		_isDiscovering.value = true

		runCatching {
			val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
			multicastLock = wifiManager?.createMulticastLock("FCastMulticastLock")?.apply {
				setReferenceCounted(true)
				acquire()
			}

			val eventHandler = object : DeviceDiscovererEventHandler {
				override fun deviceAvailable(deviceInfo: DeviceInfo) {
					Log.d("FCastManager", "Device available: ${deviceInfo.name}")
					updateDevice(deviceInfo)
				}

				override fun deviceChanged(deviceInfo: DeviceInfo) {
					Log.d("FCastManager", "Device changed: ${deviceInfo.name}")
					updateDevice(deviceInfo)
				}

				override fun deviceRemoved(deviceName: String) {
					Log.d("FCastManager", "Device removed: $deviceName")
					_discoveredDevices.value = _discoveredDevices.value.filter { it.name != deviceName }
				}
			}

			deviceDiscoverer = NsdDeviceDiscoverer(context, eventHandler)
		}.onFailure { e ->
			Log.e("FCastManager", "Failed to start device discoverer", e)
			_isDiscovering.value = false
		}
	}

	private fun updateDevice(deviceInfo: DeviceInfo) {
		val list = _discoveredDevices.value.toMutableList()
		val index = list.indexOfFirst { it.name == deviceInfo.name }
		if (index >= 0) {
			list[index] = deviceInfo
		} else {
			list.add(deviceInfo)
		}
		_discoveredDevices.value = list
	}

	fun stopDiscovery() {
		if (!_isDiscovering.value) return
		_isDiscovering.value = false
		runCatching {
			deviceDiscoverer = null
			multicastLock?.let {
				if (it.isHeld) it.release()
			}
			multicastLock = null
		}.onFailure { e ->
			Log.e("FCastManager", "Error stopping discovery", e)
		}
	}

	fun connectToDevice(deviceInfo: DeviceInfo) {
		if (activeCastingDevice != null) {
			disconnect()
		}

		_connectionState.value = FCastConnectionState.Connecting(deviceInfo)
		_currentDevice.value = deviceInfo

		scope.launch(Dispatchers.IO) {
			runCatching {
				val newDevice = castContext.createDeviceFromInfo(deviceInfo)
				val handler = object : DeviceEventHandler {
					override fun connectionStateChanged(state: DeviceConnectionState) {
						Log.d("FCastManager", "Connection state changed: $state")
						when (state) {
							is DeviceConnectionState.Connected -> {
								activeCastingDevice = newDevice
								_connectionState.value = FCastConnectionState.Connected(deviceInfo)
								_playbackState.value = _playbackState.value.copy(isCasting = true)
							}
							is DeviceConnectionState.Disconnected -> {
								activeCastingDevice = null
								_connectionState.value = FCastConnectionState.Disconnected
								_currentDevice.value = null
								_playbackState.value = FCastPlaybackState()
							}
							else -> {}
						}
					}

					override fun volumeChanged(volume: Double) {
						_playbackState.value = _playbackState.value.copy(volume = volume)
					}

					override fun timeChanged(time: Double) {
						_playbackState.value = _playbackState.value.copy(positionSeconds = time)
					}

					override fun playbackStateChanged(state: PlaybackState) {
						_playbackState.value = _playbackState.value.copy(state = state)
					}

					override fun durationChanged(duration: Double) {
						_playbackState.value = _playbackState.value.copy(durationSeconds = duration)
					}

					override fun speedChanged(speed: Double) {}
					override fun sourceChanged(source: Source) {}
					override fun keyEvent(event: KeyEvent) {}
					override fun mediaEvent(event: MediaEvent) {}
					override fun playbackError(message: String) {
						Log.e("FCastManager", "Playback error: $message")
					}
				}

				newDevice.connect(null, handler, 2000u)
			}.onFailure { e ->
				Log.e("FCastManager", "Connection failed", e)
				_connectionState.value = FCastConnectionState.Error(e.message ?: "Connection failed")
				_currentDevice.value = null
				activeCastingDevice = null
			}
		}
	}

	fun disconnect() {
		val device = activeCastingDevice
		activeCastingDevice = null
		_connectionState.value = FCastConnectionState.Disconnected
		_currentDevice.value = null
		_playbackState.value = FCastPlaybackState()

		if (device != null) {
			scope.launch(Dispatchers.IO) {
				runCatching {
					device.stopPlayback()
					device.disconnect()
				}
			}
		}
	}

	fun playUrl(
		url: String,
		contentType: String = "audio/mpeg",
		title: String? = null,
		coverUrl: String? = null,
		resumePositionSeconds: Double = 0.0
	) {
		val device = activeCastingDevice ?: return
		scope.launch(Dispatchers.IO) {
			runCatching {
				device.load(
					LoadRequest.Url(
						contentType = contentType,
						url = url,
						resumePosition = resumePositionSeconds,
						speed = null,
						volume = null,
						metadata = Metadata(title = title, thumbnailUrl = coverUrl),
						requestHeaders = null
					)
				)
			}.onFailure { e ->
				Log.e("FCastManager", "Failed to load media URL on FCast device", e)
			}
		}
	}

	fun play() {
		val device = activeCastingDevice ?: return
		scope.launch(Dispatchers.IO) {
			runCatching { device.resumePlayback() }
		}
	}

	fun pause() {
		val device = activeCastingDevice ?: return
		scope.launch(Dispatchers.IO) {
			runCatching { device.pausePlayback() }
		}
	}

	fun seekTo(positionSeconds: Double) {
		val device = activeCastingDevice ?: return
		scope.launch(Dispatchers.IO) {
			runCatching { device.seek(positionSeconds) }
		}
	}

	fun setVolume(volume: Double) {
		val device = activeCastingDevice ?: return
		val coerced = volume.coerceIn(0.0, 1.0)
		_playbackState.value = _playbackState.value.copy(volume = coerced)
		scope.launch(Dispatchers.IO) {
			runCatching { device.changeVolume(coerced) }
		}
	}

	fun volumeUp(step: Double = 0.05) {
		setVolume(_playbackState.value.volume + step)
	}

	fun volumeDown(step: Double = 0.05) {
		setVolume(_playbackState.value.volume - step)
	}
}
