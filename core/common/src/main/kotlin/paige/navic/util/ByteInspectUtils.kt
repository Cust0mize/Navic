/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.util

import io.ktor.http.ContentType

fun ByteArray.hasMagic(vararg magic: Int): Boolean =
	size >= magic.size && magic.indices.all { this[it] == magic[it].toByte() }

fun ByteArray.imageContentType(): ContentType? = when {
	hasMagic(0x89, 0x50, 0x4E, 0x47) -> ContentType.Image.PNG
	hasMagic(0xFF, 0xD8, 0xFF) -> ContentType.Image.JPEG
	hasMagic(0x47, 0x49, 0x46, 0x38) -> ContentType.Image.GIF
	hasMagic(0x52, 0x49, 0x46, 0x46) && size >= 12 &&
		String(this, 8, 4, Charsets.US_ASCII) == "WEBP" -> ContentType("image", "webp")

	hasMagic(0x42, 0x4D) -> ContentType("image", "bmp")
	else -> null
}
