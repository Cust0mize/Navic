/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.model.settings

enum class PerformanceMode {
	Normal,
	Reduced,
	Minimal;

	val allowsSprings: Boolean
		get() = this == Normal

	val allowsInfiniteAnimations: Boolean
		get() = this == Normal

	val allowsLayoutAnimations: Boolean
		get() = this == Normal

	val allowsCrossfades: Boolean
		get() = this != Minimal
}
