/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.core.ui.component

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable

/**
 * wrapper for `androidx.compose.material3.TooltipBox` but simpler to use
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TooltipBox(
	text: String,
	content: @Composable () -> Unit
) {
	TooltipBox(
		positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
			positioning = TooltipAnchorPosition.Above
		),
		tooltip = { PlainTooltip { Text(text) } },
		state = rememberTooltipState(),
		content = content
	)
}
