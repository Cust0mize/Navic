/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.component.animation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandIn
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkOut
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * AnimatedVisibility but it respects MotionScheme
 */
@Composable
fun AnimatedVisibility(
	visible: Boolean,
	modifier: Modifier = Modifier,
	enter: EnterTransition =
		fadeIn(MaterialTheme.motionScheme.slowSpatialSpec()) + expandIn(MaterialTheme.motionScheme.slowSpatialSpec()),
	exit: ExitTransition =
		shrinkOut(MaterialTheme.motionScheme.slowSpatialSpec()) + fadeOut(MaterialTheme.motionScheme.slowSpatialSpec()),
	label: String = "AnimatedVisibility",
	content: @Composable() AnimatedVisibilityScope.() -> Unit
) {
	AnimatedVisibility(
		visible = visible,
		modifier = modifier,
		enter = enter,
		exit = exit,
		label = label,
		content = content
	)
}

/**
 * AnimatedVisibility but it respects MotionScheme
 */
@Composable
fun AnimatedVisibility(
	visibleState: MutableTransitionState<Boolean>,
	modifier: Modifier = Modifier,
	enter: EnterTransition = fadeIn() + expandIn(),
	exit: ExitTransition = fadeOut() + shrinkOut(),
	label: String = "AnimatedVisibility",
	content: @Composable() AnimatedVisibilityScope.() -> Unit,
) {
	AnimatedVisibility(
		visibleState = visibleState,
		modifier = modifier,
		enter = enter,
		exit = exit,
		label = label,
		content = content
	)
}
