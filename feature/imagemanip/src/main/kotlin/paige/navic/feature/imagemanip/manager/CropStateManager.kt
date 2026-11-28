/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.feature.imagemanip.manager

import android.content.res.Resources
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.core.graphics.scale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import paige.navic.feature.imagemanip.model.CropShape
import paige.navic.feature.imagemanip.model.CropState
import paige.navic.feature.imagemanip.model.DragHandle
import paige.navic.feature.imagemanip.model.DragMode
import paige.navic.feature.imagemanip.util.Extensions.coerceInOrderAgnostic
import paige.navic.feature.imagemanip.util.Extensions.isInsideRect
import paige.navic.feature.imagemanip.util.GestureUtils
import paige.navic.feature.imagemanip.util.MathUtils
import kotlin.math.abs

class CropStateManager(
	bitmap: Bitmap,
	private val cropShape: CropShape,
	private val contentScale: ContentScale,
	private val handleRadius: Dp,
	private val handlePadding: Dp
) {
	private val scope = CoroutineScope(Dispatchers.Main)

	private var dragMode: DragMode = DragMode.None
	private val density get() = Resources.getSystem().displayMetrics.density
	private val handleRadiusPx: Float get() = handleRadius.value * density

	val state: StateFlow<CropState>
		field = MutableStateFlow(CropState(bitmap))

	init {
	    reset()
	}

	fun updateCanvasSize(canvasSize: Size) {
		setState(canvasSize, state.value.bitmap)
	}

	fun crop(): Bitmap {
		val state = state.value
		val bitmap = state.bitmap
		val imageRect = state.imageRect
		val cropRect = state.cropRect

		val scaleX = bitmap.width / imageRect.width
		val scaleY = bitmap.height / imageRect.height

		val cropX = ((cropRect.left - imageRect.left) * scaleX).toInt()
		val cropY = ((cropRect.top - imageRect.top) * scaleY).toInt()
		val cropWidth = (cropRect.width * scaleX).toInt()
		val cropHeight = (cropRect.height * scaleY).toInt()

		val x = cropX.coerceIn(0, bitmap.width)
		val y = cropY.coerceIn(0, bitmap.height)
		val width = cropWidth.coerceIn(0, bitmap.width - x)
		val height = cropHeight.coerceIn(0, bitmap.height - y)

		return Bitmap.createBitmap(
			/* source = */ bitmap,
			/* x = */ x,
			/* y = */ y,
			/* width = */ width,
			/* height = */ height
		)

	}

	fun reset() = scope.launch {
		setState(
			state.value.canvasSize,
			state.value.bitmap
		)
	}

	fun onDragStart(offset: Offset) {
		val activeHandle = findActiveHandle(offset)

		dragMode = when {
			activeHandle != null -> DragMode.Handle(activeHandle)
			offset.isInsideRect(state.value.cropRect) -> DragMode.Move
			else -> DragMode.None
		}

		state.update { cropState ->
			cropState.copy(
				isDragging = dragMode != DragMode.None
			)
		}

	}

	fun onDrag(dragAmount: Offset) {
		when (val dragMode = dragMode) {
			is DragMode.Handle -> dragHandles(dragMode.handle, dragAmount)
			DragMode.Move -> moveCropRect(dragAmount)
			DragMode.None -> {}
		}
	}

	fun onDragEnd() {
		state.update { cropState ->
			cropState.copy(
				isDragging = false
			)
		}
		dragMode = DragMode.None
	}

	private fun dragHandles(activeHandle: DragHandle, dragAmount: Offset) {
		val adjustedDragAmount = if (cropShape is CropShape.FreeForm) {
			dragAmount
		} else {
			getDragAmountForShape(dragAmount, activeHandle)
		}

		GestureUtils.getNewRectMeasures(
			activeHandle = activeHandle,
			dragAmount = adjustedDragAmount,
			imageRect = state.value.imageRect,
			cropRect = state.value.cropRect,
			minCropSize = MIN_CROP_SIZE
		)?.let { newRect ->
			state.update {
				it.copy(
					cropRect = newRect,
					handles = GestureUtils.getNewHandleMeasures(
						newRect,
						handleRadiusPx
					)
				)
			}
		}
	}

	private fun getDragAmountForShape(dragAmount: Offset, handle: DragHandle): Offset {
		val aspectRatio = state.value.aspectRatio
		val dx = dragAmount.x
		val dy = dragAmount.y
		val xConstraint = abs(dragAmount.x)
		val xConstraintDeltaY = xConstraint / aspectRatio
		val yConstraint = abs(dragAmount.y)
		val yConstraintDeltaX = yConstraint * aspectRatio

		return when (handle) {
			DragHandle.TopLeft -> {
				val sign = if (dx < 0 && dy < 0) -1 else 1
				val xConstraintCropIn = minOf(xConstraint, xConstraintDeltaY)
				val yConstraintCropIn = minOf(yConstraint, yConstraintDeltaX)
				if (xConstraintCropIn <= yConstraintCropIn) {
					Offset(sign * xConstraint, sign * xConstraintDeltaY)
				} else {
					Offset(sign * yConstraintDeltaX, sign * yConstraint)
				}
			}

			DragHandle.TopRight -> {
				val sign = if (dx > 0 && dy < 0) -1 else 1
				val xConstraintCropIn = minOf(xConstraint, xConstraintDeltaY)
				val yConstraintCropIn = minOf(yConstraint, yConstraintDeltaX)
				if (xConstraintCropIn <= yConstraintCropIn) {
					Offset(-sign * xConstraint, sign * xConstraintDeltaY)
				} else {
					Offset(-sign * yConstraintDeltaX, sign * yConstraint)
				}

			}

			DragHandle.BottomLeft -> {
				val sign = if (dx < 0 && dy > 0) -1 else 1
				val xConstraintCropIn = minOf(xConstraint, xConstraintDeltaY)
				val yConstraintCropIn = minOf(yConstraint, yConstraintDeltaX)
				if (xConstraintCropIn <= yConstraintCropIn) {
					Offset(sign * xConstraint, -sign * xConstraintDeltaY)
				} else {
					Offset(sign * yConstraintDeltaX, -sign * yConstraint)
				}
			}

			DragHandle.BottomRight -> {
				val sign = if (dx > 0 && dy > 0) -1 else 1
				val xConstraintCropIn = minOf(xConstraint, xConstraintDeltaY)
				val yConstraintCropIn = minOf(yConstraint, yConstraintDeltaX)
				if (xConstraintCropIn <= yConstraintCropIn) {
					Offset(-sign * xConstraint, -sign * xConstraintDeltaY)
				} else {
					Offset(-sign * yConstraintDeltaX, -sign * yConstraint)
				}
			}

			else -> Offset.Zero
		}

	}

	private fun moveCropRect(dragAmount: Offset) {
		val currentRect = state.value.cropRect
		val imageRect = state.value.imageRect

		val newLeft = (currentRect.left + dragAmount.x).coerceInOrderAgnostic(
			imageRect.left,
			imageRect.right - currentRect.width
		)
		val newTop = (currentRect.top + dragAmount.y).coerceInOrderAgnostic(
			imageRect.top,
			imageRect.bottom - currentRect.height
		)

		val newRect = Rect(
			left = newLeft,
			top = newTop,
			right = newLeft + currentRect.width,
			bottom = newTop + currentRect.height
		)

		state.update {
			it.copy(
				cropRect = newRect,
				handles = GestureUtils.getNewHandleMeasures(newRect, handleRadiusPx)
			)
		}
	}

	private fun findActiveHandle(offset: Offset): DragHandle? {
		val handles = if (cropShape is CropShape.FreeForm) {
			state.value.handles.getAllNamedHandles()
		} else {
			state.value.handles.getCornerNamedHandles()
		}

		handles.forEach { (handle, handleType) ->
			val padding = handlePadding.value * density
			val paddedHandle = Rect(
				Offset(handle.left - padding, handle.top - padding),
				Size(handle.width + padding * 2, handle.height + padding * 2)
			)
			if (offset.isInsideRect(paddedHandle)) {
				return handleType
			}
		}

		return null

	}

	private fun setState(
		canvasSize: Size,
		bitmap: Bitmap
	) {
		if (canvasSize == Size.Zero) {
			return
		}

		val imageWidth = bitmap.width.toFloat()
		val imageHeight = bitmap.height.toFloat()

		val contentPadding = handlePadding.value * density
		val availableWidth = canvasSize.width - contentPadding * 2
		val availableHeight = canvasSize.height - contentPadding * 2

		val scaledSize = MathUtils.calculateScaledSize(
			srcWidth = imageWidth,
			srcHeight = imageHeight,
			dstWidth = availableWidth,
			dstHeight = availableHeight,
			contentScale = contentScale
		)

		val scaledBitmap = bitmap.scale(
			width = scaledSize.width.toInt(),
			height = scaledSize.height.toInt()
		)

		val offsetX = contentPadding + (availableWidth - scaledSize.width) / 2f
		val offsetY = contentPadding + (availableHeight - scaledSize.height) / 2f

		val aspectRatio = when (cropShape) {
			is CropShape.FreeForm -> null
			is CropShape.AspectRatio -> cropShape.ratio
			is CropShape.Original -> imageWidth / imageHeight
		}

		val cropSize: Size
		val cropOffset: Offset

		if (aspectRatio != null) {
			val availableWidth = scaledSize.width
			val availableHeight = scaledSize.height

			var cropWidth = availableWidth
			var cropHeight = cropWidth / aspectRatio

			if (cropHeight > availableHeight) {
				cropHeight = availableHeight
				cropWidth = cropHeight * aspectRatio
			}

			cropSize = Size(cropWidth, cropHeight)
			cropOffset = Offset(
				offsetX + (availableWidth - cropWidth) / 2,
				offsetY + (availableHeight - cropHeight) / 2
			)
		} else {
			cropSize = Size(scaledSize.width, scaledSize.height)
			cropOffset = Offset(offsetX, offsetY)
		}
		val cropRect = Rect(cropOffset, cropSize)

		state.update {
			it.copy(
				canvasSize = canvasSize,
				bitmap = bitmap,
				imageRect = Rect(
					offset = Offset(offsetX, offsetY),
					size = Size(scaledSize.width, scaledSize.height)
				),
				imageBitmap = scaledBitmap.asImageBitmap(),
				cropRect = cropRect,
				handles = GestureUtils.getNewHandleMeasures(cropRect, handleRadiusPx),
				aspectRatio = when (cropShape) {
					is CropShape.AspectRatio -> cropShape.ratio
					CropShape.FreeForm -> 0f
					CropShape.Original -> imageWidth / imageHeight
				}
			)
		}
	}

	companion object {
		private const val MIN_CROP_SIZE = 250f
	}
}
