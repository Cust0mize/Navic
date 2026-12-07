/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.raop

import java.io.EOFException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.SecureRandom

internal data class RaopStreamPorts(
	val audioPort: Int,
	val controlPort: Int,
	val timingPort: Int,
	val session: String
)

internal data class RaopRtspResponse(
	val status: Int,
	val headers: Map<String, String>,
	val body: ByteArray
) {
	override fun equals(other: Any?): Boolean {
		if (this === other) return true
		if (javaClass != other?.javaClass) return false

		other as RaopRtspResponse

		if (status != other.status) return false
		if (headers != other.headers) return false
		if (!body.contentEquals(other.body)) return false

		return true
	}

	override fun hashCode(): Int {
		var result = status
		result = 31 * result + headers.hashCode()
		result = 31 * result + body.contentHashCode()
		return result
	}
}

internal class RaopRtspClient(
	private val host: String,
	private val port: Int,
	private val sessionId: Long
) : AutoCloseable {
	private var socket: Socket? = null
	private var input: InputStream? = null
	private var sequence = 0
	private var localAddress: String? = null
	private var digestCredentials: DigestCredentials? = null
	private var password: String? = null
	var passwordAuthenticated: Boolean = false
		private set

	fun open(): String {
		if (socket?.isConnected == true && socket?.isClosed == false) return localAddress!!
		val address = InetSocketAddress(InetAddress.getByName(host), port)
		val connection = Socket().apply {
			tcpNoDelay = true
			soTimeout = SOCKET_TIMEOUT_MS
			connect(address, SOCKET_TIMEOUT_MS)
		}
		socket = connection
		input = connection.getInputStream()
		return connection.localAddress.hostAddress!!.also { localAddress = it }
	}

	fun announceAndSetup(
		channels: Int,
		sampleRate: Int,
		bytesPerChannel: Int,
		controlPort: Int,
		timingPort: Int,
		password: String?
	): RaopStreamPorts {
		this.password = password
		val localIp = open()
		request("OPTIONS")
		val sdp = RaopProtocol.announceSdp(
			localAddress = localIp,
			remoteAddress = host,
			sessionId = sessionId,
			sampleRate = sampleRate,
			channels = channels,
			bytesPerChannel = bytesPerChannel
		).toByteArray(StandardCharsets.UTF_8)
		request("ANNOUNCE", mapOf("Content-Type" to "application/sdp"), sdp)
		passwordAuthenticated = digestCredentials != null

		val setup = request(
			"SETUP",
			mapOf(
				"Transport" to (
					"RTP/AVP/UDP;unicast;interleaved=0-1;mode=record;" +
						"control_port=$controlPort;timing_port=$timingPort"
					)
			)
		)
		val transport = setup.headers["transport"]
			?.let(RaopProtocol::parseTransportHeader)
			?: throw RaopProtocolException("SETUP response omitted Transport")
		val session = setup.headers["session"]
			?.substringBefore(';')
			?.takeIf { it.isNotBlank() }
			?: throw RaopProtocolException("SETUP response omitted Session")
		return RaopStreamPorts(
			audioPort = transport.requiredPort("server_port"),
			controlPort = transport.requiredPort("control_port"),
			timingPort = transport["timing_port"]?.toIntOrNull()?.coerceIn(1, 65535) ?: 0,
			session = session
		)
	}

	fun record(ports: RaopStreamPorts, sequence: Int, rtpTime: Long) {
		checkSuccess(
			request(
				"RECORD",
				mapOf(
					"Range" to "npt=0-",
					"Session" to ports.session,
					"RTP-Info" to "seq=$sequence;rtptime=$rtpTime"
				)
			)
		)
		checkSuccess(
			request(
				"FLUSH",
				mapOf(
					"Range" to "npt=0-",
					"Session" to ports.session,
					"RTP-Info" to "seq=$sequence;rtptime=$rtpTime"
				)
			)
		)
	}

	fun setVolume(session: String, dbfs: Double) {
		checkSuccess(
			request(
				"SET_PARAMETER",
				mapOf("Content-Type" to "text/parameters", "Session" to session),
				"volume: $dbfs".toByteArray(StandardCharsets.UTF_8)
			)
		)
	}

	fun setMetadata(
		session: String,
		sequence: Int,
		rtpTime: Long,
		title: String?,
		artist: String?,
		album: String?
	) {
		val tags = buildList {
			title?.takeIf { it.isNotBlank() }?.let { add(metadataTag("minm", it)) }
			album?.takeIf { it.isNotBlank() }?.let { add(metadataTag("asal", it)) }
			artist?.takeIf { it.isNotBlank() }?.let { add(metadataTag("asar", it)) }
		}.fold(byteArrayOf()) { output, tag -> output + tag }
		val body = metadataTag("mlit", tags)
		checkSuccess(
			request(
				"SET_PARAMETER",
				mapOf(
					"Content-Type" to "application/x-dmap-tagged",
					"Session" to session,
					"RTP-Info" to "seq=$sequence;rtptime=$rtpTime"
				),
				body
			)
		)
	}

	fun startFeedback(): Boolean =
		request("POST", allowError = true, target = "/feedback").status == 200

	fun feedback() {
		checkSuccess(request("POST", target = "/feedback"))
	}

	fun authSetup() {
		val key = byteArrayOf(
			0x59, 0x02, 0xED.toByte(), 0xE9.toByte(), 0x0D, 0x4E, 0xF2.toByte(), 0xBD.toByte(),
			0x4C, 0xB6.toByte(), 0x8A.toByte(), 0x63, 0x30, 0x03, 0x82.toByte(), 0x07,
			0xA9.toByte(), 0x4D, 0xBD.toByte(), 0x50, 0xD8.toByte(), 0xAA.toByte(), 0x46, 0x5B,
			0x5D, 0x8C.toByte(), 0x01, 0x2A, 0x0C, 0x7E, 0x1D, 0x4E
		)
		checkSuccess(
			request(
				"POST",
				mapOf("Content-Type" to "application/octet-stream"),
				byteArrayOf(1) + key,
				protocol = "HTTP/1.1",
				target = "/auth-setup"
			)
		)
	}

	fun teardown(session: String) {
		if (socket?.isConnected == true && socket?.isClosed == false) {
			runCatching { request("TEARDOWN", mapOf("Session" to session)) }
		}
	}

	private val requestUri: String
		get() {
			val ip = localAddress ?: open()
			val address = if (ip.contains(':')) "[$ip]" else ip
			return "rtsp://$address/$sessionId"
		}

	private fun request(
		method: String,
		extraHeaders: Map<String, String> = emptyMap(),
		body: ByteArray = byteArrayOf(),
		allowError: Boolean = false,
		protocol: String = "RTSP/1.0",
		target: String = requestUri
	): RaopRtspResponse {
		val response = send(method, extraHeaders, body, protocol, target)
		if (response.status == 401 && digestCredentials == null) {
			val secret =
				password ?: throw RaopAuthenticationException("Receiver requires a password")
			val (realm, nonce) = parseDigestChallenge(response.headers["www-authenticate"])
			digestCredentials = DigestCredentials(realm, nonce, secret)
			return send(method, extraHeaders, body, protocol, target)
				.also { if (!allowError) checkSuccess(it) }
		}
		if (!allowError) checkSuccess(response)
		return response
	}

	private fun send(
		method: String,
		extraHeaders: Map<String, String>,
		body: ByteArray,
		protocol: String,
		target: String
	): RaopRtspResponse {
		val connection = socket?.takeIf { it.isConnected && !it.isClosed }
			?: throw RaopProtocolException("RTSP connection is closed")
		val cseq = sequence++
		val headers = buildMap {
			put("CSeq", cseq.toString())
			put("DACP-ID", dacpId)
			put("Active-Remote", activeRemote.toString())
			put("Client-Instance", dacpId)
			put("User-Agent", USER_AGENT)
			putAll(extraHeaders)
			digestCredentials?.let { credentials ->
				put(
					"Authorization",
					RaopProtocol.digestAuthorization(
						method,
						target,
						credentials.realm,
						credentials.nonce,
						credentials.password
					)
				)
			}
			put("Content-Length", body.size.toString())
		}
		val headerBytes = buildString {
			append(method).append(' ').append(target).append(' ').append(protocol).append("\r\n")
			headers.forEach { (name, value) ->
				require(!name.contains('\r') && !name.contains('\n'))
				require(!value.contains('\r') && !value.contains('\n'))
				append(name).append(": ").append(value).append("\r\n")
			}
			append("\r\n")
		}.toByteArray(StandardCharsets.US_ASCII)
		connection.getOutputStream().apply {
			write(headerBytes)
			write(body)
			flush()
		}
		val response = readResponse(input ?: throw RaopProtocolException("RTSP input is closed"))
		response.headers["cseq"]?.let { responseSequence ->
			if (responseSequence.toIntOrNull() != cseq) {
				throw RaopProtocolException("RTSP response CSeq did not match request")
			}
		}
		return response
	}

	private fun metadataTag(tag: String, value: String): ByteArray =
		metadataTag(tag, value.toByteArray(StandardCharsets.UTF_8))

	private fun metadataTag(tag: String, value: ByteArray): ByteArray {
		require(tag.length == 4 && tag.all { it.code in 0x20..0x7E })
		return java.nio.ByteBuffer.allocate(8 + value.size)
			.put(tag.toByteArray(StandardCharsets.US_ASCII))
			.putInt(value.size)
			.put(value)
			.array()
	}

	private fun readResponse(input: InputStream): RaopRtspResponse {
		val headerBytes = readHeader(input)
		val headerText = String(headerBytes, StandardCharsets.ISO_8859_1)
		val lines = headerText.split("\r\n")
		val status = lines.firstOrNull()
			?.trim()
			?.split(Regex("\\s+"))
			?.getOrNull(1)
			?.toIntOrNull()
			?: throw RaopProtocolException("Malformed RTSP status line")
		val headers = lines.drop(1)
			.filter { it.isNotBlank() && it.contains(':') }
			.associate {
				it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim()
			}
		val bodyLength = if ("content-length" in headers) {
			headers["content-length"]?.toIntOrNull()
				?: throw RaopProtocolException("Invalid RTSP body length")
		} else {
			0
		}
		if (bodyLength !in 0..MAX_BODY_BYTES) throw RaopProtocolException("Invalid RTSP body length")
		val body = ByteArray(bodyLength)
		var offset = 0
		while (offset < bodyLength) {
			val count = input.read(body, offset, bodyLength - offset)
			if (count < 0) throw EOFException("RTSP response body ended early")
			offset += count
		}
		return RaopRtspResponse(status, headers, body)
	}

	private fun readHeader(input: InputStream): ByteArray {
		val bytes = ArrayList<Byte>()
		var matched = 0
		while (bytes.size < MAX_HEADER_BYTES) {
			val next = input.read()
			if (next < 0) throw EOFException("RTSP response ended before headers")
			bytes.add(next.toByte())
			matched = when (next) {
				HEADER_END[matched].toInt() -> matched + 1
				HEADER_END[0].toInt() -> 1
				else -> 0
			}
			if (matched == HEADER_END.size) {
				return bytes.dropLast(HEADER_END.size).toByteArray()
			}
		}
		throw RaopProtocolException("RTSP response headers exceed limit")
	}

	private data class DigestCredentials(val realm: String, val nonce: String, val password: String)

	private fun parseDigestChallenge(value: String?): Pair<String, String> {
		val challenge = value?.takeIf { it.startsWith("Digest ", ignoreCase = true) }
			?.substringAfter(' ')
			?: throw RaopAuthenticationException("Receiver returned an unsupported password challenge")

		fun field(name: String): String =
			Regex("(?:^|,)\\s*$name=\"([^\"]*)\"", RegexOption.IGNORE_CASE)
				.find(challenge)?.groupValues?.get(1)
				?: throw RaopAuthenticationException("Receiver returned an invalid password challenge")
		return field("realm") to field("nonce")
	}

	private fun checkSuccess(response: RaopRtspResponse) {
		if (response.status !in 200..299) {
			if (response.status == 401) throw RaopAuthenticationException("Receiver rejected the password")
			if (response.status == 403) {
				throw RaopProtocolException(
					"The receiver refused the AirPlay 1 connection (403). " +
						"Use its AirPlay 2 entry instead, or allow other devices on the receiver."
				)
			}
			throw RaopProtocolException("RTSP request failed with status ${response.status}")
		}
	}

	private fun Map<String, String>.requiredPort(name: String): Int = this[name]
		?.toIntOrNull()
		?.takeIf { it in 1..65535 }
		?: throw RaopProtocolException("SETUP response omitted valid $name")

	override fun close() {
		runCatching { socket?.close() }
		socket = null
		input = null
	}

	private companion object {
		const val USER_AGENT = "AirPlay/550.10"
		const val SOCKET_TIMEOUT_MS = 5_000
		const val MAX_HEADER_BYTES = 32 * 1024
		const val MAX_BODY_BYTES = 1 * 1024 * 1024
		val HEADER_END = byteArrayOf(
			'\r'.code.toByte(),
			'\n'.code.toByte(),
			'\r'.code.toByte(),
			'\n'.code.toByte()
		)
		val dacpId = SecureRandom().nextLong().toULong().toString(16).uppercase()
		val activeRemote = SecureRandom().nextInt().toUInt()
	}
}

internal open class RaopProtocolException(message: String) : Exception(message)
internal class RaopAuthenticationException(message: String) : RaopProtocolException(message)
