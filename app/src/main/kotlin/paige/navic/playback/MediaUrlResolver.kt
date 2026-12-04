/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback

import androidx.media3.common.MediaItem
import paige.navic.domain.fcast.LocalMediaServer
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.connectivity.ConnectivityManager
import paige.navic.playback.exoplayer.impl.cache.NavicDataSource
import paige.navic.preferences.PreferenceManager

class MediaUrlResolver(
	private val preferenceManager: PreferenceManager,
	private val connectivityManager: ConnectivityManager,
	private val sessionManager: SessionManager,
	private val localMediaServer: LocalMediaServer
) {
	suspend fun getStreamUrlForSongId(songId: String, radioUri: String? = null): String? {
		return runCatching {
			if (songId.startsWith("radio_")) {
				radioUri
			} else {
				val (maxBitrate, format) = NavicDataSource.getCurrentQuality(preferenceManager, connectivityManager)
				val stream = sessionManager.provider.getPlaybackStream(songId, maxBitrate, format)
				val streamUrl = stream.url
				if (streamUrl.startsWith("http://") || streamUrl.startsWith("https://")) {
					streamUrl
				} else {
					localMediaServer.getStreamUrl(songId) ?: streamUrl
				}
			}
		}.getOrNull()
	}

	suspend fun getStreamUrlForMediaItem(mediaItem: MediaItem): String? {
		return getStreamUrlForSongId(mediaItem.mediaId, mediaItem.localConfiguration?.uri?.toString())
	}

	fun getCoverUrlForId(coverArtId: String?): String? {
		if (coverArtId.isNullOrEmpty()) return null
		val url = runCatching { sessionManager.getCoverArtUrl(coverArtId) }.getOrNull()
		return if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
			url
		} else {
			localMediaServer.getCoverUrl(coverArtId)
		}
	}

	fun getCoverUrlForMediaItem(mediaItem: MediaItem): String? {
		val artworkUri = mediaItem.mediaMetadata.artworkUri ?: return null
		val coverArtId = when {
			artworkUri.scheme == "content" && artworkUri.authority?.contains("cover-art") == true -> artworkUri.lastPathSegment
			artworkUri.scheme == "navic" && artworkUri.host == "cover" -> artworkUri.lastPathSegment
			!artworkUri.lastPathSegment.isNullOrEmpty() -> artworkUri.lastPathSegment
			else -> null
		}
		return getCoverUrlForId(coverArtId)
	}
}
