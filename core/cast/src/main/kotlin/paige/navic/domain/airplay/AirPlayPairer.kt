/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.airplay

internal class AirPlayIdentity(
	val accessoryId: String,
	val accessoryPublicKey: ByteArray,
	val controllerSeed: ByteArray
) {
	override fun equals(other: Any?): Boolean {
		if (this === other) return true
		if (javaClass != other?.javaClass) return false

		other as AirPlayIdentity

		if (accessoryId != other.accessoryId) return false
		if (!accessoryPublicKey.contentEquals(other.accessoryPublicKey)) return false
		if (!controllerSeed.contentEquals(other.controllerSeed)) return false

		return true
	}

	override fun hashCode(): Int {
		var result = accessoryId.hashCode()
		result = 31 * result + accessoryPublicKey.contentHashCode()
		result = 31 * result + controllerSeed.contentHashCode()
		return result
	}
}

internal class AirPlayPairingKeys(
	val controlWriteKey: ByteArray,
	val controlReadKey: ByteArray,
	val sessionKey: ByteArray,
	val identity: AirPlayIdentity? = null
) {
	override fun equals(other: Any?): Boolean {
		if (this === other) return true
		if (javaClass != other?.javaClass) return false

		other as AirPlayPairingKeys

		if (!controlWriteKey.contentEquals(other.controlWriteKey)) return false
		if (!controlReadKey.contentEquals(other.controlReadKey)) return false
		if (!sessionKey.contentEquals(other.sessionKey)) return false
		if (identity != other.identity) return false

		return true
	}

	override fun hashCode(): Int {
		var result = controlWriteKey.contentHashCode()
		result = 31 * result + controlReadKey.contentHashCode()
		result = 31 * result + sessionKey.contentHashCode()
		result = 31 * result + (identity?.hashCode() ?: 0)
		return result
	}
}

internal class AirPlayPairer(
	private val channel: AirPlayChannel,
	private val deviceId: String,
	private val pin: String? = null,
	private val armed: Boolean = false,
	private val clientName: String = AirPlayHttp.DEFAULT_CLIENT_NAME,
	private val srp: AirPlaySrp.Client = AirPlaySrp.client(pin ?: TRANSIENT_PIN)
) {
	private val transient: Boolean get() = pin == null

	fun pair(): AirPlayPairingKeys {
		if (!armed) armPairing(channel, clientName)

		val start = channel.exchange(
			AirPlayHttp.serialize(
				method = "POST",
				path = "/pair-setup",
				contentType = "application/octet-stream",
				clientName = clientName,
				body = AirPlayTlv.write(
					buildList {
						add(AirPlayTlv.METHOD to byteArrayOf(0))
						add(AirPlayTlv.SEQ_NO to byteArrayOf(1))
						if (transient) {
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
				clientName = clientName,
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

		val identity = if (transient) null else exchangeIdentities(proof.sessionKey)
		return AirPlayPairingKeys(
			controlWriteKey = deriveKey(
				proof.sessionKey,
				CONTROL_SALT,
				"Control-Write-Encryption-Key"
			),
			controlReadKey = deriveKey(
				proof.sessionKey,
				CONTROL_SALT,
				"Control-Read-Encryption-Key"
			),
			sessionKey = proof.sessionKey,
			identity = identity
		)
	}

	fun verify(identity: AirPlayIdentity): AirPlayPairingKeys {
		val ephemeralSecret = AirPlayCrypto.randomBytes(32)
		val ephemeralPublicKey = AirPlayCrypto.x25519Base(ephemeralSecret)

		val start = channel.exchange(
			AirPlayHttp.serialize(
				method = "POST",
				path = "/pair-verify",
				contentType = "application/octet-stream",
				clientName = clientName,
				body = AirPlayTlv.write(
					listOf(
						AirPlayTlv.SEQ_NO to byteArrayOf(1),
						AirPlayTlv.PUBLIC_KEY to ephemeralPublicKey
					)
				)
			)
		)
		val challenge = requireBody(start, "pair-verify")
		challenge.error("pair-verify")?.let { throw it }
		val receiverPublicKey = challenge[AirPlayTlv.PUBLIC_KEY]
			?: throw AirPlayPairingFailure("the receiver sent no public key")
		val sealed = challenge[AirPlayTlv.ENCRYPTED_DATA]
			?: throw AirPlayPairingFailure("the receiver sent no pairing data")

		val shared = AirPlayCrypto.x25519(ephemeralSecret, receiverPublicKey)
		val verifyKey = deriveKey(shared, VERIFY_SALT, "Pair-Verify-Encrypt-Info")
		val receiver = AirPlayTlv.read(
			AirPlayCrypto.open(verifyKey, nonce("PV-Msg02"), ByteArray(0), sealed)
		)
		val receiverId = receiver[AirPlayTlv.IDENTIFIER]?.toString(Charsets.UTF_8)
			?: throw AirPlayPairingFailure("the receiver sent no identifier")
		val receiverSignature = receiver[AirPlayTlv.SIGNATURE]
			?: throw AirPlayPairingFailure("the receiver sent no signature")
		if (!AirPlayEd25519.verify(
				identity.accessoryPublicKey,
				receiverPublicKey + receiverId.toByteArray(Charsets.UTF_8) + ephemeralPublicKey,
				receiverSignature
			)
		) {
			throw AirPlayPairingFailure("the receiver did not prove its identity")
		}

		val ourId = deviceId.toByteArray(Charsets.UTF_8)
		val confirmation = AirPlayCrypto.seal(
			verifyKey,
			nonce("PV-Msg03"),
			ByteArray(0),
			AirPlayTlv.write(
				listOf(
					AirPlayTlv.IDENTIFIER to ourId,
					AirPlayTlv.SIGNATURE to AirPlayEd25519.sign(
						identity.controllerSeed,
						ephemeralPublicKey + ourId + receiverPublicKey
					)
				)
			)
		)

		val finish = channel.exchange(
			AirPlayHttp.serialize(
				method = "POST",
				path = "/pair-verify",
				contentType = "application/octet-stream",
				clientName = clientName,
				body = AirPlayTlv.write(
					listOf(
						AirPlayTlv.SEQ_NO to byteArrayOf(3),
						AirPlayTlv.ENCRYPTED_DATA to confirmation
					)
				)
			)
		)
		val done = requireBody(finish, "pair-verify")
		done.error("pair-verify")?.let { throw it }

		return AirPlayPairingKeys(
			controlWriteKey = deriveKey(shared, CONTROL_SALT, "Control-Write-Encryption-Key"),
			controlReadKey = deriveKey(shared, CONTROL_SALT, "Control-Read-Encryption-Key"),
			sessionKey = shared,
			identity = identity
		)
	}

	private fun exchangeIdentities(sessionKey: ByteArray): AirPlayIdentity {
		val seed = AirPlayCrypto.randomBytes(32)
		val controllerPublicKey = AirPlayEd25519.publicKey(seed)
		val ourId = deviceId.toByteArray(Charsets.UTF_8)
		val setupKey = deriveKey(sessionKey, SETUP_SALT, "Pair-Setup-Encrypt-Info")

		val controllerInfo = deriveKey(
			sessionKey,
			"Pair-Setup-Controller-Sign-Salt".toByteArray(Charsets.UTF_8),
			"Pair-Setup-Controller-Sign-Info"
		) + ourId + controllerPublicKey

		val response = requireBody(
			channel.exchange(
				AirPlayHttp.serialize(
					method = "POST",
					path = "/pair-setup",
					contentType = "application/octet-stream",
					clientName = clientName,
					body = AirPlayTlv.write(
						listOf(
							AirPlayTlv.SEQ_NO to byteArrayOf(5),
							AirPlayTlv.ENCRYPTED_DATA to AirPlayCrypto.seal(
								setupKey,
								nonce("PS-Msg05"),
								ByteArray(0),
								AirPlayTlv.write(
									listOf(
										AirPlayTlv.IDENTIFIER to ourId,
										AirPlayTlv.SIGNATURE to AirPlayEd25519.sign(
											seed,
											controllerInfo
										),
										AirPlayTlv.PUBLIC_KEY to controllerPublicKey
									)
								)
							)
						)
					)
				)
			),
			"pair-setup"
		)
		response.error("pair-setup")?.let { throw it }
		val sealed = response[AirPlayTlv.ENCRYPTED_DATA]
			?: throw AirPlayPairingFailure("the receiver sent no pairing data")

		val accessory = AirPlayTlv.read(
			AirPlayCrypto.open(setupKey, nonce("PS-Msg06"), ByteArray(0), sealed)
		)
		val accessoryId = accessory[AirPlayTlv.IDENTIFIER]?.toString(Charsets.UTF_8)
			?: throw AirPlayPairingFailure("the receiver sent no identifier")
		val accessoryPublicKey = accessory[AirPlayTlv.PUBLIC_KEY]
			?: throw AirPlayPairingFailure("the receiver sent no public key")
		val accessorySignature = accessory[AirPlayTlv.SIGNATURE]
			?: throw AirPlayPairingFailure("the receiver sent no signature")

		val accessoryInfo = deriveKey(
			sessionKey,
			"Pair-Setup-Accessory-Sign-Salt".toByteArray(Charsets.UTF_8),
			"Pair-Setup-Accessory-Sign-Info"
		) + accessoryId.toByteArray(Charsets.UTF_8) + accessoryPublicKey
		if (!AirPlayEd25519.verify(accessoryPublicKey, accessoryInfo, accessorySignature)) {
			throw AirPlayPairingFailure("the receiver did not prove its identity")
		}

		return AirPlayIdentity(accessoryId, accessoryPublicKey, seed)
	}

	private fun requireBody(response: AirPlayHttpResponse, step: String): Map<Int, ByteArray> {
		if (response.status == 470 || response.status == 403) {
			if (transient) {
				throw AirPlayPairingFailure(
					"Enter the code shown on the receiver",
					requiresPairingCode = true
				)
			}
			throw AirPlayPairingFailure(
				"The pairing code was not accepted",
				requiresPairingCode = false
			)
		}
		if (response.status !in 200..299) {
			throw AirPlayPairingFailure("$step failed with status ${response.status}")
		}
		return AirPlayTlv.read(response.body)
	}

	private fun deriveKey(material: ByteArray, salt: ByteArray, info: String): ByteArray =
		AirPlayCrypto.hkdfSha512(
			inputKeyMaterial = material,
			salt = salt,
			info = info.toByteArray(Charsets.UTF_8),
			length = 32
		)

	private fun nonce(label: String): ByteArray = ByteArray(12).also { nonce ->
		label.toByteArray(Charsets.UTF_8).copyInto(nonce, 4)
	}

	private fun Map<Int, ByteArray>.error(step: String): AirPlayPairingFailure? {
		val code = this[AirPlayTlv.ERROR] ?: return null
		val value = code.firstOrNull()?.toInt()?.and(0xff) ?: 0
		return AirPlayPairingFailure("the receiver reported error $value for $step")
	}

	internal companion object {
		val CONTROL_SALT = "Control-Salt".toByteArray(Charsets.UTF_8)
		private val SETUP_SALT = "Pair-Setup-Encrypt-Salt".toByteArray(Charsets.UTF_8)
		private val VERIFY_SALT = "Pair-Verify-Encrypt-Salt".toByteArray(Charsets.UTF_8)

		const val TRANSIENT_PIN = "3939"

		fun armPairing(
			channel: AirPlayChannel,
			clientName: String = AirPlayHttp.DEFAULT_CLIENT_NAME
		) {
			channel.exchange(
				AirPlayHttp.serialize(
					method = "POST",
					path = "/pair-pin-start",
					contentType = "application/octet-stream",
					clientName = clientName
				)
			)
		}
	}
}
