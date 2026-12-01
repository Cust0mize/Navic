/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import org.koin.android.ext.android.inject
import paige.navic.performance.PerformanceMonitor
import paige.navic.util.withAppLocale

class MainActivity : ComponentActivity() {
	private val performanceMonitor: PerformanceMonitor by inject()

	override fun attachBaseContext(newBase: Context) {
		super.attachBaseContext(newBase.withAppLocale())
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		enableEdgeToEdge()
		setContent { App() }
		performanceMonitor.track(window)
	}

	override fun onDestroy() {
		if (!isChangingConfigurations) {
			performanceMonitor.stop()
		}
		super.onDestroy()
	}
}
