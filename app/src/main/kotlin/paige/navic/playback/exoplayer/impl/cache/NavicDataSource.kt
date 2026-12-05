/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.exoplayer.impl.cache

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.ContentDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.cache.CacheDataSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import paige.navic.BuildConfig
import paige.navic.core.common.util.Logger
import paige.navic.core.common.util.withQueryParameter
import paige.navic.domain.manager.session.DownloadManager
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.connectivity.ConnectivityManager
import paige.navic.domain.manager.session.isJellyfin
import paige.navic.playback.exoplayer.PlaybackTranscodeTracker
import paige.navic.preferences.PreferenceManager
import java.io.File
import java.io.OutputStream

@OptIn(UnstableApi::class)
class NavicDataSource(
	private val context: Context,
	private val downloadManager: DownloadManager,
	private val sessionManager: SessionManager,
	private val streamCacheManager: StreamCacheManager,
	private val preferenceManager: PreferenceManager,
	private val connectivityManager: ConnectivityManager,
	upstreamFactoryProvider: () -> DataSource.Factory
) : BaseDataSource(true) {
	private val upstreamFactory =
		DataSource.Factory { upstreamFactoryProvider().createDataSource() }

	val ttlLruCache
		get() = sessionManager.ttlLruCache

	class NavicDataSourceFactory(
		private val context: Context,
		private val downloadManager: DownloadManager,
		private val sessionManager: SessionManager,
		private val streamCacheManager: StreamCacheManager,
		private val preferenceManager: PreferenceManager,
		private val connectivityManager: ConnectivityManager,
		private val upstreamFactoryProvider: () -> DataSource.Factory
	) : DataSource.Factory {
		override fun createDataSource(): DataSource {
			return NavicDataSource(
				context,
				downloadManager,
				sessionManager,
				streamCacheManager,
				preferenceManager,
				connectivityManager,
				upstreamFactoryProvider
			)
		}
	}

	companion object {
		const val NAVIC_SCHEME = "navic"
		const val NAVIC_SONG_HOST = "song"
		const val ARTWORK_SIZE = 512
		const val HQ_ARTWORK_SIZE = 1024
		const val PARAM_TRANSCODE = "transcode"
		const val PARAM_TIME_OFFSET = "timeOffset"
		const val PARAM_OFFSET = "offset"
		const val PARAM_JELLYFIN_START_TIME = "startTimeTicks"
		private const val TAG = "NavicDataSource"

		fun String.buildSongUri(): Uri {
			return "$NAVIC_SCHEME://$NAVIC_SONG_HOST/$this".toUri()
		}

		fun String.buildCoverUri(size: Int = ARTWORK_SIZE): Uri {
			return "content://${BuildConfig.APPLICATION_ID}.cover-art/$this".toUri()
				.buildUpon()
				.appendQueryParameter("size", size.toString())
				.build()
		}

		fun getCurrentQuality(
			preferenceManager: PreferenceManager,
			connectivityManager: ConnectivityManager
		): Pair<Int, String?> {
			if (preferenceManager.isAdvancedTranscodingActive) {
				return preferenceManager.customMaxBitrate to
					preferenceManager.customFormat.trim().takeIf { it.isNotEmpty() }
			}

			val quality = if (connectivityManager.isMetered.value) {
				preferenceManager.streamingQualityCellular
			} else {
				preferenceManager.streamingQualityWifi
			}
			return quality.bitrate to quality.container
		}
	}

	private val cacheDataSourceFactory by lazy {
		CacheDataSource.Factory()
			.setCache(streamCacheManager.cache)
			.setUpstreamDataSourceFactory(upstreamFactory)
			.setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
	}

	private var wrappedDataSource: DataSource? = null
	private var currentUri: Uri? = null
	private var songId: String? = null
	private var isTransferStarted = false

	// set while a transcoded stream is being written to the whole-file cache
	private var transcodeFile: File? = null
	private var transcodeWriter: OutputStream? = null

	override fun open(dataSpec: DataSpec): Long {
		transferInitializing(dataSpec)
		val uri = dataSpec.uri
		currentUri = uri

		songId = if (uri.scheme == NAVIC_SCHEME && uri.host == NAVIC_SONG_HOST) {
			uri.lastPathSegment
		} else {
			null
		}

		// set by TranscodeDataSource for streams that must be requested with a time offset
		val isTranscode = uri.getQueryParameter(PARAM_TRANSCODE) == "1"
		val timeOffsetSeconds = uri.getQueryParameter(PARAM_TIME_OFFSET)?.toIntOrNull()

		var cacheKey: String? = null

		val targetUri =
			if (uri.scheme == "content" || uri.scheme == "file" || uri.scheme == "http" || uri.scheme == "https") {
				uri
			} else songId?.let {
				runBlocking {
					withContext(Dispatchers.IO) {
						val localPath = downloadManager.getDownloadedFilePath(it)
						if (localPath != null) {
							PlaybackTranscodeTracker.set(
								it,
								downloadManager.transcodedDownloads.value.contains(it)
							)
							Uri.fromFile(File(localPath))
						} else {
							val (bitrateKbps, format) = getCurrentQuality(
								preferenceManager,
								connectivityManager
							)
							val cachedTranscode =
								if (isTranscode && timeOffsetSeconds == 0) {
									streamCacheManager.transcodeFileFor(it, bitrateKbps, format)
								} else {
									null
								}

							when {
								cachedTranscode?.exists() == true -> {
									PlaybackTranscodeTracker.set(it, true)
									Uri.fromFile(cachedTranscode)
								}

								!isTranscode -> {
									cacheKey = streamCacheManager.keyFor(it, bitrateKbps, format)
									resolveStreamUrl(it).withSeekOffset(timeOffsetSeconds)
								}

								else -> {
									// a stream from the start gets written to a whole file so
									// later plays can be served locally instead of transcoded
									if (cachedTranscode != null) transcodeFile = cachedTranscode
									resolveStreamUrl(it).withSeekOffset(timeOffsetSeconds)
								}
							}
						}
					}
				}
			} ?: uri

		val resolvedDataSpecBuilder = dataSpec.buildUpon().setUri(targetUri)
		if (cacheKey != null) {
			resolvedDataSpecBuilder
				.setKey(cacheKey)
				.setFlags(dataSpec.flags and DataSpec.FLAG_DONT_CACHE_IF_LENGTH_UNKNOWN.inv())
		}
		val resolvedDataSpec = resolvedDataSpecBuilder.build()

		val source = when {
			targetUri.scheme == "content" -> ContentDataSource(context)
			targetUri.scheme == "file" -> FileDataSource()
			cacheKey != null -> cacheDataSourceFactory.createDataSource()
			else -> upstreamFactory.createDataSource()
		}

		wrappedDataSource = source as DataSource?
		val length = source.open(resolvedDataSpec)
		transcodeFile?.let { file ->
			transcodeWriter = streamCacheManager.openTranscodeWriter(file)
		}
		transferStarted(dataSpec)
		isTransferStarted = true
		return length
	}

	override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
		val bytesRead = wrappedDataSource?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT
		if (bytesRead > 0) {
			bytesTransferred(bytesRead)
			val writer = transcodeWriter
			if (writer != null) {
				try {
					writer.write(buffer, offset, bytesRead)
				} catch (e: Exception) {
					// caching is a nicety, never let it break playback
					Logger.w(TAG, "unable to write transcode cache file", e)
					abandonTranscode()
				}
			}
		} else if (bytesRead == C.RESULT_END_OF_INPUT) {
			finishTranscode()
		}
		return bytesRead
	}

	override fun getUri(): Uri? {
		return wrappedDataSource?.uri ?: currentUri
	}

	override fun getResponseHeaders(): Map<String, List<String>> {
		return wrappedDataSource?.responseHeaders ?: emptyMap()
	}

	override fun close() {
		abandonTranscode()
		wrappedDataSource?.close()
		wrappedDataSource = null
		currentUri = null
		songId = null
		if (isTransferStarted) {
			isTransferStarted = false
			transferEnded()
		}
	}

	private suspend fun resolveStreamUrl(id: String): Uri {
		val (bitrateKbps, format) = getCurrentQuality(preferenceManager, connectivityManager)
		val cacheKey = "$id|$bitrateKbps|${format.orEmpty()}"
		val cachedStream = ttlLruCache.get(cacheKey)

		if (cachedStream != null) {
			PlaybackTranscodeTracker.set(id, cachedStream.isTranscode)
			return cachedStream.url.toUri()
		}

		val stream = try {
			sessionManager.provider.getPlaybackStream(id, bitrateKbps, format)
		} catch (e: Exception) {
			if (e is CancellationException) throw e
			Logger.w(TAG, "stream url resolution failed for $id, skipping transcode decisions", e)
			sessionManager.provider.getPlaybackStream(id, bitrateKbps, format, true)
		}

		ttlLruCache.put(cacheKey, stream)
		PlaybackTranscodeTracker.set(id, stream.isTranscode)
		return stream.url.toUri()
	}

	private fun Uri.withSeekOffset(seconds: Int?): Uri {
		if (seconds == null || seconds <= 0) return this
		// the transcoding extension seeks with `offset`, jellyfin with `startTimeTicks`
		// (1 tick = 100ns), and the transcodeOffset extension with `timeOffset`
		val param = when {
			path?.contains("getTranscodeStream") == true -> PARAM_OFFSET
			sessionManager.isJellyfin() -> PARAM_JELLYFIN_START_TIME
			else -> PARAM_TIME_OFFSET
		}
		val value = if (param == PARAM_JELLYFIN_START_TIME) {
			(seconds * 10_000_000L).toString()
		} else {
			seconds.toString()
		}
		return toString().withQueryParameter(param, value).toUri()
	}

	private fun finishTranscode() {
		val file = transcodeFile ?: return
		val writer = transcodeWriter ?: return
		transcodeFile = null
		transcodeWriter = null
		streamCacheManager.finishTranscode(file, writer)
	}

	private fun abandonTranscode() {
		val file = transcodeFile ?: return
		val writer = transcodeWriter
		transcodeFile = null
		transcodeWriter = null
		streamCacheManager.abandonTranscode(file, writer)
	}
}
