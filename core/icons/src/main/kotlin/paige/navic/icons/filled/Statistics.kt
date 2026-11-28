/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.icons.filled

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import paige.navic.icons.Icons

val Icons.Filled.Statistics: ImageVector
	get() {
		if (_Statistics != null) {
			return _Statistics!!
		}
		_Statistics = ImageVector.Builder(
			name = "Outlined.Statistics",
			defaultWidth = 24.dp,
			defaultHeight = 24.dp,
			viewportWidth = 24f,
			viewportHeight = 24f
		).apply {
			path(fill = SolidColor(Color.White)) {
				moveTo(3f, 21f)
				quadToRelative(-0.42f, 0f, -0.71f, -0.29f)
				quadTo(2f, 20.43f, 2f, 20f)
				lineTo(2f, 10f)
				quadTo(2f, 9.57f, 2.29f, 9.29f)
				reflectiveQuadTo(3f, 9f)
				lineTo(6.5f, 9f)
				quadTo(6.93f, 9f, 7.21f, 9.29f)
				reflectiveQuadTo(7.5f, 10f)
				lineTo(7.5f, 20f)
				quadToRelative(0f, 0.43f, -0.29f, 0.71f)
				reflectiveQuadTo(6.5f, 21f)
				lineTo(3f, 21f)
				close()
				moveTo(10.25f, 21f)
				quadToRelative(-0.42f, 0f, -0.71f, -0.29f)
				quadTo(9.25f, 20.43f, 9.25f, 20f)
				lineTo(9.25f, 4f)
				quadToRelative(0f, -0.43f, 0.29f, -0.71f)
				quadTo(9.83f, 3f, 10.25f, 3f)
				horizontalLineToRelative(3.5f)
				quadToRelative(0.43f, 0f, 0.71f, 0.29f)
				reflectiveQuadTo(14.75f, 4f)
				lineTo(14.75f, 20f)
				quadToRelative(0f, 0.43f, -0.29f, 0.71f)
				reflectiveQuadTo(13.75f, 21f)
				horizontalLineToRelative(-3.5f)
				close()
				moveTo(17.5f, 21f)
				quadToRelative(-0.43f, 0f, -0.71f, -0.29f)
				quadTo(16.5f, 20.43f, 16.5f, 20f)
				lineTo(16.5f, 12f)
				quadToRelative(0f, -0.43f, 0.29f, -0.71f)
				reflectiveQuadTo(17.5f, 11f)
				lineTo(21f, 11f)
				quadToRelative(0.43f, 0f, 0.71f, 0.29f)
				reflectiveQuadTo(22f, 12f)
				verticalLineToRelative(8f)
				quadToRelative(0f, 0.43f, -0.29f, 0.71f)
				reflectiveQuadTo(21f, 21f)
				lineTo(17.5f, 21f)
				close()
			}
		}.build()

		return _Statistics!!
	}

@Suppress("ObjectPropertyName")
private var _Statistics: ImageVector? = null
