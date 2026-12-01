/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.di.LocalNavStack
import paige.navic.di.LocalSnackBarState
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.SyncManager
import paige.navic.domain.server.AuthorizationData
import paige.navic.ui.component.common.SegmentedListItemDefaults
import paige.navic.ui.component.layout.NestedTopBar
import paige.navic.ui.component.layout.NestedTopBarDefaults
import paige.navic.ui.component.local.LocalFolderSelection
import paige.navic.ui.screen.settings.component.SettingsInputItem
import paige.navic.ui.screen.settings.component.SettingsToggleItem

@Composable
fun SettingsLocalLibraryScreen() {
	val sessionManager = koinInject<SessionManager>()
	val syncManager = koinInject<SyncManager>()
	val resources = LocalResources.current
	val snackBarState = LocalSnackBarState.current
	val backStack = LocalNavStack.current
	val scope = rememberCoroutineScope()

	val initialAccount = remember {
		sessionManager.accounts.value.firstOrNull { it.id == sessionManager.activeAccountId }
	}
	val initialFolders = initialAccount?.localFolderUris.orEmpty()
	val initialExcludedFolders = initialAccount?.localExcludedFolderUris.orEmpty()
	val initialSeparators = initialAccount?.localSeparators
		?: AuthorizationData.LocalFolders.DEFAULT_SEPARATORS
	val initialM3uSync = initialAccount?.syncM3uPlaylists ?: true
	var folders by remember { mutableStateOf(initialFolders) }
	var excludedFolders by remember { mutableStateOf(initialExcludedFolders) }
	var separators by remember { mutableStateOf(initialSeparators) }
	var syncM3uPlaylists by remember { mutableStateOf(initialM3uSync) }

	Scaffold(
		topBar = {
			NestedTopBar(
				title = { Text(stringResource(R.string.title_music_folders)) },
				navigationAction = { NestedTopBarDefaults.NavigationAction() }
			)
		}
	) { innerPadding ->
		Column(
			modifier = Modifier
				.fillMaxSize()
				.padding(innerPadding)
				.verticalScroll(rememberScrollState())
				.padding(horizontal = 16.dp, vertical = 16.dp),
			verticalArrangement = Arrangement.spacedBy(16.dp)
		) {
			Text(
				text = stringResource(R.string.info_local_library_settings),
				style = MaterialTheme.typography.bodyMedium,
				color = MaterialTheme.colorScheme.onSurfaceVariant
			)

			LocalFolderSelection(
				modifier = Modifier.fillMaxWidth(),
				folderUris = folders,
				onFoldersChanged = { folders = it },
				onPermissionError = {
					scope.launch {
						snackBarState.showSnackbar(
							resources.getString(R.string.info_local_folder_permission_denied)
						)
					}
				}
			)

			Text(
				text = stringResource(R.string.title_excluded_folders),
				style = MaterialTheme.typography.titleSmall
			)
			Text(
				text = stringResource(R.string.subtitle_excluded_folders),
				style = MaterialTheme.typography.bodyMedium,
				color = MaterialTheme.colorScheme.onSurfaceVariant
			)
			LocalFolderSelection(
				modifier = Modifier.fillMaxWidth(),
				folderUris = excludedFolders,
				emptyLabelRes = R.string.action_choose_excluded_folders,
				addLabelRes = R.string.action_add_excluded_folder,
				onFoldersChanged = { excludedFolders = it },
				onPermissionError = {
					scope.launch {
						snackBarState.showSnackbar(
							resources.getString(R.string.info_local_folder_permission_denied)
						)
					}
				}
			)

			Text(
				text = stringResource(R.string.subtitle_tag_separators),
				style = MaterialTheme.typography.bodyMedium,
				color = MaterialTheme.colorScheme.onSurfaceVariant
			)
			SettingsInputItem(
				value = separators,
				onValueChanged = { separators = it },
				defaultValue = AuthorizationData.LocalFolders.DEFAULT_SEPARATORS,
				supportingContent = { Text(separators) },
				content = { Text(stringResource(R.string.title_tag_separators)) },
				shapes = SegmentedListItemDefaults.segmentedShapes(index = 0, count = 1)
			)

			SettingsToggleItem(
				checked = syncM3uPlaylists,
				onCheckedChange = { syncM3uPlaylists = it },
				supportingContent = { Text(stringResource(R.string.info_sync_m3u_playlists)) }
			) {
				Text(stringResource(R.string.option_sync_m3u_playlists))
			}

			Button(
				modifier = Modifier.fillMaxWidth(),
				onClick = dropUnlessResumed {
					sessionManager.updateLocalLibrary(
						folders,
						excludedFolders,
						syncM3uPlaylists,
						separators
					)
					syncManager.triggerManualSync()
					scope.launch {
						snackBarState.showSnackbar(
							resources.getString(R.string.info_local_folders_saved)
						)
					}
					backStack.removeLastOrNull()
				},
				enabled = folders.isNotEmpty() &&
						(
								folders != initialFolders ||
										excludedFolders != initialExcludedFolders ||
										syncM3uPlaylists != initialM3uSync ||
										separators != initialSeparators
								)
			) {
				Text(stringResource(R.string.action_save_local_folders))
			}
		}
	}
}
