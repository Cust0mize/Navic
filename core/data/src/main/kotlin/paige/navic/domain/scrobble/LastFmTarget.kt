/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.scrobble

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Parameters
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import paige.navic.preferences.PreferenceManager

class LastFmTarget(
	private val preferenceManager: PreferenceManager
) : ScrobbleTarget {
	override val id: String
		get() = ID

	private val client = HttpClient(OkHttp) {
		install(HttpTimeout) {
			requestTimeoutMillis = 20_000
			connectTimeoutMillis = 20_000
			socketTimeoutMillis = 20_000
		}
	}
	private val json = Json { ignoreUnknownKeys = true }

	private val apiKey: String
		get() = preferenceManager.lastFmApiKey
	private val apiSecret: String
		get() = preferenceManager.lastFmApiSecret

	override val isConfigured: Boolean
		get() = apiKey.isNotBlank() &&
			apiSecret.isNotBlank() &&
			preferenceManager.lastFmSessionKey.isNotBlank()

	override suspend fun submitNowPlaying(listen: ScrobbleListen) {
		call("track.updateNowPlaying", listenParams(listen))
	}

	override suspend fun submitListens(listens: List<ScrobbleListen>) {
		listens.chunked(MAX_BATCH_SIZE).forEach { batch ->
			val params = buildMap {
				batch.forEachIndexed { index, listen ->
					put("artist[$index]", listen.artist)
					put("track[$index]", listen.track)
					put("timestamp[$index]", listen.listenedAt.toString())
				}
			}
			call("track.scrobble", params)
		}
	}

	override suspend fun setLoved(listen: ScrobbleListen, loved: Boolean) {
		call(if (loved) "track.love" else "track.unlove", listenParams(listen))
	}

	suspend fun requestToken(): String {
		requireCredentials()
		return call("auth.getToken", emptyMap()).string("token")
			?: error("last.fm did not return a token")
	}

	suspend fun requestSession(token: String): String {
		requireCredentials()
		val session = call("auth.getSession", mapOf("token" to token))["session"]?.jsonObject
			?: error("last.fm did not return a session")
		val name = session.string("name") ?: error("last.fm session has no username")
		preferenceManager.lastFmSessionKey = session.string("key")
			?: error("last.fm session has no key")
		preferenceManager.lastFmUsername = name
		return name
	}

	private fun requireCredentials() = check(apiKey.isNotBlank() && apiSecret.isNotBlank()) {
		"last.fm api key/secret are missing"
	}

	private fun listenParams(listen: ScrobbleListen) = buildMap {
		put("artist", listen.artist)
		put("track", listen.track)
		listen.album?.takeIf { it.isNotBlank() }?.let { put("album", it) }
	}

	private suspend fun call(method: String, params: Map<String, String>): JsonObject {
		val sessionKey = if (method.startsWith("auth.")) {
			null
		} else {
			preferenceManager.lastFmSessionKey.takeIf { it.isNotBlank() }
		}
		val unsigned = buildMap {
			putAll(params)
			put("api_key", apiKey)
			put("method", method)
			sessionKey?.let { put("sk", it) }
		}
		val signed = buildMap {
			putAll(unsigned)
			put("api_sig", LastFmSigner.signature(unsigned, apiSecret))
			put("format", "json")
		}
		val body = client.post(ENDPOINT) {
			contentType(ContentType.Application.FormUrlEncoded)
			setBody(
				FormDataContent(
					Parameters.build {
						signed.forEach { (key, value) -> append(key, value) }
					}
				)
			)
		}.bodyAsText()
		val response = json.parseToJsonElement(body).jsonObject
		val error = response.string("error")
		if (error != null) {
			throw IllegalStateException(
				"last.fm $method failed: $error ${response.string("message").orEmpty()}"
			)
		}
		return response
	}

	private fun JsonObject.string(key: String): String? =
		this[key]?.jsonPrimitive?.contentOrNull

	companion object {
		const val ID = "lastfm"
		private const val ENDPOINT = "https://ws.audioscrobbler.com/2.0/"
		private const val MAX_BATCH_SIZE = 50
	}
}
