/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.airplay

import android.content.Context
import java.io.File

internal class AirPlayIdentityStore(context: Context) {
	private val file = File(context.filesDir, PAIRINGS_FILE)

	fun load(receiverId: String): AirPlayIdentity? = synchronized(this) {
		read()[receiverId]
	}

	fun save(receiverId: String, identity: AirPlayIdentity) = synchronized(this) {
		write(read() + (receiverId to identity))
	}

	fun clear(receiverId: String) = synchronized(this) {
		val entries = read()
		if (entries.containsKey(receiverId)) write(entries - receiverId)
	}

	fun hasAny(): Boolean = synchronized(this) { read().isNotEmpty() }

	fun clearAll() = synchronized(this) {
		file.delete()
		Unit
	}

	private fun read(): Map<String, AirPlayIdentity> = runCatching {
		file.readLines()
			.filter { it.isNotBlank() }
			.mapNotNull { line ->
				val parts = line.split(':')
				if (parts.size != 4) return@mapNotNull null
				val receiverId = parts[0].unhex().toString(Charsets.UTF_8)
				receiverId to AirPlayIdentity(
					accessoryId = parts[1].unhex().toString(Charsets.UTF_8),
					controllerSeed = parts[2].unhex(),
					accessoryPublicKey = parts[3].unhex()
				)
			}
			.toMap()
	}.getOrDefault(emptyMap())

	private fun write(entries: Map<String, AirPlayIdentity>) {
		file.writeText(
			entries.entries.joinToString("\n") { (receiverId, identity) ->
				listOf(
					receiverId.toByteArray(Charsets.UTF_8).hex(),
					identity.accessoryId.toByteArray(Charsets.UTF_8).hex(),
					identity.controllerSeed.hex(),
					identity.accessoryPublicKey.hex()
				).joinToString(":")
			}
		)
	}

	private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }

	private fun String.unhex(): ByteArray =
		chunked(2).map { it.toInt(16).toByte() }.toByteArray()

	private companion object {
		const val PAIRINGS_FILE = "airplay-pairings"
	}
}
