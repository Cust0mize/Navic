/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.component.dialog

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import paige.navic.R
import paige.navic.core.ui.component.SegmentedListButton
import paige.navic.core.ui.component.SegmentedListButtonDefaults
import paige.navic.core.ui.component.dialog.FormDialog
import paige.navic.icons.Icons
import paige.navic.icons.outlined.PlaylistAdd
import paige.navic.playback.model.PendingQueueReplaceAction

@Composable
fun QueueReplaceConfirmationDialog(
	action: PendingQueueReplaceAction? = null,
	showDialog: Boolean = action != null,
	onDismissRequest: () -> Unit,
	onReplaceQueue: () -> Unit,
	onPlayNext: () -> Unit,
	onAddToQueue: () -> Unit
) {
	if (showDialog && action != null) {
		FormDialog(
			onDismissRequest = onDismissRequest,
			icon = {
				Icon(
					imageVector = Icons.Outlined.PlaylistAdd,
					contentDescription = null
				)
			},
			title = { Text(stringResource(R.string.title_replace_queue)) },
			content = {
				Text(
					text = stringResource(R.string.notice_replace_queue),
					textAlign = TextAlign.Center
				)
			},
			buttons = {
				SegmentedListButton(
					modifier = Modifier.fillMaxWidth(),
					onClick = onReplaceQueue,
					shapes = SegmentedListButtonDefaults.shapes(index = 0, count = 4),
					colors = SegmentedListButtonDefaults.primaryColors()
				) {
					Text(stringResource(R.string.action_replace_queue))
				}
				SegmentedListButton(
					modifier = Modifier.fillMaxWidth(),
					onClick = onPlayNext,
					shapes = SegmentedListButtonDefaults.shapes(index = 1, count = 4)
				) {
					Text(stringResource(R.string.action_play_next))
				}
				SegmentedListButton(
					modifier = Modifier.fillMaxWidth(),
					onClick = onAddToQueue,
					shapes = SegmentedListButtonDefaults.shapes(index = 2, count = 4)
				) {
					Text(stringResource(R.string.action_add_to_queue))
				}
				SegmentedListButton(
					modifier = Modifier.fillMaxWidth(),
					onClick = onDismissRequest,
					shapes = SegmentedListButtonDefaults.shapes(index = 3, count = 4)
				) {
					Text(stringResource(R.string.action_cancel))
				}
			}
		)
	}
}
