/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.raop

import androidx.media3.common.audio.AudioProcessor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import paige.navic.domain.airplay.AirPlayAlac
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketException
import java.net.SocketTimeoutException
import java.security.SecureRandom
import kotlin.math.max

internal class RaopStreamSession(
	private val receiver: RaopReceiver,
	private val password: String?,
	private val title: String?,
	private val artist: String?,
	private val album: String?,
	private val onAuthenticated: (Boolean) -> Unit,
	private val onError: (Throwable) -> Unit
) : AutoCloseable {
	private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
	private val audioQueue = Channel<ByteArray>(AUDIO_QUEUE_PACKETS)
	private val random = SecureRandom()
	private val sessionId = random.nextInt().toLong() and 0xFFFFFFFFL
	private val backlog = object : LinkedHashMap<Int, ByteArray>(BACKLOG_SIZE, 0.75f, false) {
		override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ByteArray>?): Boolean =
			size > BACKLOG_SIZE
	}

	private var rtsp: RaopRtspClient? = null
	private var ports: RaopStreamPorts? = null
	private var receiverAddress: InetAddress? = null
	private var audioSocket: DatagramSocket? = null
	private var controlSocket: DatagramSocket? = null
	private var timingSocket: DatagramSocket? = null
	private var controlJob: Job? = null
	private var timingJob: Job? = null
	private var syncJob: Job? = null
	private var audioJob: Job? = null
	private var feedbackJob: Job? = null
	private var sequence = random.nextInt(0x10000)

	@Volatile
	private var sentFrames = 0L
	private var rtpStartTimestamp = 0L
	private var latencyFrames = 0L
	private var audioFormat: AudioProcessor.AudioFormat? = null
	private var started = false
	private var failed = false
	private var pendingAudio = byteArrayOf()
	private var pendingPacketPosition = 0

	fun start(format: AudioProcessor.AudioFormat, volume: Double) {
		if (started) return
		pendingAudio = ByteArray(FRAMES_PER_PACKET * format.channelCount * 2)
		started = true
		audioFormat = format
		val encryptionTypes = receiver.properties["et"]
			?.split(',')
			?.mapNotNull { it.trim().toIntOrNull() }
		if (!encryptionTypes.isNullOrEmpty() && 0 !in encryptionTypes && 4 !in encryptionTypes) {
			throw RaopProtocolException("Receiver does not advertise unencrypted RAOP audio")
		}

		val client = RaopRtspClient(receiver.host, receiver.port, sessionId)
		rtsp = client
		val localAddress = InetAddress.getByName(client.open())
		receiverAddress = InetAddress.getByName(receiver.host)
		audioSocket = DatagramSocket(null).apply {
			bind(InetSocketAddress(localAddress, 0))
		}
		controlSocket = datagramSocket(localAddress)
		timingSocket = datagramSocket(localAddress)

		if (receiver.properties["am"]?.startsWith("AirPort") == true && 4 in encryptionTypes.orEmpty()) {
			client.authSetup()
		}
		val streamPorts = client.announceAndSetup(
			channels = format.channelCount,
			sampleRate = format.sampleRate,
			bytesPerChannel = 2,
			controlPort = controlSocket!!.localPort,
			timingPort = timingSocket!!.localPort,
			password = password
		)
		ports = streamPorts
		onAuthenticated(client.passwordAuthenticated)

		val nowNtp = RaopProtocol.ntp(System.currentTimeMillis())
		rtpStartTimestamp = RaopProtocol.ntpTimestamp(nowNtp, format.sampleRate)
		latencyFrames = 22_050L + format.sampleRate
		controlJob = scope.launch { listenForRetransmits() }
		timingJob = scope.launch { answerTimingRequests() }
		client.setVolume(streamPorts.session, volumeToDbfs(volume))
		if (receiver.properties["md"]?.split(',')?.contains("0") == true) {
			client.setMetadata(streamPorts.session, sequence, rtpTimestamp(), title, artist, album)
		}
		if (client.startFeedback()) {
			feedbackJob = scope.launch {
				while (isActive) {
					delay(KEEP_ALIVE_INTERVAL_MS)
					runCatching { client.feedback() }.onFailure(onError)
				}
			}
		}
		syncJob = scope.launch { runStreamingTask { sendSyncPackets() } }
		client.record(streamPorts, sequence, rtpTimestamp())
		audioJob = scope.launch { runStreamingTask { sendAudio() } }
	}

	fun setVolume(volume: Double) {
		val currentRtsp = rtsp ?: return
		val currentPorts = ports ?: return
		runCatching { currentRtsp.setVolume(currentPorts.session, volumeToDbfs(volume)) }
			.onFailure(onError)
	}

	fun enqueuePcm(data: java.nio.ByteBuffer) {
		val format = audioFormat ?: return
		if (failed || !started) return
		if (pendingAudio.size < 2) return
		val source = data.duplicate()
		while (source.remaining() >= 2) {
			pendingAudio[pendingPacketPosition++] = source.get()
			pendingAudio[pendingPacketPosition++] = source.get()
			if (pendingPacketPosition == pendingAudio.size) {
				val frame = AirPlayAlac.frame(pendingAudio, 0, FRAMES_PER_PACKET)
				if (audioQueue.trySend(frame).isFailure) {
					failed = true
					onError(RaopProtocolException("RAOP audio sender fell behind"))
					return
				}
				pendingAudio = ByteArray(FRAMES_PER_PACKET * format.channelCount * 2)
				pendingPacketPosition = 0
			}
		}
	}

	private suspend fun sendAudio() {
		val format = audioFormat ?: return
		val streamPorts = ports ?: return
		val socket = audioSocket ?: return
		val destination = receiverAddress ?: return
		val packetDurationNanos = FRAMES_PER_PACKET * 1_000_000_000L / format.sampleRate
		var deadline = System.nanoTime()
		var first = true
		for (audio in audioQueue) {
			val packet = RaopProtocol.audioPacket(sequence, rtpTimestamp(), sessionId, audio, first)
			socket.send(DatagramPacket(packet, packet.size, destination, streamPorts.audioPort))
			synchronized(backlog) { backlog[sequence] = packet }
			sequence = (sequence + 1) and 0xFFFF
			sentFrames += FRAMES_PER_PACKET
			first = false
			deadline += packetDurationNanos
			val waitNanos = deadline - System.nanoTime()
			if (waitNanos > 0) delay(max(1L, waitNanos / 1_000_000L))
		}
	}

	private suspend fun sendSyncPackets() {
		val format = audioFormat ?: return
		val streamPorts = ports ?: return
		val destination = receiverAddress ?: return
		val socket = controlSocket ?: return
		var first = true
		while (scope.isActive) {
			val now = RaopProtocol.timestampNtp(rtpStartTimestamp + sentFrames, format.sampleRate)
			val sync = RaopProtocol.syncPacket(
				first = first,
				nowWithoutLatency = sentFrames,
				ntpSeconds = (now ushr 32).toInt(),
				ntpFraction = now.toInt(),
				now = rtpTimestamp()
			)
			socket.send(DatagramPacket(sync, sync.size, destination, streamPorts.controlPort))
			first = false
			delay(SYNC_INTERVAL_MS)
		}
	}

	private suspend fun listenForRetransmits() {
		val socket = controlSocket ?: return
		val packetBuffer = ByteArray(MAX_CONTROL_PACKET_BYTES)
		while (scope.isActive) {
			try {
				val datagram = DatagramPacket(packetBuffer, packetBuffer.size)
				socket.receive(datagram)
				val data = datagram.data
				if (datagram.length < 8 || (data[1].toInt() and 0x7F) != RETRANSMIT_REQUEST_TYPE) continue
				val start = ((data[4].toInt() and 0xff) shl 8) or (data[5].toInt() and 0xff)
				val count = ((data[6].toInt() and 0xff) shl 8) or (data[7].toInt() and 0xff)
				if (count > MAX_RETRANSMIT_COUNT) continue
				for (index in 0 until count) {
					val sequenceNumber = (start + index) and 0xFFFF
					val original = synchronized(backlog) { backlog[sequenceNumber] } ?: continue
					val response = byteArrayOf(
						0x80.toByte(),
						0xD6.toByte(),
						original[2],
						original[3]
					) + original
					socket.send(
						DatagramPacket(
							response,
							response.size,
							datagram.address,
							datagram.port
						)
					)
				}
			} catch (_: SocketTimeoutException) {
				continue
			} catch (error: SocketException) {
				if (scope.isActive) onError(error)
				return
			} catch (error: Exception) {
				if (scope.isActive) onError(error)
			}
		}
	}

	private suspend fun answerTimingRequests() {
		val socket = timingSocket ?: return
		val packetBuffer = ByteArray(MAX_CONTROL_PACKET_BYTES)
		while (scope.isActive) {
			try {
				val request = DatagramPacket(packetBuffer, packetBuffer.size)
				socket.receive(request)
				if (request.length < TIMING_PACKET_BYTES) continue
				val bytes =
					request.data.copyOfRange(request.offset, request.offset + request.length)
				val response = RaopProtocol.timingResponse(bytes, System.currentTimeMillis())
				socket.send(DatagramPacket(response, response.size, request.address, request.port))
			} catch (_: SocketTimeoutException) {
				continue
			} catch (error: SocketException) {
				if (scope.isActive) onError(error)
				return
			} catch (error: Exception) {
				if (scope.isActive) onError(error)
			}
		}
	}

	private suspend fun runStreamingTask(block: suspend () -> Unit) {
		try {
			block()
		} catch (error: CancellationException) {
			throw error
		} catch (error: Exception) {
			if (!failed) {
				failed = true
				onError(error)
			}
		}
	}

	private fun rtpTimestamp(): Long = latencyFrames + sentFrames

	private fun datagramSocket(address: InetAddress) = DatagramSocket(null).apply {
		bind(InetSocketAddress(address, 0))
		soTimeout = UDP_TIMEOUT_MS
	}

	override fun close() {
		scope.coroutineContext[Job]?.cancel()
		audioQueue.close()
		runCatching { ports?.let { rtsp?.teardown(it.session) } }
		runCatching { rtsp?.close() }
		audioSocket?.close()
		controlSocket?.close()
		timingSocket?.close()
		audioSocket = null
		controlSocket = null
		timingSocket = null
	}

	private fun volumeToDbfs(volume: Double): Double =
		if (volume <= 0.0) -144.0 else -30.0 + 30.0 * volume.coerceIn(0.0, 1.0)

	private companion object {
		const val FRAMES_PER_PACKET = 352
		const val AUDIO_QUEUE_PACKETS = 256
		const val BACKLOG_SIZE = 1000
		const val SYNC_INTERVAL_MS = 1000L
		const val KEEP_ALIVE_INTERVAL_MS = 25_000L
		const val UDP_TIMEOUT_MS = 1000
		const val MAX_CONTROL_PACKET_BYTES = 2048
		const val MAX_RETRANSMIT_COUNT = 100
		const val RETRANSMIT_REQUEST_TYPE = 0x55
		const val TIMING_PACKET_BYTES = 32
	}
}
