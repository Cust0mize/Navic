/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.fcast

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import paige.navic.database.dao.SongDao
import paige.navic.domain.manager.session.DownloadManager
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.connectivity.ConnectivityManager
import paige.navic.domain.manager.session.supportsFeature
import paige.navic.domain.server.ServerFeature
import paige.navic.playback.exoplayer.impl.cache.NavicDataSource
import paige.navic.playback.exoplayer.impl.cache.NavicDataSource.Companion.buildSongUri
import paige.navic.playback.exoplayer.impl.cache.StreamCacheManager
import paige.navic.preferences.PreferenceManager
import paige.navic.util.imageContentType
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.Collections

@OptIn(UnstableApi::class)
class LocalMediaServer(
	private val songDao: SongDao,
	private val downloadManager: DownloadManager,
	private val streamCacheManager: StreamCacheManager,
	private val preferenceManager: PreferenceManager,
	private val connectivityManager: ConnectivityManager,
	private val sessionManager: SessionManager,
	private val navicDataSourceFactory: NavicDataSource.NavicDataSourceFactory,
	private val upstreamFactoryProvider: () -> DataSource.Factory
) {
	private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
	private var serverSocket: ServerSocket? = null
	private var serverPort: Int = 0

	@Volatile
	private var allowedRadioUrl: String? = null

	@Synchronized
	fun start(): Int {
		if (serverSocket != null && !serverSocket!!.isClosed) return serverPort

		runCatching {
			val ss = ServerSocket(0)
			serverPort = ss.localPort
			serverSocket = ss

			scope.launch {
				while (serverSocket?.isClosed == false) {
					runCatching {
						val socket = ss.accept()
						launch { handleConnection(socket) }
					}
				}
			}
			Log.i("LocalMediaServer", "Local media server started on port $serverPort")
		}.onFailure { e ->
			Log.e("LocalMediaServer", "Failed to start local media server", e)
		}

		return serverPort
	}

	@Synchronized
	fun stop() {
		runCatching {
			serverSocket?.close()
			serverSocket = null
		}
	}

	fun getStreamUrl(songId: String, preferredHost: String? = null): String? {
		val port = start()
		if (port <= 0) return null
		val ip = preferredHost ?: getLocalIpAddress() ?: return null
		return buildUrl(ip, port, "stream", "id=${Uri.encode(songId)}")
	}

	fun getRadioUrl(radioUrl: String, preferredHost: String? = null): String? {
		val port = start()
		if (port <= 0) return null
		val ip = preferredHost ?: getLocalIpAddress() ?: return null
		allowedRadioUrl = radioUrl
		return buildUrl(ip, port, endpoint = "radio", params = "url=${Uri.encode(radioUrl)}")
	}

	fun getCoverUrl(coverId: String, preferredHost: String? = null): String? {
		val port = start()
		if (port <= 0) return null
		val ip = preferredHost ?: getLocalIpAddress() ?: return null
		return buildUrl(ip, port, endpoint = "cover", params = "url=${Uri.encode(coverId)}")
	}

	fun getLocalIpAddress(): String? =
		connectivityManager.localIpv4Address() ?: scanLocalIpv4Address()

	private fun scanLocalIpv4Address(): String? {
		runCatching {
			val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
			for (networkInterface in interfaces) {
				val addresses = Collections.list(networkInterface.inetAddresses)
				for (address in addresses) {
					if (!address.isLoopbackAddress && address is Inet4Address) {
						val ip = address.hostAddress
						if (ip != null && !ip.startsWith("127.")) return ip
					}
				}
			}
		}
		return null
	}

	fun getDirectCoverUrl(coverId: String): String? =
		runCatching { sessionManager.getCoverArtUrl(coverId) }.getOrNull()
			?.takeIf(::isValidHttpUrl)

	suspend fun getDirectStreamUrl(songId: String): String? {
		val (bitrateKbps, format) =
			NavicDataSource.getCurrentQuality(preferenceManager, connectivityManager)
		return runCatching {
			sessionManager.provider.getPlaybackStream(songId, bitrateKbps, format).url
		}.getOrNull()?.takeIf(::isValidHttpUrl)
	}

	private suspend fun handleConnection(socket: Socket) {
		runCatching {
			socket.use { s ->
				s.soTimeout = 10_000
				val reader = BufferedReader(InputStreamReader(s.getInputStream()))
				val request = reader.readRequest() ?: return
				val response = Response(s.getOutputStream())

				when (request.path) {
					"/stream" -> handleStream(request.param("id"), request.range, response)
					"/radio" -> handleRadio(request.param("url"), request.range, response)
					"/cover" -> handleCover(request.param("id"), response)
					else -> response.notFound("Not Found")
				}
			}
		}.onFailure { e ->
			logServeFailure("Error handling socket request", e)
		}
	}

	private fun BufferedReader.readRequest(): HttpRequest? {
		val requestLine = readLine() ?: return null
		val parts = requestLine.split(" ")
		if (parts.size < 2) return null

		val pathAndQuery = parts[1]
		var rangeHeader: String? = null
		while (true) {
			val line = readLine() ?: break
			if (line.isEmpty() || line == "\r") break
			if (line.startsWith("Range:", ignoreCase = true)) {
				rangeHeader = line.substringAfter(":").trim()
			}
		}

		val query = pathAndQuery.substringAfter("?", "")
			.split("&")
			.filter { "=" in it }
			.associate {
				it.substringBefore("=") to Uri.decode(it.substringAfter("=", ""))
			}

		return HttpRequest(
			path = pathAndQuery.substringBefore("?"),
			query = query,
			range = parseRange(rangeHeader)
		)
	}

	private suspend fun handleStream(songId: String?, range: ByteRange?, response: Response) {
		if (songId.isNullOrEmpty()) return response.badRequest("Missing id")

		val song = runCatching { songDao.getSongById(songId) }.getOrNull()
		val mimeType = song?.mimeType ?: "audio/mpeg"

		val downloaded = runCatching { downloadManager.getDownloadedFilePath(songId) }.getOrNull()
		if (downloaded != null) return serveFile(File(downloaded), range, mimeType, response)

		val (bitrateKbps, format) =
			NavicDataSource.getCurrentQuality(preferenceManager, connectivityManager)
		val transcodeRequested = bitrateKbps > 0 || format != null
		val cachedTranscode = if (transcodeRequested) {
			streamCacheManager.transcodeFileFor(songId, bitrateKbps, format)
				.takeIf { it.exists() }
		} else {
			null
		}
		if (cachedTranscode != null) {
			return serveFile(cachedTranscode, range, mimeType, response)
		}

		val durationSeconds = song?.duration?.inWholeSeconds ?: 0L
		val estimatedLength = if (bitrateKbps > 0 && durationSeconds > 0) {
			durationSeconds * bitrateKbps * 125L
		} else {
			null
		}
		val useTimeOffset = durationSeconds > 0 &&
			transcodeRequested &&
			sessionManager.supportsFeature(ServerFeature.TRANSCODE_OFFSET)

		if (useTimeOffset) {
			serveTranscode(songId, range, mimeType, durationSeconds, estimatedLength, response)
		} else {
			serveSource(
				source = navicDataSourceFactory.createDataSource(),
				dataSpec = songId.buildSongUri().dataSpec(range),
				range = range,
				fallbackMime = mimeType,
				response = response,
				failureMessage = "Failed to serve datasource",
				failureBody = "Unable to open stream"
			)
		}
	}

	private fun handleRadio(radioUrl: String?, range: ByteRange?, response: Response) {
		val radioUri = radioUrl?.toUri()
		if (radioUri == null || radioUri.scheme !in setOf("http", "https")) {
			return response.badRequest("Invalid url")
		}
		if (radioUrl != allowedRadioUrl) {
			return response.forbidden("Not allowed")
		}

		serveSource(
			source = upstreamFactoryProvider().createDataSource(),
			dataSpec = radioUri.dataSpec(range),
			range = range,
			fallbackMime = "audio/mpeg",
			response = response,
			failureMessage = "Failed to proxy radio stream",
			failureBody = "Unable to open radio"
		)
	}

	private fun serveFile(file: File, range: ByteRange?, mimeType: String, response: Response) {
		val total = file.length()
		if (total <= 0L) return response.notFound("File not found")

		serveSource(
			source = FileDataSource(),
			dataSpec = Uri.fromFile(file).dataSpec(range),
			range = range,
			fallbackMime = mimeType,
			response = response,
			failureMessage = "Failed to serve file",
			failureBody = "Unable to open file",
			totalLength = total
		)
	}

	private fun Uri.dataSpec(range: ByteRange?): DataSpec {
		val start = (range?.start ?: 0L).coerceAtLeast(0L)
		val length = range?.end?.let { (it - start + 1).coerceAtLeast(0L) }
		return DataSpec.Builder()
			.setUri(this)
			.setPosition(start)
			.setLength(length ?: C.LENGTH_UNSET.toLong())
			.build()
	}

	/**
	 * streams a source that may not report a total length
	 */
	private fun serveSource(
		source: DataSource,
		dataSpec: DataSpec,
		range: ByteRange?,
		fallbackMime: String,
		response: Response,
		failureMessage: String,
		failureBody: String,
		totalLength: Long? = null
	) {
		val start = dataSpec.position
		response.serve(
			failureMessage,
			onFailure = {
				if (start > 0L) response.rangeNotSatisfiable(totalLength) else response.serverError(
					failureBody
				)
			}
		) {
			source.useSource {
				if (totalLength != null && start >= totalLength) {
					response.rangeNotSatisfiable(totalLength)
					return@useSource
				}

				val openedLength = source.open(dataSpec)
				if (openedLength == C.LENGTH_UNSET.toLong() && start > 0L) {
					response.rangeNotSatisfiable(null)
					return@useSource
				}

				val contentType = source.contentType(fallbackMime)
				if (openedLength == C.LENGTH_UNSET.toLong()) {
					response.begin("200 OK", contentType, null, null)
					response.stream(source, null)
				} else {
					response.begin(
						status = if (range != null) "206 Partial Content" else "200 OK",
						mimeType = contentType,
						contentLength = openedLength,
						contentRange = range?.let {
							val end = start + openedLength - 1
							if (totalLength != null) "bytes $start-$end/$totalLength"
							else "bytes $start-$end/*"
						}
					)
					response.stream(source, openedLength)
				}
			}
		}
	}

	private fun serveTranscode(
		songId: String,
		range: ByteRange?,
		mimeType: String,
		durationSeconds: Long,
		estimatedLength: Long?,
		response: Response
	) {
		val start = (range?.start ?: 0L).coerceAtLeast(0L)
		val requestedEnd = range?.end

		if (start > 0L) {
			if (estimatedLength == null || estimatedLength <= 0L) {
				return response.rangeNotSatisfiable(null)
			}
			val offsetSeconds =
				((start.toDouble() / estimatedLength) * durationSeconds)
					.toInt()
					.coerceIn(1, durationSeconds.toInt())
			val end = (requestedEnd ?: (estimatedLength - 1)).coerceAtMost(estimatedLength - 1)
			if (end < start) return response.rangeNotSatisfiable(estimatedLength)

			val uri = songId.buildSongUri().buildUpon()
				.appendQueryParameter(NavicDataSource.PARAM_TRANSCODE, "1")
				.appendQueryParameter(NavicDataSource.PARAM_TIME_OFFSET, offsetSeconds.toString())
				.build()
			val length = end - start + 1

			response.serve(
				"Failed to serve transcode range",
				onFailure = { response.rangeNotSatisfiable(estimatedLength) }
			) {
				navicDataSourceFactory.createDataSource().useSource { source ->
					source.open(
						DataSpec.Builder()
							.setUri(uri)
							.setPosition(0L)
							.setLength(C.LENGTH_UNSET.toLong())
							.build()
					)
					response.begin(
						status = "206 Partial Content",
						mimeType = source.contentType(mimeType),
						contentLength = length,
						contentRange = "bytes $start-$end/$estimatedLength"
					)
					response.stream(source, length)
				}
			}
			return
		}

		val uri = songId.buildSongUri().buildUpon()
			.appendQueryParameter(NavicDataSource.PARAM_TRANSCODE, "1")
			.appendQueryParameter(NavicDataSource.PARAM_TIME_OFFSET, "0")
			.build()

		response.serve(
			"Failed to serve transcode",
			onFailure = { response.serverError("Unable to open transcode") }
		) {
			navicDataSourceFactory.createDataSource().useSource { source ->
				val openedLength = source.open(
					DataSpec.Builder()
						.setUri(uri)
						.setPosition(0L)
						.setLength(C.LENGTH_UNSET.toLong())
						.build()
				)
				val total = when {
					openedLength != C.LENGTH_UNSET.toLong() && openedLength > 0L -> openedLength
					else -> estimatedLength
				}
				val contentType = source.contentType(mimeType)

				if (total == null) {
					response.begin("200 OK", contentType, null, null)
					response.stream(source, null)
				} else {
					val end = (requestedEnd ?: (total - 1)).coerceAtMost(total - 1)
					val length = end + 1
					response.begin(
						status = if (range != null) "206 Partial Content" else "200 OK",
						mimeType = contentType,
						contentLength = length,
						contentRange = range?.let { "bytes 0-$end/$total" }
					)
					response.stream(source, length)
				}
			}
		}
	}

	private suspend fun handleCover(coverId: String?, response: Response) {
		if (coverId.isNullOrEmpty()) return response.badRequest("Missing id")

		val bytes = runCatching {
			sessionManager.provider.getCoverArt(
				coverId,
				size = preferenceManager.coverArtQuality.value.toString()
			)
		}.getOrNull()
		if (bytes == null || bytes.isEmpty()) return response.notFound("Cover not found")

		response.send(
			status = "200 OK",
			mimeType = bytes.imageContentType()?.toString() ?: "image/jpeg",
			body = bytes
		)
	}

	private fun DataSource.contentType(fallback: String): String {
		val header = responseHeaders.entries
			.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
			?.value
			?.firstOrNull()
			?.substringBefore(";")
			?.trim()
		return header?.takeIf { it.isNotEmpty() } ?: fallback
	}

	// a receiver closing a range request is normal
	private fun logServeFailure(message: String, e: Throwable) {
		if (e !is SocketException) Log.w("LocalMediaServer", message, e)
	}

	private fun parseRange(header: String?): ByteRange? {
		if (header == null) return null
		val value = header.substringAfter("bytes=", "").trim()
		if (value.isEmpty()) return null
		val parts = value.split("-", limit = 2)
		val start = parts.getOrNull(0)?.toLongOrNull() ?: return null
		val end = parts.getOrNull(1)?.toLongOrNull()
		if (end != null && end < start) return null
		return ByteRange(start, end)
	}

	private inline fun <T> DataSource.useSource(block: (DataSource) -> T): T =
		try {
			block(this)
		} finally {
			runCatching { close() }
		}

	private inner class Response(private val output: OutputStream) {
		private var started = false

		fun begin(status: String, mimeType: String, contentLength: Long?, contentRange: String?) {
			if (started) return
			val headers = buildString {
				append("HTTP/1.1 $status\r\n")
				append("Content-Type: $mimeType\r\n")
				if (contentLength != null) append("Content-Length: $contentLength\r\n")
				if (contentRange != null) append("Content-Range: $contentRange\r\n")
				append("Accept-Ranges: bytes\r\n")
				append("Connection: close\r\n\r\n")
			}
			output.write(headers.toByteArray())
			started = true
		}

		fun send(status: String, mimeType: String, body: ByteArray) {
			begin(status, mimeType, body.size.toLong(), null)
			output.write(body)
		}

		fun error(status: String, message: String) =
			send(status, "text/plain", message.toByteArray())

		fun badRequest(message: String) = error("400 Bad Request", message)
		fun forbidden(message: String) = error("403 Forbidden", message)
		fun notFound(message: String) = error("404 Not Found", message)
		fun serverError(message: String) = error("500 Internal Server Error", message)

		fun rangeNotSatisfiable(total: Long?) {
			begin(
				status = "416 Range Not Satisfiable",
				mimeType = "text/plain",
				contentLength = 0,
				contentRange = total?.let { "bytes */$it" }
			)
		}

		fun stream(source: DataSource, limit: Long?) {
			val buffer = ByteArray(16_384)
			var remaining = limit
			while (true) {
				val toRead = remaining?.let { minOf(buffer.size.toLong(), it).toInt() }
					?: buffer.size
				if (toRead <= 0) break
				val read = source.read(buffer, 0, toRead)
				if (read == -1) break
				if (read > 0) {
					output.write(buffer, 0, read)
					remaining = remaining?.minus(read)
				}
			}
		}

		fun serve(failureMessage: String, onFailure: () -> Unit = {}, block: () -> Unit) {
			try {
				block()
			} catch (e: Exception) {
				logServeFailure(failureMessage, e)
				if (!started) runCatching(onFailure)
			}
		}
	}
}

private class HttpRequest(
	val path: String,
	val query: Map<String, String>,
	val range: ByteRange?
) {
	fun param(name: String): String? = query[name]
}

private data class ByteRange(val start: Long, val end: Long?)

private fun isValidHttpUrl(url: String): Boolean {
	return url.startsWith("http://") || url.startsWith("https://")
}

private fun buildUrl(
	ip: String,
	port: Int,
	endpoint: String,
	params: String
): String = "http://$ip:$port/$endpoint?$params"
