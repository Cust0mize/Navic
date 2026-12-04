/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.dropUnlessResumed
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.core.navigation.LocalNavStack
import paige.navic.core.navigation.Screen
import paige.navic.core.ui.component.SegmentedListItem
import paige.navic.core.ui.component.SegmentedListItemDefaults
import paige.navic.core.ui.component.toolbar.NestedTopBar
import paige.navic.designsystem.theme.defaultFont
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.isLocal
import paige.navic.domain.model.settings.ThemeStyle
import paige.navic.icons.Icons
import paige.navic.icons.filled.BottomNavigation
import paige.navic.icons.filled.Info
import paige.navic.icons.filled.Palette
import paige.navic.icons.filled.Play
import paige.navic.icons.outlined.AccountCircle
import paige.navic.icons.outlined.ChevronForward
import paige.navic.icons.outlined.Code
import paige.navic.icons.outlined.DataTable
import paige.navic.icons.outlined.Note
import paige.navic.preferences.PreferenceManager
import paige.navic.ui.screen.settings.component.SettingsGroup
import paige.navic.ui.screen.settings.component.SettingsGroupDefaults

@Composable
fun SettingsScreen() {
	val sessionManager = koinInject<SessionManager>()
	val isLocal = sessionManager.isLocal()
	val pageCount = if (isLocal) 6 else 7
	Scaffold(
		topBar = { NestedTopBar({ Text(stringResource(R.string.title_settings)) }) }
	) { innerPadding ->
		Column(
			modifier = Modifier
				.padding(innerPadding)
				.verticalScroll(rememberScrollState())
				.padding(horizontal = 16.dp),
			verticalArrangement = Arrangement.spacedBy(SettingsGroupDefaults.GapBetweenGroups)
		) {
			SettingsGroup {
				PageRow(
					destination = Screen.Settings.Appearance,
					icon = Icons.Filled.Palette,
					iconSize = 24.dp,
					title = R.string.title_appearance,
					subtitle = R.string.subtitle_appearance,
					shapes = SegmentedListItemDefaults.segmentedShapes(index = 0, count = pageCount)
				)
				PageRow(
					destination = Screen.Settings.NowPlaying,
					icon = Icons.Filled.Play,
					iconSize = 24.dp,
					title = R.string.title_now_playing,
					subtitle = R.string.subtitle_now_playing,
					shapes = SegmentedListItemDefaults.segmentedShapes(index = 1, count = pageCount)
				)
				PageRow(
					destination = Screen.Settings.BottomAppBar,
					icon = Icons.Filled.BottomNavigation,
					iconSize = 24.dp,
					title = R.string.title_bottom_app_bar,
					subtitle = R.string.subtitle_bottom_app_bar,
					shapes = SegmentedListItemDefaults.segmentedShapes(index = 2, count = pageCount)
				)
				PageRow(
					destination = Screen.Settings.Playback,
					icon = Icons.Outlined.Note,
					iconSize = 24.dp,
					title = R.string.title_playback,
					subtitle = R.string.subtitle_playback,
					shapes = SegmentedListItemDefaults.segmentedShapes(index = 3, count = pageCount)
				)
				PageRow(
					destination = Screen.Settings.DataStorage,
					icon = Icons.Outlined.DataTable,
					iconSize = 24.dp,
					title = R.string.title_data_storage,
					subtitle = R.string.subtitle_data_storage,
					shapes = SegmentedListItemDefaults.segmentedShapes(index = 4, count = pageCount)
				)
				if (!isLocal) {
					PageRow(
						destination = Screen.Settings.ConnectionOptions,
						icon = Icons.Outlined.AccountCircle,
						iconSize = 24.dp,
						title = R.string.option_connection_options,
						subtitle = R.string.subtitle_connection_options,
						shapes = SegmentedListItemDefaults.segmentedShapes(
							index = 5,
							count = pageCount
						)
					)
				}
				PageRow(
					destination = Screen.Settings.Developer,
					icon = Icons.Outlined.Code,
					iconSize = 24.dp,
					title = R.string.title_developer,
					subtitle = R.string.subtitle_developer,
					shapes = SegmentedListItemDefaults.segmentedShapes(
						index = if (isLocal) 5 else 6,
						count = pageCount
					)
				)
			}
			SettingsGroup {
				PageRow(
					destination = Screen.Settings.About,
					icon = Icons.Filled.Info,
					title = R.string.title_about,
					subtitle = R.string.subtitle_about
				)
			}
		}
	}
}

@Composable
private fun PageRow(
	destination: Screen? = null,
	icon: ImageVector,
	iconSize: Dp = 22.dp,
	title: Int,
	subtitle: Int,
	shapes: ListItemShapes = SegmentedListItemDefaults.segmentedShapes()
) {
	val backStack = LocalNavStack.current
	val preferenceManager = koinInject<PreferenceManager>()
	SegmentedListItem(
		shapes = shapes,
		onClick = dropUnlessResumed {
			destination?.let { destination ->
				backStack.lastOrNull()?.let {
					if (it is Screen.Settings) {
						if (it !is Screen.Settings.Root) {
							backStack.removeLastOrNull()
						}
						backStack.add(destination)
					}
				}
			}
		},
		contentPadding = PaddingValues(
			if (preferenceManager.themeStyle == ThemeStyle.Material) 16.dp else 12.dp
		)
	) {
		Row(
			horizontalArrangement = Arrangement.spacedBy(12.dp),
			verticalAlignment = Alignment.CenterVertically
		) {
			if (preferenceManager.themeStyle == ThemeStyle.Material) {
				Column(
					modifier = Modifier
						.size(40.dp)
						.background(MaterialTheme.colorScheme.primary, CircleShape),
					horizontalAlignment = Alignment.CenterHorizontally,
					verticalArrangement = Arrangement.Center
				) {
					Icon(
						imageVector = icon,
						contentDescription = null,
						modifier = Modifier.size(iconSize),
						tint = MaterialTheme.colorScheme.onPrimary
					)
				}
			} else {
				Icon(
					icon,
					contentDescription = null,
					modifier = Modifier
						.padding(start = 8.dp, end = 5.dp)
						.size(22.dp),
					tint = MaterialTheme.colorScheme.primary
				)
			}
			Column(
				Modifier.weight(1f),
				verticalArrangement = Arrangement.spacedBy(1.dp)
			) {
				Text(
					stringResource(title),
					style = MaterialTheme.typography.titleSmall.copy(
						fontFamily = defaultFont(100),
						fontSize = 16.sp,
						lineHeight = 16.sp
					)
				)
				Text(
					stringResource(subtitle),
					style = MaterialTheme.typography.bodyMedium.copy(
						fontFamily = defaultFont(grade = 10),
						lineHeight = 14.sp
					),
					color = MaterialTheme.colorScheme.onSurfaceVariant
				)
			}
			if (preferenceManager.themeStyle != ThemeStyle.Material) {
				Icon(
					Icons.Outlined.ChevronForward,
					null,
					tint = MaterialTheme.colorScheme.onSurfaceVariant
				)
			}
		}
	}
}
