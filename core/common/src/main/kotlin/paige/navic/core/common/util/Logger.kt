/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.core.common.util

import android.util.Log

object Logger {
	fun e(tag: String, msg: String, tr: Throwable? = null) {
		Log.e(tag, msg, tr)
	}

	fun d(tag: String, msg: String, tr: Throwable? = null) {
		Log.d(tag, msg, tr)
	}

	fun i(tag: String, msg: String, tr: Throwable? = null) {
		Log.i(tag, msg, tr)
	}

	fun w(tag: String, msg: String, tr: Throwable? = null) {
		Log.w(tag, msg, tr)
	}
}
