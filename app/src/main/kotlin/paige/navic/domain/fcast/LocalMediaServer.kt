/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.fcast

import android.content.Context
import android.util.Log
import androidx.core.net.toUri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import paige.navic.database.dao.SongDao
import paige.navic.domain.manager.runtime.StorageManager
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections

class LocalMediaServer(
	private val context: Context,
	private val songDao: SongDao,
	private val storageManager: StorageManager
) {
	private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
	private var serverSocket: ServerSocket? = null
	private var serverPort: Int = 0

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

	fun getLocalIpAddress(): String? {
		runCatching {
			val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
			for (intf in interfaces) {
				val addrs = Collections.list(intf.inetAddresses)
				for (addr in addrs) {
					if (!addr.isLoopbackAddress && addr is Inet4Address) {
						val ip = addr.hostAddress
						if (ip != null && !ip.startsWith("127.")) {
							return ip
						}
					}
				}
			}
		}
		return null
	}

	fun getStreamUrl(songId: String): String? {
		val port = start()
		if (port <= 0) return null
		val ip = getLocalIpAddress() ?: return null
		return "http://$ip:$port/stream?id=$songId"
	}

	fun getCoverUrl(coverId: String): String? {
		val port = start()
		if (port <= 0) return null
		val ip = getLocalIpAddress() ?: return null
		return "http://$ip:$port/cover?id=$coverId"
	}

	private suspend fun handleConnection(socket: Socket) {
		runCatching {
			socket.use { s ->
				s.soTimeout = 10000
				val reader = BufferedReader(InputStreamReader(s.getInputStream()))
				val output = s.getOutputStream()

				val requestLine = reader.readLine() ?: return
				val parts = requestLine.split(" ")
				if (parts.size < 2) return
				val pathAndQuery = parts[1]

				var rangeHeader: String? = null
				var line: String?
				while (reader.readLine().also { line = it } != null) {
					if (line.isNullOrEmpty() || line == "\r") break
					if (line.startsWith("Range:", ignoreCase = true)) {
						rangeHeader = line.substringAfter(":").trim()
					}
				}

				val path = pathAndQuery.substringBefore("?")
				val query = pathAndQuery.substringAfter("?", "")
				val params = query.split("&").associate {
					val paramParts = it.split("=")
					paramParts.getOrNull(0) to paramParts.getOrNull(1)
				}

				when (path) {
					"/stream" -> handleStream(params["id"], rangeHeader, output)
					"/cover" -> handleCover(params["id"], output)
					else -> "text/plain".writeResponse(
						output,
						"404 Not Found",
						"Not Found".toByteArray()
					)
				}
			}
		}.onFailure { e ->
			Log.w("LocalMediaServer", "Error handling socket request", e)
		}
	}

	private suspend fun handleStream(songId: String?, rangeHeader: String?, output: OutputStream) {
		if (songId.isNullOrEmpty()) {
			"text/plain".writeResponse(output, "400 Bad Request", "Missing id".toByteArray())
			return
		}

		val song = runCatching { songDao.getSongById(songId) }.getOrNull()
		val filePath = song?.filePath ?: run {
			"text/plain".writeResponse(output, "404 Not Found", "Song not found".toByteArray())
			return
		}

		val uri = filePath.toUri()
		val isContentUri = uri.scheme == "content"

		val fileLength: Long = if (isContentUri) {
			runCatching {
				context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize }
			}.getOrNull() ?: -1L
		} else {
			val file = File(filePath)
			if (file.exists()) file.length() else -1L
		}

		if (fileLength <= 0) {
			"text/plain".writeResponse(output, "404 Not Found", "File not found".toByteArray())
			return
		}

		val openStream = {
			if (isContentUri) {
				context.contentResolver.openInputStream(uri)
			} else {
				FileInputStream(File(filePath))
			}
		}

		val mimeType = song.mimeType ?: "audio/mpeg"

		if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
			val ranges = rangeHeader.removePrefix("bytes=").split("-")
			val start = ranges.getOrNull(0)?.toLongOrNull() ?: 0L
			val end = ranges.getOrNull(1)?.toLongOrNull() ?: (fileLength - 1)
			val contentLength = (end - start + 1).coerceAtLeast(0L)

			val headers = "HTTP/1.1 206 Partial Content\r\n" +
				"Content-Type: $mimeType\r\n" +
				"Content-Length: $contentLength\r\n" +
				"Content-Range: bytes $start-$end/$fileLength\r\n" +
				"Accept-Ranges: bytes\r\n" +
				"Connection: close\r\n\r\n"
			withContext(Dispatchers.IO) {
				output.write(headers.toByteArray())
			}

			openStream()?.use { stream ->
				stream.skip(start)
				val buffer = ByteArray(16384)
				var remaining = contentLength
				while (remaining > 0) {
					val read = stream.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
					if (read == -1) break
					output.write(buffer, 0, read)
					remaining -= read
				}
			}
		} else {
			val headers = "HTTP/1.1 200 OK\r\n" +
				"Content-Type: $mimeType\r\n" +
				"Content-Length: $fileLength\r\n" +
				"Accept-Ranges: bytes\r\n" +
				"Connection: close\r\n\r\n"
			withContext(Dispatchers.IO) {
				output.write(headers.toByteArray())
			}

			openStream()?.use { stream ->
				val buffer = ByteArray(16384)
				var read: Int
				while (stream.read(buffer).also { read = it } != -1) {
					output.write(buffer, 0, read)
				}
			}
		}
	}

	private fun handleCover(coverId: String?, output: OutputStream) {
		if (coverId.isNullOrEmpty()) {
			"text/plain".writeResponse(output, "400 Bad Request", "Missing id".toByteArray())
			return
		}

		val coverDir = storageManager.musikrCoverDir()
		val coverFile = if (coverId.startsWith("mcs:")) {
			coverDir.resolve(coverId.removePrefix("mcs:"))
		} else {
			coverDir.listFiles()?.firstOrNull { it.name.startsWith(coverId) }
		}

		if (coverFile == null || !coverFile.exists()) {
			"text/plain".writeResponse(output, "404 Not Found", "Cover not found".toByteArray())
			return
		}

		val fileLength = coverFile.length()
		val mimeType = if (coverFile.extension == "png") "image/png" else "image/jpeg"

		val headers = "HTTP/1.1 200 OK\r\n" +
			"Content-Type: $mimeType\r\n" +
			"Content-Length: $fileLength\r\n" +
			"Connection: close\r\n\r\n"
		output.write(headers.toByteArray())

		FileInputStream(coverFile).use { fis ->
			val buffer = ByteArray(16384)
			var read: Int
			while (fis.read(buffer).also { read = it } != -1) {
				output.write(buffer, 0, read)
			}
		}
	}

	private fun String.writeResponse(output: OutputStream, status: String, body: ByteArray) {
		val headers = "HTTP/1.1 $status\r\n" +
			"Content-Type: ${this}\r\n" +
			"Content-Length: ${body.size}\r\n" +
			"Connection: close\r\n\r\n"
		output.write(headers.toByteArray())
		output.write(body)
	}
}
