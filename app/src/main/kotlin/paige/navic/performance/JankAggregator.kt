/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.performance

import paige.navic.domain.model.settings.PerformanceMode

internal class JankAggregator(
	private val windowNanos: Long = 2_000_000_000L,
	private val startupGraceNanos: Long = 5_000_000_000L,
	private val dropThreshold: Float = 0.2f,
	private val badWindowsToStepDown: Int = 3,
	private val minFramesPerWindow: Int = 10
) {
	private var firstFrameNanos = Long.MIN_VALUE
	private var windowStartNanos = 0L
	private var windowFrames = 0
	private var windowJankFrames = 0
	private var consecutiveBadWindows = 0
	private var mode = PerformanceMode.Normal

	fun add(frameStartNanos: Long, isJank: Boolean): PerformanceMode? {
		if (firstFrameNanos == Long.MIN_VALUE) {
			firstFrameNanos = frameStartNanos
			windowStartNanos = frameStartNanos
		}
		// ignore cold start jank
		if (frameStartNanos - firstFrameNanos < startupGraceNanos) return null

		if (frameStartNanos - windowStartNanos >= windowNanos) {
			val jankRatio = if (windowFrames >= minFramesPerWindow) {
				windowJankFrames.toFloat() / windowFrames
			} else {
				0f
			}
			consecutiveBadWindows = if (jankRatio >= dropThreshold) {
				consecutiveBadWindows + 1
			} else {
				0
			}
			windowStartNanos = frameStartNanos
			windowFrames = 0
			windowJankFrames = 0

			if (consecutiveBadWindows >= badWindowsToStepDown) {
				consecutiveBadWindows = 0
				val next = when (mode) {
					PerformanceMode.Normal -> PerformanceMode.Reduced
					PerformanceMode.Reduced -> PerformanceMode.Minimal
					PerformanceMode.Minimal -> return null
				}
				mode = next
				return next
			}
		}

		windowFrames++
		if (isJank) windowJankFrames++
		return null
	}
}
