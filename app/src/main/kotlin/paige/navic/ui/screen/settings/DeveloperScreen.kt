/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.core.navigation.LocalNavStack
import paige.navic.core.navigation.Screen
import paige.navic.core.ui.component.SegmentedListButton
import paige.navic.core.ui.component.SegmentedListButtonDefaults
import paige.navic.core.ui.component.SegmentedListItem
import paige.navic.core.ui.component.SegmentedListItemDefaults
import paige.navic.core.ui.component.dialog.FormDialog
import paige.navic.core.ui.component.toolbar.NestedTopBar
import paige.navic.core.ui.component.toolbar.NestedTopBarDefaults
import paige.navic.designsystem.theme.LocalSizeClass
import paige.navic.domain.manager.ui.SnackBarManager
import paige.navic.preferences.PreferenceManager
import paige.navic.ui.screen.settings.component.SettingsGroup
import paige.navic.ui.screen.settings.component.SettingsGroupDefaults
import paige.navic.ui.screen.settings.component.SettingsNavItem
import paige.navic.util.rebirth

@Composable
fun SettingsDeveloperScreen() {
	val backStack = LocalNavStack.current
	val sizeClass = LocalSizeClass.current
	val hideBack = sizeClass.widthSizeClass >= WindowWidthSizeClass.Medium
	var exceptionConfirmationShown by rememberSaveable { mutableStateOf(false) }
	val preferenceManager = koinInject<PreferenceManager>()
	val snackBarManager = koinInject<SnackBarManager>()
	val context = LocalContext.current

	Scaffold(
		topBar = {
			NestedTopBar(
				title = { Text(stringResource(R.string.title_developer)) },
				navigationAction = {
					if (!hideBack) {
						NestedTopBarDefaults.NavigationAction()
					}
				}
			)
		}
	) { innerPadding ->
		CompositionLocalProvider(
			LocalMinimumInteractiveComponentSize provides 0.dp
		) {
			Column(
				modifier = Modifier
					.padding(innerPadding)
					.verticalScroll(rememberScrollState())
					.padding(horizontal = 16.dp),
				verticalArrangement = Arrangement.spacedBy(SettingsGroupDefaults.GapBetweenGroups)
			) {
				SettingsGroup {
					SettingsNavItem(
						onClick = {
							preferenceManager.shushQueueDuplicateDialog = false
						},
						content = { Text(stringResource(R.string.action_reset_dont_show_agains)) },
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 0, count = 2)
					)

					SettingsNavItem(
						onClick = dropUnlessResumed {
							backStack.lastOrNull()?.let {
								if (it is Screen.Settings.Developer) {
									backStack.add(Screen.Settings.Logs)
								}
							}
						},
						content = { Text(stringResource(R.string.title_logs)) },
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 1, count = 2)
					)
				}

				SettingsGroup {
					SegmentedListItem(
						onClick = { snackBarManager.notify(R.string.action_test_snack_bar) },
						content = { Text(stringResource(R.string.action_test_snack_bar)) },
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 0, count = 3)
					)
					SegmentedListItem(
						onClick = { exceptionConfirmationShown = true },
						content = { Text(stringResource(R.string.action_test_exception_handler)) },
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 1, count = 3),
						colors = SegmentedListItemDefaults.segmentedErrorColors()
					)
					SegmentedListItem(
						onClick = {
							context.rebirth()
						},
						content = { Text(stringResource(R.string.action_restart_application)) },
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 2, count = 3)
					)
				}
			}
		}
	}

	if (exceptionConfirmationShown) {
		FormDialog(
			onDismissRequest = { exceptionConfirmationShown = false },
			title = { Text(stringResource(R.string.title_confirm)) },
			content = { Text(stringResource(R.string.info_exception_handler)) },
			buttons = {
				SegmentedListButton(
					modifier = Modifier.fillMaxWidth(),
					onClick = {
						exceptionConfirmationShown = false
						throw Error("Testing exception handler")
					},
					shapes = SegmentedListButtonDefaults.shapes(index = 0, count = 2),
					colors = SegmentedListButtonDefaults.errorColors()
				) {
					Text(stringResource(R.string.action_ok))
				}
				SegmentedListButton(
					modifier = Modifier.fillMaxWidth(),
					onClick = { exceptionConfirmationShown = false },
					shapes = SegmentedListButtonDefaults.shapes(index = 1, count = 2)
				) {
					Text(stringResource(R.string.action_cancel))
				}
			},
		)
	}
}
