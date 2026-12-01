/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.performance

import android.util.Log
import android.view.Window
import androidx.metrics.performance.JankStats
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import paige.navic.BuildConfig
import paige.navic.domain.model.settings.PerformanceMode

class PerformanceMonitor {
	private val _mode = MutableStateFlow(PerformanceMode.Normal)
	val mode: StateFlow<PerformanceMode> = _mode.asStateFlow()

	private val aggregator = JankAggregator()
	private var jankStats: JankStats? = null

	fun track(window: Window) {
		jankStats?.isTrackingEnabled = false
		jankStats = JankStats.createAndTrack(window) { frameData ->
			aggregator.add(frameData.frameStartNanos, frameData.isJank)?.let { newMode ->
				_mode.value = newMode
				if (BuildConfig.DEBUG) {
					Log.d("PerformanceMonitor", "animation performance mode -> $newMode")
				}
			}
		}
	}

	fun stop() {
		jankStats?.isTrackingEnabled = false
		jankStats = null
	}
}
