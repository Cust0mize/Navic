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

val Icons.Outlined.Save: ImageVector
	get() {
		if (_Save != null) {
			return _Save!!
		}
		_Save = ImageVector.Builder(
			name = "Save",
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
				lineTo(16.18f, 3f)
				quadToRelative(0.4f, 0f, 0.76f, 0.15f)
				reflectiveQuadToRelative(0.64f, 0.43f)
				lineToRelative(2.85f, 2.85f)
				quadTo(20.7f, 6.7f, 20.85f, 7.06f)
				reflectiveQuadTo(21f, 7.82f)
				lineTo(21f, 19f)
				quadToRelative(0f, 0.82f, -0.59f, 1.41f)
				reflectiveQuadTo(19f, 21f)
				lineTo(5f, 21f)
				close()
				moveTo(19f, 7.85f)
				lineTo(16.15f, 5f)
				lineTo(5f, 5f)
				lineTo(5f, 19f)
				lineTo(19f, 19f)
				lineTo(19f, 7.85f)
				close()
				moveTo(14.12f, 17.13f)
				quadTo(15f, 16.25f, 15f, 15f)
				reflectiveQuadToRelative(-0.88f, -2.13f)
				reflectiveQuadTo(12f, 12f)
				reflectiveQuadTo(9.88f, 12.88f)
				reflectiveQuadTo(9f, 15f)
				reflectiveQuadToRelative(0.88f, 2.13f)
				reflectiveQuadTo(12f, 18f)
				reflectiveQuadToRelative(2.13f, -0.88f)
				close()
				moveTo(7f, 10f)
				horizontalLineToRelative(7f)
				quadToRelative(0.43f, 0f, 0.71f, -0.29f)
				reflectiveQuadTo(15f, 9f)
				lineTo(15f, 7f)
				quadToRelative(0f, -0.43f, -0.29f, -0.71f)
				reflectiveQuadTo(14f, 6f)
				lineTo(7f, 6f)
				quadTo(6.58f, 6f, 6.29f, 6.29f)
				reflectiveQuadTo(6f, 7f)
				lineTo(6f, 9f)
				quadTo(6f, 9.42f, 6.29f, 9.71f)
				reflectiveQuadTo(7f, 10f)
				close()
				moveTo(5f, 7.85f)
				lineTo(5f, 19f)
				lineTo(5f, 5f)
				lineTo(5f, 7.85f)
				close()
			}
		}.build()

		return _Save!!
	}

@Suppress("ObjectPropertyName")
private var _Save: ImageVector? = null
