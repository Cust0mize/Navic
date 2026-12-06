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
import kotlinx.coroutines.withContext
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
import org.fcast.sender_sdk.ProtocolType
import org.fcast.sender_sdk.QueueState
import org.fcast.sender_sdk.ReceiverError
import org.fcast.sender_sdk.Source
import org.fcast.sender_sdk.TrackList
import org.fcast.sender_sdk.initLogger
import paige.navic.domain.cast.CastConnectionState
import paige.navic.domain.cast.CastDevice
import paige.navic.domain.cast.CastManager
import paige.navic.domain.cast.CastPlaybackState
import paige.navic.domain.cast.CastStatus

class FCastManager(
	private val context: Context
) : CastManager {
	private val scope = CoroutineScope(Dispatchers.Main)

	override val devices: StateFlow<List<CastDevice>>
		field = MutableStateFlow<List<CastDevice>>(emptyList())

	override val connectionState: StateFlow<CastConnectionState>
		field = MutableStateFlow<CastConnectionState>(CastConnectionState.Disconnected)

	val isDiscovering: StateFlow<Boolean>
		field = MutableStateFlow(false)

	override val playbackState: StateFlow<CastPlaybackState>
		field = MutableStateFlow(CastPlaybackState())

	private val castContext by lazy { CastContext() }
	private val deviceInfos = mutableMapOf<String, DeviceInfo>()
	private var currentDevice: DeviceInfo? = null
	private var activeCastingDevice: CastingDevice? = null
	private var deviceDiscoverer: NsdDeviceDiscoverer? = null
	private var multicastLock: WifiManager.MulticastLock? = null

	@Volatile
	private var connectionLocalAddress: String? = null

	override val preferredLocalAddress: String?
		get() = connectionLocalAddress

	init {
		initLogger(LogLevelFilter.DEBUG)
	}

	override fun startDiscovery() {
		if (isDiscovering.value) return
		isDiscovering.value = true
		Log.d(TAG, "Starting device discovery")

		runCatching {
			val wifiManager =
				context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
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
					deviceInfos.remove(deviceName)
					devices.value = devices.value.filter { it.id != deviceName }
				}
			}

			deviceDiscoverer = NsdDeviceDiscoverer(context, eventHandler)
		}.onFailure { e ->
			Log.e(TAG, "Failed to start device discoverer", e)
			isDiscovering.value = false
		}
	}

	private fun updateDevice(deviceInfo: DeviceInfo) {
		deviceInfos[deviceInfo.name] = deviceInfo
		val device = deviceInfo.toCastDevice()
		val list = devices.value.toMutableList()
		val index = list.indexOfFirst { it.id == device.id }
		if (index >= 0) {
			list[index] = device
		} else {
			list.add(device)
		}
		devices.value = list
	}

	override fun stopDiscovery() {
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

	override fun connect(device: CastDevice, password: String?) {
		val deviceInfo = deviceInfos[device.id] ?: return
		connectToDevice(deviceInfo)
	}

	private fun connectToDevice(deviceInfo: DeviceInfo) {
		if (activeCastingDevice != null) {
			disconnect()
		}

		connectionState.value = CastConnectionState.Connecting(deviceInfo.name, deviceInfo.name)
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
								connectionState.value =
									CastConnectionState.Connected(deviceInfo.name, deviceInfo.name)
							}
							is DeviceConnectionState.Disconnected -> {
								activeCastingDevice = null
								connectionLocalAddress = null
								connectionState.value = CastConnectionState.Disconnected
								currentDevice = null
								playbackState.value = CastPlaybackState()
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
						val current = playbackState.value
						playbackState.value = if (state == PlaybackState.ENDED) {
							current.copy(
								status = CastStatus.Idle,
								completionCount = current.completionCount + 1
							)
						} else {
							current.copy(status = state.toCastStatus())
						}
					}

					override fun durationChanged(duration: Double) {
						playbackState.value = playbackState.value.copy(durationSeconds = duration)
					}

					override fun speedChanged(speed: Double) {}
					override fun sourceChanged(source: Source) {}
					override fun playbackStopped() {
						playbackState.value = playbackState.value.copy(status = CastStatus.Idle)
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
				connectionState.value =
					CastConnectionState.Error(e.message ?: "Connection failed")
				currentDevice = null
				activeCastingDevice = null
			}
		}
	}

	override fun disconnect() {
		val device = activeCastingDevice
		activeCastingDevice = null
		connectionLocalAddress = null
		connectionState.value = CastConnectionState.Disconnected
		currentDevice = null
		playbackState.value = CastPlaybackState()

		if (device != null) {
			scope.launch(Dispatchers.IO) {
				runCatching {
					device.stopPlayback()
					device.disconnect()
				}
			}
		}
	}

	override suspend fun playUrl(
		url: String,
		contentType: String,
		title: String?,
		artist: String?,
		album: String?,
		coverUrl: String?,
		resumePositionSeconds: Double
	) {
		val device = activeCastingDevice ?: return
		withContext(Dispatchers.IO) {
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

	override fun play() {
		val device = activeCastingDevice ?: return
		playbackState.value = playbackState.value.copy(status = CastStatus.Playing)
		scope.launch(Dispatchers.IO) {
			runCatching { device.resumePlayback() }
		}
	}

	override fun pause() {
		val device = activeCastingDevice ?: return
		playbackState.value = playbackState.value.copy(status = CastStatus.Paused)
		scope.launch(Dispatchers.IO) {
			runCatching { device.pausePlayback() }
		}
	}

	override fun stop() {
		val device = activeCastingDevice ?: return
		playbackState.value = playbackState.value.copy(status = CastStatus.Idle)
		scope.launch(Dispatchers.IO) {
			runCatching { device.pausePlayback() }
		}
	}

	override fun seekTo(positionSeconds: Double) {
		val device = activeCastingDevice ?: return
		playbackState.value = playbackState.value.copy(positionSeconds = positionSeconds)
		scope.launch(Dispatchers.IO) {
			runCatching { device.seek(positionSeconds) }
		}
	}

	override fun setVolume(volume: Double) {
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

		private fun PlaybackState.toCastStatus(): CastStatus = when (this) {
			PlaybackState.PLAYING -> CastStatus.Playing
			PlaybackState.PAUSED -> CastStatus.Paused
			PlaybackState.BUFFERING -> CastStatus.Buffering
			else -> CastStatus.Idle
		}

		private fun DeviceInfo.toCastDevice(): CastDevice = CastDevice(
			id = name,
			name = name,
			protocol = when (protocol) {
				ProtocolType.CHROMECAST -> "Chromecast"
				ProtocolType.F_CAST -> "FCast"
			}
		)
	}
}
