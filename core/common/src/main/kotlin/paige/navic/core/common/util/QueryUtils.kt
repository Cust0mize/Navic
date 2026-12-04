/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.core.common.util

fun String.withQueryParameter(name: String, value: String): String {
	val separator = indexOf('?')
	val base = if (separator < 0) this else substring(0, separator)
	val query = if (separator < 0) "" else substring(separator + 1)
	val pair = "$name=$value"

	val parts = if (query.isEmpty()) emptyList() else query.split('&')
	val index = parts.indexOfFirst { it == name || it.startsWith("$name=") }
	val updated = when {
		index >= 0 -> parts.toMutableList().apply { this[index] = pair }
		else -> parts + pair
	}

	return "$base?${updated.joinToString("&")}"
}
