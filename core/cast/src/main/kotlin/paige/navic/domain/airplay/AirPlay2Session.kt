/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.airplay

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.util.UUID
import kotlin.math.min
import kotlin.time.Duration.Companion.milliseconds

internal class AirPlay2Session(
	private val receiver: AirPlayReceiver,
	private val deviceId: String,
	private val senderName: String,
	private val sampleRate: Int,
	private val channels: Int,
	private val onRemoteCommand: (AirPlayRemoteCommand) -> Unit = {},
	private val onRemoteVolume: (Double) -> Unit = {},
	private val onRemoteSeek: (Double) -> Unit = {},
	private val identityStore: AirPlayIdentityStore? = null,
	private val onEnded: (Throwable?) -> Unit
) : AutoCloseable {
	private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
	private val random = SecureRandom()
	private val audio = Channel<ByteArray>(AUDIO_QUEUE_PACKETS)
	private val streamKey = ByteArray(32)
	private val ssrc = random.nextInt()
	private val sequenceStart = random.nextInt(0x10000)
	private val rtpStart = random.nextInt().toLong() and 0xFFFF_FFFFL
	private val sessionId = UUID.randomUUID().toString().uppercase()
	private val rtspSessionId = random.nextInt().toLong() and 0xFFFF_FFFFL

	private var channel: AirPlaySocketChannel? = null
	private var rtsp: AirPlayRtsp? = null
	private var eventSocket: Socket? = null
	private var eventChannel: AirPlayEventChannel? = null
	private var timingSocket: DatagramSocket? = null
	private var controlSocket: DatagramSocket? = null
	private var dataSocket: DatagramSocket? = null
	private var started = false

	@Volatile
	private var closed = false

	@Volatile
	private var failed = false

	@Volatile
	private var sentFrames = 0L

	@Volatile
	private var sequence = sequenceStart

	@Volatile
	private var anchored = false

	@Volatile
	private var anchorNanos = 0L

	@Volatile
	private var anchorRtp = rtpStart

	private val latencyFrames = (sampleRate / 4).toLong()

	@Volatile
	var isArmed = false
		private set

	@Volatile
	private var lastProgressAt = 0L

	@Volatile
	private var paused = false

	@Volatile
	private var currentTitle: String? = null

	@Volatile
	private var currentArtist: String? = null

	@Volatile
	private var currentAlbum: String? = null

	@Volatile
	private var currentArtwork: ByteArray? = null

	@Volatile
	private var remotePosition = 0.0

	@Volatile
	private var remoteDuration = 0.0

	@Volatile
	private var remotePlaying = true

	private var currentTrackId = 1

	@Volatile
	private var lastRemotePlaybackState = -1

	@Volatile
	private var lastNowPlayingAt = 0L

	private val carry = ByteArray(FRAMES_PER_PACKET * channels * 2)
	private var carrySize = 0
	private val sent = arrayOfNulls<ByteArray>(RING_PACKETS)
	private val sentSequences = IntArray(RING_PACKETS) { -1 }

	fun arm() {
		if (isArmed) return
		val socketChannel = channel ?: AirPlaySocketChannel(receiver.host, receiver.port).also {
			it.connect()
			channel = it
		}
		AirPlayPairer.armPairing(socketChannel, senderName)
		isArmed = true
		Log.i(TAG, "armed pairing for ${receiver.name}")
	}

	fun start(
		pin: String?,
		title: String? = null,
		artist: String? = null,
		album: String? = null,
		coverUrl: String? = null
	) {
		if (started) return
		currentTitle = title
		currentArtist = artist
		currentAlbum = album
		currentTrackId = title?.hashCode() ?: 1
		remotePosition = 0.0
		remoteDuration = 0.0
		remotePlaying = true
		val socketChannel = channel ?: AirPlaySocketChannel(receiver.host, receiver.port).also {
			it.connect()
			channel = it
		}
		val localAddress = socketChannel.localAddress()
		val stored = identityStore?.load(receiver.id)
		val keys = try {
			if (stored != null) {
				AirPlayPairer(
					channel = socketChannel,
					deviceId = deviceId,
					clientName = senderName
				).verify(stored)
			} else {
				val paired = AirPlayPairer(
					channel = socketChannel,
					deviceId = deviceId,
					pin = pin,
					armed = pin != null && isArmed,
					clientName = senderName
				).pair()
				val identity = paired.identity
				if (identity == null) {
					paired
				} else {
					identityStore?.save(receiver.id, identity)
					// pair-setup establishes the long-term identity. The
					// encrypted RTSP session must use the fresh pair-verify
					// session keys, not the temporary SRP keys.
					AirPlayPairer(
						channel = socketChannel,
						deviceId = deviceId,
						clientName = senderName
					).verify(identity)
				}
			}
		} catch (error: AirPlayPairingFailure) {
			identityStore?.clear(receiver.id)
			throw error
		}
		Log.i(TAG, "paired (pin=${pin != null}, stored=${stored != null}, armed=$isArmed)")
		// macOS/Apple receivers derive the audio key from the pairing secret;
		// a random shk is accepted but nothing decrypts on the receiver side.
		keys.sessionKey.copyInto(streamKey, endIndex = minOf(32, keys.sessionKey.size))
		val secure = AirPlaySecureChannel(
			socketChannel,
			AirPlayHapSession(keys.controlWriteKey, keys.controlReadKey)
		)
		val client = AirPlayRtsp(
			channel = secure,
			clientName = senderName,
			rtspUri = "rtsp://${localAddress.hostAddress}/$rtspSessionId"
		)
		rtsp = client
		client.info()

		val timing = DatagramSocket(0, localAddress).apply { soTimeout = UDP_TIMEOUT_MS }
		timingSocket = timing
		controlSocket = createUdp(localAddress)
		dataSocket = createUdp(localAddress)

		scope.launch { answerTimingRequests() }

		val base = client.setUp(
			mapOf(
				"deviceID" to deviceId,
				"sessionUUID" to sessionId,
				"timingProtocol" to "NTP",
				"timingPort" to timing.localPort.toLong(),
				"isMultiSelectAirPlay" to true,
				"groupContainsGroupLeader" to false,
				"macAddress" to deviceId,
				"model" to SENDER_MODEL,
				"name" to senderName,
				"osBuildVersion" to SENDER_BUILD,
				"osName" to SENDER_OS,
				"osVersion" to SENDER_OS_VERSION,
				"senderSupportsRelay" to true,
				"sourceVersion" to SENDER_VERSION,
				"statsCollectionEnabled" to false
			)
		)
		val eventPort = (base["eventPort"] as? Long)?.toInt()
			?: (base["eventPort"] as? Int)
		eventSocket = eventPort?.let(::connectEventChannel)
		eventChannel = eventSocket?.let { socket ->
			AirPlayEventChannel(
				socket = socket,
				sessionKey = keys.sessionKey,
				onCommand = onRemoteCommand,
				onVolume = onRemoteVolume,
				onSeek = onRemoteSeek,
				onClosed = { error ->
					if (error != null) Log.d(
						TAG,
						"the event channel closed: ${error.message}"
					)
				}
			).also { it.start() }
		}
		if (eventPort == null) {
			Log.w(TAG, "the receiver offered no event channel, remote commands are unavailable")
		}
		client.record(sequence, rtpStart)

		val stream = client.setUpStream(
			controlPort = controlSocket!!.localPort,
			sampleRate = sampleRate,
			channels = channels,
			framesPerPacket = FRAMES_PER_PACKET,
			streamKey = streamKey,
			streamConnectionId = rtspSessionId
		)
		val dataPort = stream.first
		val receiverControlPort = stream.second
		dataSocket?.connect(InetSocketAddress(InetAddress.getByName(receiver.host), dataPort))
		controlSocket?.connect(
			InetSocketAddress(
				InetAddress.getByName(receiver.host),
				receiverControlPort
			)
		)

		scope.launch { sendAudio() }
		scope.launch { sendSync() }
		scope.launch { serveControl() }
		scope.launch {
			runCatching { client.getVolume() }.getOrNull()?.let(onRemoteVolume)
		}
		if (coverUrl != null && receiver.features and (1L shl METADATA_ARTWORK_BIT) != 0L) {
			scope.launch { sendArtwork(client, coverUrl, anchorRtp) }
		}
		Log.i(TAG, "session set up, data port $dataPort")

		runCatching { client.setSupportedCommands() }
			.onFailure { Log.w(TAG, "the receiver did not take the supported commands", it) }
		runCatching { client.setPlaybackState(PLAYBACK_STATE_PLAYING) }
		runCatching {
			client.setMediaRemoteNowPlaying(
				currentTitle,
				currentArtist,
				currentAlbum,
				0.0,
				0.0,
				true,
				currentTrackId,
				null
			)
		}.onFailure { Log.w(TAG, "the receiver did not take the now playing info", it) }

		if (receiver.features and (1L shl METADATA_TEXT_BIT) != 0L) {
			runCatching { client.setNowPlaying(title, artist, album, anchorRtp) }
				.onFailure { Log.w(TAG, "the receiver did not take the track text", it) }
		}
		started = true
	}

	fun offer(pcm: ByteArray) {
		if (closed || failed) return
		var offset = 0
		while (offset < pcm.size) {
			val take = minOf(carry.size - carrySize, pcm.size - offset)
			pcm.copyInto(carry, carrySize, offset, offset + take)
			carrySize += take
			offset += take
			if (carrySize == carry.size) {
				if (audio.trySend(carry.copyOf()).isFailure) {
					Log.w(TAG, "the audio queue is full, dropping a packet")
				}
				carrySize = 0
			}
		}
	}

	private suspend fun sendAudio() {
		val data = dataSocket ?: return
		val silence = ByteArray(FRAMES_PER_PACKET * channels * 2)
		var first = true
		while (!closed && !failed) {
			if (paused) {
				withContext(Dispatchers.IO) {
					Thread.sleep(PAUSE_POLL_MS)
				}
				continue
			}
			val payload = audio.tryReceive().getOrNull() ?: silence
			if (!anchored) anchor()
			val alac = AirPlayAlac.frame(payload, 0, FRAMES_PER_PACKET)
			val packet =
				AirPlayRtp.audio(sequence, anchorRtp + sentFrames, ssrc, first, alac, streamKey)
			runCatching { data.send(DatagramPacket(packet, packet.size)) }
			remember(sequence, packet)
			first = false
			sequence = (sequence + 1) and 0xffff
			sentFrames += FRAMES_PER_PACKET
			pace()
		}
	}

	private fun remember(sequence: Int, packet: ByteArray) {
		val slot = sequence and (RING_PACKETS - 1)
		sent[slot] = packet
		sentSequences[slot] = sequence
	}

	private suspend fun sendSync() {
		val control = controlSocket ?: return
		var first = true
		while (scope.isActive && !closed) {
			if (anchored) {
				val played = min(sentFrames, (System.nanoTime() - anchorNanos) * sampleRate / NANOS)
				val packet = AirPlayRtp.sync(
					first = first,
					playing = anchorRtp + played.coerceAtLeast(0),
					ntpTime = AirPlayRtp.ntp(System.currentTimeMillis()),
					next = anchorRtp + sentFrames
				)
				runCatching { control.send(DatagramPacket(packet, packet.size)) }
				first = false
			}
			delay(SYNC_INTERVAL_MS.milliseconds)
		}
	}

	private suspend fun serveControl() {
		val socket = controlSocket ?: return
		val buffer = ByteArray(256)
		while (scope.isActive && !closed) {
			val packet = DatagramPacket(buffer, buffer.size)
			try {
				withContext(Dispatchers.IO) {
					socket.receive(packet)
				}
			} catch (_: Exception) {
				if (closed) return
				continue
			}
			val (firstSequence, count) = AirPlayRtp.retransmitRequest(packet.data, packet.length)
				?: continue
			val resend = ArrayList<ByteArray>(min(count, RING_PACKETS))
			for (index in 0 until minOf(count, RING_PACKETS)) {
				val wanted = (firstSequence + index) and 0xffff
				val slot = wanted and (RING_PACKETS - 1)
				if (sentSequences[slot] == wanted) sent[slot]?.let(resend::add)
			}
			resend.forEach { again ->
				runCatching {
					dataSocket?.send(
						DatagramPacket(
							again,
							again.size
						)
					)
				}
			}
		}
	}

	private suspend fun answerTimingRequests() {
		val socket = timingSocket ?: return
		val buffer = ByteArray(256)
		while (scope.isActive && !closed) {
			val request = DatagramPacket(buffer, buffer.size)
			try {
				withContext(Dispatchers.IO) {
					socket.receive(request)
				}
			} catch (_: Exception) {
				if (closed) return
				continue
			}
			val bytes = request.data.copyOfRange(request.offset, request.offset + request.length)
			val reply = AirPlayRtp.timingReply(bytes, System.currentTimeMillis()) ?: continue
			runCatching {
				socket.send(DatagramPacket(reply, reply.size, request.address, request.port))
			}
		}
	}

	fun updateItem(
		title: String?,
		artist: String?,
		album: String?,
		durationSeconds: Double,
		coverUrl: String?
	) {
		val client = rtsp ?: return
		currentTitle = title
		currentArtist = artist
		currentAlbum = album
		currentArtwork = null
		currentTrackId = title?.hashCode() ?: 1
		remotePosition = 0.0
		remoteDuration = durationSeconds
		remotePlaying = true
		updateMediaRemote(0.0, durationSeconds, true, force = true)
		runCatching { client.flush(currentRtpTime()) }
		synchronized(carry) {
			carrySize = 0
			drainQueue()
		}
		synchronized(this) { anchored = false }
		val now = currentRtpTime()
		if (receiver.features and (1L shl METADATA_TEXT_BIT) != 0L) {
			runCatching { client.setNowPlaying(title, artist, album, now) }
				.onFailure { Log.w(TAG, "the receiver did not take the track text", it) }
		}
		if (durationSeconds > 0 && receiver.features and (1L shl METADATA_PROGRESS_BIT) != 0L) {
			val end = now + (durationSeconds * sampleRate).toLong()
			runCatching { client.setProgress(now, now, end) }
				.onFailure { Log.w(TAG, "the receiver did not take the progress", it) }
		}
		if (coverUrl != null && receiver.features and (1L shl METADATA_ARTWORK_BIT) != 0L) {
			scope.launch { sendArtwork(client, coverUrl, now) }
		}
	}

	val isRunning: Boolean get() = started

	fun updateMediaRemote(
		positionSeconds: Double,
		durationSeconds: Double,
		playing: Boolean,
		force: Boolean = false
	) {
		remotePosition = positionSeconds
		remoteDuration = durationSeconds
		remotePlaying = playing
		val client = rtsp ?: return
		val nowMillis = System.currentTimeMillis()
		if (!force && nowMillis - lastNowPlayingAt < NOW_PLAYING_INTERVAL_MS) return
		lastNowPlayingAt = nowMillis
		runCatching {
			client.setMediaRemoteNowPlaying(
				currentTitle,
				currentArtist,
				currentAlbum,
				durationSeconds,
				positionSeconds,
				playing,
				currentTrackId,
				currentArtwork
			)
		}.onFailure { Log.w(TAG, "the receiver did not take the now playing info", it) }
		val state = if (playing) PLAYBACK_STATE_PLAYING else PLAYBACK_STATE_PAUSED
		if (state != lastRemotePlaybackState) {
			lastRemotePlaybackState = state
			runCatching { client.setPlaybackState(state) }
		}
	}

	fun updateProgress(positionSeconds: Double, durationSeconds: Double) {
		updateMediaRemote(positionSeconds, durationSeconds, true)
		val client = rtsp ?: return
		if (durationSeconds <= 0.0) return
		if (receiver.features and (1L shl METADATA_PROGRESS_BIT) == 0L) return
		val nowMillis = System.currentTimeMillis()
		if (nowMillis - lastProgressAt < PROGRESS_INTERVAL_MS) return
		lastProgressAt = nowMillis
		val now = currentRtpTime()
		val start = now - (positionSeconds * sampleRate).toLong()
		val end = start + (durationSeconds * sampleRate).toLong()
		runCatching { client.setProgress(start, now, end) }
	}

	fun seek() {
		val client = rtsp ?: return
		runCatching { client.flush(currentRtpTime()) }
		synchronized(carry) {
			carrySize = 0
			drainQueue()
		}
		synchronized(this) { anchored = false }
	}

	fun pause() {
		if (paused) return
		paused = true
		remotePlaying = false
		updateMediaRemote(remotePosition, remoteDuration, false, force = true)
		val client = rtsp ?: return
		runCatching { client.flush(currentRtpTime()) }
		synchronized(carry) {
			carrySize = 0
			drainQueue()
		}
	}

	fun resume() {
		if (!paused) return
		paused = false
		remotePlaying = true
		synchronized(this) { anchored = false }
		updateMediaRemote(remotePosition, remoteDuration, true, force = true)
	}

	fun setVolume(volume: Double) {
		val client = rtsp ?: return
		val decibels = AirPlayVolume.toDecibels(volume)
		runCatching { client.setVolume(decibels) }
			.onFailure { Log.w(TAG, "the receiver did not take the volume", it) }
	}

	private fun java.io.InputStream.readAtMost(limit: Int): ByteArray {
		val out = java.io.ByteArrayOutputStream()
		val buffer = ByteArray(16 * 1024)
		var total = 0
		while (total < limit) {
			val read = read(buffer, 0, minOf(buffer.size, limit - total))
			if (read < 0) break
			out.write(buffer, 0, read)
			total += read
		}
		return out.toByteArray()
	}

	private fun drainQueue() {
		var dropped = 0
		while (audio.tryReceive().isSuccess) dropped++
		if (dropped > 0) Log.d(TAG, "dropped $dropped queued packets")
	}

	private fun currentRtpTime(): Long = anchorRtp + sentFrames

	private fun sendArtwork(client: AirPlayRtsp, coverUrl: String, rtpTime: Long) {
		val bytes = loadArtwork(coverUrl) ?: return
		currentArtwork = bytes
		runCatching { client.setArtwork(bytes, "image/jpeg", rtpTime) }
			.onFailure { Log.w(TAG, "could not send the cover", it) }
		updateMediaRemote(remotePosition, remoteDuration, remotePlaying, force = true)
	}

	private fun loadArtwork(coverUrl: String): ByteArray? {
		val url = if (coverUrl.contains("/cover?") && !coverUrl.contains("size=")) {
			"$coverUrl&size=$ARTWORK_SIZE"
		} else {
			coverUrl
		}
		return runCatching {
			val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
			connection.connectTimeout = ARTWORK_TIMEOUT_MS
			connection.readTimeout = ARTWORK_TIMEOUT_MS
			connection.inputStream.use { stream -> stream.readAtMost(MAX_ARTWORK_BYTES) }
		}.onFailure { Log.w(TAG, "could not load the cover", it) }.getOrNull()
	}

	private fun anchor() {
		synchronized(this) {
			anchorRtp += sentFrames
			sentFrames = 0
			anchorNanos = System.nanoTime() + latencyNanos()
			anchored = true
		}
	}

	private fun latencyNanos(): Long = latencyFrames * NANOS / sampleRate

	private fun pace() {
		val due = anchorNanos + sentFrames * NANOS / sampleRate
		val wait = due - System.nanoTime()
		if (wait > 0) {
			val millis = wait / 1_000_000
			if (millis > 0) Thread.sleep(millis)
		}
	}

	private fun createUdp(localAddress: InetAddress) =
		DatagramSocket(0, localAddress).apply { soTimeout = UDP_TIMEOUT_MS }

	private fun connectEventChannel(port: Int): Socket {
		val address = InetSocketAddress(receiver.host, port)
		var lastError: Exception? = null
		repeat(EVENT_ATTEMPTS) { attempt ->
			try {
				return Socket().apply {
					tcpNoDelay = true
					connect(address, CONNECT_TIMEOUT_MS)
				}
			} catch (error: Exception) {
				lastError = error
				Thread.sleep(200L * (attempt + 1))
			}
		}
		throw AirPlayProtocolFailure("the event channel refused: ${lastError?.message}")
	}

	override fun close() {
		if (closed) return
		closed = true
		audio.close()
		runCatching { rtsp?.teardown() }
		scope.coroutineContext[Job]?.cancel()
		runCatching { dataSocket?.close() }
		runCatching { controlSocket?.close() }
		runCatching { timingSocket?.close() }
		runCatching { eventChannel?.close() }
		runCatching { eventSocket?.close() }
		runCatching { channel?.close() }
		dataSocket = null
		controlSocket = null
		timingSocket = null
		eventSocket = null
	}

	internal companion object {
		const val FRAMES_PER_PACKET = 352
		private const val RING_PACKETS = 1024
		private const val METADATA_TEXT_BIT = 17
		private const val METADATA_PROGRESS_BIT = 16
		private const val METADATA_ARTWORK_BIT = 15
		private const val ARTWORK_TIMEOUT_MS = 10_000
		private const val ARTWORK_SIZE = 800
		private const val MAX_ARTWORK_BYTES = 512 * 1024
		private const val PROGRESS_INTERVAL_MS = 1_000L
		private const val NOW_PLAYING_INTERVAL_MS = 1_000L
		private const val PLAYBACK_STATE_PLAYING = 1
		private const val PLAYBACK_STATE_PAUSED = 2
		private const val PAUSE_POLL_MS = 40L
		private const val AUDIO_QUEUE_PACKETS = 512
		private const val SYNC_INTERVAL_MS = 1_000L
		private const val UDP_TIMEOUT_MS = 400
		private const val CONNECT_TIMEOUT_MS = 5_000
		private const val EVENT_ATTEMPTS = 4
		private const val IDLE_SILENCE_SECONDS = 30L
		private const val NANOS = 1_000_000_000L
		private const val TAG = "AirPlay2Session"
		private const val SENDER_MODEL = "iPhone14,2"
		private const val SENDER_OS = "iPhone OS"
		private const val SENDER_OS_VERSION = "16.0"
		private const val SENDER_BUILD = "20A1"
		private const val SENDER_VERSION = "220.68"
	}
}

internal class AirPlayRtsp(
	private val channel: AirPlayChannel,
	private val clientName: String,
	private val rtspUri: String
) {
	private var sequence = 0
	private val lock = Any()

	fun info() {
		raw(
			method = "GET",
			body = byteArrayOf(),
			contentType = null,
			extraHeaders = listOf("X-Apple-ProtocolVersion" to "1"),
			path = "/info"
		)
	}

	fun setSupportedCommands() {
		// MRMediaRemoteCommand: 0 play, 1 pause, 2 toggle, 4 next, 5 previous
		val commands = listOf(5, 4, 2, 1, 0).map { command ->
			AirPlayPlist.encode(
				mapOf(
					"kCommandInfoCommandKey" to command,
					"kCommandInfoEnabledKey" to true
				)
			)
		}
		command(
			mapOf(
				"type" to "updateMRSupportedCommands",
				"params" to mapOf("mrSupportedCommandsFromSender" to commands)
			)
		)
	}

	fun setPlaybackState(state: Int) {
		command(
			mapOf(
				"type" to "updateMRPlaybackState",
				"params" to mapOf("mrPlaybackState" to state)
			)
		)
	}

	fun setMediaRemoteNowPlaying(
		title: String?,
		artist: String?,
		album: String?,
		durationSeconds: Double,
		positionSeconds: Double,
		playing: Boolean,
		trackId: Int,
		artwork: ByteArray?
	) {
		val info = buildMap<String, Any?> {
			put("kMRMediaRemoteNowPlayingInfoTitle", title.orEmpty())
			put("kMRMediaRemoteNowPlayingInfoArtist", artist.orEmpty())
			put("kMRMediaRemoteNowPlayingInfoAlbum", album.orEmpty())
			if (durationSeconds > 0.0) {
				put("kMRMediaRemoteNowPlayingInfoDuration", durationSeconds)
			}
			put("kMRMediaRemoteNowPlayingInfoElapsedTime", positionSeconds.coerceAtLeast(0.0))
			put("kMRMediaRemoteNowPlayingInfoPlaybackRate", if (playing) 1.0 else 0.0)
			put("kMRMediaRemoteNowPlayingInfoDefaultPlaybackRate", 1.0)
			put("kMRMediaRemoteNowPlayingInfoTimestamp", java.util.Date())
			put("kMRMediaRemoteNowPlayingInfoMediaType", "MRMediaRemoteMediaTypeMusic")
			put("kMRMediaRemoteNowPlayingInfoUniqueIdentifier", trackId)
			if (artwork != null) {
				put(
					"kMRMediaRemoteNowPlayingInfoArtworkIdentifier",
					"%016x".format(java.util.Locale.ROOT, trackId.toLong() and 0xffff_ffffL)
				)
				put("kMRMediaRemoteNowPlayingInfoArtworkMIMEType", "image/jpeg")
				put("kMRMediaRemoteNowPlayingInfoArtworkData", artwork)
			}
		}
		command(
			mapOf(
				"type" to "updateMRNowPlayingInfo",
				"params" to mapOf(
					"type" to "npi-text",
					"mergePolicy" to "replace",
					"params" to info
				)
			)
		)
	}

	private fun command(body: Map<String, Any?>) {
		raw(
			method = "POST",
			body = AirPlayPlist.encode(body),
			contentType = BPLIST,
			path = "/command"
		)
	}

	fun setUp(body: Map<String, Any?>): Map<*, *> =
		exchange("SETUP", AirPlayPlist.encode(body), BPLIST)

	fun record(sequence: Int, rtpTime: Long) {
		exchange(
			"RECORD",
			byteArrayOf(),
			null,
			extraHeaders = listOf(
				"X-Apple-ProtocolVersion" to "1",
				"Range" to "npt=0-",
				"RTP-Info" to "seq=$sequence;rtptime=$rtpTime"
			)
		)
	}

	fun setUpStream(
		controlPort: Int,
		sampleRate: Int,
		channels: Int,
		framesPerPacket: Int,
		streamKey: ByteArray,
		streamConnectionId: Long
	): Pair<Int, Int> {
		val audioFormat = when (sampleRate) {
			48_000 -> ALAC_48000
			else -> ALAC_44100
		}
		val response = exchange(
			"SETUP",
			AirPlayPlist.encode(
				mapOf(
					"streams" to listOf(
						mapOf(
							"type" to 96,
							"ct" to 2,
							"audioFormat" to audioFormat,
							"audioMode" to "default",
							"spf" to framesPerPacket,
							"sr" to sampleRate,
							"latencyMin" to sampleRate / 4,
							"latencyMax" to sampleRate * 2,
							"shk" to streamKey,
							"controlPort" to controlPort,
							"isMedia" to true,
							"supportsDynamicStreamID" to false,
							"streamConnectionID" to streamConnectionId
						)
					)
				)
			),
			BPLIST
		)
		val streams = response["streams"] as? List<*>
			?: throw AirPlayProtocolFailure("SETUP returned no streams")
		val stream = streams.firstOrNull() as? Map<*, *>
			?: throw AirPlayProtocolFailure("SETUP returned no stream")
		val dataPort = (stream["dataPort"] as? Number)?.toInt()
			?: throw AirPlayProtocolFailure("SETUP returned no data port")
		val receiverControlPort = (stream["controlPort"] as? Number)?.toInt()
			?: throw AirPlayProtocolFailure("SETUP returned no control port")
		return dataPort to receiverControlPort
	}

	fun setNowPlaying(title: String?, artist: String?, album: String?, rtpTime: Long) {
		if (title.isNullOrBlank() && artist.isNullOrBlank() && album.isNullOrBlank()) return
		exchange(
			"SET_PARAMETER",
			AirPlayDmap.track(title, artist, album),
			"application/x-dmap-tagged",
			extraHeaders = listOf("RTP-Info" to "rtptime=$rtpTime")
		)
	}

	fun setArtwork(bytes: ByteArray, contentType: String, rtpTime: Long) {
		exchange(
			"SET_PARAMETER",
			bytes,
			contentType,
			extraHeaders = listOf("RTP-Info" to "rtptime=$rtpTime")
		)
	}

	fun setProgress(start: Long, now: Long, end: Long) {
		exchange(
			"SET_PARAMETER",
			"progress: ${start.toUInt()}/${now.toUInt()}/${end.toUInt()}\r\n".toByteArray(Charsets.US_ASCII),
			"text/parameters"
		)
	}

	fun setVolume(decibels: Double) {
		exchange(
			"SET_PARAMETER",
			"volume: ${String.format(java.util.Locale.ROOT, "%.6f", decibels)}\r\n".toByteArray(
				Charsets.US_ASCII
			),
			"text/parameters"
		)
	}

	fun flush(rtpTime: Long) {
		exchange(
			"FLUSH",
			byteArrayOf(),
			null,
			extraHeaders = listOf("RTP-Info" to "rtptime=$rtpTime")
		)
	}

	fun teardown() {
		runCatching { exchange("TEARDOWN", AirPlayPlist.encode(emptyMap<String, Any?>()), BPLIST) }
	}

	fun getVolume(): Double? {
		val response = raw(
			"GET_PARAMETER",
			"volume\r\n".toByteArray(Charsets.US_ASCII),
			"text/parameters"
		)
		if (response.status !in 200..299) return null
		val decibels = String(response.body, Charsets.US_ASCII)
			.substringAfter("volume:", "")
			.trim()
			.toDoubleOrNull()
			?: return null
		return AirPlayVolume.fromDecibels(decibels)
	}

	private fun exchange(
		method: String,
		body: ByteArray,
		contentType: String?,
		extraHeaders: List<Pair<String, String>> = emptyList()
	): Map<*, *> =
		AirPlayPlistReader.read(raw(method, body, contentType, extraHeaders).body) as? Map<*, *>
			?: emptyMap<Any?, Any?>()

	private fun raw(
		method: String,
		body: ByteArray,
		contentType: String?,
		extraHeaders: List<Pair<String, String>> = emptyList(),
		path: String = rtspUri
	): AirPlayHttpResponse = synchronized(lock) {
		val request = AirPlayHttp.serialize(
			method = method,
			path = path,
			body = body,
			contentType = contentType,
			protocol = "RTSP/1.0",
			clientName = clientName,
			includeHapHeaders = false,
			extraHeaders = buildMap {
				put("CSeq", (sequence++).toString())
				put("DACP-ID", DACP_ID)
				put("Active-Remote", ACTIVE_REMOTE)
				put("Client-Instance", DACP_ID)
				if (method == "SETUP") put("X-Apple-StreamID", "1")
				extraHeaders.forEach { (name, value) -> put(name, value) }
			}
		)
		val response = channel.exchange(request)
		if (response.status !in 200..299) {
			throw AirPlayProtocolFailure(
				"$method failed with status ${response.status}" +
					response.headers.entries.joinToString(prefix = " [", postfix = "]") {
						"${it.key}=${it.value}"
					} +
					response.body.takeIf { it.isNotEmpty() }?.let {
						": ${String(it, Charsets.UTF_8).take(160)}"
					}.orEmpty()
			)
		}
		return response
	}

	private companion object {
		const val BPLIST = "application/x-apple-binary-plist"
		const val ALAC_44100 = 0x40000
		const val ALAC_48000 = 0x100000
		const val DACP_ID = "4E4156494332"
		const val ACTIVE_REMOTE = "0"
	}
}
