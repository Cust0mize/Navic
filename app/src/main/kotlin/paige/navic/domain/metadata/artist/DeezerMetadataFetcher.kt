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

class DeezerMetadataFetcher(
	private val client: HttpClient
) : ArtistMetadataFetcher {
	private val json = Json { ignoreUnknownKeys = true }

	private companion object {
		const val TAG = "DeezerMetadataFetcher"
	}

	override suspend fun fetch(artistName: String, musicBrainzId: String?): ArtistMetadataResult? {
		return try {
			val response = client.get("https://api.deezer.com/search/artist") {
				parameter("q", artistName)
			}

			if (!response.status.isSuccess()) return null
			val bodyText = response.bodyAsText()
			val root = json.parseToJsonElement(bodyText).jsonObject
			val dataArray = root["data"]?.jsonArray ?: return null
			if (dataArray.isEmpty()) return null

			val matchingArtist = dataArray.mapNotNull { it.jsonObject }.firstOrNull { artistObj ->
				val name = artistObj["name"]?.jsonPrimitive?.contentOrNull
				name?.equals(artistName, ignoreCase = true) == true
			} ?: dataArray.first().jsonObject

			val imageUrl = matchingArtist["picture_xl"]?.jsonPrimitive?.contentOrNull
				?: matchingArtist["picture_big"]?.jsonPrimitive?.contentOrNull
				?: matchingArtist["picture_medium"]?.jsonPrimitive?.contentOrNull

			if (imageUrl.isNullOrBlank()) return null

			ArtistMetadataResult(
				imageUrl = imageUrl,
				bio = null,
				lastFmUrl = null
			)
		} catch (e: Exception) {
			Logger.w(TAG, "Failed to fetch Deezer artist metadata for $artistName", e)
			null
		}
	}
}
