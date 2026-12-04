/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.repository

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import com.russhwolf.settings.Settings
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.accept
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import org.mozilla.universalchardet.ReaderFactory
import org.oxycblt.musikr.metadata.LyricsReader
import paige.navic.core.common.util.Logger
import paige.navic.database.dao.LyricDao
import paige.navic.database.dao.SongDao
import paige.navic.database.entity.LyricEntity
import paige.navic.database.mapper.toDomainModel
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.isLocal
import paige.navic.domain.model.DomainSong
import paige.navic.domain.model.lyrics.LyricsConfig
import paige.navic.domain.model.lyrics.LyricsLine
import paige.navic.domain.model.lyrics.LyricsProvider
import paige.navic.domain.model.lyrics.LyricsResult
import paige.navic.domain.parser.LyricsContentParser
import java.io.File
import kotlin.time.Duration.Companion.milliseconds

class LyricsRepository(
	private val context: Context,
	private val lyricDao: LyricDao,
	private val songDao: SongDao,
	private val settings: Settings,
	private val sessionManager: SessionManager,
	private val okHttpClient: OkHttpClient
) {
	private val client = HttpClient(OkHttp) {
		install(HttpTimeout) {
			requestTimeoutMillis = 40000
			connectTimeoutMillis = 40000
			socketTimeoutMillis = 40000
		}

		engine {
			preconfigured = okHttpClient
		}
	}
	private val json = Json { ignoreUnknownKeys = true }

	// regex for finding parenthesis as they are often for crediting producers which can make lrclib
	// miss a search. example "songTitle (prod. producer123)"
	private companion object {
		val PARENTHETICAL = Regex("""\([^)]*\)""")
		val REPEATED_WHITESPACE = Regex("""\s+""")
	}

	private fun getConfig(): LyricsConfig {
		try {
			val raw = settings.getStringOrNull(LyricsConfig.KEY)
				?: return LyricsConfig.Default
			val config: LyricsConfig = json.decodeFromString(raw)
			return config.takeIf { it.version == LyricsConfig.VERSION }
				?: LyricsConfig.Default
		} catch (ex: Exception) {
			Logger.w("LyricsRepository", "failed to load config", ex)
			return LyricsConfig.Default
		}
	}

	suspend fun fetchLyrics(songId: String): LyricsResult? {
		val song = songDao.getSongById(songId)?.toDomainModel() ?: return null
		val isLocal = sessionManager.isLocal()

		if (isLocal) {
			try {
				readSidecarLyrics(song)?.let { raw ->
					val parsed = LyricsContentParser.parse(raw)
					if (!parsed.isNullOrEmpty()) {
						return LyricsResult(
							lines = parsed,
							providerName = "Local file",
							rawContent = raw
						)
					}
				}
			} catch (ex: Exception) {
				Logger.w("LyricsRepository", "failed reading lyrics file", ex)
			}
		}

		try {
			val cached = lyricDao.getLyrics(songId)
			if (cached != null) {
				val parsed = LyricsContentParser.parse(cached.rawContent)
				if (!parsed.isNullOrEmpty()) return LyricsResult(
					lines = parsed,
					providerName = cached.providerName,
					rawContent = cached.rawContent
				)
			}
		} catch (ex: Exception) {
			Logger.w("LyricsRepository", "failed getting cached lyrics", ex)
		}

		if (isLocal) {
			try {
				readEmbeddedLyrics(song)?.let { raw ->
					val parsed = LyricsContentParser.parse(raw)
					if (!parsed.isNullOrEmpty()) {
						try {
							lyricDao.insertLyrics(
								LyricEntity(
									songId = songId,
									rawContent = raw,
									providerName = "Embedded"
								)
							)
						} catch (e: Exception) {
							Logger.e("LyricsRepository", "Failed to cache embedded lyrics", e)
						}
						return LyricsResult(
							lines = parsed,
							providerName = "Embedded",
							rawContent = raw
						)
					}
				}
			} catch (ex: Exception) {
				Logger.w("LyricsRepository", "failed reading embedded lyrics", ex)
			}
		}

		val currentConfig = getConfig()
		for ((id) in currentConfig.providers.filter { it.enabled }) {
			try {
				var rawContentToCache: String? = null

				val parsedLyrics = when (id) {
					LyricsProvider.Id.LYRICS_PLUS -> {
						val raw = fetchRawLyricsPlus(song, currentConfig)
						rawContentToCache = raw
						raw?.let { LyricsContentParser.parse(it) }
					}

					LyricsProvider.Id.LRCLIB -> {
						val raw = fetchRawLrcLib(song, currentConfig)
						rawContentToCache = raw
						raw?.let { LyricsContentParser.parse(it) }
					}

					LyricsProvider.Id.SERVER_PROVIDED -> {
						val subsonicLyrics = sessionManager.server?.getLyrics(song.id)

						val lines = subsonicLyrics?.lines?.flatMap { line ->
							if (!subsonicLyrics.synced && line.text.contains("\n")) {
								line.text.lineSequence()
									.filter { it.isNotBlank() }
									.map { LyricsLine(time = null, text = it.trim()) }
									.toList()
							} else {
								val time =
									if (subsonicLyrics.synced) line.startMillis?.milliseconds else null
								listOf(LyricsLine(time = time, text = line.text))
							}
						}

						if (!lines.isNullOrEmpty()) {
							rawContentToCache = lines.joinToString("\n") { l ->
								val t = l.time
								if (t != null) {
									val m = t.inWholeMinutes.toString().padStart(2, '0')
									val s = (t.inWholeSeconds % 60).toString().padStart(2, '0')
									val ms = ((t.inWholeMilliseconds % 1000) / 10).toString()
										.padStart(2, '0')
									"[$m:$s.$ms]${l.text}"
								} else l.text
							}
						}
						lines
					}
				}

				if (!parsedLyrics.isNullOrEmpty()) {
					try {
						rawContentToCache?.let { content ->
							val entity = LyricEntity(
								songId = song.id,
								providerName = id.name,
								rawContent = content
							)
							lyricDao.insertLyrics(entity)
						}
					} catch (e: Exception) {
						Logger.e("LyricRepository", "Failed to cache lyrics for ${song.title}", e)
					}
					return LyricsResult(
						lines = parsedLyrics,
						providerName = id.name,
						rawContent = rawContentToCache
					)
				}
			} catch (e: Exception) {
				Logger.e("LyricRepository", "Provider ${id.name} failed!", e)
				continue
			}
		}
		return null
	}

	private suspend fun readSidecarLyrics(song: DomainSong): String? {
		val filePath = song.filePath ?: return null
		return withContext(Dispatchers.IO) {
			val uri = filePath.toUri()
			if (uri.scheme == "file") {
				val path = uri.path ?: return@withContext null
				readSidecarFile(File(path).parentFile, File(path).name)
			} else {
				readSidecarUri(uri)
			}
		}
	}

	private suspend fun readEmbeddedLyrics(song: DomainSong): String? {
		val filePath = song.filePath ?: return null
		return LyricsReader.read(context, filePath.toUri(), song.mimeType)
	}

	private fun readSidecarFile(directory: File?, fileName: String): String? {
		if (directory == null) return null
		val base = fileName.substringBeforeLast('.', fileName)
		return listOf("$base.lrc", "$fileName.lrc")
			.map { directory.resolve(it) }
			.firstOrNull { it.isFile && it.canRead() }
			?.readBytes()
			?.let {
				ReaderFactory.createBufferedReader(it).readText()
			}
	}

	private fun readSidecarUri(uri: Uri): String? = runCatching {
		val treeUri = DocumentsContract.buildTreeDocumentUri(
			uri.authority ?: return@runCatching null,
			DocumentsContract.getTreeDocumentId(uri)
		)
		val documentId = DocumentsContract.getDocumentId(uri)
		val slash = documentId.lastIndexOf('/')
		val directory = if (slash >= 0) documentId.substring(0, slash + 1) else ""
		val fileName = documentId.substring(slash + 1)
		val base = fileName.substringBeforeLast('.', fileName)
		listOf("$directory$base.lrc", "$directory$fileName.lrc")
			.firstNotNullOfOrNull { siblingId ->
				runCatching {
					val siblingUri =
						DocumentsContract.buildDocumentUriUsingTree(treeUri, siblingId)
					context.contentResolver.openInputStream(siblingUri)?.use { inputStream ->
						inputStream.readBytes().let {
							ReaderFactory.createBufferedReader(it).readText()
						}
					}
				}.getOrNull()
			}
	}.getOrNull()

	private suspend fun fetchRawLrcLib(song: DomainSong, config: LyricsConfig): String? {
		return try {
			val response = client.get(config.lrcLibBaseUrl) {
				// using /api/search with q param to search for lyrics more loosely, finds lyrics
				// more consistently because of how one may tag their music. Also looking at how i.e
				// navidrome tags albumless songs with [Unknown Album] which will never find a result
				parameter("q", "${song.title.withoutParentheticals()} ${song.artistName}")
				accept(ContentType.Application.Json)
			}
			if (!response.status.isSuccess()) {
				throw Exception("unsuccessful status code ${response.status.value}")
			}

			// lrclib returns up to 20 results in the form of a json object, select the first one
			// with synced lyrics, or first one with unsynced lyrics if none have any synced. Better
			// matching can be added further to then look for songs that do have a similar album or
			// duration though first result should be fine?
			val results = json.parseToJsonElement(response.bodyAsText()).jsonArray
			val match = results.firstOrNull { it.lyricsOrNull("syncedLyrics") != null }
				?: results.firstOrNull { it.lyricsOrNull("plainLyrics") != null }

			match?.toString()
		} catch (ex: Exception) {
			Logger.w(
				"LyricsRepository",
				"failed fetching from lrclib",
				ex
			)
			null
		}
	}

	private fun JsonElement.lyricsOrNull(key: String): String? =
		jsonObject[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

	// remove parts of song title as defined by regex PARENTHETICAL
	private fun String.withoutParentheticals(): String =
		replace(PARENTHETICAL, " ")
			.replace(REPEATED_WHITESPACE, " ")
			.trim()
			.ifEmpty { this }

	private suspend fun fetchRawLyricsPlus(song: DomainSong, config: LyricsConfig): String? =
		coroutineScope {
			val resultChannel = Channel<String>(Channel.UNLIMITED)
			val jobs = config.lyricsPlusMirrors.map { baseUrl ->
				launch {
					try {
						val response = client.get("$baseUrl/v2/lyrics/get") {
							parameter("title", song.title)
							parameter("artist", song.artistName)
							parameter("album", song.albumTitle)
							parameter("duration", song.duration)
							accept(ContentType.Application.Json)
						}
						if (response.status.isSuccess()) {
							resultChannel.send(response.bodyAsText())
						} else {
							throw Exception("unsuccessful status code ${response.status.value}")
						}
					} catch (ex: Exception) {
						Logger.w("LyricsRepository", "failed fetching from provider $baseUrl", ex)
					}
				}
			}

			launch {
				jobs.joinAll()
				resultChannel.close()
			}

			val result = resultChannel.receiveCatching().getOrNull()
			jobs.forEach { it.cancel() }
			result
		}
}
