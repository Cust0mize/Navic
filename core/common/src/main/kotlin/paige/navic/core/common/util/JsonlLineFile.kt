/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.core.common.util

import java.io.File

class JsonlLineFile(private val file: File) {
	fun readLines(): List<String> {
		if (!file.exists()) return emptyList()
		return file.bufferedReader().useLines { lines ->
			lines.map { it.trim() }.filter { it.isNotEmpty() }.toList()
		}
	}

	fun rewrite(lines: List<String>) {
		file.parentFile?.mkdirs()
		val tmp = File(file.parentFile, "${file.name}.tmp")
		tmp.bufferedWriter().use { writer ->
			lines.forEach {
				writer.append(it)
				writer.newLine()
			}
		}
		if (!tmp.renameTo(file)) {
			file.delete()
			if (!tmp.renameTo(file)) {
				tmp.copyTo(file, overwrite = true)
				tmp.delete()
			}
		}
	}

	fun clear() {
		file.delete()
	}
}
