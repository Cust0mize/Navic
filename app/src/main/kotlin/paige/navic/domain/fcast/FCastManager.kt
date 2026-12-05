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
import kotlinx.coroutines.launch
import org.fcast.sender_sdk.CastContext
import org.fcast.sender_sdk.CastingDevice
import org.fcast.sender_sdk.DeviceConnectionState
import org.fcast.sender_sdk.DeviceDiscovererEventHandler
import org.fcast.sender_sdk.DeviceEventHandler
import org.fcast.sender_sdk.DeviceInfo
import org.fcast.sender_sdk.IpAddr
import org.fcast.sender_sdk.LoadRequest
import org.fcast.sender_sdk.LogLevelFilter
import org.fcast.sender_sdk.MediaTrack
import org.fcast.sender_sdk.MediaTrackType
import org.fcast.sender_sdk.Metadata
import org.fcast.sender_sdk.NsdDeviceDiscoverer
import org.fcast.sender_sdk.PlaybackState
import org.fcast.sender_sdk.QueueState
import org.fcast.sender_sdk.ReceiverError
import org.fcast.sender_sdk.Source
import org.fcast.sender_sdk.TrackList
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

	val discoveredDevices: StateFlow<List<DeviceInfo>>
		field = MutableStateFlow<List<DeviceInfo>>(emptyList())

	val connectionState: StateFlow<FCastConnectionState>
		field = MutableStateFlow<FCastConnectionState>(FCastConnectionState.Disconnected)

	val isDiscovering: StateFlow<Boolean>
		field = MutableStateFlow(false)

	val playbackState: StateFlow<FCastPlaybackState>
		field = MutableStateFlow(FCastPlaybackState())

	private val castContext by lazy { CastContext() }
	private var currentDevice: DeviceInfo? = null
	private var activeCastingDevice: CastingDevice? = null
	private var deviceDiscoverer: NsdDeviceDiscoverer? = null
	private var multicastLock: WifiManager.MulticastLock? = null

	@Volatile
	private var connectionLocalAddress: String? = null

	val preferredLocalAddress: String?
		get() = connectionLocalAddress

	init {
		initLogger(LogLevelFilter.DEBUG)
	}

	fun startDiscovery() {
		if (isDiscovering.value) return
		isDiscovering.value = true
		Log.d(TAG, "Starting device discovery")

		runCatching {
			val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
			multicastLock = wifiManager?.createMulticastLock("FCastMulticastLock")?.apply {
				setReferenceCounted(true)
				acquire()
			}

			val eventHandler = object : DeviceDiscovererEventHandler {
				override fun deviceAvailable(deviceInfo: DeviceInfo) {
					Log.d(TAG, "Device available: ${deviceInfo.name}")
					updateDevice(deviceInfo)
				}

				override fun deviceChanged(deviceInfo: DeviceInfo) {
					Log.d(TAG, "Device changed: ${deviceInfo.name}")
					updateDevice(deviceInfo)
				}

				override fun deviceRemoved(deviceName: String) {
					Log.d(TAG, "Device removed: $deviceName")
					discoveredDevices.value = discoveredDevices.value.filter { it.name != deviceName }
				}
			}

			deviceDiscoverer = NsdDeviceDiscoverer(context, eventHandler)
		}.onFailure { e ->
			Log.e(TAG, "Failed to start device discoverer", e)
			isDiscovering.value = false
		}
	}

	private fun updateDevice(deviceInfo: DeviceInfo) {
		val list = discoveredDevices.value.toMutableList()
		val index = list.indexOfFirst { it.name == deviceInfo.name }
		if (index >= 0) {
			list[index] = deviceInfo
		} else {
			list.add(deviceInfo)
		}
		discoveredDevices.value = list
	}

	fun stopDiscovery() {
		if (!isDiscovering.value) return
		isDiscovering.value = false
		runCatching {
			deviceDiscoverer = null
			multicastLock?.let {
				if (it.isHeld) it.release()
			}
			multicastLock = null
			Log.d(TAG, "Stopped device discovery")
		}.onFailure { e ->
			Log.e(TAG, "Error stopping discovery", e)
		}
	}

	fun connectToDevice(deviceInfo: DeviceInfo) {
		if (activeCastingDevice != null) {
			disconnect()
		}

		connectionState.value = FCastConnectionState.Connecting(deviceInfo)
		currentDevice = deviceInfo

		scope.launch(Dispatchers.IO) {
			runCatching {
				val newDevice = castContext.createDeviceFromInfo(deviceInfo)
				val handler = object : DeviceEventHandler {
					override fun connectionStateChanged(state: DeviceConnectionState) {
						Log.d(TAG, "Connection state changed: $state")
						when (state) {
							is DeviceConnectionState.Connected -> {
								activeCastingDevice = newDevice
								connectionLocalAddress =
									(state.localAddr as? IpAddr.V4)?.toIpv4Address()
								connectionState.value = FCastConnectionState.Connected(deviceInfo)
								playbackState.value = playbackState.value.copy(isCasting = true)
							}
							is DeviceConnectionState.Disconnected -> {
								activeCastingDevice = null
								connectionLocalAddress = null
								connectionState.value = FCastConnectionState.Disconnected
								currentDevice = null
								playbackState.value = FCastPlaybackState()
							}
							else -> {}
						}
					}

					override fun volumeChanged(volume: Double) {
						playbackState.value = playbackState.value.copy(volume = volume)
					}

					override fun timeChanged(time: Double) {
						playbackState.value = playbackState.value.copy(positionSeconds = time)
					}

					override fun playbackStateChanged(state: PlaybackState) {
						playbackState.value = playbackState.value.copy(state = state)
					}

					override fun durationChanged(duration: Double) {
						playbackState.value = playbackState.value.copy(durationSeconds = duration)
					}

					override fun speedChanged(speed: Double) {}
					override fun sourceChanged(source: Source) {}
					override fun playbackStopped() {
						playbackState.value = playbackState.value.copy(state = PlaybackState.IDLE)
					}

					override fun playbackError(message: String) {
						Log.e(TAG, "Playback error: $message")
					}

					override fun tracksAvailable(tracks: List<MediaTrack>) {}
					override fun trackSelected(id: UInt?, typ: MediaTrackType) {}
					override fun tracksChanged(tracks: TrackList) {}
					override fun queueChanged(queue: QueueState) {}
					override fun commandError(error: ReceiverError) {
						Log.e(TAG, "Command error: $error")
					}
				}

				newDevice.connect(null, handler, 2000u)
			}.onFailure { e ->
				Log.e(TAG, "Connection failed", e)
				connectionState.value = FCastConnectionState.Error(e.message ?: "Connection failed")
				currentDevice = null
				activeCastingDevice = null
			}
		}
	}

	fun disconnect() {
		val device = activeCastingDevice
		activeCastingDevice = null
		connectionLocalAddress = null
		connectionState.value = FCastConnectionState.Disconnected
		currentDevice = null
		playbackState.value = FCastPlaybackState()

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
					),
					2000uL
				)
			}.onFailure { e ->
				Log.e(TAG, "Failed to load media URL on FCast device", e)
			}
		}
	}

	fun play() {
		val device = activeCastingDevice ?: return
		playbackState.value = playbackState.value.copy(state = PlaybackState.PLAYING)
		scope.launch(Dispatchers.IO) {
			runCatching { device.resumePlayback() }
		}
	}

	fun pause() {
		val device = activeCastingDevice ?: return
		playbackState.value = playbackState.value.copy(state = PlaybackState.PAUSED)
		scope.launch(Dispatchers.IO) {
			runCatching { device.pausePlayback() }
		}
	}

	fun stop() {
		val device = activeCastingDevice ?: return
		playbackState.value = playbackState.value.copy(state = PlaybackState.IDLE)
		scope.launch(Dispatchers.IO) {
			runCatching { device.pausePlayback() }
		}
	}

	fun seekTo(positionSeconds: Double) {
		val device = activeCastingDevice ?: return
		playbackState.value = playbackState.value.copy(positionSeconds = positionSeconds)
		scope.launch(Dispatchers.IO) {
			runCatching { device.seek(positionSeconds) }
		}
	}

	fun setVolume(volume: Double) {
		val device = activeCastingDevice ?: return
		val coerced = volume.coerceIn(0.0, 1.0)
		playbackState.value = playbackState.value.copy(volume = coerced)
		scope.launch(Dispatchers.IO) {
			runCatching { device.changeVolume(coerced) }
		}
	}

	companion object {
		private const val TAG = "FCastManager"

		private fun IpAddr.V4.toIpv4Address(): String =
			"${o1.toInt()}.${o2.toInt()}.${o3.toInt()}.${o4.toInt()}"
	}
}
