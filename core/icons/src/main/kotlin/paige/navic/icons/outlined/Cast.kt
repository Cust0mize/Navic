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

val Icons.Outlined.Cast: ImageVector
	get() {
		if (_Cast != null) {
			return _Cast!!
		}
		_Cast =
			ImageVector.Builder(
				name = "Outlined.Cast",
				defaultWidth = 24.dp,
				defaultHeight = 24.dp,
				viewportWidth = 24f,
				viewportHeight = 24f,
			)
				.apply {
					path(
						fill = SolidColor(Color.Black),
						fillAlpha = 1f,
						stroke = null,
						strokeAlpha = 1f,
						strokeLineWidth = 1f,
						strokeLineCap = StrokeCap.Butt,
						strokeLineJoin = StrokeJoin.Bevel,
						strokeLineMiter = 1f,
						pathFillType = PathFillType.NonZero,
					) {
						moveTo(12f, 12f)
						close()
						moveTo(22f, 6f)
						verticalLineTo(18f)
						quadToRelative(0f, 0.82f, -0.59f, 1.41f)
						reflectiveQuadTo(20f, 20f)
						horizontalLineTo(15.95f)
						quadToRelative(-0.43f, 0f, -0.71f, -0.29f)
						quadTo(14.95f, 19.43f, 14.95f, 19f)
						reflectiveQuadToRelative(0.29f, -0.71f)
						reflectiveQuadTo(15.95f, 18f)
						horizontalLineTo(20f)
						verticalLineTo(6f)
						horizontalLineTo(4f)
						verticalLineTo(6.15f)
						quadTo(4f, 6.57f, 3.71f, 6.86f)
						reflectiveQuadTo(3f, 7.15f)
						reflectiveQuadTo(2.29f, 6.86f)
						quadTo(2f, 6.57f, 2f, 6.15f)
						verticalLineTo(6f)
						quadTo(2f, 5.18f, 2.59f, 4.59f)
						reflectiveQuadTo(4f, 4f)
						horizontalLineTo(20f)
						quadToRelative(0.83f, 0f, 1.41f, 0.59f)
						quadTo(22f, 5.18f, 22f, 6f)
						close()
						moveTo(8f, 20f)
						quadTo(7.6f, 20f, 7.3f, 19.76f)
						reflectiveQuadTo(6.93f, 19.13f)
						quadTo(6.65f, 17.55f, 5.51f, 16.45f)
						reflectiveQuadTo(2.8f, 15.08f)
						quadTo(2.43f, 15.03f, 2.21f, 14.71f)
						reflectiveQuadTo(2f, 14f)
						quadTo(2f, 13.58f, 2.28f, 13.29f)
						reflectiveQuadTo(2.93f, 13.05f)
						quadToRelative(2.35f, 0.3f, 4.01f, 1.98f)
						reflectiveQuadToRelative(1.99f, 4.03f)
						quadToRelative(0.05f, 0.4f, -0.22f, 0.68f)
						reflectiveQuadTo(8f, 20f)
						close()
						moveToRelative(4f, 0f)
						quadToRelative(-0.42f, 0f, -0.71f, -0.27f)
						reflectiveQuadToRelative(-0.34f, -0.7f)
						quadTo(10.6f, 15.83f, 8.34f, 13.6f)
						quadTo(6.08f, 11.38f, 2.88f, 11.05f)
						quadTo(2.48f, 11f, 2.24f, 10.7f)
						reflectiveQuadTo(2f, 10f)
						quadTo(2f, 9.57f, 2.26f, 9.27f)
						quadTo(2.53f, 8.98f, 2.9f, 9.02f)
						quadToRelative(4.03f, 0.33f, 6.85f, 3.13f)
						reflectiveQuadToRelative(3.2f, 6.83f)
						quadTo(13f, 19.4f, 12.71f, 19.7f)
						reflectiveQuadTo(12f, 20f)
						close()
						moveTo(3.25f, 20f)
						quadTo(2.73f, 20f, 2.36f, 19.64f)
						reflectiveQuadTo(2f, 18.75f)
						reflectiveQuadTo(2.36f, 17.86f)
						reflectiveQuadTo(3.25f, 17.5f)
						reflectiveQuadToRelative(0.89f, 0.36f)
						reflectiveQuadTo(4.5f, 18.75f)
						reflectiveQuadTo(4.14f, 19.64f)
						reflectiveQuadTo(3.25f, 20f)
						close()
					}
				}
				.build()
		return _Cast!!
	}

@Suppress("ObjectPropertyName")
private var _Cast: ImageVector? = null
