/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.settings.component

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.core.ui.component.SegmentedListItem
import paige.navic.core.ui.component.SegmentedListItemDefaults
import paige.navic.core.ui.component.dialog.AlertDialog
import paige.navic.domain.model.settings.ThemeStyle
import paige.navic.preferences.PreferenceManager

@Composable
fun <Choice> SettingsChoiceItem(
	choices: ImmutableList<Choice>,
	selectedChoice: Choice,
	onChoiceSelected: (Choice) -> Unit,
	label: @Composable (Choice) -> String,
	description: String? = null,
	choiceEnabled: (Choice) -> Boolean = { true },
	closeOnChoiceSelected: Boolean = false,
	shapes: ListItemShapes = SegmentedListItemDefaults.segmentedShapes(),
	content: @Composable () -> Unit
) {
	val preferenceManager = koinInject<PreferenceManager>()
	var choiceDialogOpen by rememberSaveable { mutableStateOf(false) }

	SegmentedListItem(
		shapes = shapes,
		onClick = { choiceDialogOpen = true },
		content = content,
		supportingContent = {
			Text(
				text = buildString {
					append(label(selectedChoice))
					description?.let { description ->
						append(" // $description")
					}
				},
				color = when (preferenceManager.themeStyle) {
					ThemeStyle.OneUI -> MaterialTheme.colorScheme.primary
					else -> LocalTextStyle.current.color
				}
			)
		}
	)

	if (choiceDialogOpen) {
		ChoiceDialog(
			onDismissRequest = { choiceDialogOpen = false },
			choices = choices,
			selectedChoice = selectedChoice,
			onChoiceSelected = onChoiceSelected,
			label = label,
			choiceEnabled = choiceEnabled,
			closeOnChoiceSelected = closeOnChoiceSelected,
			title = content
		)
	}
}

@Composable
private fun <Choice> ChoiceDialog(
	onDismissRequest: () -> Unit,
	choices: ImmutableList<Choice>,
	selectedChoice: Choice,
	onChoiceSelected: (Choice) -> Unit,
	label: @Composable (Choice) -> String,
	choiceEnabled: (Choice) -> Boolean,
	closeOnChoiceSelected: Boolean,
	title: @Composable () -> Unit
) {
	val listItemColors = ListItemDefaults.colors(
		containerColor = AlertDialogDefaults.containerColor,
		contentColor = AlertDialogDefaults.titleContentColor,
		selectedContainerColor = AlertDialogDefaults.containerColor,
		selectedContentColor = AlertDialogDefaults.titleContentColor
	)
	val listItemContentPadding = PaddingValues(
		horizontal = 4.dp,
		vertical = 10.dp
	)

	AlertDialog(
		onDismissRequest = onDismissRequest,
		title = title,
		text = {
			Column(
				modifier = Modifier
					.fillMaxWidth()
					.verticalScroll(rememberScrollState())
					.selectableGroup()
			) {
				choices.forEach { choice ->
					val selected = selectedChoice == choice
					ListItem(
						selected = selected,
						enabled = choiceEnabled(choice),
						onClick = {
							if (closeOnChoiceSelected) onDismissRequest()
							onChoiceSelected(choice)
						},
						content = { Text(label(choice)) },
						colors = listItemColors,
						contentPadding = listItemContentPadding,
						trailingContent = {
							RadioButton(
								selected = selected,
								onClick = null
							)
						}
					)
				}
			}
		},
		confirmButton = {
			Button(onClick = onDismissRequest) {
				Text(stringResource(R.string.action_ok))
			}
		}
	)
}
