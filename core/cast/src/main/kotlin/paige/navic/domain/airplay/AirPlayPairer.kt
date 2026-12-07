/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.airplay

internal data class AirPlayPairingKeys(
	val controlWriteKey: ByteArray,
	val controlReadKey: ByteArray,
	val sessionKey: ByteArray
) {
	override fun equals(other: Any?): Boolean {
		if (this === other) return true
		if (javaClass != other?.javaClass) return false

		other as AirPlayPairingKeys

		if (!controlWriteKey.contentEquals(other.controlWriteKey)) return false
		if (!controlReadKey.contentEquals(other.controlReadKey)) return false
		if (!sessionKey.contentEquals(other.sessionKey)) return false

		return true
	}

	override fun hashCode(): Int {
		var result = controlWriteKey.contentHashCode()
		result = 31 * result + controlReadKey.contentHashCode()
		result = 31 * result + sessionKey.contentHashCode()
		return result
	}
}

internal class AirPlayPairer(
	private val channel: AirPlayChannel,
	private val pin: String = TRANSIENT_PIN,
	private val armed: Boolean = false,
	private val srp: AirPlaySrp.Client = AirPlaySrp.client(pin)
) {
	fun pair(): AirPlayPairingKeys {
		if (!armed) armPairing(channel)

		val start = channel.exchange(
			AirPlayHttp.serialize(
				method = "POST",
				path = "/pair-setup",
				contentType = "application/octet-stream",
				body = AirPlayTlv.write(
					buildList {
						add(AirPlayTlv.METHOD to byteArrayOf(0))
						add(AirPlayTlv.SEQ_NO to byteArrayOf(1))
						if (pin == TRANSIENT_PIN) {
							add(AirPlayTlv.FLAGS to byteArrayOf(AirPlayTlv.FLAG_TRANSIENT_PAIRING.toByte()))
						}
					}
				)
			)
		)
		val challenge = requireBody(start, "pair-setup")
		challenge.error("pair-setup")?.let { throw it }
		val salt = challenge[AirPlayTlv.SALT]
			?: throw AirPlayPairingFailure("the receiver sent no salt")
		val receiverPublic = challenge[AirPlayTlv.PUBLIC_KEY]
			?: throw AirPlayPairingFailure("the receiver sent no public key")

		val proof = try {
			srp.respond(salt, receiverPublic)
		} catch (error: IllegalArgumentException) {
			throw AirPlayPairingFailure(error.message ?: "the receiver sent a bad public key")
		}

		val finish = channel.exchange(
			AirPlayHttp.serialize(
				method = "POST",
				path = "/pair-setup",
				contentType = "application/octet-stream",
				body = AirPlayTlv.write(
					listOf(
						AirPlayTlv.SEQ_NO to byteArrayOf(3),
						AirPlayTlv.PUBLIC_KEY to proof.publicKey,
						AirPlayTlv.PROOF to proof.clientProof
					)
				)
			)
		)
		val confirmation = requireBody(finish, "pair-setup")
		confirmation.error("pair-setup")?.let { throw it }
		confirmation[AirPlayTlv.PROOF]?.let { receiverProof ->
			if (!receiverProof.contentEquals(proof.serverProof)) {
				throw AirPlayPairingFailure("the receiver did not prove it knows the pin")
			}
		}

		return AirPlayPairingKeys(
			controlWriteKey = deriveKey(proof.sessionKey, "Control-Write-Encryption-Key"),
			controlReadKey = deriveKey(proof.sessionKey, "Control-Read-Encryption-Key"),
			sessionKey = proof.sessionKey
		)
	}

	private fun requireBody(response: AirPlayHttpResponse, step: String): Map<Int, ByteArray> {
		if (response.status == 470 || response.status == 403) {
			throw AirPlayPairingFailure("the receiver refused $step with status ${response.status}")
		}
		if (response.status !in 200..299) {
			throw AirPlayPairingFailure("$step failed with status ${response.status}")
		}
		return AirPlayTlv.read(response.body)
	}

	private fun deriveKey(sessionKey: ByteArray, info: String): ByteArray =
		AirPlayCrypto.hkdfSha512(
			inputKeyMaterial = sessionKey,
			salt = CONTROL_SALT,
			info = info.toByteArray(Charsets.UTF_8),
			length = 32
		)

	private fun Map<Int, ByteArray>.error(step: String): AirPlayPairingFailure? {
		val code = this[AirPlayTlv.ERROR] ?: return null
		val value = code.firstOrNull()?.toInt()?.and(0xff) ?: 0
		return AirPlayPairingFailure("the receiver reported error $value for $step")
	}

	internal companion object {
		val CONTROL_SALT = "Control-Salt".toByteArray(Charsets.UTF_8)

		const val TRANSIENT_PIN = "3939"

		fun armPairing(channel: AirPlayChannel) {
			channel.exchange(
				AirPlayHttp.serialize(
					method = "POST",
					path = "/pair-pin-start",
					extraHeaders = mapOf("Content-Type" to "application/octet-stream")
				)
			)
		}
	}
}
