/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.airplay

internal object AirPlayProtocol {
	private const val AUDIO = 9
	private const val SYSTEM_PAIRING = 43
	private const val CORE_UTILS_PAIRING = 48

	private const val PIN_REQUIRED = 0x8L
	private const val PASSWORD_REQUIRED = 0x80L

	private const val ACCESS_CURRENT_USER = "2"

	fun parseReceiver(
		serviceName: String,
		host: String?,
		port: Int,
		properties: Map<String, String>
	): AirPlayReceiver? {
		val address = host?.takeIf { it.isNotBlank() } ?: return null
		if (serviceName.isBlank() || port !in 1..65535) return null
		val normalized = properties.entries.associate { (key, value) -> key.lowercase() to value }
		val features = parseFeatures(normalized["features"] ?: normalized["ft"])
		val flags = parseHex(normalized["flags"] ?: normalized["sf"])
		val deviceId = normalized["deviceid"]?.takeIf { it.isNotBlank() }
		return AirPlayReceiver(
			id = "airplay:${deviceId ?: "$address:$port"}",
			name = serviceName,
			host = address,
			port = port,
			properties = normalized,
			features = features,
			statusFlags = flags,
			audioSupport = audioSupport(normalized, features, flags)
		)
	}

	fun audioSupport(
		properties: Map<String, String>,
		features: Long,
		flags: Long
	): AirPlayAudioSupport = when {
		properties.isEmpty() -> AirPlayAudioSupport.Unknown
		features and (1L shl AUDIO) == 0L -> AirPlayAudioSupport.NoAudio
		properties["act"] == ACCESS_CURRENT_USER -> AirPlayAudioSupport.AccessRestricted
		properties["pw"]?.equals("true", ignoreCase = true) == true ||
			flags and PASSWORD_REQUIRED != 0L -> AirPlayAudioSupport.NeedsPassword

		flags and PIN_REQUIRED != 0L -> AirPlayAudioSupport.NeedsPin
		!has(features, SYSTEM_PAIRING) && !has(features, CORE_UTILS_PAIRING) ->
			AirPlayAudioSupport.NoTransientPairing

		else -> AirPlayAudioSupport.Supported
	}

	fun parseFeatures(value: String?): Long {
		val text = value?.takeIf { it.isNotBlank() } ?: return 0L
		val parts = text.split(',')
		val low = parseHex(parts[0])
		val high = parts.getOrNull(1)?.let(::parseHex) ?: 0L
		return (high shl 32) or (low and 0xFFFF_FFFFL)
	}

	fun parseHex(value: String?): Long = value
		?.trim()
		?.removePrefix("0x")
		?.removePrefix("0X")
		?.toLongOrNull(16)
		?: 0L

	private fun has(features: Long, bit: Int) = features and (1L shl bit) != 0L
}

internal data class AirPlayReceiver(
	val id: String,
	val name: String,
	val host: String,
	val port: Int,
	val properties: Map<String, String>,
	val features: Long,
	val statusFlags: Long,
	val audioSupport: AirPlayAudioSupport
) {
	val model: String? get() = properties["model"]
	val sourceVersion: String? get() = properties["srcvers"]
}

internal enum class AirPlayAudioSupport {
	Supported,

	NeedsPin,

	NeedsPassword,

	AccessRestricted,

	NoTransientPairing,

	NoAudio,

	Unknown
}
