/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.feature.imagemanip.model

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object CropDefaults {
	fun cropOptions(
		cropShape: CropShape = CropShape.Original,
		contentScale: ContentScale = ContentScale.Fit,
		handleRadius: Dp = 8.dp,
		handlePadding: Dp = 10.dp
	): CropOptions = CropOptions(
		cropShape = cropShape,
		contentScale = contentScale,
		handleRadius = handleRadius,
		handlePadding = handlePadding
	)

	fun cropColors(
		borderColor: Color = Color.White,
		overlayColor: Color = Color.Black.copy(alpha = 0.5f)
	): CropColors = CropColors(
		borderColor = borderColor,
		overlayColor = overlayColor
	)
}
