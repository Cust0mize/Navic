/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.airplay

import net.i2p.crypto.eddsa.EdDSAEngine
import net.i2p.crypto.eddsa.EdDSAPrivateKey
import net.i2p.crypto.eddsa.EdDSAPublicKey
import net.i2p.crypto.eddsa.spec.EdDSANamedCurveTable
import net.i2p.crypto.eddsa.spec.EdDSAPrivateKeySpec
import net.i2p.crypto.eddsa.spec.EdDSAPublicKeySpec
import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal object AirPlayCrypto {
	private val P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
	private val TWO = BigInteger.valueOf(2)
	private val A24 = BigInteger.valueOf(121_665)
	private val P1305 = BigInteger.ONE.shiftLeft(130).subtract(BigInteger.valueOf(5))
	private val MASK128 = BigInteger.ONE.shiftLeft(128).subtract(BigInteger.ONE)
	private val random = SecureRandom()

	fun randomBytes(count: Int): ByteArray = ByteArray(count).also(random::nextBytes)

	fun x25519Base(privateKey: ByteArray): ByteArray = x25519(privateKey, NINE)

	fun x25519(privateKey: ByteArray, publicKey: ByteArray): ByteArray {
		require(privateKey.size == 32) { "x25519 private keys are 32 bytes" }
		require(publicKey.size == 32) { "x25519 public keys are 32 bytes" }
		val k = clamp(privateKey)
		val x1 = decodeU(publicKey)
		var x2 = BigInteger.ONE
		var z2 = BigInteger.ZERO
		var x3 = x1
		var z3 = BigInteger.ONE
		var swap = 0

		for (bit in 254 downTo 0) {
			val kt = (k[bit ushr 3].toInt() ushr (bit and 7)) and 1
			swap = swap xor kt
			if (swap == 1) {
				val x = x2; x2 = x3; x3 = x
				val z = z2; z2 = z3; z3 = z
			}
			swap = kt

			val a = x2.add(z2).mod(P)
			val aa = a.multiply(a).mod(P)
			val b = x2.subtract(z2).mod(P)
			val bb = b.multiply(b).mod(P)
			val e = aa.subtract(bb).mod(P)
			val c = x3.add(z3).mod(P)
			val d = x3.subtract(z3).mod(P)
			val da = d.multiply(a).mod(P)
			val cb = c.multiply(b).mod(P)
			x3 = da.add(cb).mod(P).let { it.multiply(it).mod(P) }
			z3 = x1.multiply(da.subtract(cb).mod(P).let { it.multiply(it).mod(P) }).mod(P)
			x2 = aa.multiply(bb).mod(P)
			z2 = e.multiply(aa.add(A24.multiply(e)).mod(P)).mod(P)
		}
		if (swap == 1) {
			x2 = x3
			z2 = z3
		}
		return encodeU(x2.multiply(z2.modPow(P.subtract(TWO), P)).mod(P))
	}

	fun sha512(vararg data: ByteArray): ByteArray {
		val digest = MessageDigest.getInstance("SHA-512")
		data.forEach(digest::update)
		return digest.digest()
	}

	fun hkdfSha512(
		inputKeyMaterial: ByteArray,
		salt: ByteArray,
		info: ByteArray,
		length: Int
	): ByteArray {
		require(length in 1..(255 * 64)) { "hkdf output length is out of range" }
		val mac = Mac.getInstance("HmacSHA512").apply {
			init(SecretKeySpec(salt, "HmacSHA512"))
		}
		val pseudoRandomKey = mac.doFinal(inputKeyMaterial)
		val output = ByteArray(length)
		var previous = ByteArray(0)
		var offset = 0
		var counter = 1
		while (offset < length) {
			mac.init(SecretKeySpec(pseudoRandomKey, "HmacSHA512"))
			mac.update(previous)
			mac.update(info)
			mac.update(counter.toByte())
			previous = mac.doFinal()
			val take = minOf(previous.size, length - offset)
			previous.copyInto(output, offset, 0, take)
			offset += take
			counter++
		}
		return output
	}

	fun seal(
		key: ByteArray,
		nonce: ByteArray,
		associatedData: ByteArray,
		plaintext: ByteArray
	): ByteArray {
		require(key.size == 32) { "chacha20 keys are 32 bytes" }
		require(nonce.size == 12) { "chacha20-poly1305 nonces are 12 bytes" }
		val ciphertext = ByteArray(plaintext.size)
		chacha20Xor(key, nonce, 1, plaintext, ciphertext)
		val tag =
			poly1305(chacha20Block(key, nonce, 0).copyOfRange(0, 32), associatedData, ciphertext)
		return ciphertext + tag
	}

	fun open(
		key: ByteArray,
		nonce: ByteArray,
		associatedData: ByteArray,
		sealed: ByteArray
	): ByteArray {
		require(key.size == 32) { "chacha20 keys are 32 bytes" }
		require(nonce.size == 12) { "chacha20-poly1305 nonces are 12 bytes" }
		require(sealed.size >= TAG_BYTES) { "sealed data is shorter than its tag" }
		val ciphertext = sealed.copyOfRange(0, sealed.size - TAG_BYTES)
		val tag = sealed.copyOfRange(sealed.size - TAG_BYTES, sealed.size)
		val expected =
			poly1305(chacha20Block(key, nonce, 0).copyOfRange(0, 32), associatedData, ciphertext)
		if (!MessageDigest.isEqual(tag, expected)) {
			throw AirPlayCryptoException("airplay payload failed authentication")
		}
		val plaintext = ByteArray(ciphertext.size)
		chacha20Xor(key, nonce, 1, ciphertext, plaintext)
		return plaintext
	}

	private fun chacha20Xor(
		key: ByteArray,
		nonce: ByteArray,
		initialCounter: Int,
		input: ByteArray,
		output: ByteArray
	) {
		var counter = initialCounter
		var offset = 0
		val block = ByteArray(64)
		while (offset < input.size) {
			val state = chacha20Block(key, nonce, counter)
			state.copyInto(block)
			val take = minOf(64, input.size - offset)
			for (index in 0 until take) {
				output[offset + index] =
					(input[offset + index].toInt() xor block[index].toInt()).toByte()
			}
			offset += take
			counter++
		}
	}

	private fun chacha20Block(key: ByteArray, nonce: ByteArray, counter: Int): ByteArray {
		val state = IntArray(16)
		state[0] = 0x61707865
		state[1] = 0x3320646e
		state[2] = 0x79622d32
		state[3] = 0x6b206574
		for (index in 0 until 8) state[4 + index] = readIntLe(key, index * 4)
		state[12] = counter
		for (index in 0 until 3) state[13 + index] = readIntLe(nonce, index * 4)

		val working = state.copyOf()
		repeat(10) {
			quarterRound(working, 0, 4, 8, 12)
			quarterRound(working, 1, 5, 9, 13)
			quarterRound(working, 2, 6, 10, 14)
			quarterRound(working, 3, 7, 11, 15)
			quarterRound(working, 0, 5, 10, 15)
			quarterRound(working, 1, 6, 11, 12)
			quarterRound(working, 2, 7, 8, 13)
			quarterRound(working, 3, 4, 9, 14)
		}
		val out = ByteArray(64)
		for (index in 0 until 16) writeIntLe(out, index * 4, working[index] + state[index])
		return out
	}

	private fun quarterRound(state: IntArray, a: Int, b: Int, c: Int, d: Int) {
		state[a] += state[b]; state[d] = Integer.rotateLeft(state[d] xor state[a], 16)
		state[c] += state[d]; state[b] = Integer.rotateLeft(state[b] xor state[c], 12)
		state[a] += state[b]; state[d] = Integer.rotateLeft(state[d] xor state[a], 8)
		state[c] += state[d]; state[b] = Integer.rotateLeft(state[b] xor state[c], 7)
	}

	private fun poly1305(
		oneTimeKey: ByteArray,
		associatedData: ByteArray,
		ciphertext: ByteArray
	): ByteArray {
		val rBytes = oneTimeKey.copyOfRange(0, 16).also {
			it[3] = (it[3].toInt() and 15).toByte()
			it[7] = (it[7].toInt() and 15).toByte()
			it[11] = (it[11].toInt() and 15).toByte()
			it[15] = (it[15].toInt() and 15).toByte()
			it[4] = (it[4].toInt() and 252).toByte()
			it[8] = (it[8].toInt() and 252).toByte()
			it[12] = (it[12].toInt() and 252).toByte()
		}
		val r = decodeLe(rBytes)
		val s = decodeLe(oneTimeKey.copyOfRange(16, 32))

		val message = ArrayList<Byte>(associatedData.size + ciphertext.size + 32)
		message.addAll(associatedData.toList())
		message.addAll(ByteArray(pad16(associatedData.size)).toList())
		message.addAll(ciphertext.toList())
		message.addAll(ByteArray(pad16(ciphertext.size)).toList())
		val lengths = ByteArray(16)
		writeLongLe(lengths, 0, associatedData.size.toLong())
		writeLongLe(lengths, 8, ciphertext.size.toLong())
		message.addAll(lengths.toList())

		var accumulator = BigInteger.ZERO
		val bytes = message.toByteArray()
		var offset = 0
		while (offset < bytes.size) {
			val block = bytes.copyOfRange(offset, offset + 16) + byteArrayOf(1)
			accumulator = accumulator.add(decodeLe(block)).multiply(r).mod(P1305)
			offset += 16
		}

		val tag = accumulator.add(s).and(MASK128)
		return encodeLe(tag, 16)
	}

	private fun pad16(size: Int): Int = if (size % 16 == 0) 0 else 16 - size % 16

	private fun clamp(privateKey: ByteArray): ByteArray = privateKey.copyOf(32).also {
		it[0] = (it[0].toInt() and 248).toByte()
		it[31] = (it[31].toInt() and 127).toByte()
		it[31] = (it[31].toInt() or 64).toByte()
	}

	private fun decodeU(publicKey: ByteArray): BigInteger {
		val masked = publicKey.copyOf(32)
		masked[31] = (masked[31].toInt() and 127).toByte()
		return decodeLe(masked).mod(P)
	}

	private fun encodeU(value: BigInteger): ByteArray = encodeLe(value, 32)

	private fun decodeLe(bytes: ByteArray): BigInteger =
		BigInteger(1, bytes.reversedArray())

	private fun encodeLe(value: BigInteger, size: Int): ByteArray {
		val raw = value.toByteArray()
		val magnitude =
			if (raw.size > 1 && raw[0] == 0.toByte()) raw.copyOfRange(1, raw.size) else raw
		val out = ByteArray(size)
		for (index in 0 until minOf(size, magnitude.size)) {
			out[index] = magnitude[magnitude.size - 1 - index]
		}
		return out
	}

	private fun readIntLe(bytes: ByteArray, offset: Int): Int =
		(bytes[offset].toInt() and 0xff) or
			((bytes[offset + 1].toInt() and 0xff) shl 8) or
			((bytes[offset + 2].toInt() and 0xff) shl 16) or
			((bytes[offset + 3].toInt() and 0xff) shl 24)

	private fun writeIntLe(bytes: ByteArray, offset: Int, value: Int) {
		bytes[offset] = value.toByte()
		bytes[offset + 1] = (value ushr 8).toByte()
		bytes[offset + 2] = (value ushr 16).toByte()
		bytes[offset + 3] = (value ushr 24).toByte()
	}

	private fun writeLongLe(bytes: ByteArray, offset: Int, value: Long) {
		for (index in 0 until 8) bytes[offset + index] = (value ushr (8 * index)).toByte()
	}

	internal const val TAG_BYTES = 16
	private val NINE = ByteArray(32).also { it[0] = 9 }
}

internal object AirPlayEd25519 {
	private val spec = EdDSANamedCurveTable.getByName(EdDSANamedCurveTable.ED_25519)

	fun publicKey(seed: ByteArray): ByteArray =
		EdDSAPrivateKey(EdDSAPrivateKeySpec(seed, spec)).abyte

	fun sign(seed: ByteArray, message: ByteArray): ByteArray =
		EdDSAEngine(MessageDigest.getInstance("SHA-512")).run {
			initSign(EdDSAPrivateKey(EdDSAPrivateKeySpec(seed, spec)))
			update(message)
			sign()
		}

	fun verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean =
		runCatching {
			EdDSAEngine(MessageDigest.getInstance("SHA-512")).run {
				initVerify(EdDSAPublicKey(EdDSAPublicKeySpec(publicKey, spec)))
				update(message)
				verify(signature)
			}
		}.getOrDefault(false)
}


internal class AirPlayCryptoException(message: String) : Exception(message)
