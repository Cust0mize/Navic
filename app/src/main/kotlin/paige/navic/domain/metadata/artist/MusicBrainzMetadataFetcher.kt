/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.metadata.artist

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.encodeURLQueryComponent
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import paige.navic.core.common.util.HtmlUtils
import paige.navic.core.common.util.Logger
import paige.navic.core.common.util.TTLLruCache

class MusicBrainzMetadataFetcher(
	private val client: HttpClient
) : ArtistMetadataFetcher {
	private val json = Json { ignoreUnknownKeys = true }
	private val cache = TTLLruCache<String, ArtistMetadataResult>(maxSize = 200, defaultTtlMillis = 24 * 60 * 60 * 1000L)

	private companion object {
		const val TAG = "MusicBrainzMetadataFetcher"
		const val USER_AGENT = "Navic/1.0 ( https://codeberg.org/paige/Navic )"
	}

	override suspend fun fetch(artistName: String, musicBrainzId: String?): ArtistMetadataResult? {
		val cacheKey = "${artistName.lowercase()}:${musicBrainzId.orEmpty()}"
		cache.get(cacheKey)?.let { return it }

		return try {
			val mbid = resolveMbid(artistName, musicBrainzId) ?: return null
			val result = fetchByMbid(mbid)
			if (result != null) {
				cache.put(cacheKey, result)
			}
			result
		} catch (e: Exception) {
			Logger.w(TAG, "Failed to fetch MusicBrainz metadata for $artistName", e)
			null
		}
	}

	private suspend fun resolveMbid(artistName: String, musicBrainzId: String?): String? {
		if (!musicBrainzId.isNullOrBlank()) return musicBrainzId

		return try {
			val response = client.get("https://musicbrainz.org/ws/2/artist") {
				header(HttpHeaders.UserAgent, USER_AGENT)
				parameter("query", artistName)
				parameter("fmt", "json")
			}
			if (!response.status.isSuccess()) return null

			val root = json.parseToJsonElement(response.bodyAsText()).jsonObject
			val artists = root["artists"]?.jsonArray ?: return null
			if (artists.isEmpty()) return null

			val exactMatch = artists.mapNotNull { it.jsonObject }.firstOrNull { artistObj ->
				val name = artistObj["name"]?.jsonPrimitive?.contentOrNull
				name?.equals(artistName, ignoreCase = true) == true
			} ?: artists.first().jsonObject

			exactMatch["id"]?.jsonPrimitive?.contentOrNull
		} catch (e: Exception) {
			Logger.w(TAG, "Failed to resolve MusicBrainz MBID for $artistName", e)
			null
		}
	}

	private suspend fun fetchByMbid(mbid: String): ArtistMetadataResult? {
		var imageUrl: String? = null
		var bio: String? = null
		val similarArtistNames = mutableListOf<String>()

		try {
			val response = client.get("https://musicbrainz.org/ws/2/artist/$mbid") {
				header(HttpHeaders.UserAgent, USER_AGENT)
				parameter("inc", "url-rels+artist-rels+annotation")
				parameter("fmt", "json")
			}
			if (!response.status.isSuccess()) return null

			val root = json.parseToJsonElement(response.bodyAsText()).jsonObject

			val annotation = root["annotation"]?.jsonPrimitive?.contentOrNull
			val disambiguation = root["disambiguation"]?.jsonPrimitive?.contentOrNull

			val rawBio = annotation.takeIf { !it.isNullOrBlank() }
				?: disambiguation.takeIf { !it.isNullOrBlank() }

			if (!rawBio.isNullOrBlank()) {
				bio = HtmlUtils.cleanBiographyHtml(rawBio)
			}

			val relations = root["relations"]?.jsonArray
			if (relations != null) {
				var wikidataId: String? = null

				for (element in relations) {
					val rel = element.jsonObject
					val type = rel["type"]?.jsonPrimitive?.contentOrNull?.lowercase()
					val targetType = rel["target-type"]?.jsonPrimitive?.contentOrNull?.lowercase()
					val urlResource = rel["url"]?.jsonObject?.get("resource")?.jsonPrimitive?.contentOrNull.orEmpty()

					if (targetType == "artist") {
						val relArtistName = rel["artist"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull
							?: rel["target"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull
						if (!relArtistName.isNullOrBlank()) {
							similarArtistNames.add(relArtistName)
						}
					}

					if (imageUrl == null && (type == "image" || urlResource.contains("commons.wikimedia.org"))) {
						val fileName = urlResource.substringAfterLast("File:").substringAfterLast("/")
						if (fileName.isNotBlank()) {
							imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/${fileName.encodeURLQueryComponent()}"
						}
					}

					if (wikidataId == null && urlResource.contains("wikidata.org/wiki/Q")) {
						wikidataId = urlResource.substringAfterLast("/").takeIf { it.startsWith("Q") }
					}
				}

				if (imageUrl == null && !wikidataId.isNullOrBlank()) {
					imageUrl = fetchWikidataImage(wikidataId)
				}
			}
		} catch (e: Exception) {
			Logger.w(TAG, "Failed to fetch MusicBrainz data for $mbid", e)
		}

		if (imageUrl.isNullOrBlank() && bio.isNullOrBlank() && similarArtistNames.isEmpty()) return null

		return ArtistMetadataResult(
			imageUrl = imageUrl,
			bio = bio,
			lastFmUrl = null,
			similarArtistNames = similarArtistNames
		)
	}

	private suspend fun fetchWikidataImage(qid: String): String? {
		return try {
			val response = client.get("https://www.wikidata.org/wiki/Special:EntityData/$qid.json") {
				header(HttpHeaders.UserAgent, USER_AGENT)
			}
			if (!response.status.isSuccess()) return null

			val root = json.parseToJsonElement(response.bodyAsText()).jsonObject
			val entities = root["entities"]?.jsonObject ?: return null
			val entity = entities[qid]?.jsonObject ?: return null
			val claims = entity["claims"]?.jsonObject ?: return null
			val p18 = claims["P18"]?.jsonArray ?: return null

			val firstImageClaim = p18.firstOrNull()?.jsonObject
			val imageName = firstImageClaim?.get("mainsnak")?.jsonObject
				?.get("datavalue")?.jsonObject
				?.get("value")?.jsonPrimitive?.contentOrNull

			if (!imageName.isNullOrBlank()) {
				"https://commons.wikimedia.org/wiki/Special:FilePath/${imageName.encodeURLQueryComponent()}"
			} else {
				null
			}
		} catch (_: Exception) {
			null
		}
	}
}
