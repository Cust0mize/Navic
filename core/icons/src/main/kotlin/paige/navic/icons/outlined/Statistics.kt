/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.icons.outlined

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import paige.navic.icons.Icons

val Icons.Outlined.Statistics: ImageVector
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
				moveTo(4f, 19f)
				lineTo(8f, 19f)
				lineTo(8f, 11f)
				lineTo(4f, 11f)
				verticalLineToRelative(8f)
				close()
				moveTo(10f, 19f)
				horizontalLineToRelative(4f)
				lineTo(14f, 5f)
				lineTo(10f, 5f)
				lineTo(10f, 19f)
				close()
				moveTo(16f, 19f)
				horizontalLineToRelative(4f)
				lineTo(20f, 13f)
				lineTo(16f, 13f)
				verticalLineToRelative(6f)
				close()
				moveTo(2f, 19f)
				lineTo(2f, 11f)
				quadToRelative(0f, -0.83f, 0.59f, -1.41f)
				reflectiveQuadTo(4f, 9f)
				lineTo(8f, 9f)
				lineTo(8f, 5f)
				quadTo(8f, 4.17f, 8.59f, 3.59f)
				reflectiveQuadTo(10f, 3f)
				horizontalLineToRelative(4f)
				quadToRelative(0.83f, 0f, 1.41f, 0.59f)
				reflectiveQuadTo(16f, 5f)
				verticalLineToRelative(6f)
				horizontalLineToRelative(4f)
				quadToRelative(0.83f, 0f, 1.41f, 0.59f)
				quadTo(22f, 12.18f, 22f, 13f)
				verticalLineToRelative(6f)
				quadToRelative(0f, 0.82f, -0.59f, 1.41f)
				reflectiveQuadTo(20f, 21f)
				lineTo(4f, 21f)
				quadToRelative(-0.82f, 0f, -1.41f, -0.59f)
				reflectiveQuadTo(2f, 19f)
				close()
			}
		}.build()

		return _Statistics!!
	}

@Suppress("ObjectPropertyName")
private var _Statistics: ImageVector? = null
