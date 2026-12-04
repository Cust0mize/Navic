/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback

import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.android.asCoroutineDispatcher

class PlaybackThread {
	private val thread = HandlerThread("Playback").apply { start() }
	val looper: Looper get() = thread.looper
	val dispatcher: CoroutineDispatcher = Handler(looper).asCoroutineDispatcher()
}
