/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import org.koin.android.ext.android.getKoin
import paige.navic.domain.fcast.FCastConnectionState
import paige.navic.domain.fcast.FCastManager
import kotlinx.coroutines.flow.MutableStateFlow
import paige.navic.util.withAppLocale

class MainActivity : ComponentActivity() {
	val intentFlow = MutableStateFlow<Intent?>(null)

	override fun attachBaseContext(newBase: Context) {
		super.attachBaseContext(newBase.withAppLocale())
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		enableEdgeToEdge()
		intentFlow.value = intent
		setContent { App(intentFlow = intentFlow) }
	}

	override fun onNewIntent(intent: Intent) {
		super.onNewIntent(intent)
		setIntent(intent)
		intentFlow.value = intent
	}
}
