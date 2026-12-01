/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package org.oxycblt.musikr.metadata

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.oxycblt.musikr.fs.AddedMs
import org.oxycblt.musikr.fs.Components
import org.oxycblt.musikr.fs.File
import org.oxycblt.musikr.fs.Path
import org.oxycblt.musikr.fs.Volume
import org.oxycblt.musikr.tag.parse.lyrics
import java.io.FileInputStream
import java.io.File as IoFile

/** Reads embedded lyrics from an audio file without running the full library pipeline. */
object LyricsReader {
	suspend fun read(context: Context, uri: Uri, mimeType: String? = null): String? =
		withContext(Dispatchers.IO) {
			if (uri.scheme == "file") {
				uri.path?.let { path ->
					FileInputStream(IoFile(path)).use { read(uri, mimeType, it) }
				}
			} else {
				context.contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
					FileInputStream(fd.fileDescriptor).use { read(uri, mimeType, it) }
				}
			}
		}

	private fun read(uri: Uri, mimeType: String?, fis: FileInputStream): String? {
		val fileName = uri.lastPathSegment
			?.substringAfterLast('/')
			?.takeIf { it.isNotBlank() }
			?: return null

		val deviceFile = File(
			uri = uri,
			path = Path(Volume.ThirdParty(uri), Components.parseUnix(fileName)),
			addedMs = object : AddedMs {
				override suspend fun resolve(): Long? = null
			},
			modifiedMs = 0,
			mimeType = mimeType ?: "application/octet-stream",
			size = 0,
			parent = null
		)

		val metadata = (TagLibJNI.open(deviceFile, fis) as? MetadataResult.Success)?.metadata
		return metadata?.lyrics()
	}
}
