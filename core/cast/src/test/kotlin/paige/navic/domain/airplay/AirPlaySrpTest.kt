/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.airplay

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigInteger

class AirPlaySrpTest {
	@Test
	fun `srp proof matches the reference exchange`() {
		val salt = "00112233445566778899aabbccddeeff".hex()
		val serverPublic = (
			"311b9a6d5af2b7763e90ae80fa0f4dbeb6dfa264f4b6c6eac7e0972cb30a51a5" +
				"b0bad79dbf451930e089fcc602036fc9f4e8021681b482279251f32b7fbe93d5" +
				"99d4b60a55a1fa37060d70b52c07981aad539780eac51ff9da2730a246c7b2c3" +
				"a9f8c5018fa8ab6ff0feb25e8b4e763c51344259da817c20453eb575bad9b9ae" +
				"e0332645a7775f18d631e4231aaebc99612c44510aeb2dd512b439965d197b0d" +
				"4ab7890d5212ef37808c2f36c3b5478805f53121380f4708ebc7c07f3ac5286f" +
				"17da755027214d77653bfa0b4fd991ab516f5c1dd507a14109f1a4f999ed2b2a" +
				"f1cccb48098811fce2e2f46787dbf415baf7c300eaa6eccac3289ded3a1196ec" +
				"44b209a498d58582b6ad9ebd3c4dea5fd995699cc8af9d5b50768ce4c5ebefe6" +
				"d83bb196cb27d7df969852d88c31dea2f73d88bb6686d08bb8bb2f8afc04b02b" +
				"c45ff7a553d49615b22f7c2a6e19795f872ca5f996b346a79eeaee0d9bbcad18" +
				"c7b99ddbc18fbf60ef1ca1e72448729b77dcc5e28d4a2f593680fdcab6741e20"
			).hex()

		val proof = AirPlaySrp.client("3939", ByteArray(32) { 0x11 }).respond(salt, serverPublic)

		val expectedPublicKey = (
			"c95341372ca4d0b469f87c0ae37bda635713223b577ef5e8d64a959a54e53957" +
				"22fea50e71bbd44306055760924a64885805ae13545fcfc7e65f4e7b75c765a1" +
				"12d267f79bffb8353d96ae81cfa64ca7eb687a5dba4cf223b21e1362489ca3e0" +
				"56254b25f610c00643490ea19944f6d3d0872bdcc5fc338bebc8936f30b69592" +
				"4e117f364a4cfc3898eeaa1a4bb98957df8eb046eba3cf42558138ca616a1dc7" +
				"991426292dd258693bbd4c11816e3064e4a7c536f7255ae61735db25e3cf0349" +
				"eb8b3e9848d0aa572b0f809d8983f1b280581aba96104422fcf088b698f8d899" +
				"115a5653cc473e87f5e45552a5a126c8b7fc273bd2cd12bfb15ff3501a572b17" +
				"608f16c33f6e971081f3af1be37a0a96748f60d204e935f6a5d2a71303aea434" +
				"b45bcb9ab6b4444208d3fdf7a00c07a3ba2a09b56b578170c78ba1573ca26924" +
				"06ba8d461e43bb3d160f0024a388d7234236537e29c3604f666c69d7244eae29" +
				"a0e8b9fa5ee490890e5892973fa535707fbe8f06e90dcbb99c7b39b5eb2b45fb"
			).hex()
		val expectedClientProof = (
			"645bf3b3685a05ecac013dd8a840451c77f52ac3ae78d3264c377a42b4fbad78" +
				"266b1075d107dbb1f387720282489224fd50cb22a4156d6a772a26f3cd46c8a6"
			).hex()
		val expectedServerProof = (
			"0d88c9ba5c7574e84edeff28b2515381fc4c8021b86f84fedc753290c5feafb6" +
				"220f6755685ff2df598f91ef59f77ccde954b42c70fb6fc0475a2403a29d68da"
			).hex()
		val expectedSessionKey = (
			"aaefc2612a5e2c412233babf49db84ab4e1b6830749da3a301b1de768b5cd06c" +
				"3271c049850b5e7d3e53d38792a715a95d450033ac7f5a26f222074a912eaa4b"
			).hex()

		assertArrayEquals(expectedPublicKey, proof.publicKey)
		assertArrayEquals(expectedClientProof, proof.clientProof)
		assertArrayEquals(expectedServerProof, proof.serverProof)
		assertArrayEquals(expectedSessionKey, proof.sessionKey)
	}

	@Test
	fun `a zero server public value is refused`() {
		val client = AirPlaySrp.client("3939", ByteArray(32) { 1 })
		try {
			client.respond(ByteArray(16), ByteArray(384))
			throw AssertionError("a zero public value must be refused")
		} catch (_: IllegalArgumentException) {
		}
	}

	@Test
	fun `the group is the rfc 5054 3072 bit prime`() {
		val n = BigInteger(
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
		assertEquals(3072, n.bitLength())
		assertEquals(384, AirPlaySrp.pad(ByteArray(1)).size)
	}

	private fun String.hex(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
