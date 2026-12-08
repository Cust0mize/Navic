/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.exoplayer.impl.cache

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.SimpleCache
import paige.navic.core.common.util.Logger
import paige.navic.core.common.util.xxHash32
import paige.navic.domain.manager.session.SessionManager
import paige.navic.preferences.PreferenceManager
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.TreeSet

@OptIn(UnstableApi::class)
class StreamCacheManager(
	private val context: Context,
	private val sessionManager: SessionManager,
	private val preferenceManager: PreferenceManager
) {
	private companion object {
		const val CACHE_KEY_VERSION = "v2"
		const val PART_SUFFIX = ".part"
		const val TAG = "StreamCacheManager"
	}

	private val cacheDirectory = File(context.cacheDir, "stream_cache")

	// transcoded streams can't be range requested, so SimpleCache can't hold them;
	// whole files are written here instead and served back as plain local files
	private val transcodeDirectory = File(context.cacheDir, "transcode_cache")

	private val cacheEvictor = DynamicLruEvictor {
		preferenceManager.streamCacheMaxMb * 1024L * 1024
	}

	private val cacheInstance by lazy {
		SimpleCache(
			cacheDirectory,
			cacheEvictor,
			StandaloneDatabaseProvider(context)
		)
	}

	val cache: SimpleCache
		get() = cacheInstance

	val size: Long
		get() = cache.cacheSpace + (transcodeDirectory.listFiles()?.sumOf { it.length() } ?: 0L)

	fun getSongFileSize(songId: String, bitrateKbps: Int = 0, format: String? = null): Long? {
		return ContentMetadata.getContentLength(
			cacheInstance.getContentMetadata(keyFor(songId, bitrateKbps, format))
		).takeIf { it != C.LENGTH_UNSET.toLong() }
	}

	fun getTranscodeFileSize(songId: String, bitrateKbps: Int, format: String?): Long? =
		transcodeFileFor(songId, bitrateKbps, format).length().takeIf { it > 0L }

	fun isSongCached(songId: String, bitrateKbps: Int = 0, format: String? = null): Boolean {
		if (getTranscodeFileSize(songId, bitrateKbps, format) != null) return true

		val key = keyFor(songId, bitrateKbps, format)
		val length = ContentMetadata.getContentLength(cacheInstance.getContentMetadata(key))
		if (length == C.LENGTH_UNSET.toLong() || length <= 0L) return false

		return cacheInstance.isCached(key, 0L, length)
	}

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

	/** evicts both caches down to their current limits, for when a limit was lowered */
	fun trim() {
		val cache = cacheInstance
		// SimpleCache locks itself for evictor callbacks, so mirror that here
		synchronized(cache) { cacheEvictor.evict(cache) }
		evictTranscodeFiles()
	}

	private fun partOf(file: File) = File(file.parentFile, file.name + PART_SUFFIX)

	private fun evictTranscodeFiles() {
		val maxBytes = preferenceManager.transcodeCacheMaxMb * 1024L * 1024
		val files = transcodeDirectory.listFiles() ?: return
		var total = files.sumOf { it.length() }
		if (total <= maxBytes) return

		for (old in files.sortedBy { it.lastModified() }) {
			if (total <= maxBytes) break
			val length = old.length()
			if (old.delete()) total -= length
		}
	}
}

/**
 * same as media3's LeastRecentlyUsedCacheEvictor, except the max size is read
 * on every eviction so the setting can change without recreating the cache
 */
@OptIn(UnstableApi::class)
private class DynamicLruEvictor(
	private val maxBytes: () -> Long
) : CacheEvictor {
	private val leastRecentlyUsed = TreeSet<CacheSpan>(compareBy({ it.lastTouchTimestamp }, { it }))
	private var currentSize = 0L

	override fun requiresCacheSpanTouches() = true

	override fun onCacheInitialized() = Unit

	override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
		if (length != C.LENGTH_UNSET.toLong()) evict(cache, length)
	}

	override fun onSpanAdded(cache: Cache, span: CacheSpan) {
		leastRecentlyUsed.add(span)
		currentSize += span.length
		evict(cache, 0)
	}

	override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
		leastRecentlyUsed.remove(span)
		currentSize -= span.length
	}

	override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
		onSpanRemoved(cache, oldSpan)
		onSpanAdded(cache, newSpan)
	}

	fun evict(cache: Cache) = evict(cache, 0)

	private fun evict(cache: Cache, requiredSpace: Long) {
		while (currentSize + requiredSpace > maxBytes() && leastRecentlyUsed.isNotEmpty()) {
			cache.removeSpan(leastRecentlyUsed.first())
		}
	}
}
