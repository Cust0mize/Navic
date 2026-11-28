/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.feature.imagemanip.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import paige.navic.feature.imagemanip.controller.CropController
import paige.navic.feature.imagemanip.model.CropShape
import paige.navic.feature.imagemanip.model.CropStateAction

@Composable
fun ImageCropper(
	modifier: Modifier = Modifier,
	cropController: CropController
) {
	val state by cropController.state.collectAsStateWithLifecycle()
	val options = cropController.cropOptions
	val colors = cropController.cropColors

	key(cropController) {
		Box(
			modifier = modifier.fillMaxSize(),
			contentAlignment = Alignment.Center
		) {
			Canvas(
				modifier = Modifier
					.fillMaxSize()
					.systemGestureExclusion()
					.pointerInput(Unit) {
						detectDragGestures(
							onDragStart = { offset ->
								cropController.emitAction(CropStateAction.DragStart(offset))
							},
							onDragEnd = {
								cropController.emitAction(CropStateAction.DragEnd)
							},
							onDrag = { change, dragAmount ->
								change.consume()
								cropController.emitAction(CropStateAction.DragBy(dragAmount))
							}
						)
					}
					.onSizeChanged { size ->
						cropController.emitAction(CropStateAction.CanvasSizeChanged(size.toSize()))
					}
			) {
				drawImage(
					image = state.imageBitmap,
					topLeft = state.imageRect.topLeft
				)
				clipPath(
					path = Path().apply {
						addRect(state.cropRect)
					},
					clipOp = ClipOp.Difference
				) {
					drawRect(
						color = colors.overlayColor,
						topLeft = state.imageRect.topLeft,
						size = state.imageRect.size
					)
				}
				drawRect(
					color = colors.borderColor,
					topLeft = state.cropRect.topLeft,
					size = state.cropRect.size,
					style = Stroke(width = 2.dp.toPx())
				)

				val handles = if (options.cropShape is CropShape.FreeForm) {
					state.handles.getAllHandles()
				} else {
					state.handles.getCornerHandles()
				}

				handles.forEach { handle ->
					drawOval(
						color = colors.borderColor,
						topLeft = handle.topLeft,
						size = handle.size,
						style = Fill
					)
				}
			}
		}
	}
}
