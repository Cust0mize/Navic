/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.model.settings

import paige.navic.core.common.compat.PlatformSupport


enum class ThemeMode {
	System,
	Dark,
	Light;

	companion object {
		fun getDefaultMode(): ThemeMode {
			return if (!PlatformSupport.SUPPORTS_DARK_THEME) {
				Light
			} else {
				System
			}
		}
	}
}
