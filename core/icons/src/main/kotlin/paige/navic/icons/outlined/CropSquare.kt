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

val Icons.Outlined.CropSquare: ImageVector
	get() {
		if (_CropSquare != null) {
			return _CropSquare!!
		}
		_CropSquare = ImageVector.Builder(
			name = "CropSquare",
			defaultWidth = 24.dp,
			defaultHeight = 24.dp,
			viewportWidth = 24f,
			viewportHeight = 24f
		).apply {
			path(fill = SolidColor(Color.White)) {
				moveTo(5f, 21f)
				quadToRelative(-0.83f, 0f, -1.41f, -0.59f)
				reflectiveQuadTo(3f, 19f)
				lineTo(3f, 5f)
				quadTo(3f, 4.17f, 3.59f, 3.59f)
				reflectiveQuadTo(5f, 3f)
				lineTo(19f, 3f)
				quadToRelative(0.83f, 0f, 1.41f, 0.59f)
				reflectiveQuadTo(21f, 5f)
				lineTo(21f, 19f)
				quadToRelative(0f, 0.82f, -0.59f, 1.41f)
				reflectiveQuadTo(19f, 21f)
				lineTo(5f, 21f)
				close()
				moveTo(5f, 19f)
				lineTo(19f, 19f)
				lineTo(19f, 5f)
				lineTo(5f, 5f)
				lineTo(5f, 19f)
				close()
				moveTo(5f, 19f)
				lineTo(5f, 5f)
				lineTo(5f, 19f)
				close()
			}
		}.build()

		return _CropSquare!!
	}

@Suppress("ObjectPropertyName")
private var _CropSquare: ImageVector? = null
