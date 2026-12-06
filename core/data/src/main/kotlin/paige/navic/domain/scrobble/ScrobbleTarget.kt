/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.scrobble

interface ScrobbleTarget {
	val id: String
	val isConfigured: Boolean
	suspend fun submitNowPlaying(listen: ScrobbleListen)
	suspend fun submitListens(listens: List<ScrobbleListen>)
	suspend fun setLoved(listen: ScrobbleListen, loved: Boolean)
}
