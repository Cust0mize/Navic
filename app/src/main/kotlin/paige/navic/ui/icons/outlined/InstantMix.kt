/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.icons.outlined

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import paige.navic.ui.icons.Icons

val Icons.Outlined.InstantMix: ImageVector
	get() {
		if (_InstantMix != null) {
			return _InstantMix!!
		}
		_InstantMix = ImageVector.Builder(
			name = "Outlined.InstantMix",
			defaultWidth = 24.dp,
			defaultHeight = 24.dp,
			viewportWidth = 24f,
			viewportHeight = 24f
		).apply {
			path(fill = SolidColor(Color.White)) {
				moveTo(7f, 18f)
				horizontalLineToRelative(2f)
				verticalLineTo(6f)
				horizontalLineTo(7f)
				verticalLineToRelative(12f)
				close()
				moveTo(11f, 22f)
				horizontalLineToRelative(2f)
				verticalLineTo(2f)
				horizontalLineToRelative(-2f)
				verticalLineToRelative(20f)
				close()
				moveTo(3f, 14f)
				horizontalLineToRelative(2f)
				verticalLineToRelative(-4f)
				horizontalLineTo(3f)
				verticalLineToRelative(4f)
				close()
				moveTo(15f, 18f)
				horizontalLineToRelative(2f)
				verticalLineTo(6f)
				horizontalLineToRelative(-2f)
				verticalLineToRelative(12f)
				close()
				moveTo(19f, 10f)
				verticalLineToRelative(4f)
				horizontalLineToRelative(2f)
				verticalLineToRelative(-4f)
				horizontalLineToRelative(-2f)
				close()
			}
		}.build()

		return _InstantMix!!
	}

@Suppress("ObjectPropertyName")
private var _InstantMix: ImageVector? = null
