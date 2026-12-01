/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.model.settings

enum class AnimationPerformance {
	Automatic,
	Normal,
	Reduced,
	Minimal;

	fun resolve(automaticMode: PerformanceMode): PerformanceMode = when (this) {
		Automatic -> automaticMode
		Normal -> PerformanceMode.Normal
		Reduced -> PerformanceMode.Reduced
		Minimal -> PerformanceMode.Minimal
	}
}
