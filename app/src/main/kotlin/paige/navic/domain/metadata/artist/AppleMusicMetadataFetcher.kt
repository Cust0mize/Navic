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
import io.ktor.http.isSuccess
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import paige.navic.core.common.util.Logger
import paige.navic.core.common.util.TTLLruCache

class AppleMusicMetadataFetcher(
	private val client: HttpClient
) : ArtistMetadataFetcher {
	private val json = Json { ignoreUnknownKeys = true }

	// Cache normalized artist name -> artistId (or -1L for negative result)
	private val artistIdCache = TTLLruCache<String, Long>(maxSize = 500, defaultTtlMillis = 24 * 60 * 60 * 1000L)
	// Cache artistId -> fetched metadata result
	private val pageDataCache = TTLLruCache<Long, ArtistMetadataResult>(maxSize = 200, defaultTtlMillis = 24 * 60 * 60 * 1000L)

	private companion object {
		const val TAG = "AppleMusicMetadataFetcher"
		const val PLACEHOLDER_IMAGE_URL = "https://music.apple.com/assets/meta/apple-music.png"
		const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
		val APPLE_MUSIC_REGEX = Regex("""Apple[\s\p{Z}]+Music""", RegexOption.IGNORE_CASE)
		val JSON_LD_REGEX = Regex("""(?i)<script[^>]*type=["']application/ld\+json["'][^>]*>([\s\S]*?)</script>""")
		val SIMILAR_ARTIST_REGEX = Regex("""(?i)<a[^>]+href=["']https://music\.apple\.com/[^"']+/artist/[^"'/]+/\d+["'][^>]*>([^<]+)</a>""")
		val COUNTRIES = listOf("us", "gb", "de", "fr", "jp")
		const val NEGATIVE_CACHE_ID = -1L
		const val NEGATIVE_CACHE_TTL_MILLIS = 60 * 60 * 1000L // 1 hour
	}

	@Serializable
	private data class ItunesSearchResponse(
		val resultCount: Int = 0,
		val results: List<ItunesArtistResult> = emptyList()
	)

	@Serializable
	private data class ItunesArtistResult(
		val wrapperType: String? = null,
		val artistName: String? = null,
		val artistId: Long? = null
	)

	private data class JsonLdData(
		val description: String?,
		val imageUrl: String?
	)

	override suspend fun fetch(artistName: String, musicBrainzId: String?): ArtistMetadataResult? {
		return try {
			val artistId = resolveArtistId(artistName) ?: return null

			val cachedResult = pageDataCache.get(artistId)
			if (cachedResult != null) {
				return cachedResult
			}

			var bio: String? = null
			var imageUrl: String? = null
			var similarArtistNames = emptyList<String>()

			for (country in COUNTRIES) {
				if (bio != null && imageUrl != null && similarArtistNames.isNotEmpty()) break

				val pageUrl = "https://music.apple.com/$country/artist/-/$artistId"
				val pageResponse = client.get(pageUrl) {
					header(HttpHeaders.UserAgent, USER_AGENT)
				}
				if (!pageResponse.status.isSuccess()) continue

				val html = pageResponse.bodyAsText()
				val pageData = parsePage(html)

				if (bio == null && !pageData.bio.isNullOrBlank()) {
					bio = pageData.bio
				}
				if (imageUrl == null && !pageData.imageUrl.isNullOrBlank()) {
					imageUrl = pageData.imageUrl
				}
				if (similarArtistNames.isEmpty()) {
					similarArtistNames = extractSimilarArtists(html, artistName)
				}
			}

			if (bio.isNullOrBlank() && imageUrl.isNullOrBlank() && similarArtistNames.isEmpty()) return null

			val result = ArtistMetadataResult(
				imageUrl = imageUrl,
				bio = bio,
				lastFmUrl = null,
				similarArtistNames = similarArtistNames
			)
			pageDataCache.put(artistId, result)
			result
		} catch (e: Exception) {
			Logger.w(TAG, "Failed to fetch Apple Music artist metadata for $artistName", e)
			null
		}
	}

	private suspend fun resolveArtistId(artistName: String): Long? {
		val normalizedQuery = normalizeName(artistName)
		if (normalizedQuery.isBlank()) return null

		val cachedId = artistIdCache.get(normalizedQuery)
		if (cachedId != null) {
			return if (cachedId == NEGATIVE_CACHE_ID) null else cachedId
		}

		for (country in COUNTRIES) {
			val response = client.get("https://itunes.apple.com/search") {
				header(HttpHeaders.UserAgent, USER_AGENT)
				parameter("term", artistName)
				parameter("entity", "musicArtist")
				parameter("limit", "5")
				parameter("country", country)
			}
			if (!response.status.isSuccess()) continue

			val searchBody = response.bodyAsText()
			val searchResp = try {
				json.decodeFromString<ItunesSearchResponse>(searchBody)
			} catch (e: Exception) {
				null
			} ?: continue

			if (searchResp.resultCount == 0 || searchResp.results.isEmpty()) continue

			val bestMatch = findBestArtistMatch(artistName, searchResp.results)
			if (bestMatch?.artistId != null) {
				artistIdCache.put(normalizedQuery, bestMatch.artistId)
				return bestMatch.artistId
			}
		}

		artistIdCache.put(normalizedQuery, NEGATIVE_CACHE_ID, ttlMillis = NEGATIVE_CACHE_TTL_MILLIS)
		return null
	}

	private fun findBestArtistMatch(query: String, results: List<ItunesArtistResult>): ItunesArtistResult? {
		val normalizedQuery = normalizeName(query)
		var firstArtist: ItunesArtistResult? = null
		for (result in results) {
			if (result.wrapperType != "artist") continue
			if (firstArtist == null) {
				firstArtist = result
			}
			val name = result.artistName
			if (name != null && normalizeName(name) == normalizedQuery) {
				return result
			}
		}
		return firstArtist
	}

	private fun normalizeName(name: String): String {
		return name.lowercase()
			.replace(Regex("""[^\p{L}\p{N}]"""), "")
	}

	private fun parsePage(html: String): ArtistMetadataResult {
		var bio: String? = null
		var imageUrl: String? = null

		val jsonLd = parseJsonLd(html)
		if (jsonLd != null) {
			if (!jsonLd.description.isNullOrBlank()) {
				val cleaned = paige.navic.core.common.util.HtmlUtils.cleanBiographyHtml(jsonLd.description)
				if (!isPlaceholderBiography(cleaned)) {
					bio = cleaned
				}
			}
			if (!jsonLd.imageUrl.isNullOrBlank() && !isPlaceholderImage(jsonLd.imageUrl)) {
				imageUrl = jsonLd.imageUrl
			}
		}

		if (imageUrl.isNullOrBlank()) {
			val ogImage = paige.navic.core.common.util.HtmlUtils.extractOpenGraphImage(html)
			if (!ogImage.isNullOrBlank() && !isPlaceholderImage(ogImage)) {
				imageUrl = ogImage
			}
		}

		return ArtistMetadataResult(imageUrl = imageUrl, bio = bio)
	}

	private fun parseJsonLd(html: String): JsonLdData? {
		val match = JSON_LD_REGEX.find(html) ?: return null
		val jsonStr = match.groupValues[1].trim()
		return try {
			val obj = when (val element = json.parseToJsonElement(jsonStr)) {
				is JsonObject -> element
				is JsonArray -> element.firstOrNull()?.jsonObject
				else -> null
			} ?: return null

			val description = obj["description"]?.jsonPrimitive?.contentOrNull
			val imageUrl = when (val imageElement = obj["image"]) {
				is JsonPrimitive -> imageElement.contentOrNull
				is JsonObject -> imageElement["url"]?.jsonPrimitive?.contentOrNull
				else -> null
			}
			JsonLdData(description = description, imageUrl = imageUrl)
		} catch (e: Exception) {
			null
		}
	}

	private fun isPlaceholderBiography(text: String): Boolean {
		val idx = text.indexOf(". ")
		val firstSentence = if (idx != -1) text.substring(0, idx) else text
		return APPLE_MUSIC_REGEX.containsMatchIn(firstSentence)
	}

	private fun isPlaceholderImage(url: String): Boolean {
		return url == PLACEHOLDER_IMAGE_URL || url.endsWith("/assets/meta/apple-music.png")
	}

	private fun extractSimilarArtists(html: String, artistName: String): List<String> {
		val results = mutableSetOf<String>()
		SIMILAR_ARTIST_REGEX.findAll(html).forEach { match ->
			val name = paige.navic.core.common.util.HtmlUtils.unescapeHtml(match.groupValues[1]).trim()
			if (name.isNotBlank() && !name.equals(artistName, ignoreCase = true)) {
				results.add(name)
			}
		}
		return results.toList()
	}
}
