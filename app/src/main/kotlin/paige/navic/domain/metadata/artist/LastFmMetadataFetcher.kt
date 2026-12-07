/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.metadata.artist

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.isSuccess
import paige.navic.core.common.util.HtmlUtils
import paige.navic.core.common.util.Logger
import paige.navic.core.common.util.TTLLruCache
import java.net.URLEncoder

class LastFmMetadataFetcher(
	private val client: HttpClient
) : ArtistMetadataFetcher {
	private val cache = TTLLruCache<String, ArtistMetadataResult>(maxSize = 200, defaultTtlMillis = 24 * 60 * 60 * 1000L)

	private companion object {
		const val TAG = "LastFmMetadataFetcher"
		const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

		val PLACEHOLDER_PATTERNS = listOf(
			"2a96cbd8b46e442fc41c2b86b821562f",
			"star.png",
			"default_artist",
			"noimage",
			"avatar170s/2a96cbd8",
			"770x0/2a96cbd8"
		)

		val BIO_PLACEHOLDERS = listOf(
			"do you know any background info about this artist",
			"read more on last.fm",
			"add a bio",
			"don't have a bio for this artist yet"
		)

		val OG_IMAGE_REGEX = Regex("""(?i)<meta\s+(?:property|name)=["']og:image["']\s+content=["']([^"']+)["']""")
		val OG_IMAGE_REVERSE_REGEX = Regex("""(?i)<meta\s+content=["']([^"']+)["']\s+(?:property|name)=["']og:image["']""")
		val TWITTER_IMAGE_REGEX = Regex("""(?i)<meta\s+(?:property|name)=["']twitter:image["']\s+content=["']([^"']+)["']""")
		val TWITTER_IMAGE_REVERSE_REGEX = Regex("""(?i)<meta\s+content=["']([^"']+)["']\s+(?:property|name)=["']twitter:image["']""")

		val HEADER_AVATAR_REGEX = Regex("""(?i)<img[^>]+class=["'][^"']*header-new-avatar-image[^"']*["'][^>]+src=["']([^"']+)["']""")
		val HEADER_AVATAR_REVERSE_REGEX = Regex("""(?i)<img[^>]+src=["']([^"']+)["'][^>]+class=["'][^"']*header-new-avatar-image[^"']*["']""")

		val GALLERY_LINK_REGEX = Regex("""(?i)<a[^>]+class=["'][^"']*image-list-item-link[^"']*["'][^>]*>\s*<img[^>]+src=["']([^"']+)["']""")
		val GALLERY_IMAGE_REGEX = Regex("""(?i)<img[^>]+class=["'][^"']*js-gallery-image[^"']*["'][^>]+src=["']([^"']+)["']""")
		val GALLERY_ITEM_REGEX = Regex("""(?i)<li[^>]+class=["'][^"']*image-list-item[^"']*["'][^>]*>[\s\S]*?<img[^>]+src=["']([^"']+)["']""")

		val LASTFM_IMG_REGEX = Regex("""https://lastfm\.freetls\.fastly\.net/i/u/[^"'/\s)]+/([a-fA-F0-9]{32}\.(?:png|jpg|jpeg|webp))""")

		val WIKI_CONTENT_REGEX = Regex("""(?i)<div[^>]+class=["'][^"']*(?:wiki-content|artist-header-bio-content|wiki-body)[^"']*["'][^>]*>([\s\S]*?)</div>""")
		val WIKI_PAGE_REGEX = Regex("""(?i)<div[^>]+class=["'][^"']*(?:wiki-page-inner|wiki-content)[^"']*["'][^>]*>([\s\S]*?)</div>""")
		val OG_DESC_REGEX = Regex("""(?i)<meta\s+(?:property|name)=["']og:description["']\s+content=["']([^"']+)["']""")
		val OG_DESC_REVERSE_REGEX = Regex("""(?i)<meta\s+content=["']([^"']+)["']\s+(?:property|name)=["']og:description["']""")

		val CANONICAL_URL_REGEX = Regex("""(?i)<link\s+rel=["']canonical["']\s+href=["']([^"']+)["']""")
		val OG_URL_REGEX = Regex("""(?i)<meta\s+(?:property|name)=["']og:url["']\s+content=["']([^"']+)["']""")

		val SIMILAR_ARTISTS_REGEX = Regex("""(?i)<a[^>]+href=["']/music/([^"'/]+)["'][^>]*class=["'][^"']*(?:link-block-target|similar-artist-name|image-list-item-title)[^"']*["'][^>]*>([^<]+)</a>""")
		val SIMILAR_ARTISTS_ALT_REGEX = Regex("""(?i)<h3[^>]+class=["'][^"']*similar-artists-item-name[^"']*["'][^>]*>\s*<a[^>]*>([^<]+)</a>""")
	}

	override suspend fun fetch(artistName: String, musicBrainzId: String?): ArtistMetadataResult? {
		val cacheKey = "${artistName.lowercase()}:${musicBrainzId.orEmpty()}"
		cache.get(cacheKey)?.let { return it }

		return try {
			val result = scrapeLastFm(artistName, musicBrainzId)
			if (result != null) {
				cache.put(cacheKey, result)
			}
			result
		} catch (e: Exception) {
			Logger.w(TAG, "Failed to fetch Last.fm artist metadata for $artistName", e)
			null
		}
	}

	private suspend fun scrapeLastFm(artistName: String, musicBrainzId: String?): ArtistMetadataResult? {
		val encodedName = encodeArtistName(artistName)
		val pagePath = if (!musicBrainzId.isNullOrBlank()) "mbid/$musicBrainzId" else encodedName
		val mainUrl = "https://www.last.fm/music/$pagePath"

		var imageUrl: String? = null
		var bio: String? = null
		var lastFmUrl: String? = null
		var similarArtistNames = emptyList<String>()

		try {
			val mainResponse = client.get(mainUrl) {
				header(HttpHeaders.UserAgent, USER_AGENT)
				header(HttpHeaders.AcceptLanguage, "en-US,en;q=0.9")
			}
			if (mainResponse.status.isSuccess()) {
				val html = mainResponse.bodyAsText()

				lastFmUrl = extractCanonicalUrl(html) ?: "https://www.last.fm/music/$encodedName"
				imageUrl = extractImageFromHtml(html)
				bio = extractBioFromHtml(html)
				similarArtistNames = extractSimilarArtists(html, artistName)
			}
		} catch (e: Exception) {
			Logger.w(TAG, "Failed to fetch main Last.fm page for $artistName", e)
		}

		if (imageUrl == null) {
			try {
				val galleryUrl = "https://www.last.fm/music/$encodedName/+images"
				val galleryResponse = client.get(galleryUrl) {
					header(HttpHeaders.UserAgent, USER_AGENT)
					header(HttpHeaders.AcceptLanguage, "en-US,en;q=0.9")
				}
				if (galleryResponse.status.isSuccess()) {
					val galleryHtml = galleryResponse.bodyAsText()
					imageUrl = extractImageFromGalleryHtml(galleryHtml)
				}
			} catch (e: Exception) {
				Logger.w(TAG, "Failed to fetch Last.fm images page for $artistName", e)
			}
		}

		if (bio == null) {
			try {
				val wikiUrl = "https://www.last.fm/music/$encodedName/+wiki"
				val wikiResponse = client.get(wikiUrl) {
					header(HttpHeaders.UserAgent, USER_AGENT)
					header(HttpHeaders.AcceptLanguage, "en-US,en;q=0.9")
				}
				if (wikiResponse.status.isSuccess()) {
					val wikiHtml = wikiResponse.bodyAsText()
					bio = extractBioFromWikiHtml(wikiHtml)
				}
			} catch (e: Exception) {
				Logger.w(TAG, "Failed to fetch Last.fm wiki page for $artistName", e)
			}
		}

		if (imageUrl == null && bio == null && lastFmUrl == null && similarArtistNames.isEmpty()) {
			return null
		}

		return ArtistMetadataResult(
			imageUrl = imageUrl,
			bio = bio,
			lastFmUrl = lastFmUrl ?: "https://www.last.fm/music/$encodedName",
			similarArtistNames = similarArtistNames
		)
	}

	private fun extractImageFromHtml(html: String): String? {
		val candidates = sequence {
			OG_IMAGE_REGEX.find(html)?.groupValues?.get(1)?.let { yield(it) }
			OG_IMAGE_REVERSE_REGEX.find(html)?.groupValues?.get(1)?.let { yield(it) }
			TWITTER_IMAGE_REGEX.find(html)?.groupValues?.get(1)?.let { yield(it) }
			TWITTER_IMAGE_REVERSE_REGEX.find(html)?.groupValues?.get(1)?.let { yield(it) }
			HEADER_AVATAR_REGEX.find(html)?.groupValues?.get(1)?.let { yield(it) }
			HEADER_AVATAR_REVERSE_REGEX.find(html)?.groupValues?.get(1)?.let { yield(it) }

			LASTFM_IMG_REGEX.findAll(html).forEach { match ->
				yield(match.value)
			}
		}

		for (candidate in candidates) {
			val upgraded = upgradeImageUrl(candidate)
			if (upgraded != null) return upgraded
		}
		return null
	}

	private fun extractImageFromGalleryHtml(html: String): String? {
		val candidates = sequence {
			GALLERY_LINK_REGEX.findAll(html).forEach { yield(it.groupValues[1]) }
			GALLERY_IMAGE_REGEX.findAll(html).forEach { yield(it.groupValues[1]) }
			GALLERY_ITEM_REGEX.findAll(html).forEach { yield(it.groupValues[1]) }
			LASTFM_IMG_REGEX.findAll(html).forEach { yield(it.value) }
		}

		for (candidate in candidates) {
			val upgraded = upgradeImageUrl(candidate)
			if (upgraded != null) return upgraded
		}
		return null
	}

	private fun extractBioFromHtml(html: String): String? {
		val rawBio = WIKI_CONTENT_REGEX.find(html)?.groupValues?.get(1)
			?: OG_DESC_REGEX.find(html)?.groupValues?.get(1)
			?: OG_DESC_REVERSE_REGEX.find(html)?.groupValues?.get(1)
			?: return null

		val cleanBio = cleanHtmlBio(rawBio)
		return if (isValidBio(cleanBio)) cleanBio else null
	}

	private fun extractBioFromWikiHtml(html: String): String? {
		val rawBio = WIKI_PAGE_REGEX.find(html)?.groupValues?.get(1)
			?: WIKI_CONTENT_REGEX.find(html)?.groupValues?.get(1)
			?: return null

		val cleanBio = cleanHtmlBio(rawBio)
		return if (isValidBio(cleanBio)) cleanBio else null
	}

	private fun extractCanonicalUrl(html: String): String? {
		val match = CANONICAL_URL_REGEX.find(html)?.groupValues?.get(1)
			?: OG_URL_REGEX.find(html)?.groupValues?.get(1)
		return match?.let { HtmlUtils.unescapeHtml(it) }
	}

	private fun upgradeImageUrl(rawUrl: String): String? {
		val trimmed = rawUrl.trim()
		if (trimmed.isBlank() || isPlaceholder(trimmed)) return null

		val unescaped = HtmlUtils.unescapeHtml(trimmed)
		if (isPlaceholder(unescaped)) return null

		return try {
			val uri = Url(unescaped)
			val pathSegments = uri.encodedPath.split("/").filter { it.isNotBlank() }
			val filename = pathSegments.lastOrNull()

			if (!filename.isNullOrBlank() && !isPlaceholder(filename)) {
				val host = uri.host.lowercase()
				if (host.contains("lastfm") || host.contains("fastly") || host.contains("akamaized")) {
					"https://lastfm.freetls.fastly.net/i/u/$filename"
				} else {
					unescaped
				}
			} else {
				if (!isPlaceholder(unescaped)) unescaped else null
			}
		} catch (_: Exception) {
			if (!isPlaceholder(unescaped)) unescaped else null
		}
	}

	private fun isPlaceholder(url: String): Boolean {
		return PLACEHOLDER_PATTERNS.any { url.contains(it, ignoreCase = true) }
	}

	private fun isValidBio(bio: String): Boolean {
		if (bio.isBlank()) return false
		val lower = bio.lowercase()
		return BIO_PLACEHOLDERS.none { lower.contains(it) }
	}

	private fun encodeArtistName(artistName: String): String {
		return URLEncoder.encode(artistName, "UTF-8").replace("+", "%20")
	}

	private fun extractSimilarArtists(html: String, artistName: String): List<String> {
		val results = mutableSetOf<String>()
		SIMILAR_ARTISTS_REGEX.findAll(html).forEach { match ->
			val name = HtmlUtils.unescapeHtml(match.groupValues[2]).trim()
			if (name.isNotBlank() && !name.equals(artistName, ignoreCase = true)) {
				results.add(name)
			}
		}
		SIMILAR_ARTISTS_ALT_REGEX.findAll(html).forEach { match ->
			val name = HtmlUtils.unescapeHtml(match.groupValues[1]).trim()
			if (name.isNotBlank() && !name.equals(artistName, ignoreCase = true)) {
				results.add(name)
			}
		}
		return results.toList()
	}

	private fun cleanHtmlBio(html: String): String {
		return HtmlUtils.cleanBiographyHtml(html)
	}
}
