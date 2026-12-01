/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.component.layout

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import paige.navic.icons.Icons
import paige.navic.icons.filled.SkipNext
import paige.navic.icons.filled.SkipPrevious
import paige.navic.preferences.PreferenceManager
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun Swiper(
	onSwipeLeft: () -> Unit,
	onSwipeRight: () -> Unit,
	onSwipeUp: () -> Unit,
	onSwipeDown: () -> Unit,
	swipeLeftAccessibilityLabel: String,
	swipeRightAccessibilityLabel: String,
	modifier: Modifier = Modifier,
	swipeThresholdX: Float = 200f,
	swipeThresholdY: Float = 100f,
	enabled: Boolean = true,
	background: @Composable (BoxScope.() -> Unit)? = null,
	content: @Composable BoxScope.() -> Unit
) {
	val preferenceManager = koinInject<PreferenceManager>()
	val coroutineScope = rememberCoroutineScope()
	val haptic = LocalHapticFeedback.current
	val swipeSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
	val settleSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()

	val offsetX = remember { Animatable(0f) }
	val offsetY = remember { Animatable(0f) }

	var isPastXThreshold by remember { mutableStateOf(false) }

	fun handleSwipeXRelease() {
		coroutineScope.launch {
			val targetValue = offsetX.value

			if (abs(targetValue) > swipeThresholdX) {
				if (targetValue > 0) {
					onSwipeRight()
				} else {
					onSwipeLeft()
				}
				offsetX.animateTo(
					targetValue = if (targetValue > 0) targetValue + 50f else targetValue - 50f,
					animationSpec = swipeSpec
				)
			}

			offsetX.animateTo(
				targetValue = 0f,
				animationSpec = settleSpec
			)
		}
	}

	fun handleSwipeYRelease() {
		coroutineScope.launch {
			if (offsetY.value > swipeThresholdY) {
				offsetY.animateTo(offsetY.value * 5, animationSpec = settleSpec)
				onSwipeDown()
			} else if (offsetY.value < -swipeThresholdY) {
				onSwipeUp()
				offsetY.animateTo(0f, animationSpec = settleSpec)
			} else {
				offsetY.animateTo(0f, animationSpec = settleSpec)
			}
		}
	}

	LaunchedEffect(offsetX.value) {
		val pastLimit = abs(offsetX.value) > swipeThresholdX
		if (pastLimit && !isPastXThreshold) {
			haptic.performHapticFeedback(HapticFeedbackType.LongPress)
		}
		isPastXThreshold = pastLimit
	}

	Box(
		modifier = modifier
			.fillMaxWidth(),
		contentAlignment = Alignment.Center
	) {
		val progress = (abs(offsetX.value) / swipeThresholdX).coerceAtLeast(0f)

		background?.invoke(this@Box)

		Row(
			modifier = Modifier
				.matchParentSize()
				.padding(horizontal = 16.dp),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.SpaceBetween
		) {
			SwipeIndicatorIcon(
				icon = Icons.Filled.SkipPrevious,
				isVisible = offsetX.value > 0,
				progress = progress
			)
			SwipeIndicatorIcon(
				icon = Icons.Filled.SkipNext,
				isVisible = offsetX.value < 0,
				progress = progress
			)
		}

		Box(
			modifier = Modifier
				.offset { IntOffset(offsetX.value.roundToInt(), offsetY.value.roundToInt()) }
				.draggable(
					enabled = enabled && preferenceManager.swipeToSkip,
					orientation = Orientation.Horizontal,
					state = rememberDraggableState { delta ->
						coroutineScope.launch {
							offsetX.snapTo(offsetX.value + delta)
						}
					},
					onDragStopped = { handleSwipeXRelease() }
				)
				.draggable(
					enabled = enabled && preferenceManager.hideIfIdle && preferenceManager.miniPlayerSwipeToDismiss,
					orientation = Orientation.Vertical,
					state = rememberDraggableState { delta ->
						coroutineScope.launch {
							offsetY.snapTo(offsetY.value + delta)
						}
					},
					onDragStopped = { handleSwipeYRelease() }
				)
				.then(
					if (enabled) {
						Modifier.semantics {
							customActions = listOf(
								CustomAccessibilityAction(
									label = swipeLeftAccessibilityLabel,
									action = {
										onSwipeLeft()
										true
									}
								),
								CustomAccessibilityAction(
									label = swipeRightAccessibilityLabel,
									action = {
										onSwipeRight()
										true
									}
								)
							)
						}
					} else Modifier)
		) {
			content()
		}
	}
}

@Composable
private fun SwipeIndicatorIcon(
	icon: ImageVector,
	isVisible: Boolean,
	progress: Float
) {
	Icon(
		imageVector = icon,
		contentDescription = null,
		tint = MaterialTheme.colorScheme.onSurface,
		modifier = Modifier
			.padding((progress * 10).dp)
			.size(32.dp)
			.alpha(if (isVisible) progress else 0f)
			.scale(if (isVisible) 0.5f + (progress * 0.5f) else 0.5f)
	)
}
