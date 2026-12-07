/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.airplay

import paige.navic.domain.raop.RaopProtocol
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal object AirPlayVolume {
	private const val MIN_DB = -30.0
	private const val MUTED_DB = -144.0

	fun toDecibels(fraction: Double): Double =
		if (fraction <= 0.0) MUTED_DB else MIN_DB + (-MIN_DB) * fraction.coerceAtMost(1.0)

	fun fromDecibels(decibels: Double): Double =
		if (decibels <= MIN_DB) 0.0 else ((decibels - MIN_DB) / (-MIN_DB)).coerceIn(0.0, 1.0)
}

internal object AirPlayAlac {
	private const val CHANNEL_PAIR = 1
	private const val END = 7
	private const val HEADER_BITS = 23
	private const val END_BITS = 3

	fun size(frames: Int): Int = (HEADER_BITS + frames * 32 + END_BITS + 7) / 8

	fun frame(pcm: ByteArray, offset: Int, frames: Int): ByteArray {
		val out = BitWriter(size(frames))
		out.write(CHANNEL_PAIR, 3)
		out.write(0, 4)
		out.write(0, 12)
		out.write(0, 1)
		out.write(0, 2)
		out.write(1, 1)
		for (index in 0 until frames * 2) {
			val at = offset + index * 2
			out.write(((pcm[at + 1].toInt() and 0xff) shl 8) or (pcm[at].toInt() and 0xff), 16)
		}
		out.write(END, 3)
		return out.finish()
	}

	private class BitWriter(size: Int) {
		private val bytes = ByteArray(size)
		private var index = 0
		private var pending = 0L
		private var pendingBits = 0

		fun write(value: Int, bits: Int) {
			pending = (pending shl bits) or (value.toLong() and ((1L shl bits) - 1))
			pendingBits += bits
			while (pendingBits >= 8) {
				pendingBits -= 8
				bytes[index++] = (pending ushr pendingBits).toByte()
			}
		}

		fun finish(): ByteArray {
			if (pendingBits > 0) bytes[index] = (pending shl (8 - pendingBits)).toByte()
			return bytes
		}
	}
}

internal object AirPlayDmap {
	fun track(title: String?, artist: String?, album: String?): ByteArray {
		val body = ArrayList<Byte>()
		title?.takeIf { it.isNotBlank() }?.let { body.addAll(tag("minm", it).toList()) }
		artist?.takeIf { it.isNotBlank() }?.let { body.addAll(tag("asar", it).toList()) }
		album?.takeIf { it.isNotBlank() }?.let { body.addAll(tag("asal", it).toList()) }
		return tag("mlit", body.toByteArray())
	}

	private fun tag(name: String, value: String): ByteArray =
		tag(name, value.toByteArray(Charsets.UTF_8))

	private fun tag(name: String, value: ByteArray): ByteArray {
		require(name.length == 4) { "dmap tags are four bytes" }
		return ByteBuffer.allocate(8 + value.size)
			.order(ByteOrder.BIG_ENDIAN)
			.put(name.toByteArray(Charsets.US_ASCII))
			.putInt(value.size)
			.put(value)
			.array()
	}
}

internal object AirPlayRtp {
	private const val VERSION = 0x80
	private const val MARKER = 0x80
	private const val AUDIO = 0x60
	private const val SYNC = 0xD4
	private const val RETRANSMIT_REQUEST_TYPE = 0xD5
	private const val EXTENSION = 0x10
	private const val HEADER_BYTES = 12

	fun audio(
		sequence: Int,
		rtpTime: Long,
		ssrc: Int,
		first: Boolean,
		payload: ByteArray,
		key: ByteArray
	): ByteArray {
		val header = ByteBuffer.allocate(HEADER_BYTES)
			.order(ByteOrder.BIG_ENDIAN)
			.put(VERSION.toByte())
			.put((AUDIO or if (first) MARKER else 0).toByte())
			.putShort(sequence.toShort())
			.putInt(rtpTime.toInt())
			.putInt(ssrc)
			.array()
		val nonce = ByteArray(12)
		ByteBuffer.wrap(nonce, 4, 8).order(ByteOrder.LITTLE_ENDIAN)
			.putLong((sequence and 0xffff).toLong())
		val sealed = AirPlayCrypto.seal(key, nonce, header.copyOfRange(4, HEADER_BYTES), payload)
		return header + sealed + nonce.copyOfRange(4, 12)
	}

	fun sync(first: Boolean, playing: Long, ntpTime: Long, next: Long): ByteArray =
		ByteBuffer.allocate(20)
			.order(ByteOrder.BIG_ENDIAN)
			.put((VERSION or if (first) EXTENSION else 0).toByte())
			.put(SYNC.toByte())
			.putShort(7)
			.putInt(playing.toInt())
			.putLong(ntpTime)
			.putInt(next.toInt())
			.array()

	fun retransmitRequest(packet: ByteArray, length: Int): Pair<Int, Int>? {
		if (length < 8) return null
		if (packet[1].toInt() and 0xff != RETRANSMIT_REQUEST_TYPE) return null
		val buffer = ByteBuffer.wrap(packet, 4, 4).order(ByteOrder.BIG_ENDIAN)
		return (buffer.short.toInt() and 0xffff) to (buffer.short.toInt() and 0xffff)
	}

	fun ntp(nowMillis: Long): Long = RaopProtocol.ntp(nowMillis)

	fun timingReply(request: ByteArray, nowMillis: Long): ByteArray? =
		if (request.size < 32) null else RaopProtocol.timingResponse(request, nowMillis)
}
