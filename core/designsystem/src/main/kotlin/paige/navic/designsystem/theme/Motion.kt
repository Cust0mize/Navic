/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.designsystem.theme

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandIn
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import paige.navic.domain.model.settings.PerformanceMode

val LocalPerformanceMode = staticCompositionLocalOf { PerformanceMode.Normal }

@Immutable
private class TweenMotionScheme(
	private val spatialMillis: Int,
	private val effectsMillis: Int
) : MotionScheme {
	override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = tween(spatialMillis)
	override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = tween(spatialMillis * 2 / 3)
	override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = tween(spatialMillis + 100)
	override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = tween(effectsMillis)
	override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = tween(effectsMillis * 2 / 3)
	override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = tween(effectsMillis + 50)
}

@Immutable
private object NoMotionScheme : MotionScheme {
	override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = snap()
	override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = snap()
	override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = snap()
	override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = snap()
	override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = snap()
	override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = snap()
}

internal fun MotionScheme.forPerformance(mode: PerformanceMode): MotionScheme = when (mode) {
	PerformanceMode.Normal -> this
	PerformanceMode.Reduced -> TweenMotionScheme(spatialMillis = 150, effectsMillis = 120)
	PerformanceMode.Minimal -> NoMotionScheme
}

@Composable
fun Modifier.animateContentSizeIfEnabled(
	animationSpec: FiniteAnimationSpec<IntSize> = spring(
		stiffness = Spring.StiffnessMediumLow,
		visibilityThreshold = IntSize.VisibilityThreshold
	)
): Modifier = if (LocalPerformanceMode.current.allowsLayoutAnimations) {
	animateContentSize(animationSpec)
} else {
	this
}

@Composable
fun LazyItemScope.animateItemIfEnabled(
	fadeInSpec: FiniteAnimationSpec<Float>? = spring(stiffness = Spring.StiffnessMediumLow),
	placementSpec: FiniteAnimationSpec<IntOffset>? = spring(
		stiffness = Spring.StiffnessMediumLow,
		visibilityThreshold = IntOffset.VisibilityThreshold
	),
	fadeOutSpec: FiniteAnimationSpec<Float>? = spring(stiffness = Spring.StiffnessMediumLow)
): Modifier = if (LocalPerformanceMode.current.allowsLayoutAnimations) {
	Modifier.animateItem(fadeInSpec, placementSpec, fadeOutSpec)
} else {
	Modifier
}

@Composable
fun LazyGridItemScope.animateItemIfEnabled(
	fadeInSpec: FiniteAnimationSpec<Float>? = spring(stiffness = Spring.StiffnessMediumLow),
	placementSpec: FiniteAnimationSpec<IntOffset>? = spring(
		stiffness = Spring.StiffnessMediumLow,
		visibilityThreshold = IntOffset.VisibilityThreshold
	),
	fadeOutSpec: FiniteAnimationSpec<Float>? = spring(stiffness = Spring.StiffnessMediumLow)
): Modifier = if (LocalPerformanceMode.current.allowsLayoutAnimations) {
	Modifier.animateItem(fadeInSpec, placementSpec, fadeOutSpec)
} else {
	Modifier
}

@Composable
fun <T> AdaptiveCrossfade(
	targetState: T,
	modifier: Modifier = Modifier,
	label: String = "Crossfade",
	content: @Composable (T) -> Unit
) {
	if (LocalPerformanceMode.current.allowsCrossfades) {
		Crossfade(
			targetState = targetState,
			modifier = modifier,
			animationSpec = tween(150),
			label = label,
			content = content
		)
	} else {
		Box(modifier = modifier) {
			content(targetState)
		}
	}
}

private fun EnterTransition.forPerformance(mode: PerformanceMode): EnterTransition = when (mode) {
	PerformanceMode.Normal -> this
	PerformanceMode.Reduced -> fadeIn(tween(120))
	PerformanceMode.Minimal -> EnterTransition.None
}

private fun ExitTransition.forPerformance(mode: PerformanceMode): ExitTransition = when (mode) {
	PerformanceMode.Normal -> this
	PerformanceMode.Reduced -> fadeOut(tween(100))
	PerformanceMode.Minimal -> ExitTransition.None
}

@Composable
fun AdaptiveAnimatedVisibility(
	visible: Boolean,
	modifier: Modifier = Modifier,
	enter: EnterTransition = fadeIn() + expandIn(),
	exit: ExitTransition = shrinkOut() + fadeOut(),
	label: String = "AnimatedVisibility",
	content: @Composable AnimatedVisibilityScope.() -> Unit
) {
	val mode = LocalPerformanceMode.current
	AnimatedVisibility(
		visible = visible,
		modifier = modifier,
		enter = enter.forPerformance(mode),
		exit = exit.forPerformance(mode),
		label = label,
		content = content
	)
}

@Composable
fun AdaptiveAnimatedVisibility(
	visibleState: MutableTransitionState<Boolean>,
	modifier: Modifier = Modifier,
	enter: EnterTransition = fadeIn() + expandIn(),
	exit: ExitTransition = fadeOut() + shrinkOut(),
	label: String = "AnimatedVisibility",
	content: @Composable AnimatedVisibilityScope.() -> Unit
) {
	val mode = LocalPerformanceMode.current
	AnimatedVisibility(
		visibleState = visibleState,
		modifier = modifier,
		enter = enter.forPerformance(mode),
		exit = exit.forPerformance(mode),
		label = label,
		content = content
	)
}

@Composable
fun RowScope.AdaptiveAnimatedVisibility(
	visible: Boolean,
	modifier: Modifier = Modifier,
	enter: EnterTransition = fadeIn() + expandHorizontally(),
	exit: ExitTransition = fadeOut() + shrinkHorizontally(),
	label: String = "AnimatedVisibility",
	content: @Composable AnimatedVisibilityScope.() -> Unit
) {
	val mode = LocalPerformanceMode.current
	this.AnimatedVisibility(
		visible = visible,
		modifier = modifier,
		enter = enter.forPerformance(mode),
		exit = exit.forPerformance(mode),
		label = label,
		content = content
	)
}

@Composable
fun ColumnScope.AdaptiveAnimatedVisibility(
	visible: Boolean,
	modifier: Modifier = Modifier,
	enter: EnterTransition = fadeIn() + expandVertically(),
	exit: ExitTransition = fadeOut() + shrinkVertically(),
	label: String = "AnimatedVisibility",
	content: @Composable AnimatedVisibilityScope.() -> Unit
) {
	val mode = LocalPerformanceMode.current
	this.AnimatedVisibility(
		visible = visible,
		modifier = modifier,
		enter = enter.forPerformance(mode),
		exit = exit.forPerformance(mode),
		label = label,
		content = content
	)
}
