/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.component.animation

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import paige.navic.designsystem.theme.crossfadeSpec

/**
 * Crossfade but it respects MotionScheme
 */
@Composable
fun <T> Crossfade(
	targetState: T,
	modifier: Modifier = Modifier,
	animationSpec: FiniteAnimationSpec<Float> = MaterialTheme.motionScheme.crossfadeSpec(),
	label: String = "Crossfade",
	content: @Composable (T) -> Unit
) {
	Crossfade(
		targetState = targetState,
		modifier = modifier,
		animationSpec = animationSpec,
		label = label,
		content = content
	)
}
