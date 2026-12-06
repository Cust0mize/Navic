/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.airplay

import java.io.InputStream
import java.nio.charset.StandardCharsets

internal object AirPlayPlistReader {
	private const val HEADER = "bplist00"

	fun read(bytes: ByteArray): Any? {
		if (bytes.size < 8 + 32) return null
		if (String(bytes, 0, 8, StandardCharsets.US_ASCII) != HEADER) return null
		val trailer = bytes.size - 32
		val offsetSize = bytes[trailer + 6].toInt() and 0xff
		val refSize = bytes[trailer + 7].toInt() and 0xff
		val objectCount = readLong(bytes, trailer + 8)
		val topObject = readLong(bytes, trailer + 16)
		val offsetTable = readLong(bytes, trailer + 24)
		if (offsetSize !in 1..8 || refSize !in 1..8) return null
		if (objectCount <= 0 || objectCount > MAX_OBJECTS) return null
		if (offsetTable < 8 || offsetTable >= trailer) return null

		val offsets = LongArray(objectCount.toInt()) { index ->
			readSized(bytes, (offsetTable + index * offsetSize).toInt(), offsetSize)
		}
		if (topObject !in offsets.indices) return null

		var depth = 0
		fun parse(index: Int): Any? {
			if (depth++ > MAX_DEPTH) return null
			val at = offsets.getOrNull(index)?.toInt() ?: return null
			if (at !in 0 until trailer) return null
			val marker = bytes[at].toInt() and 0xff
			val type = marker and 0xf0
			val info = marker and 0x0f
			var cursor = at + 1
			fun length(): Int {
				if (info != 0x0f) return info
				val intMarker = bytes[cursor].toInt() and 0xff
				val width = 1 shl (intMarker and 0x0f)
				val value = readSized(bytes, cursor + 1, width)
				cursor += 1 + width
				return value.toInt()
			}
			return when (type) {
				0x00 -> when (marker) {
					0x08 -> false
					0x09 -> true
					else -> null
				}

				0x10 -> readSized(bytes, cursor, 1 shl info).let { value ->
					value
				}

				0x20 -> when (1 shl info) {
					4 -> Float.fromBits(readSized(bytes, cursor, 4).toInt()).toDouble()
					8 -> Double.fromBits(readSized(bytes, cursor, 8))
					else -> null
				}

				0x40 -> {
					val size = length()
					bytes.copyOfRange(cursor, minOf(cursor + size, bytes.size))
				}

				0x50 -> {
					val size = length()
					String(
						bytes,
						cursor,
						minOf(size, bytes.size - cursor),
						StandardCharsets.US_ASCII
					)
				}

				0x60 -> {
					val size = length()
					String(
						bytes,
						cursor,
						minOf(size * 2, bytes.size - cursor),
						StandardCharsets.UTF_16BE
					)
				}

				0xa0 -> {
					val count = length()
					(0 until count).map {
						parse(
							readSized(
								bytes,
								cursor + it * refSize,
								refSize
							).toInt()
						)
					}
				}

				0xd0 -> {
					val count = length()
					val map = LinkedHashMap<Any?, Any?>()
					repeat(count) { index ->
						val key = parse(readSized(bytes, cursor + index * refSize, refSize).toInt())
						val value = parse(
							readSized(
								bytes,
								cursor + (count + index) * refSize,
								refSize
							).toInt()
						)
						map[key] = value
					}
					map
				}

				else -> null
			}.also { depth-- }
		}
		return parse(topObject.toInt())
	}

	private fun readLong(bytes: ByteArray, offset: Int): Long = readSized(bytes, offset, 8)

	private fun readSized(bytes: ByteArray, offset: Int, size: Int): Long {
		var value = 0L
		for (index in 0 until size) {
			val at = offset + index
			if (at !in bytes.indices) break
			value = (value shl 8) or (bytes[at].toLong() and 0xff)
		}
		return value
	}

	private const val MAX_OBJECTS = 1 shl 16
	private const val MAX_DEPTH = 32
}

internal class AirPlaySecureChannel(
	private val socket: AirPlaySocketChannel,
	private val session: AirPlayHapSession
) : AirPlayChannel {
	override fun exchange(request: ByteArray): AirPlayHttpResponse {
		socket.write(session.encrypt(request))
		return AirPlayHttp.readResponse(DecryptingStream(socket.input(), session))
	}

	override fun close() = socket.close()
}

internal class DecryptingStream(
	private val source: InputStream,
	private val session: AirPlayHapSession
) : InputStream() {
	private var plain = ByteArray(0)
	private var position = 0

	override fun read(): Int {
		while (position >= plain.size) {
			if (!fill()) return -1
		}
		return plain[position++].toInt() and 0xff
	}

	override fun read(target: ByteArray, offset: Int, length: Int): Int {
		if (length == 0) return 0
		while (position >= plain.size) {
			if (!fill()) return -1
		}
		val count = minOf(length, plain.size - position)
		plain.copyInto(target, offset, position, position + count)
		position += count
		return count
	}

	private fun fill(): Boolean {
		val buffer = ByteArray(BUFFER_BYTES)
		val read = source.read(buffer)
		if (read < 0) return false
		plain = runCatching { session.decrypt(buffer.copyOf(read)) }.getOrElse {
			throw AirPlayProtocolFailure("the receiver's answer did not open: ${it.message}")
		}
		position = 0
		return plain.isNotEmpty() || fill()
	}

	private companion object {
		const val BUFFER_BYTES = 16 * 1024
	}
}
