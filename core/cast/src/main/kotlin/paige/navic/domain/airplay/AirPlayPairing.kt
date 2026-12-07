/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.airplay

import java.math.BigInteger

internal object AirPlayTlv {
	const val METHOD = 0x00

	// const val IDENTIFIER = 0x01
	const val SALT = 0x02
	const val PUBLIC_KEY = 0x03
	const val PROOF = 0x04

	// const val ENCRYPTED_DATA = 0x05
	const val SEQ_NO = 0x06
	const val ERROR = 0x07

	// const val SIGNATURE = 0x0A
	const val FLAGS = 0x13

	const val FLAG_TRANSIENT_PAIRING = 0x10

	fun write(values: List<Pair<Int, ByteArray>>): ByteArray {
		val out = ArrayList<Byte>()
		values.forEach { (tag, value) ->
			require(tag in 0..0xff) { "tlv tags are one byte" }
			var offset = 0
			do {
				val size = minOf(255, value.size - offset)
				out.add(tag.toByte())
				out.add(size.toByte())
				for (index in offset until offset + size) out.add(value[index])
				offset += size
			} while (offset < value.size)
		}
		return out.toByteArray()
	}

	fun read(data: ByteArray): Map<Int, ByteArray> {
		val values = LinkedHashMap<Int, ArrayList<Byte>>()
		var offset = 0
		while (offset + 2 <= data.size) {
			val tag = data[offset].toInt() and 0xff
			val length = data[offset + 1].toInt() and 0xff
			val start = offset + 2
			val end = start + length
			if (end > data.size) break
			values.getOrPut(tag) { ArrayList() }.addAll(data.copyOfRange(start, end).toList())
			offset = end
		}
		return values.mapValues { (_, bytes) -> bytes.toByteArray() }
	}
}

internal object AirPlaySrp {
	private const val MODULUS_BYTES = 384
	private const val USERNAME = "Pair-Setup"

	private val N = BigInteger(
		"FFFFFFFFFFFFFFFFC90FDAA22168C234C4C6628B80DC1CD1" +
			"29024E088A67CC74020BBEA63B139B22514A08798E3404DD" +
			"EF9519B3CD3A431B302B0A6DF25F14374FE1356D6D51C245" +
			"E485B576625E7EC6F44C42E9A637ED6B0BFF5CB6F406B7ED" +
			"EE386BFB5A899FA5AE9F24117C4B1FE649286651ECE45B3D" +
			"C2007CB8A163BF0598DA48361C55D39A69163FA8FD24CF5F" +
			"83655D23DCA3AD961C62F356208552BB9ED529077096966D" +
			"670C354E4ABC9804F1746C08CA18217C32905E462E36CE3B" +
			"E39E772C180E86039B2783A2EC07A28FB5C55DF06F4C52C9" +
			"DE2BCBF6955817183995497CEA956AE515D2261898FA0510" +
			"15728E5A8AAAC42DAD33170D04507A33A85521ABDF1CBA64" +
			"ECFB850458DBEF0A8AEA71575D060C7DB3970F85A6E1E4C7" +
			"ABF5AE8CDB0933D71E8C94E04A25619DCEE3D2261AD2EE6B" +
			"F12FFA06D98A0864D87602733EC86A64521F2B18177B200C" +
			"BBE117577A615D6C770988C0BAD946E208E24FA074E5AB31" +
			"43DB5BFCE0FD108E4B82D120A93AD2CAFFFFFFFFFFFFFFFF",
		16
	)
	private val G = BigInteger.valueOf(5)

	data class Proof(
		val publicKey: ByteArray,
		val clientProof: ByteArray,
		val serverProof: ByteArray,
		val sessionKey: ByteArray
	) {
		override fun equals(other: Any?): Boolean {
			if (this === other) return true
			if (javaClass != other?.javaClass) return false

			other as Proof

			if (!publicKey.contentEquals(other.publicKey)) return false
			if (!clientProof.contentEquals(other.clientProof)) return false
			if (!serverProof.contentEquals(other.serverProof)) return false
			if (!sessionKey.contentEquals(other.sessionKey)) return false

			return true
		}

		override fun hashCode(): Int {
			var result = publicKey.contentHashCode()
			result = 31 * result + clientProof.contentHashCode()
			result = 31 * result + serverProof.contentHashCode()
			result = 31 * result + sessionKey.contentHashCode()
			return result
		}
	}

	fun client(pin: String): Client = Client(pin, AirPlayCrypto.randomBytes(32))

	fun client(pin: String, secret: ByteArray): Client = Client(pin, secret)

	internal class Client internal constructor(private val pin: String, secret: ByteArray) {
		private val a = BigInteger(1, secret)
		private val aPublic = G.modPow(a, N)

		val publicKey: ByteArray = aPublic.toMinimalBytes()

		fun respond(salt: ByteArray, serverPublic: ByteArray): Proof {
			require(serverPublic.isNotEmpty() && serverPublic.size <= MODULUS_BYTES) {
				"the receiver sent an out of range public value"
			}
			val b = BigInteger(1, serverPublic)
			require(b.mod(N).signum() != 0) { "the receiver sent a public value of zero" }

			val k = BigInteger(
				1,
				AirPlayCrypto.sha512(pad(N.toMinimalBytes()), pad(G.toMinimalBytes()))
			)
			val u = BigInteger(1, AirPlayCrypto.sha512(pad(publicKey), pad(serverPublic)))
			val inner =
				AirPlayCrypto.sha512(USERNAME.toByteArray(), ":".toByteArray(), pin.toByteArray())
			val x = BigInteger(1, AirPlayCrypto.sha512(salt, inner))

			val gx = G.modPow(x, N)
			val base = b.subtract(k.multiply(gx)).mod(N)
			val exponent = a.add(u.multiply(x))
			val shared = base.modPow(exponent, N)
			val sessionKey = AirPlayCrypto.sha512(shared.toMinimalBytes())

			val hashN = AirPlayCrypto.sha512(N.toMinimalBytes())
			val hashG = AirPlayCrypto.sha512(G.toMinimalBytes())
			val mixed =
				ByteArray(hashN.size) { index -> (hashN[index].toInt() xor hashG[index].toInt()).toByte() }
			val hashUser = AirPlayCrypto.sha512(USERNAME.toByteArray())
			val clientProof = AirPlayCrypto.sha512(
				mixed,
				hashUser,
				salt,
				publicKey,
				serverPublic,
				sessionKey
			)
			val serverProof = AirPlayCrypto.sha512(publicKey, clientProof, sessionKey)
			return Proof(publicKey, clientProof, serverProof, sessionKey)
		}
	}

	internal fun pad(value: ByteArray): ByteArray =
		if (value.size >= MODULUS_BYTES) value else ByteArray(MODULUS_BYTES - value.size) + value

	internal fun BigInteger.toMinimalBytes(): ByteArray {
		val raw = toByteArray()
		return if (raw.size > 1 && raw[0] == 0.toByte()) raw.copyOfRange(1, raw.size) else raw
	}
}

internal class AirPlayHapSession(
	private val outputKey: ByteArray,
	private val inputKey: ByteArray
) {
	private var outCounter = 0L
	private var inCounter = 0L
	private var buffered = ByteArray(0)

	fun encrypt(plaintext: ByteArray): ByteArray {
		val out = ArrayList<Byte>(plaintext.size + 2 * (plaintext.size / FRAME_BYTES + 1))
		var offset = 0
		while (offset < plaintext.size) {
			val size = minOf(FRAME_BYTES, plaintext.size - offset)
			val frame = plaintext.copyOfRange(offset, offset + size)
			val length = byteArrayOf(size.toByte(), (size ushr 8).toByte())
			val sealed = AirPlayCrypto.seal(outputKey, nonce(outCounter++), length, frame)
			out.addAll(length.toList())
			out.addAll(sealed.toList())
			offset += size
		}
		return out.toByteArray()
	}

	fun decrypt(data: ByteArray): ByteArray {
		buffered += data
		val out = ArrayList<Byte>()
		var offset = 0
		while (offset + 2 <= buffered.size) {
			val length =
				(buffered[offset].toInt() and 0xff) or ((buffered[offset + 1].toInt() and 0xff) shl 8)
			val end = offset + 2 + length + AirPlayCrypto.TAG_BYTES
			if (end > buffered.size) break
			val header = buffered.copyOfRange(offset, offset + 2)
			val sealed = buffered.copyOfRange(offset + 2, end)
			out.addAll(AirPlayCrypto.open(inputKey, nonce(inCounter++), header, sealed).toList())
			offset = end
		}
		buffered = buffered.copyOfRange(offset, buffered.size)
		return out.toByteArray()
	}

	private fun nonce(counter: Long): ByteArray = ByteArray(12).also { nonce ->
		for (index in 0 until 8) {
			nonce[4 + index] = (counter ushr (8 * index)).toByte()
		}
	}

	internal companion object {
		const val FRAME_BYTES = 1024
	}
}
