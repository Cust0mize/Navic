/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback

interface PlaybackNotifier {
	fun addedToQueue()
	fun playNext()
	fun queueCleared(onUndo: () -> Unit)
	fun instantMixFailed()
	fun instantMixEmpty()
}
