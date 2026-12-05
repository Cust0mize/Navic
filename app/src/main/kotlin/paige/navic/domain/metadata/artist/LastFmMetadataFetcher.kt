/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.metadata.artist

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import paige.navic.core.common.util.Logger
import paige.navic.preferences.PreferenceManager

class LastFmMetadataFetcher(
	private val client: HttpClient,
	private val preferenceManager: PreferenceManager
) : ArtistMetadataFetcher {
	private val json = Json { ignoreUnknownKeys = true }

	private companion object {
		const val TAG = "LastFmMetadataFetcher"
		val PLACEHOLDER_PATTERNS = listOf(
			"2a96cbd8b46e442fc41c2b86b821562f",
			"star.png",
			"default_artist",
			"noimage"
		)
	}

	override suspend fun fetch(artistName: String, musicBrainzId: String?): ArtistMetadataResult? {
		val apiKey = preferenceManager.lastFmApiKey.ifBlank { "29a6e625a5a1f2fa4d762957b98a09eb" }
		return try {
			val response = client.get("https://ws.audioscrobbler.com/2.0/") {
				parameter("method", "artist.getinfo")
				if (!musicBrainzId.isNullOrBlank()) {
					parameter("mbid", musicBrainzId)
				} else {
					parameter("artist", artistName)
				}
				parameter("api_key", apiKey)
				parameter("format", "json")
				parameter("autocorrect", "1")
			}

			if (!response.status.isSuccess()) return null
			val bodyText = response.bodyAsText()
			val root = json.parseToJsonElement(bodyText).jsonObject
			val artistObj = root["artist"]?.jsonObject ?: return null

			val lastFmUrl = artistObj["url"]?.jsonPrimitive?.contentOrNull

			val rawBio = artistObj["bio"]?.jsonObject?.get("summary")?.jsonPrimitive?.contentOrNull
				?: artistObj["bio"]?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
			val cleanBio = rawBio?.let { cleanHtmlBio(it) }

			val images = artistObj["image"]?.jsonArray
			val imageUrl = images?.let { extractBestImage(it) }

			ArtistMetadataResult(
				imageUrl = imageUrl,
				bio = cleanBio,
				lastFmUrl = lastFmUrl
			)
		} catch (e: Exception) {
			Logger.w(TAG, "Failed to fetch Last.fm artist metadata for $artistName", e)
			null
		}
	}

	private fun extractBestImage(imageArray: kotlinx.serialization.json.JsonArray): String? {
		val preferredSizes = listOf("mega", "extralarge", "large", "medium")
		for (size in preferredSizes) {
			val url = imageArray.mapNotNull { it.jsonObject }
				.firstOrNull { it["size"]?.jsonPrimitive?.contentOrNull == size }
				?.get("#text")?.jsonPrimitive?.contentOrNull
			if (!url.isNullOrBlank() && !isPlaceholder(url)) {
				return url
			}
		}
		for (element in imageArray) {
			val url = element.jsonObject["#text"]?.jsonPrimitive?.contentOrNull
			if (!url.isNullOrBlank() && !isPlaceholder(url)) {
				return url
			}
		}
		return null
	}

	private fun isPlaceholder(url: String): Boolean {
		return PLACEHOLDER_PATTERNS.any { url.contains(it, ignoreCase = true) }
	}

	private fun cleanHtmlBio(html: String): String {
		return paige.navic.core.common.util.HtmlUtils.cleanBiographyHtml(html)
	}
}
