/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.airplay

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AirPlayCryptoTest {
	@Test
	fun `x25519 matches the rfc 7748 key exchange`() {
		val alicePrivate = "77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a".hex()
		val bobPrivate = "5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb".hex()
		val alicePublic = "8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a".hex()
		val bobPublic = "de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f".hex()
		val shared = "4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742".hex()

		assertArrayEquals(alicePublic, AirPlayCrypto.x25519Base(alicePrivate))
		assertArrayEquals(bobPublic, AirPlayCrypto.x25519Base(bobPrivate))
		assertArrayEquals(shared, AirPlayCrypto.x25519(alicePrivate, bobPublic))
		assertArrayEquals(shared, AirPlayCrypto.x25519(bobPrivate, alicePublic))
	}

	@Test
	fun `hkdf sha512 derives both control channel keys`() {
		val material = ByteArray(32) { it.toByte() }
		val salt = "Control-Salt".toByteArray()

		assertArrayEquals(
			"c3ca130c7033dbe5e7ff7f91d117ead869bac476994c7a48ca170c111136ed96".hex(),
			AirPlayCrypto.hkdfSha512(
				material,
				salt,
				"Control-Write-Encryption-Key".toByteArray(),
				32
			)
		)
		assertArrayEquals(
			"c09403ef8aa6c5045cbd8cf9bf3e665b2caed623af2be0e87c8f80f519914d3d".hex(),
			AirPlayCrypto.hkdfSha512(
				material,
				salt,
				"Control-Read-Encryption-Key".toByteArray(),
				32
			)
		)
	}

	@Test
	fun `chacha20 poly1305 matches rfc 8439`() {
		val key = "808182838485868788898a8b8c8d8e8f909192939495969798999a9b9c9d9e9f".hex()
		val nonce = "070000004041424344454647".hex()
		val aad = "50515253c0c1c2c3c4c5c6c7".hex()
		val plaintext = (
			"Ladies and Gentlemen of the class of '99: If I could offer you " +
				"only one tip for the future, sunscreen would be it."
			).toByteArray()
		val expected = (
			"d31a8d34648e60db7b86afbc53ef7ec2a4aded51296e08fea9e2b5a736ee62d6" +
				"3dbea45e8ca9671282fafb69da92728b1a71de0a9e060b2905d6a5b67ecd3b36" +
				"92ddbd7f2d778b8c9803aee328091b58fab324e4fad675945585808b4831d7bc" +
				"3ff4def08e4b7a9de576d26586cec64b61161ae10b594f09e26a7e902ecbd0600691"
			).hex()

		val sealed = AirPlayCrypto.seal(key, nonce, aad, plaintext)
		assertArrayEquals(expected, sealed)
		assertArrayEquals(plaintext, AirPlayCrypto.open(key, nonce, aad, sealed))
	}

	@Test
	fun `a tampered payload is rejected`() {
		val key = AirPlayCrypto.randomBytes(32)
		val nonce = AirPlayCrypto.randomBytes(12)
		val sealed = AirPlayCrypto.seal(key, nonce, ByteArray(0), "hello".toByteArray())
		sealed[0] = (sealed[0].toInt() xor 1).toByte()
		try {
			AirPlayCrypto.open(key, nonce, ByteArray(0), sealed)
			fail("a tampered payload must not open")
		} catch (_: AirPlayCryptoException) {
		}
	}

	@Test
	fun `sealing twice gives different bytes for different nonces`() {
		val key = AirPlayCrypto.randomBytes(32)
		val plaintext = "same input".toByteArray()
		assertNotEquals(
			AirPlayCrypto.seal(key, AirPlayCrypto.randomBytes(12), ByteArray(0), plaintext)
				.toList(),
			AirPlayCrypto.seal(key, AirPlayCrypto.randomBytes(12), ByteArray(0), plaintext).toList()
		)
	}

	@Test
	fun `random keys are the length the protocol needs`() {
		assertTrue(AirPlayCrypto.randomBytes(32).size == 32)
		assertTrue(AirPlayCrypto.randomBytes(12).size == 12)
	}

	private fun String.hex(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
