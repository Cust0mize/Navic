/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.icons.outlined

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import paige.navic.icons.Icons

val Icons.Outlined.SdCardAlert: ImageVector
	get() {
		if (_SdCardAlert != null) {
			return _SdCardAlert!!
		}
		_SdCardAlert =
			ImageVector.Builder(
				name = "SdCardAlert",
				defaultWidth = 24.dp,
				defaultHeight = 24.dp,
				viewportWidth = 24f,
				viewportHeight = 24f,
			)
				.apply {
					path(
						fill = SolidColor(Color.White),
						fillAlpha = 1f,
						stroke = null,
						strokeAlpha = 1f,
						strokeLineWidth = 1f,
						strokeLineCap = StrokeCap.Butt,
						strokeLineJoin = StrokeJoin.Bevel,
						strokeLineMiter = 1f,
						pathFillType = PathFillType.NonZero,
					) {
						moveTo(6f, 22f)
						quadTo(5.18f, 22f, 4.59f, 21.41f)
						reflectiveQuadTo(4f, 20f)
						verticalLineTo(8f)
						lineTo(10f, 2f)
						horizontalLineToRelative(8f)
						quadToRelative(0.82f, 0f, 1.41f, 0.59f)
						reflectiveQuadTo(20f, 4f)
						verticalLineTo(20f)
						quadToRelative(0f, 0.82f, -0.59f, 1.41f)
						reflectiveQuadTo(18f, 22f)
						horizontalLineTo(6f)
						close()
						moveTo(6f, 20f)
						horizontalLineTo(18f)
						verticalLineTo(4f)
						horizontalLineTo(10.85f)
						lineTo(6f, 8.85f)
						verticalLineTo(20f)
						close()
						moveToRelative(6f, -3f)
						quadToRelative(0.43f, 0f, 0.71f, -0.29f)
						quadTo(13f, 16.43f, 13f, 16f)
						reflectiveQuadTo(12.71f, 15.29f)
						reflectiveQuadTo(12f, 15f)
						reflectiveQuadToRelative(-0.71f, 0.29f)
						reflectiveQuadTo(11f, 16f)
						reflectiveQuadToRelative(0.29f, 0.71f)
						reflectiveQuadTo(12f, 17f)
						close()
						moveTo(11f, 13f)
						horizontalLineToRelative(2f)
						verticalLineTo(8f)
						horizontalLineTo(11f)
						verticalLineToRelative(5f)
						close()
						moveTo(6f, 20f)
						horizontalLineToRelative(4.85f)
						horizontalLineTo(18f)
						horizontalLineTo(6f)
						close()
					}
				}
				.build()
		return _SdCardAlert!!
	}

@Suppress("CheckReturnValue")
private var _SdCardAlert: ImageVector? = null
