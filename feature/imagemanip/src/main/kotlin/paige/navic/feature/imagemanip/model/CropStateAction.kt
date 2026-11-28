/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.feature.imagemanip.model

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size

interface CropStateAction {
	data object Reset : CropStateAction
	data class DragStart(val offset: Offset) : CropStateAction
	data class DragBy(val offset: Offset) : CropStateAction
	data object DragEnd : CropStateAction
	data class CanvasSizeChanged(val size: Size) : CropStateAction
}
