/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.feature.imagemanip.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import paige.navic.feature.imagemanip.R
import paige.navic.feature.imagemanip.model.CropShape
import paige.navic.icons.Icons
import paige.navic.icons.outlined.Check
import paige.navic.icons.outlined.CropFree
import paige.navic.icons.outlined.CropSquare
import paige.navic.icons.outlined.Refresh

@Composable
internal fun ImageCropperActions(
	modifier: Modifier = Modifier,
	onReset: () -> Unit,
	selectedShape: CropShape,
	onShapeChanged: (CropShape) -> Unit
) {
	val haptics = LocalHapticFeedback.current
	val shapes = remember {
		listOf(CropShape.AspectRatio(1f), CropShape.FreeForm)
	}

	Row(
		modifier = modifier
			.fillMaxWidth()
			.padding(12.dp),
		horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
	) {
		shapes.forEachIndexed { index, shape ->
			val checked = selectedShape == shape
			val icon = when {
				checked -> Icons.Outlined.Check
				shape is CropShape.AspectRatio -> Icons.Outlined.CropSquare
				else -> Icons.Outlined.CropFree
			}
			val label = when (shape) {
				is CropShape.AspectRatio -> stringResource(R.string.imagemanip_crop_mode_square)
				else -> stringResource(R.string.imagemanip_crop_mode_freeform)
			}
			val shapes = when (index) {
				0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
				shapes.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
				else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
			}
			ToggleButton(
				checked = checked,
				onCheckedChange = { onShapeChanged(shape) },
				shapes = shapes,
				modifier = Modifier.semantics { role = Role.RadioButton },
			) {
				Icon(
					imageVector = icon,
					contentDescription = null,
				)
				Spacer(Modifier.size(ToggleButtonDefaults.IconSpacing))
				Text(label)
			}
		}
		Spacer(Modifier.weight(1f))
		FilledIconButton(
			colors = IconButtonDefaults.filledIconButtonColors(
				containerColor = MaterialTheme.colorScheme.surfaceContainer,
				contentColor = MaterialTheme.colorScheme.onSurfaceVariant
			),
			onClick = {
				haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
				onReset()
			}
		) {
			Icon(
				imageVector = Icons.Outlined.Refresh,
				contentDescription = null
			)
		}
	}
}
