/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.exoplayer.impl.cache

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import paige.navic.domain.manager.session.SessionManager
import paige.navic.util.Logger
import paige.navic.util.xxHash32
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

@OptIn(UnstableApi::class)
class StreamCacheManager(
	private val context: Context,
	private val sessionManager: SessionManager
) {
	private companion object {
		const val MAX_CACHE_BYTES = (1024L * 5) * 1024 * 1024
		const val MAX_TRANSCODE_BYTES = 64L * 1024 * 1024
		const val CACHE_KEY_VERSION = "v2"
		const val PART_SUFFIX = ".part"
		const val TAG = "StreamCacheManager"
	}

	private val cacheDirectory = File(context.cacheDir, "stream_cache")

	// transcoded streams can't be range requested, so SimpleCache can't hold them;
	// whole files are written here instead and served back as plain local files
	private val transcodeDirectory = File(context.cacheDir, "transcode_cache")

	private val cacheInstance by lazy {
		SimpleCache(
			cacheDirectory,
			LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES),
			StandaloneDatabaseProvider(context)
		)
	}

	val cache: SimpleCache
		get() = cacheInstance

	val size: Long
		get() = cache.cacheSpace + (transcodeDirectory.listFiles()?.sumOf { it.length() } ?: 0L)

	fun getSongFileSize(songId: String): Long? {
		return ContentMetadata.getContentLength(cacheInstance.getContentMetadata(keyFor(songId)))
			.takeIf { it != C.LENGTH_UNSET.toLong() }
	}

	fun getTranscodeFileSize(songId: String, bitrateKbps: Int, format: String?): Long? =
		transcodeFileFor(songId, bitrateKbps, format).length().takeIf { it > 0L }

	fun keyFor(songId: String, bitrateKbps: Int = 0, format: String? = null): String {
		val server = "${sessionManager.instanceUrl}:${sessionManager.username}"

		return "$CACHE_KEY_VERSION/${server.xxHash32()}/$songId|$bitrateKbps|${format.orEmpty()}"
	}

	/** the file a completed transcode stream is cached in */
	fun transcodeFileFor(songId: String, bitrateKbps: Int, format: String?): File =
		File(transcodeDirectory, keyFor(songId, bitrateKbps, format).xxHash32())

	fun openTranscodeWriter(file: File): OutputStream? = try {
		file.parentFile?.mkdirs()
		val part = partOf(file)
		part.delete()
		BufferedOutputStream(FileOutputStream(part))
	} catch (e: Exception) {
		Logger.w(TAG, "unable to open transcode cache file", e)
		null
	}

	fun finishTranscode(file: File, writer: OutputStream) {
		try {
			writer.close()
			val part = partOf(file)
			if (!part.renameTo(file)) part.delete()
		} catch (e: Exception) {
			Logger.w(TAG, "unable to finish transcode cache file", e)
		}
		evictTranscodeFiles()
	}

	fun abandonTranscode(file: File, writer: OutputStream?) {
		runCatching { writer?.close() }
		partOf(file).delete()
	}

	fun clear() {
		cache.keys.toList().forEach(cache::removeResource)
		transcodeDirectory.deleteRecursively()
	}

	private fun partOf(file: File) = File(file.parentFile, file.name + PART_SUFFIX)

	private fun evictTranscodeFiles() {
		val files = transcodeDirectory.listFiles() ?: return
		var total = files.sumOf { it.length() }
		if (total <= MAX_TRANSCODE_BYTES) return

		for (old in files.sortedBy { it.lastModified() }) {
			if (total <= MAX_TRANSCODE_BYTES) break
			val length = old.length()
			if (old.delete()) total -= length
		}
	}
}
