/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.designsystem.theme

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import org.koin.compose.koinInject
import paige.navic.domain.model.settings.AnimationStyle
import paige.navic.domain.model.settings.PerformanceMode
import paige.navic.domain.model.settings.ThemeMode
import paige.navic.preferences.PreferenceManager
import paige.navic.preferences.colorScheme
import paige.navic.util.PlatformSupport

@Composable
public fun NavicTheme(
	colorScheme: ColorScheme? = null,
	performanceMode: PerformanceMode = LocalPerformanceMode.current,
	content: @Composable () -> Unit
) {
	val preferenceManager = koinInject<PreferenceManager>()
	val chosenTheme = preferenceManager.theme
	val chosenScheme = chosenTheme.colorScheme()
	val motionScheme = remember(preferenceManager.animationStyle, performanceMode) {
		val baseScheme = when (preferenceManager.animationStyle) {
			AnimationStyle.Expressive -> MotionScheme.expressive()
			AnimationStyle.Standard -> MotionScheme.standard()
		}
		baseScheme.forPerformance(performanceMode)
	}
	val inDarkTheme = isSystemInDarkTheme() || !PlatformSupport.SUPPORTS_DARK_THEME
	val isDark = remember(preferenceManager.themeMode) {
		when (preferenceManager.themeMode) {
			ThemeMode.System -> inDarkTheme
			ThemeMode.Dark -> true
			ThemeMode.Light -> false
		}
	}
	val activity = LocalActivity.current as? ComponentActivity

	val effectiveScheme = colorScheme ?: chosenScheme
	val edgeScrim = effectiveScheme.background.toArgb()
	val isSchemeDark = remember(effectiveScheme, isDark) {
		effectiveScheme.background.luminance() < 0.5f
	}

	SystemBarStyle.auto(
		darkScrim = edgeScrim,
		lightScrim = edgeScrim,
		detectDarkMode = { isSchemeDark }
	).let {
		activity?.enableEdgeToEdge(
			statusBarStyle = it,
			navigationBarStyle = it
		)
	}

	MaterialExpressiveTheme(
		colorScheme = effectiveScheme,
		motionScheme = motionScheme,
		typography = typography(),
	) {
		CompositionLocalProvider(LocalPerformanceMode provides performanceMode) {
			content()
		}
	}
}
