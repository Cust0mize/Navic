/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.icons.outlined

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import paige.navic.icons.Icons

val Icons.Outlined.CropFree: ImageVector
	get() {
		if (_CropFree != null) {
			return _CropFree!!
		}
		_CropFree = ImageVector.Builder(
			name = "CropFree",
			defaultWidth = 24.dp,
			defaultHeight = 24.dp,
			viewportWidth = 24f,
			viewportHeight = 24f
		).apply {
			path(fill = SolidColor(Color.White)) {
				moveTo(5f, 21f)
				quadToRelative(-0.83f, 0f, -1.41f, -0.59f)
				reflectiveQuadTo(3f, 19f)
				lineTo(3f, 16f)
				quadToRelative(0f, -0.43f, 0.29f, -0.71f)
				reflectiveQuadTo(4f, 15f)
				reflectiveQuadToRelative(0.71f, 0.29f)
				reflectiveQuadTo(5f, 16f)
				verticalLineToRelative(3f)
				lineTo(8f, 19f)
				quadToRelative(0.43f, 0f, 0.71f, 0.29f)
				reflectiveQuadTo(9f, 20f)
				reflectiveQuadTo(8.71f, 20.71f)
				reflectiveQuadTo(8f, 21f)
				lineTo(5f, 21f)
				close()
				moveTo(19f, 21f)
				lineTo(16f, 21f)
				quadToRelative(-0.42f, 0f, -0.71f, -0.29f)
				quadTo(15f, 20.43f, 15f, 20f)
				reflectiveQuadToRelative(0.29f, -0.71f)
				reflectiveQuadTo(16f, 19f)
				horizontalLineToRelative(3f)
				lineTo(19f, 16f)
				quadToRelative(0f, -0.43f, 0.29f, -0.71f)
				reflectiveQuadTo(20f, 15f)
				quadToRelative(0.43f, 0f, 0.71f, 0.29f)
				reflectiveQuadTo(21f, 16f)
				verticalLineToRelative(3f)
				quadToRelative(0f, 0.82f, -0.59f, 1.41f)
				reflectiveQuadTo(19f, 21f)
				close()
				moveTo(3f, 8f)
				lineTo(3f, 5f)
				quadTo(3f, 4.17f, 3.59f, 3.59f)
				reflectiveQuadTo(5f, 3f)
				lineTo(8f, 3f)
				quadTo(8.43f, 3f, 8.71f, 3.29f)
				reflectiveQuadTo(9f, 4f)
				quadTo(9f, 4.42f, 8.71f, 4.71f)
				reflectiveQuadTo(8f, 5f)
				lineTo(5f, 5f)
				lineTo(5f, 8f)
				quadTo(5f, 8.42f, 4.71f, 8.71f)
				reflectiveQuadTo(4f, 9f)
				reflectiveQuadTo(3.29f, 8.71f)
				reflectiveQuadTo(3f, 8f)
				close()
				moveTo(19f, 8f)
				lineTo(19f, 5f)
				lineTo(16f, 5f)
				quadToRelative(-0.42f, 0f, -0.71f, -0.29f)
				reflectiveQuadTo(15f, 4f)
				quadToRelative(0f, -0.43f, 0.29f, -0.71f)
				reflectiveQuadTo(16f, 3f)
				horizontalLineToRelative(3f)
				quadToRelative(0.83f, 0f, 1.41f, 0.59f)
				reflectiveQuadTo(21f, 5f)
				lineTo(21f, 8f)
				quadToRelative(0f, 0.42f, -0.29f, 0.71f)
				reflectiveQuadTo(20f, 9f)
				reflectiveQuadTo(19.29f, 8.71f)
				reflectiveQuadTo(19f, 8f)
				close()
			}
		}.build()

		return _CropFree!!
	}

@Suppress("ObjectPropertyName")
private var _CropFree: ImageVector? = null
