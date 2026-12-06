/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.scrobble

data class ScrobbleListen(
	val artist: String,
	val track: String,
	val album: String? = null,
	val musicBrainzId: String? = null,
	val listenedAt: Long = 0L
)
