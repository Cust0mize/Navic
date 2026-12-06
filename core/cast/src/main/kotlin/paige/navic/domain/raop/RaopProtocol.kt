/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.raop

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Locale

internal data class RaopReceiver(
	val id: String,
	val name: String,
	val host: String,
	val port: Int,
	val requiresPassword: Boolean,
	val properties: Map<String, String>
)

internal object RaopProtocol {
	fun parseReceiver(
		serviceName: String,
		host: String?,
		port: Int,
		properties: Map<String, String>
	): RaopReceiver? {
		val address = host?.takeIf { it.isNotBlank() } ?: return null
		if (serviceName.isBlank() || port !in 1..65535) return null

		val name = serviceName.substringAfter('@', serviceName).ifBlank { serviceName }
		return RaopReceiver(
			id = "raop:$serviceName",
			name = name,
			host = address,
			port = port,
			requiresPassword = requiresPassword(properties),
			properties = properties
		)
	}

	fun requiresPassword(properties: Map<String, String>): Boolean {
		val normalized = properties.entries.associate { (key, value) -> key.lowercase() to value }
		if (normalized["pw"]?.equals("true", ignoreCase = true) == true) return true

		val flags = normalized["sf"]?.takeIf { it.isNotBlank() }
			?: normalized["flags"]?.takeIf { it.isNotBlank() }
			?: return false
		val hex = flags.removePrefix("0x").removePrefix("0X")
		return hex.toLongOrNull(16)?.and(PASSWORD_REQUIRED_FLAG) == PASSWORD_REQUIRED_FLAG
	}

	fun announceSdp(
		localAddress: String,
		remoteAddress: String,
		sessionId: Long,
		sampleRate: Int,
		channels: Int,
		bytesPerChannel: Int
	): String {
		require(sampleRate in 8_000..192_000)
		require(channels in 1..8)
		require(bytesPerChannel in 1..4)
		require(localAddress.isSafeSdpAddress() && remoteAddress.isSafeSdpAddress())
		val localIp = localAddress.substringBefore('%')
		val remoteIp = remoteAddress.substringBefore('%')
		val addressType = if (localIp.contains(':')) "IP6" else "IP4"
		val remoteType = if (remoteIp.contains(':')) "IP6" else "IP4"
		return """
			|v=0
			|o=iTunes $sessionId 0 IN $addressType $localIp
			|s=iTunes
			|c=IN $remoteType $remoteIp
			|t=0 0
			|m=audio 0 RTP/AVP 96
			|a=rtpmap:96 L16/$sampleRate/$channels
			|a=fmtp:96 $FRAMES_PER_PACKET 0 ${bytesPerChannel * 8} 40 10 14 $channels 255 0 0 $sampleRate
			|
		""".trimMargin().replace("\n", "\r\n")
	}

	fun parseTransportHeader(value: String): Map<String, String> = value
		.split(';')
		.mapNotNull { item ->
			val separator = item.indexOf('=')
			if (separator <= 0) null else {
				item.substring(0, separator).trim().lowercase() to
					item.substring(separator + 1).trim()
			}
		}.toMap()

	fun digestAuthorization(
		method: String,
		uri: String,
		realm: String,
		nonce: String,
		password: String
	): String {
		require(listOf(method, uri, realm, nonce, password).none {
			it.contains('\r') || it.contains(
				'\n'
			)
		})
		val ha1 = md5("pyatv:$realm:$password")
		val ha2 = md5("$method:$uri")
		val response = md5("$ha1:$nonce:$ha2")
		fun quoted(value: String) = value.replace("\\", "\\\\").replace("\"", "\\\"")
		return "Digest username=\"pyatv\", realm=\"${quoted(realm)}\", nonce=\"${quoted(nonce)}\", " +
			"uri=\"${quoted(uri)}\", response=\"$response\""
	}

	fun audioPacket(
		sequence: Int,
		timestamp: Long,
		sessionId: Long,
		audio: ByteArray,
		first: Boolean
	): ByteArray =
		ByteBuffer.allocate(RTP_HEADER_BYTES + audio.size)
			.order(ByteOrder.BIG_ENDIAN)
			.put(0x80.toByte())
			.put((if (first) 0xE0 else 0x60).toByte())
			.putShort(sequence.toShort())
			.putInt(timestamp.toInt())
			.putInt(sessionId.toInt())
			.put(audio)
			.array()

	fun timingResponse(request: ByteArray, nowMillis: Long): ByteArray {
		require(request.size >= TIMING_PACKET_BYTES)
		val now = ntp(nowMillis)
		return ByteBuffer.allocate(TIMING_PACKET_BYTES)
			.order(ByteOrder.BIG_ENDIAN)
			.put(request[0])
			.put(0xD3.toByte())
			.putShort(7)
			.putInt(0)
			.put(request, 24, 8)
			.putInt((now ushr 32).toInt())
			.putInt(now.toInt())
			.putInt((now ushr 32).toInt())
			.putInt(now.toInt())
			.array()
	}

	fun syncPacket(
		first: Boolean,
		nowWithoutLatency: Long,
		ntpSeconds: Int,
		ntpFraction: Int,
		now: Long
	): ByteArray = ByteBuffer.allocate(SYNC_PACKET_BYTES)
		.order(ByteOrder.BIG_ENDIAN)
		.put((if (first) 0x90 else 0x80).toByte())
		.put(0xD4.toByte())
		.putShort(7)
		.putInt(nowWithoutLatency.toInt())
		.putInt(ntpSeconds)
		.putInt(ntpFraction)
		.putInt(now.toInt())
		.array()

	fun ntp(nowMillis: Long): Long {
		val seconds = nowMillis / 1000 + NTP_EPOCH_OFFSET_SECONDS
		val fraction = ((nowMillis % 1000) shl 32) / 1000
		return (seconds shl 32) or fraction
	}

	fun ntpTimestamp(ntp: Long, sampleRate: Int): Long =
		(ntp ushr 32) * sampleRate + ((ntp and 0xFFFFFFFFL) * sampleRate ushr 32)

	fun timestampNtp(timestamp: Long, sampleRate: Int): Long {
		val seconds = timestamp / sampleRate
		val fraction = (timestamp % sampleRate) * 0x1_0000_0000L / sampleRate
		return (seconds shl 32) or fraction
	}

	private fun md5(value: String): String = MessageDigest.getInstance("MD5")
		.digest(value.toByteArray(Charsets.UTF_8))
		.joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 0xff) }

	private fun String.isSafeSdpAddress(): Boolean =
		matches(Regex("[0-9A-Fa-f:.]+(%[A-Za-z0-9_.-]+)?"))

	private const val PASSWORD_REQUIRED_FLAG = 0x80L
	private const val FRAMES_PER_PACKET = 352
	private const val RTP_HEADER_BYTES = 12
	private const val TIMING_PACKET_BYTES = 32
	private const val SYNC_PACKET_BYTES = 20
	private const val NTP_EPOCH_OFFSET_SECONDS = 2_208_988_800L
}
