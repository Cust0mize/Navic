/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.scrobble

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import paige.navic.core.common.util.Logger
import paige.navic.preferences.DEFAULT_LISTENBRAINZ_URL
import paige.navic.preferences.PreferenceManager

class ListenBrainzTarget(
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

	override val isConfigured: Boolean
		get() = preferenceManager.listenBrainzToken.isNotBlank()

	override suspend fun submitNowPlaying(listen: ScrobbleListen) {
		submit("playing_now", listOf(listen), withTimestamp = false)
	}

	override suspend fun submitListens(listens: List<ScrobbleListen>) {
		listens.chunked(MAX_BATCH_SIZE).forEach { batch ->
			submit(if (batch.size == 1) "single" else "import", batch, withTimestamp = true)
		}
	}

	override suspend fun setLoved(listen: ScrobbleListen, loved: Boolean) {
		val mbid = listen.musicBrainzId ?: lookupRecordingMbid(listen)
		if (mbid.isNullOrBlank()) {
			Logger.w(
				"ListenBrainzTarget",
				"no musicbrainz id for ${listen.artist} - ${listen.track}, skipping love"
			)
			return
		}
		val body = buildJsonObject {
			put("recording_mbid", mbid)
			put("score", if (loved) 1 else 0)
		}
		val response = client.post("${endpoint()}/feedback/recording-feedback") {
			header("Authorization", "Token ${token()}")
			contentType(ContentType.Application.Json)
			setBody(json.encodeToString(JsonObject.serializer(), body))
		}
		check(response.status.isSuccess()) {
			"listenbrainz feedback failed: ${response.status}"
		}
	}

	suspend fun validateToken(token: String): String? {
		val response = client.get("${endpoint()}/validate-token") {
			header("Authorization", "Token $token")
		}
		if (!response.status.isSuccess()) return null
		val body = json.parseToJsonElement(response.bodyAsText()).jsonObject
		if (body["valid"]?.jsonPrimitive?.contentOrNull != "true") return null
		return body["user_name"]?.jsonPrimitive?.contentOrNull
	}

	private suspend fun submit(
		listenType: String,
		listens: List<ScrobbleListen>,
		withTimestamp: Boolean
	) {
		val body = buildJsonObject {
			put("listen_type", listenType)
			put(
				"payload",
				buildJsonArray {
					listens.forEach { listen ->
						add(
							buildJsonObject {
								if (withTimestamp) put("listened_at", listen.listenedAt)
								put(
									"track_metadata",
									buildJsonObject {
										put("artist_name", listen.artist)
										put("track_name", listen.track)
										listen.album?.takeIf { it.isNotBlank() }
											?.let { put("release_name", it) }
									}
								)
							}
						)
					}
				}
			)
		}
		val response = client.post("${endpoint()}/submit-listens") {
			header("Authorization", "Token ${token()}")
			contentType(ContentType.Application.Json)
			setBody(json.encodeToString(JsonObject.serializer(), body))
		}
		check(response.status.isSuccess()) {
			"listenbrainz submit failed: ${response.status}"
		}
	}

	private suspend fun lookupRecordingMbid(listen: ScrobbleListen): String? {
		val response = client.get("${endpoint()}/metadata/lookup") {
			header("Authorization", "Token ${token()}")
			parameter("artist_name", listen.artist)
			parameter("recording_name", listen.track)
		}
		if (!response.status.isSuccess()) return null
		return json.parseToJsonElement(response.bodyAsText())
			.jsonObject["recording_mbid"]
			?.jsonPrimitive
			?.contentOrNull
			?.takeIf { it.isNotBlank() }
	}

	private fun endpoint(): String {
		val base = preferenceManager.listenBrainzUrl.trim()
			.ifBlank { DEFAULT_LISTENBRAINZ_URL }
			.trimEnd('/')
		return "$base/1"
	}

	private fun token(): String =
		preferenceManager.listenBrainzToken.takeIf { it.isNotBlank() }
			?: error("listenbrainz token is missing")

	companion object {
		const val ID = "listenbrainz"
		private const val MAX_BATCH_SIZE = 1000
	}
}
