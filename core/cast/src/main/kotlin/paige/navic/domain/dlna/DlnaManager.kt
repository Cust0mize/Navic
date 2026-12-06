/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.dlna

import android.content.Context
import android.net.wifi.WifiManager
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import okio.Buffer
import paige.navic.domain.cast.CastConnectionState
import paige.navic.domain.cast.CastDevice
import paige.navic.domain.cast.CastManager
import paige.navic.domain.cast.CastPlaybackState
import paige.navic.domain.cast.CastStatus
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds

class DlnaManager(
	private val context: Context
) : CastManager {
	private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
	private val client = OkHttpClient.Builder()
		.connectTimeout(3, TimeUnit.SECONDS)
		.readTimeout(5, TimeUnit.SECONDS)
		.build()

	override val devices: StateFlow<List<CastDevice>>
		field = MutableStateFlow<List<CastDevice>>(emptyList())

	override val connectionState: StateFlow<CastConnectionState>
		field = MutableStateFlow<CastConnectionState>(CastConnectionState.Disconnected)

	override val playbackState: StateFlow<CastPlaybackState>
		field = MutableStateFlow(CastPlaybackState())

	@Volatile
	private var connectionLocalAddress: String? = null

	override val preferredLocalAddress: String?
		get() = connectionLocalAddress

	private val renderers = ConcurrentHashMap<String, Renderer>()
	private val seenLocations = ConcurrentHashMap.newKeySet<String>()
	private var searchJob: Job? = null
	private var connectJob: Job? = null
	private var pollJob: Job? = null
	private var multicastLock: WifiManager.MulticastLock? = null

	@Volatile
	private var activeRenderer: DlnaRenderer? = null

	// target position + the moment it was requested, see resolvePosition
	@Volatile
	private var pendingSeek: Pair<Double, Long>? = null

	override fun startDiscovery() {
		if (searchJob?.isActive == true) return
		acquireMulticastLock()
		searchJob = scope.launch {
			try {
				discover()
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				Log.e(TAG, "DLNA discovery failed", e)
			}
		}
	}

	override fun stopDiscovery() {
		searchJob?.cancel()
		searchJob = null
		multicastLock?.let { if (it.isHeld) it.release() }
		multicastLock = null
	}

	private suspend fun discover() {
		withContext(Dispatchers.IO) {
			DatagramSocket().use { socket ->
				socket.soTimeout = RECEIVE_TIMEOUT_MS
				val target = InetAddress.getByName(SSDP_ADDRESS)
				while (currentCoroutineContext().isActive) {
					socket.send(
						DatagramPacket(
							SEARCH_MESSAGE,
							SEARCH_MESSAGE.size,
							target,
							SSDP_PORT
						)
					)
					try {
						while (true) {
							val packet = DatagramPacket(ByteArray(2048), 2048)
							socket.receive(packet)
							handleResponse(String(packet.data, 0, packet.length, Charsets.UTF_8))
						}
					} catch (_: SocketTimeoutException) {
						// no more replies this round
					}
					delay(SEARCH_INTERVAL_SECONDS.seconds)
				}
			}
		}
	}

	private fun handleResponse(response: String) {
		val headers = DlnaProtocol.parseSsdpHeaders(response)
		val location = headers["location"] ?: return
		if (!seenLocations.add(location)) return

		scope.launch {
			try {
				val parsed = fetchDescription(location)
				if (parsed != null) {
					val usn = headers["usn"] ?: location
					addRenderer("dlna:$usn", location, parsed)
				}
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				Log.w(TAG, "Failed to load DLNA description from $location", e)
				seenLocations.remove(location)
			}
		}
	}

	private fun addRenderer(deviceId: String, location: String, parsed: DlnaDescription) {
		val control = parsed.avTransport ?: return

		renderers[deviceId] = Renderer(
			deviceId = deviceId,
			name = parsed.friendlyName ?: location,
			location = location,
			control = DlnaRenderer(
				avTransportControlUrl = control.controlUrl,
				avTransportServiceType = control.type,
				renderingControlControlUrl = parsed.renderingControl?.controlUrl,
				renderingControlServiceType = parsed.renderingControl?.type,
				client = client
			)
		)
		publishDevices()
	}

	private fun publishDevices() {
		devices.value = renderers.values
			.map { CastDevice(id = it.deviceId, name = it.name, protocol = "DLNA") }
			.sortedBy { it.name.lowercase() }
	}

	private fun fetchDescription(location: String): DlnaDescription? {
		if (!location.startsWith("http://") && !location.startsWith("https://")) return null
		val request = Request.Builder().url(location).build()
		client.newCall(request).execute().use { response ->
			if (!response.isSuccessful) return null
			val body = response.body ?: return null
			if (body.contentLength() > MAX_DESCRIPTION_BYTES) return null
			val xml = body.readTextCapped(MAX_DESCRIPTION_BYTES) ?: return null
			return DlnaDescriptionParser.parse(location, xml)
		}
	}

	override fun connect(device: CastDevice, password: String?) {
		val renderer = renderers[device.id] ?: return
		val previous = activeRenderer
		activeRenderer = renderer.control
		if (previous != null && previous !== renderer.control) {
			scope.launch { previous.stop() }
		}
		connectionState.value = CastConnectionState.Connecting(device.id, device.name)
		// localAddressFor talks to the renderer, so it can't run on the caller's thread
		connectJob?.cancel()
		connectJob = scope.launch {
			val address = localAddressFor(renderer.location)
			if (!isActive) return@launch
			connectionLocalAddress = address
			connectionState.value = CastConnectionState.Connected(device.id, device.name)
			startPolling(renderer.control)
		}
	}

	private fun startPolling(renderer: DlnaRenderer) {
		pollJob?.cancel()
		pollJob = scope.launch {
			var tick = 0
			var lastTransportState: String? = null
			var lastTrackUri: String? = null
			var lastPosition = 0.0
			var lastDuration = 0.0
			while (isActive) {
				val transport = renderer.getTransportState()
				val position = renderer.getPositionInfo()
				val volume = if (tick % VOLUME_POLL_EVERY == 0) renderer.getVolume() else null
				tick++

				val completed = DlnaProtocol.trackCompleted(
					previousTransportState = lastTransportState,
					transportState = transport,
					positionSeconds = lastPosition,
					durationSeconds = lastDuration
				)
				// after a stop the renderer usually reports 0:00, keep the last real values
				val stopped = transport == "STOPPED" || transport == "NO_MEDIA_PRESENT"
				if (!stopped) {
					position?.positionSeconds?.let { lastPosition = it }
					position?.durationSeconds?.takeIf { it > 0.0 }?.let { lastDuration = it }
				}
				if (transport != null && transport != lastTransportState) {
					Log.d(TAG, "Transport state: $transport")
				}
				lastTransportState = transport

				position?.trackUri?.takeIf { it != lastTrackUri }?.let {
					Log.d(TAG, "Track uri: $it")
					lastTrackUri = it
				}

				if (completed) Log.d(TAG, "Renderer reached the end of the track")

				val current = playbackState.value
				playbackState.value = current.copy(
					status = transport?.toCastStatus() ?: current.status,
					positionSeconds = position?.positionSeconds
						?.let { resolvePosition(it, transport) }
						?: current.positionSeconds,
					durationSeconds = position?.durationSeconds?.takeIf { it > 0.0 }
						?: current.durationSeconds,
					volume = volume?.let { it / 100.0 } ?: current.volume,
					completionCount = current.completionCount + if (completed) 1 else 0,
					trackUri = position?.trackUri ?: current.trackUri
				)
				delay(POLL_INTERVAL_SECONDS.seconds)
			}
		}
	}

	// right after a seek some renderers keep reporting the old position for a
	// while, so hold the requested one until they catch up (or give up)
	private fun resolvePosition(polled: Double, transport: String?): Double {
		val pending = pendingSeek ?: return polled
		val terminal = transport == null ||
			transport == "STOPPED" ||
			transport == "NO_MEDIA_PRESENT"
		val settled = DlnaProtocol.polledPositionIsSettled(
			pendingTarget = pending.first,
			pendingAtMs = pending.second,
			nowMs = SystemClock.elapsedRealtime(),
			polledSeconds = polled,
			terminal = terminal
		)
		if (settled) {
			pendingSeek = null
			return polled
		}
		return pending.first
	}

	override fun disconnect() {
		connectJob?.cancel()
		connectJob = null
		pollJob?.cancel()
		pollJob = null
		pendingSeek = null
		val renderer = activeRenderer
		activeRenderer = null
		connectionLocalAddress = null
		connectionState.value = CastConnectionState.Disconnected
		playbackState.value = CastPlaybackState()
		if (renderer != null) scope.launch { renderer.stop() }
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
		val renderer = activeRenderer ?: return
		pendingSeek = null
		playbackState.value = playbackState.value.copy(status = CastStatus.Buffering)
		val metadata = DlnaProtocol.didlMetadata(title, artist, album, url, contentType, coverUrl)
		Log.d(TAG, "Playing $title ($contentType) from $url")
		if (!renderer.setAvTransportUri(url, metadata)) {
			// don't leave the ui spinning on a renderer that refused the item
			playbackState.value = playbackState.value.copy(status = CastStatus.Idle)
			return
		}
		renderer.play()
		if (resumePositionSeconds > 0.0) renderer.seek(resumePositionSeconds)
	}

	override suspend fun setNextUrl(
		url: String?,
		contentType: String?,
		title: String?,
		artist: String?,
		album: String?,
		coverUrl: String?
	) {
		val renderer = activeRenderer ?: return
		if (url == null) {
			renderer.setNextAvTransportUri("", "")
			return
		}
		val metadata =
			DlnaProtocol.didlMetadata(
				title,
				artist,
				album,
				url,
				contentType ?: "audio/mpeg",
				coverUrl
			)
		Log.d(TAG, "Preloaded next item: $title from $url")
		if (!renderer.setNextAvTransportUri(url, metadata)) {
			// the app's own end-of-track advance still covers these renderers
			Log.d(TAG, "Renderer refused the next item: $title")
		}
	}

	override fun play() {
		val renderer = activeRenderer ?: return
		playbackState.value = playbackState.value.copy(status = CastStatus.Playing)
		scope.launch { renderer.play() }
	}

	override fun pause() {
		val renderer = activeRenderer ?: return
		playbackState.value = playbackState.value.copy(status = CastStatus.Paused)
		scope.launch { renderer.pause() }
	}

	override fun stop() {
		val renderer = activeRenderer ?: return
		pendingSeek = null
		playbackState.value = playbackState.value.copy(status = CastStatus.Idle)
		scope.launch { renderer.stop() }
	}

	override fun seekTo(positionSeconds: Double) {
		val renderer = activeRenderer ?: return
		pendingSeek = positionSeconds to SystemClock.elapsedRealtime()
		playbackState.value = playbackState.value.copy(positionSeconds = positionSeconds)
		scope.launch {
			if (!renderer.seek(positionSeconds)) Log.w(TAG, "Seek to $positionSeconds failed")
		}
	}

	override fun setVolume(volume: Double) {
		val renderer = activeRenderer ?: return
		val coerced = volume.coerceIn(0.0, 1.0)
		playbackState.value = playbackState.value.copy(volume = coerced)
		scope.launch { renderer.setVolume((coerced * 100).roundToInt()) }
	}

	private fun localAddressFor(location: String): String? = runCatching {
		val uri = URI(location)
		val host = uri.host ?: return@runCatching null
		val port = if (uri.port > 0) uri.port else 80
		Socket().use { socket ->
			socket.connect(InetSocketAddress(host, port), 2_000)
			// only ipv4 works in a plain http url; anything else falls back to the
			// server's own active-interface lookup
			val address = socket.localAddress
			if (address is Inet4Address) address.hostAddress else null
		}
	}.getOrNull()

	private fun acquireMulticastLock() {
		if (multicastLock != null) return
		val wifiManager =
			context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
		multicastLock = wifiManager?.createMulticastLock("DlnaMulticastLock")?.apply {
			setReferenceCounted(true)
			acquire()
		}
	}

	private fun String.toCastStatus(): CastStatus? = when (this) {
		"PLAYING" -> CastStatus.Playing
		"PAUSED_PLAYBACK", "PAUSED_RECORDING" -> CastStatus.Paused
		"TRANSITIONING" -> CastStatus.Buffering
		"STOPPED", "NO_MEDIA_PRESENT" -> CastStatus.Idle
		else -> null
	}

	private data class Renderer(
		val deviceId: String,
		val name: String,
		val location: String,
		val control: DlnaRenderer
	)

	companion object {
		private const val TAG = "DlnaManager"
		private const val SSDP_ADDRESS = "239.255.255.250"
		private const val SSDP_PORT = 1900
		private const val SEARCH_TARGET = "urn:schemas-upnp-org:device:MediaRenderer:1"
		private const val SEARCH_INTERVAL_SECONDS = 5
		private const val RECEIVE_TIMEOUT_MS = 1_000
		private const val POLL_INTERVAL_SECONDS = 1
		private const val VOLUME_POLL_EVERY = 5
		private const val MAX_DESCRIPTION_BYTES = 256L * 1024L

		private val SEARCH_MESSAGE = buildString {
			append("M-SEARCH * HTTP/1.1\r\n")
			append("HOST: $SSDP_ADDRESS:$SSDP_PORT\r\n")
			append("MAN: \"ssdp:discover\"\r\n")
			append("MX: 1\r\n")
			append("ST: $SEARCH_TARGET\r\n")
			append("\r\n")
		}.toByteArray()
	}
}

private fun ResponseBody.readTextCapped(maxBytes: Long): String? {
	val source = source()
	val buffer = Buffer()
	while (true) {
		val read = source.read(buffer, 8192L)
		if (read == -1L) break
		if (buffer.size > maxBytes) return null
	}
	return buffer.readUtf8()
}
