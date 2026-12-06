/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.scrobble

import java.security.MessageDigest

object LastFmSigner {
	fun signature(params: Map<String, String>, secret: String): String {
		val raw = params.toSortedMap().entries.joinToString("") { (key, value) ->
			key + value
		} + secret
		return MessageDigest.getInstance("MD5")
			.digest(raw.toByteArray(Charsets.UTF_8))
			.joinToString("") { byte -> "%02x".format(byte) }
	}
}
