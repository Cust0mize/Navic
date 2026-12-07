/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.airplay

import android.util.Log
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.nio.charset.StandardCharsets

internal enum class AirPlayRemoteCommand { Play, Pause, PlayPause, Next, Previous, Stop }

internal class AirPlayEventChannel(
	private val socket: Socket,
	sessionKey: ByteArray,
	private val onCommand: (AirPlayRemoteCommand) -> Unit,
	private val onVolume: (Double) -> Unit,
	private val onClosed: (Throwable?) -> Unit
) : AutoCloseable {
	private val session = AirPlayHapSession(
		outputKey = AirPlayCrypto.hkdfSha512(
			sessionKey,
			"Events-Salt".toByteArray(),
			"Events-Write-Encryption-Key".toByteArray(),
			32
		),
		inputKey = AirPlayCrypto.hkdfSha512(
			sessionKey,
			"Events-Salt".toByteArray(),
			"Events-Read-Encryption-Key".toByteArray(),
			32
		)
	)

	@Volatile
	private var closing = false

	private val input: InputStream = socket.getInputStream()
	private val output: OutputStream = socket.getOutputStream()
	private val reader = Thread(::readLoop, "airplay-events").apply { isDaemon = true }

	fun start() {
		reader.start()
	}

	private fun readLoop() {
		var failure: Throwable? = null
		try {
			val plain = DecryptingStream(input, session)
			while (!closing) {
				val request = AirPlayHttp.readRequest(plain) ?: break
				reply(request["cseq"])
				AirPlayPlistReader.read(request.body)?.let(::handle)
			}
		} catch (error: Exception) {
			if (!closing) Log.d(TAG, "event channel ended: ${error.message}")
			failure = error
		}
		if (!closing) onClosed(failure)
	}

	private fun reply(cseq: String?) {
		val head = buildString {
			append("HTTP/1.1 200 OK\r\n")
			if (cseq != null) append("CSeq: ").append(cseq).append("\r\n")
			append("Audio-Latency: 0\r\n")
			append("Content-Length: 0\r\n\r\n")
		}
		runCatching {
			output.write(session.encrypt(head.toByteArray(StandardCharsets.US_ASCII)))
			output.flush()
		}
	}

	private fun handle(body: Any?) {
		val outer = body as? Map<*, *> ?: return
		val wrapped = (outer["params"] as? Map<*, *>)?.get("data")
		val message =
			if (wrapped is ByteArray) AirPlayPlistReader.read(wrapped) as? Map<*, *> else outer
		if (message == null) return

		val type = message["type"] as? String
		val value = message["value"] as? String

		val volume = (message["volume"] as? Number)?.toDouble()
		if (volume != null && (value == "dvlc" || type == "volumeChanged")) {
			onVolume(
				if (volume < 0.0) AirPlayVolume.fromDecibels(volume) else volume.coerceIn(
					0.0,
					1.0
				)
			)
			return
		}

		val command = when {
			type == "sendMediaRemoteCommand" -> value.toRemoteCommand()
			else -> null
		}
		if (command != null) {
			onCommand(command)
		} else {
			Log.i(TAG, "event: type=$type value=$value")
		}
	}

	private fun String?.toRemoteCommand(): AirPlayRemoteCommand? = when (this) {
		"play" -> AirPlayRemoteCommand.Play
		"pause" -> AirPlayRemoteCommand.Pause
		"playPause", "togglePlayPause" -> AirPlayRemoteCommand.PlayPause
		"nextTrack", "next" -> AirPlayRemoteCommand.Next
		"previousTrack", "previous" -> AirPlayRemoteCommand.Previous
		"stop" -> AirPlayRemoteCommand.Stop
		else -> null
	}

	override fun close() {
		closing = true
		runCatching { socket.close() }
	}

	private companion object {
		const val TAG = "AirPlayEvents"
	}
}
