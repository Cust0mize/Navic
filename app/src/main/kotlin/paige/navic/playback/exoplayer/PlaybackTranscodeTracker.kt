/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.exoplayer

import android.util.LruCache

/**
 * remembers whether each prepared song is being served as a transcode, keyed by song id
 *
 * the player's media item can't carry this (the transcode flag lives on the data spec),
 * so the source factory and data source publish it here for the controller to read
 */
internal object PlaybackTranscodeTracker {
	private val cache = LruCache<String, Boolean>(64)

	fun set(songId: String?, isTranscode: Boolean) {
		songId?.let { cache.put(it, isTranscode) }
	}

	fun isTranscode(songId: String?): Boolean =
		songId?.let { cache.get(it) } ?: false
}
