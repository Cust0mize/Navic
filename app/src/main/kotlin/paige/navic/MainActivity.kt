/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import org.koin.android.ext.android.getKoin
import paige.navic.domain.fcast.FCastConnectionState
import paige.navic.domain.fcast.FCastManager
import paige.navic.util.withAppLocale

class MainActivity : ComponentActivity() {
	override fun attachBaseContext(newBase: Context) {
		super.attachBaseContext(newBase.withAppLocale())
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		enableEdgeToEdge()
		setContent { App() }
	}

	//Yeah, kinda not works in sheets!?
	@Suppress("RestrictedApi")
	override fun dispatchKeyEvent(event: KeyEvent): Boolean {
		val fcastManager = runCatching { getKoin().get<FCastManager>() }.getOrNull()
		if (event.action == KeyEvent.ACTION_DOWN &&
			fcastManager?.connectionState?.value is FCastConnectionState.Connected
		) {
			when (event.keyCode) {
				KeyEvent.KEYCODE_VOLUME_UP -> {
					fcastManager.volumeUp()
					return true
				}
				KeyEvent.KEYCODE_VOLUME_DOWN -> {
					fcastManager.volumeDown()
					return true
				}
			}
		}
		return super.dispatchKeyEvent(event)
	}
}
