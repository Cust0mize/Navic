/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.feature.imagemanip.model

import androidx.compose.runtime.Immutable
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp

@Immutable
data class CropOptions(
	val cropShape: CropShape,
	val contentScale: ContentScale,
	val handlePadding: Dp,
	val handleRadius: Dp
)
