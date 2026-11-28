/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.feature.imagemanip.model

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

@Immutable
data class CropState(
	val bitmap: Bitmap,
	val imageBitmap: ImageBitmap = bitmap.asImageBitmap(),
	val cropRect: Rect = Rect.Zero,
	val imageRect: Rect = Rect.Zero,
	val handles: HandlesRect = HandlesRect(),
	val canvasSize: Size = Size.Zero,
	val isDragging: Boolean = false,
	val aspectRatio: Float = 0f
)
