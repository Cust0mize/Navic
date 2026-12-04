/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.settings.dialog

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.viewmodel.koinViewModel
import paige.navic.R
import paige.navic.core.ui.component.dialog.AlertDialog
import paige.navic.core.ui.util.DraggableListState
import paige.navic.core.ui.util.dragHandle
import paige.navic.core.ui.util.draggableItems
import paige.navic.core.ui.util.rememberDraggableListState
import paige.navic.domain.model.settings.NavbarTab
import paige.navic.domain.model.state.UiState
import paige.navic.icons.Icons
import paige.navic.icons.outlined.DragHandle
import paige.navic.ui.component.common.ErrorBox
import paige.navic.ui.screen.settings.viewmodel.NavtabsViewModel

@Composable
fun NavtabsDialog(
	presented: Boolean,
	onDismissRequest: () -> Unit
) {
	if (!presented) return

	val haptic = LocalHapticFeedback.current
	val viewModel = koinViewModel<NavtabsViewModel>()
	val state by viewModel.state.collectAsStateWithLifecycle()

	val draggableState = rememberDraggableListState { from, to ->
		viewModel.move(from, to)
		haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
	}

	when (state) {
		is UiState.Loading -> return
		is UiState.Error -> ErrorBox(state as UiState.Error)
		is UiState.Success -> {
			val config = (state as UiState.Success).data
			AlertDialog(
				title = {
					Text(stringResource(R.string.option_navigation_bar_tabs))
				},
				text = {
					LazyColumn(
						modifier = Modifier
							.fillMaxWidth()
							.heightIn(max = 300.dp),
						state = draggableState.listState,
						verticalArrangement = Arrangement.spacedBy(8.dp)
					) {
						draggableItems(
							state = draggableState,
							items = config.tabs,
							key = { tab -> tab.id }
						) { tab, isDragging ->
							NavtabRow(
								tab = tab,
								state = draggableState,
								isDragging = isDragging,
								onToggleVisibility = {
									viewModel.toggleVisibility(tab.id)
								}
							)
						}
					}
				},
				onDismissRequest = onDismissRequest,
				confirmButton = {
					Button(onClick = onDismissRequest) {
						Text(stringResource(R.string.action_ok))
					}
				}
			)
		}
	}
}

@Composable
private fun NavtabRow(
	tab: NavbarTab,
	state: DraggableListState,
	isDragging: Boolean,
	onToggleVisibility: () -> Unit
) {
	val elevation by animateDpAsState(
		if (isDragging) 4.dp else 0.dp,
		animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
	)

	Surface(
		shadowElevation = elevation,
		modifier = Modifier.fillMaxWidth(),
		shape = MaterialTheme.shapes.large
	) {
		Row(
			modifier = Modifier
				.fillMaxWidth()
				.padding(8.dp),
			horizontalArrangement = Arrangement.SpaceBetween,
			verticalAlignment = Alignment.CenterVertically
		) {
			Checkbox(
				enabled = tab.id != NavbarTab.Id.LIBRARY,
				checked = tab.visible,
				onCheckedChange = { _ ->
					onToggleVisibility()
				}
			)
			Text(tab.id.name.lowercase().replaceFirstChar { it.uppercase() })
			Box(
				modifier = Modifier
					.size(40.dp)
					.dragHandle(
						state = state,
						key = tab.id
					),
				contentAlignment = Alignment.Center
			) {
				Icon(
					Icons.Outlined.DragHandle,
					contentDescription = stringResource(R.string.action_reorder),
					tint = MaterialTheme.colorScheme.onSurfaceVariant
				)
			}
		}
	}
}
