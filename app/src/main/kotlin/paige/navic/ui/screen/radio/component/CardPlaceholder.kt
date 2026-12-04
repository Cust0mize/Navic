/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.radio.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import paige.navic.core.ui.modifier.shimmerLoading

@Composable
fun RadioListScreenCardPlaceholder() {
	Box(
		modifier = Modifier
			.size(172.dp, 103.dp)
			.clip(MaterialTheme.shapes.medium)
			.shimmerLoading()
	)
}
