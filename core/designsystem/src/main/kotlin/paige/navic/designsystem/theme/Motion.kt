/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.designsystem.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.material3.MotionScheme

val EmphasizedAccelerateEasing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
val EmphasizedDecelerateEasing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

object ReducedMotionScheme : MotionScheme {
	override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = snap()
	override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = snap()
	override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = snap()
	override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = snap()
	override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = snap()
	override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = snap()
}

fun MotionScheme.Companion.reduced() = ReducedMotionScheme

fun MotionScheme.imageCrossfadeMs() = when (this) {
	is ReducedMotionScheme -> 0
	else -> 500
}

fun <T> MotionScheme.crossfadeSpec(): FiniteAnimationSpec<T> = when (this) {
	is ReducedMotionScheme -> snap()
	else -> tween()
}

fun <T> MotionScheme.sheetShowMotionSpec(): FiniteAnimationSpec<T> = when (this) {
	is ReducedMotionScheme -> snap()
	else -> tween(400, easing = EmphasizedDecelerateEasing)
}

fun <T> MotionScheme.sheetHideMotionSpec(): FiniteAnimationSpec<T> = when (this) {
	is ReducedMotionScheme -> snap()
	else -> tween(600, easing = EmphasizedAccelerateEasing)
}
