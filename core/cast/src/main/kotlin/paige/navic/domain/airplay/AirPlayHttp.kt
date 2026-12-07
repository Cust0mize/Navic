/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.airplay

import java.io.EOFException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets

internal data class AirPlayHttpResponse(
	val status: Int,
	val headers: Map<String, String>,
	val body: ByteArray
) {
	override fun equals(other: Any?): Boolean {
		if (this === other) return true
		if (javaClass != other?.javaClass) return false

		other as AirPlayHttpResponse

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

internal data class AirPlayRequest(
	val headers: Map<String, String>,
	val body: ByteArray
) {
	operator fun get(name: String): String? = headers[name]
	override fun equals(other: Any?): Boolean {
		if (this === other) return true
		if (javaClass != other?.javaClass) return false

		other as AirPlayRequest

		if (headers != other.headers) return false
		if (!body.contentEquals(other.body)) return false

		return true
	}

	override fun hashCode(): Int {
		var result = headers.hashCode()
		result = 31 * result + body.contentHashCode()
		return result
	}
}

internal interface AirPlayChannel : AutoCloseable {
	fun exchange(request: ByteArray): AirPlayHttpResponse
}

internal object AirPlayHttp {
	private const val USER_AGENT = "AirPlay/320.20"
	private const val MAX_HEADER_BYTES = 32 * 1024
	private const val MAX_BODY_BYTES = 1 * 1024 * 1024

	internal const val DEFAULT_CLIENT_NAME = "Navic"

	fun serialize(
		method: String,
		path: String,
		body: ByteArray = byteArrayOf(),
		contentType: String? = null,
		protocol: String = "HTTP/1.1",
		extraHeaders: Map<String, String> = emptyMap(),
		clientName: String = DEFAULT_CLIENT_NAME,
		includeHapHeaders: Boolean = true
	): ByteArray {
		require(!method.contains('\r') && !method.contains('\n'))
		require(!path.contains('\r') && !path.contains('\n'))
		val headers = buildMap {
			put("User-Agent", USER_AGENT)
			put("Connection", "keep-alive")
			if (includeHapHeaders) {
				// macOS receivers reject the old "4" value with 470, and hide
				// the pairing prompt unless the request names the sender.
				put("X-Apple-HKP", HAP_PAIRING)
			}
			put("X-Apple-Client-Name", clientName)
			contentType?.let { put("Content-Type", it) }
			putAll(extraHeaders)
			put("Content-Length", body.size.toString())
		}
		val head = buildString {
			append(method).append(' ').append(path).append(' ').append(protocol).append("\r\n")
			headers.forEach { (name, value) ->
				require(name.none { it == '\r' || it == '\n' })
				require(value.none { it == '\r' || it == '\n' })
				append(name).append(": ").append(value).append("\r\n")
			}
			append("\r\n")
		}
		return head.toByteArray(StandardCharsets.US_ASCII) + body
	}

	fun readResponse(input: InputStream): AirPlayHttpResponse {
		val head = readHead(input)
		val lines = String(head, StandardCharsets.ISO_8859_1).split("\r\n")
		val status = lines.firstOrNull()
			?.trim()
			?.split(Regex("\\s+"))
			?.getOrNull(1)
			?.toIntOrNull()
			?: throw AirPlayProtocolFailure("the receiver sent a malformed status line")
		val headers = lines.drop(1)
			.filter { it.isNotBlank() && it.contains(':') }
			.associate {
				it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim()
			}
		val length = headers["content-length"]?.let { value ->
			value.toIntOrNull()
				?: throw AirPlayProtocolFailure("the receiver sent an invalid body length")
		}
		val body = when {
			length == null -> byteArrayOf()
			length !in 0..MAX_BODY_BYTES -> throw AirPlayProtocolFailure("the receiver sent an oversized body")
			else -> {
				val buffer = ByteArray(length)
				var offset = 0
				while (offset < length) {
					val read = input.read(buffer, offset, length - offset)
					if (read < 0) throw EOFException("the receiver closed before its body ended")
					offset += read
				}
				buffer
			}
		}
		return AirPlayHttpResponse(status, headers, body)
	}

	fun readRequest(input: InputStream): AirPlayRequest? {
		val head = runCatching { readHead(input) }.getOrNull() ?: return null
		val lines = String(head, StandardCharsets.ISO_8859_1).split("\r\n")
		val requestLine = lines.firstOrNull()?.trim() ?: return null
		if (!requestLine.contains(' ')) return null
		val headers = lines.drop(1)
			.filter { it.isNotBlank() && it.contains(':') }
			.associate {
				it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim()
			}
		val length = headers["content-length"]?.toIntOrNull() ?: 0
		if (length !in 0..MAX_BODY_BYTES) return null
		val body = ByteArray(length)
		var offset = 0
		while (offset < length) {
			val read = input.read(body, offset, length - offset)
			if (read < 0) return null
			offset += read
		}
		return AirPlayRequest(headers, body)
	}

	private fun readHead(input: InputStream): ByteArray {
		val bytes = ArrayList<Byte>()
		var matched = 0
		while (bytes.size < MAX_HEADER_BYTES) {
			val next = input.read()
			if (next < 0) throw EOFException("the receiver closed before its headers ended")
			bytes.add(next.toByte())
			matched = when (next) {
				HEADER_END[matched].toInt() -> matched + 1
				HEADER_END[0].toInt() -> 1
				else -> 0
			}
			if (matched == HEADER_END.size) return bytes.dropLast(HEADER_END.size).toByteArray()
		}
		throw AirPlayProtocolFailure("the receiver sent oversized headers")
	}

	private val HEADER_END = byteArrayOf(13, 10, 13, 10)
	private const val HAP_PAIRING = "3"
}

internal class AirPlaySocketChannel(
	private val host: String,
	private val port: Int,
	private val timeoutMillis: Int = 5_000
) : AirPlayChannel {
	private var socket: Socket? = null
	private var input: InputStream? = null

	fun connect() {
		if (socket?.isConnected == true && socket?.isClosed == false) return
		val address = InetSocketAddress(host, port)
		val connection = Socket().apply {
			tcpNoDelay = true
			soTimeout = timeoutMillis
			connect(address, timeoutMillis)
		}
		socket = connection
		input = connection.getInputStream()
	}

	fun localAddress(): InetAddress =
		socket?.localAddress ?: throw AirPlayProtocolFailure("the channel is not connected")

	fun write(bytes: ByteArray) {
		connect()
		(socket ?: throw AirPlayProtocolFailure("the channel is closed")).getOutputStream().apply {
			write(bytes)
			flush()
		}
	}

	fun input(): InputStream = input ?: throw AirPlayProtocolFailure("the channel is closed")

	override fun exchange(request: ByteArray): AirPlayHttpResponse {
		write(request)
		return AirPlayHttp.readResponse(input())
	}

	override fun close() {
		runCatching { socket?.close() }
		socket = null
		input = null
	}
}

internal open class AirPlayProtocolFailure(message: String) : Exception(message)
internal class AirPlayPairingFailure(
	message: String,
	val requiresPairingCode: Boolean = false
) : AirPlayProtocolFailure(message)
