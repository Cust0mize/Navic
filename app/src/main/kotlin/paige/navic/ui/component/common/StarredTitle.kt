/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.component.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import paige.navic.icons.Icons
import paige.navic.icons.filled.Star

@Composable
fun StarredTitle(
	starred: Boolean,
	modifier: Modifier = Modifier,
	verticalAlignment: Alignment.Vertical = Alignment.CenterVertically,
	content: @Composable RowScope.() -> Unit
) {
	Row(
		modifier = modifier,
		verticalAlignment = verticalAlignment,
		horizontalArrangement = Arrangement.spacedBy(4.dp)
	) {
		content()
		if (starred) {
			Icon(
				imageVector = Icons.Filled.Star,
				contentDescription = null,
				modifier = Modifier.size(16.dp)
			)
		}
	}
}
