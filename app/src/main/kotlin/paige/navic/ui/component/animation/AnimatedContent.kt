/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.component.animation

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

@Composable
fun <S> AnimatedContent(
	targetState: S,
	modifier: Modifier = Modifier,
	transitionSpec: (AnimatedContentTransitionScope<S>.() -> ContentTransform)? = null,
	contentAlignment: Alignment = Alignment.TopStart,
	label: String = "AnimatedContent",
	contentKey: (targetState: S) -> Any? = { it },
	content: @Composable AnimatedContentScope.(targetState: S) -> Unit,
) {
	val spatialSpec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
	val effectSpec = MaterialTheme.motionScheme.slowEffectsSpec<Float>()
	androidx.compose.animation.AnimatedContent(
		targetState = targetState,
		modifier = modifier,
		transitionSpec = transitionSpec ?: {
			(fadeIn(
				animationSpec = effectSpec
			) + scaleIn(
				initialScale = 0.8f,
				animationSpec = spatialSpec
			)) togetherWith (fadeOut(
				animationSpec = effectSpec
			) + scaleOut(
				animationSpec = spatialSpec
			))
		},
		contentAlignment = contentAlignment,
		label = label,
		contentKey = contentKey,
		content = content
	)
}
