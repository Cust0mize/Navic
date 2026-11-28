/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.feature.imagemanip.controller

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import paige.navic.feature.imagemanip.manager.CropStateManager
import paige.navic.feature.imagemanip.model.CropColors
import paige.navic.feature.imagemanip.model.CropDefaults
import paige.navic.feature.imagemanip.model.CropOptions
import paige.navic.feature.imagemanip.model.CropStateAction

@Composable
fun rememberCropController(
	bitmap: Bitmap,
	cropOptions: CropOptions = CropDefaults.cropOptions(),
	cropColors: CropColors = CropDefaults.cropColors()
): CropController = remember(bitmap, cropOptions, cropColors) {
	CropController(bitmap, cropOptions, cropColors)
}

class CropController(
	bitmap: Bitmap,
	val cropOptions: CropOptions,
	val cropColors: CropColors
) {
	private val stateManager: CropStateManager = CropStateManager(
		bitmap = bitmap,
		cropShape = cropOptions.cropShape,
		contentScale = cropOptions.contentScale,
		handleRadius = cropOptions.handleRadius,
		handlePadding = cropOptions.handlePadding
	)

	val state = stateManager.state

	fun crop(): Bitmap = stateManager.crop()

	internal fun emitAction(action: CropStateAction) {
		when (action) {
			is CropStateAction.Reset -> stateManager.reset()
			is CropStateAction.DragStart -> stateManager.onDragStart(action.offset)
			is CropStateAction.DragBy -> stateManager.onDrag(action.offset)
			is CropStateAction.DragEnd -> stateManager.onDragEnd()
			is CropStateAction.CanvasSizeChanged -> stateManager.updateCanvasSize(action.size)
		}
	}
}
