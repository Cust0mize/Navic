/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.component.sheet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.ImageLoader
import coil3.compose.SubcomposeAsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.di.LocalNavStack
import paige.navic.domain.manager.session.LoginManager
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.SyncManager
import paige.navic.domain.manager.session.account.Account
import paige.navic.domain.manager.session.canShare
import paige.navic.domain.manager.session.getUser
import paige.navic.domain.manager.session.supportsFeature
import paige.navic.domain.server.ServerFeature
import paige.navic.domain.server.ServerType
import paige.navic.icons.Icons
import paige.navic.icons.filled.Settings
import paige.navic.icons.outlined.Add
import paige.navic.icons.outlined.Delete
import paige.navic.icons.outlined.Edit
import paige.navic.icons.outlined.Forum
import paige.navic.icons.outlined.Refresh
import paige.navic.icons.outlined.Share
import paige.navic.ui.component.common.Monogram
import paige.navic.ui.component.common.SegmentedListItem
import paige.navic.ui.component.common.SegmentedListItemDefaults
import paige.navic.ui.component.common.ServerTypeIcon
import paige.navic.ui.component.dialog.AlertDialog
import paige.navic.ui.navigation.Screen
import coil3.compose.LocalPlatformContext as LocalCoilPlatformContext

@Composable
private fun AccountAvatar(
	modifier: Modifier = Modifier,
	url: String?,
	name: String,
	cacheKey: String,
	size: Dp,
	imageLoader: ImageLoader,
	coilPlatformContext: coil3.PlatformContext
) {
	if (url == null) {
		Monogram(modifier = modifier.size(size), text = name)
		return
	}

	val model = remember(url, cacheKey) {
		ImageRequest.Builder(coilPlatformContext)
			.data(url)
			.memoryCacheKey(cacheKey)
			.diskCacheKey(cacheKey)
			.memoryCachePolicy(CachePolicy.ENABLED)
			.diskCachePolicy(CachePolicy.ENABLED)
			.build()
	}

	SubcomposeAsyncImage(
		model = model,
		imageLoader = imageLoader,
		contentDescription = null,
		modifier = modifier
			.size(size)
			.clip(CircleShape),
		error = { Monogram(modifier = modifier.size(size), text = name) },
		loading = { Monogram(modifier = modifier.size(size), text = name) }
	)
}

@Composable
private fun AccountRow(
	account: Account,
	active: Boolean,
	avatarUrl: String?,
	imageLoader: ImageLoader,
	coilPlatformContext: coil3.PlatformContext,
	index: Int = 0,
	count: Int = 1,
	onClick: () -> Unit,
	editable: Boolean = true,
	onRemove: (() -> Unit)? = null
) {
	val accountName = account.username?.ifBlank { account.baseUrl } ?: account.baseUrl
	val avatarSize = 46.dp
	val serverType = account.serverType

	val leadingContent: @Composable () -> Unit = {
		if (serverType != ServerType.LOCAL) {
			AccountAvatar(
				url = avatarUrl,
				name = accountName,
				cacheKey = "avatar:${account.id}:${account.username}",
				size = avatarSize,
				imageLoader = imageLoader,
				coilPlatformContext = coilPlatformContext
			)
		} else {
			ServerTypeIcon(
				serverType = serverType,
				modifier = Modifier.size(36.dp)
			)
		}
	}

	if (active) {
		Surface(
			color = MaterialTheme.colorScheme.surfaceContainer,
			shape = MaterialTheme.shapes.large,
			onClick = onClick,
			enabled = editable
		) {
			Row(
				modifier = Modifier
					.padding(12.dp)
					.fillMaxWidth(),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(8.dp)
			) {
				leadingContent()
				Column(modifier = Modifier.weight(1f)) {
					Row(
						horizontalArrangement = Arrangement.spacedBy(4.dp),
						verticalAlignment = Alignment.CenterVertically
					) {
						if (serverType != null && serverType != ServerType.LOCAL) {
							ServerTypeIcon(serverType = serverType, modifier = Modifier.size(16.dp))
						}

						Text(
							if (serverType != ServerType.LOCAL) {
								accountName
							} else {
								stringResource(R.string.subtitle_local_library)
							}
						)

						if (active) {
							Text(
								text = stringResource(R.string.subtitle_active_account),
								color = MaterialTheme.colorScheme.onSecondary,
								style = MaterialTheme.typography.labelSmall,
								modifier = Modifier
									.background(
										color = MaterialTheme.colorScheme.secondary,
										shape = CircleShape
									)
									.padding(horizontal = 8.dp, vertical = 2.dp)
							)
						}
					}
					Text(
						text = if (serverType != ServerType.LOCAL)
							account.baseUrl
						else
							pluralStringResource(
								R.plurals.count_folders,
								account.localFolderUris.size,
								account.localFolderUris.size
							),
						style = MaterialTheme.typography.labelSmall,
						color = MaterialTheme.colorScheme.onSurfaceVariant
					)
				}
				if (editable) {
					Icon(
						imageVector = Icons.Outlined.Edit,
						contentDescription = stringResource(R.string.action_edit),
						tint = MaterialTheme.colorScheme.onSurfaceVariant
					)
				}
				IconButton(onClick = { onRemove?.invoke() }) {
					Icon(
						imageVector = Icons.Outlined.Delete,
						contentDescription = stringResource(R.string.action_remove_account)
					)
				}
			}
		}
	} else {
		SegmentedListItem(
			onClick = onClick,
			shapes = SegmentedListItemDefaults.segmentedShapes(index = index, count = count),
			leadingContent = leadingContent,
			trailingContent = {
				IconButton(onClick = { onRemove?.invoke() }) {
					Icon(
						imageVector = Icons.Outlined.Delete,
						contentDescription = stringResource(R.string.action_remove_account)
					)
				}
			},
			supportingContent = {
				Text(
					text = if (serverType != ServerType.LOCAL) {
						account.baseUrl
					} else {
						pluralStringResource(
							R.plurals.count_folders,
							account.localFolderUris.size,
							account.localFolderUris.size
						)
					},
					style = MaterialTheme.typography.labelSmall,
					color = MaterialTheme.colorScheme.onSurfaceVariant
				)
			},
			content = {
				if (serverType != null && serverType != ServerType.LOCAL) {
					Row(
						horizontalArrangement = Arrangement.spacedBy(4.dp),
						verticalAlignment = Alignment.CenterVertically
					) {
						Text(accountName)

						ServerTypeIcon(serverType = serverType, modifier = Modifier.size(16.dp))
					}
				} else {
					Text(
						stringResource(R.string.subtitle_local_library)
					)
				}
			}
		)
	}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSheet(
	onDismissRequest: () -> Unit
) {
	val backStack = LocalNavStack.current
	val loginManager = koinInject<LoginManager>()
	val sessionManager = koinInject<SessionManager>()
	val syncManager = koinInject<SyncManager>()
	val syncState by syncManager.syncState.collectAsStateWithLifecycle()
	val accounts by sessionManager.accounts.collectAsStateWithLifecycle()
	var accountToRemove by remember { mutableStateOf<Account?>(null) }

	val sheetState = rememberBottomSheetState(
		initialValue = SheetValue.Hidden,
		enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
	)
	var profilePictureUrl by remember { mutableStateOf<String?>(null) }
	val coilPlatformContext = LocalCoilPlatformContext.current
	val imageLoader = koinInject<ImageLoader>()

	LaunchedEffect(Unit) {
		try {
			sessionManager.username
				.takeIf { it.isNotBlank() }
				?.let { username ->
					profilePictureUrl = sessionManager.provider.getAvatarUrl(username)
				}
		} catch (_: Exception) {
			profilePictureUrl = null
		}
	}

	val scope = rememberCoroutineScope()
	val animateToDismiss = {
		scope
			.launch { sheetState.hide() }
			.invokeOnCompletion {
				if (!sheetState.isVisible) {
					onDismissRequest()
				}
			}
	}

	ModalBottomSheet(
		onDismissRequest = onDismissRequest,
		sheetState = sheetState,
		contentWindowInsets = {
			BottomSheetDefaults.modalWindowInsets.add(
				WindowInsets(
					left = 12.dp,
					right = 12.dp
				)
			)
		},
		dragHandle = {
			Surface(
				modifier = Modifier.padding(vertical = 6.dp),
				color = MaterialTheme.colorScheme.onSurfaceVariant,
				shape = CircleShape,
			) {
				Box(Modifier.size(width = 32.dp, height = 4.dp))
			}
		}
	) {
		Column(
			modifier = Modifier.verticalScroll(rememberScrollState()),
			verticalArrangement = Arrangement.spacedBy(SegmentedListItemDefaults.segmentedGap())
		) {
			accounts.firstOrNull { it.id == sessionManager.activeAccountId }?.let { activeAccount ->
				AccountRow(
					account = activeAccount,
					active = true,
					avatarUrl = profilePictureUrl,
					imageLoader = imageLoader,
					coilPlatformContext = coilPlatformContext,
					editable = activeAccount.serverType != ServerType.LOCAL,
					onClick = {
						animateToDismiss()
						backStack.add(Screen.Settings.ConnectionOptions)
					},
					onRemove = { accountToRemove = activeAccount }
				)
			}

			Spacer(Modifier.height(8.dp))

			Column(
				verticalArrangement = Arrangement.spacedBy(SegmentedListItemDefaults.segmentedGap())
			) {
				val alternateAccounts =
					accounts.filterNot { it.id == sessionManager.activeAccountId }

				alternateAccounts.forEachIndexed { index, account ->
					AccountRow(
						account = account,
						active = false,
						index = index,
						count = accounts.size + 1,
						avatarUrl = remember(account.id) {
							runCatching { sessionManager.getAvatarUrl(account) }.getOrNull()
						},
						imageLoader = imageLoader,
						coilPlatformContext = coilPlatformContext,
						onClick = { loginManager.switchAccount(account.id) },
						onRemove = { accountToRemove = account }
					)
				}

				SegmentedListItem(
					onClick = {
						animateToDismiss()
						backStack.add(Screen.Login(showAccounts = false))
					},
					shapes = SegmentedListItemDefaults.segmentedShapes(
						index = alternateAccounts.size,
						count = alternateAccounts.size + 1
					),
					leadingContent = { Icon(Icons.Outlined.Add, null) },
					content = { Text(stringResource(R.string.action_add_account)) }
				)
			}
			val isSharingAllowed = sessionManager.getUser()?.canShare() == true
			val supportsChat = sessionManager.supportsFeature(ServerFeature.CHAT)

			var count = 0
			if (isSharingAllowed) count++
			if (supportsChat) count++

			if (count != 0) {
				HorizontalDivider(
					modifier = Modifier.padding(vertical = 8.dp),
					thickness = 1.dp,
					color = MaterialTheme.colorScheme.outlineVariant
				)
			}

			Column(
				verticalArrangement = Arrangement.spacedBy(SegmentedListItemDefaults.segmentedGap())
			) {
				if (isSharingAllowed) {
					SegmentedListItem(
						shapes = SegmentedListItemDefaults.segmentedShapes(
							index = 0,
							count = count
						),
						onClick = {
							animateToDismiss()
							backStack.add(Screen.ShareList)
						},
						leadingContent = { Icon(Icons.Outlined.Share, null) },
						content = { Text(stringResource(R.string.action_view_shares)) }
					)
				}

				if (supportsChat) {
					SegmentedListItem(
						shapes = SegmentedListItemDefaults.segmentedShapes(
							index = 1,
							count = count
						),
						onClick = {
							animateToDismiss()
							backStack.add(Screen.Chat)
						},
						leadingContent = { Icon(Icons.Outlined.Forum, null) },
						content = { Text(stringResource(R.string.title_chat)) }
					)
				}
			}

			HorizontalDivider(
				modifier = Modifier.padding(vertical = 8.dp),
				thickness = 1.dp,
				color = MaterialTheme.colorScheme.outlineVariant
			)

			Column(
				verticalArrangement = Arrangement.spacedBy(SegmentedListItemDefaults.segmentedGap())
			) {
				SegmentedListItem(
					shapes = SegmentedListItemDefaults.segmentedShapes(
						index = 0,
						count = 2
					),
					onClick = {
						animateToDismiss()
						backStack.add(Screen.Settings.Root)
					},
					leadingContent = { Icon(Icons.Filled.Settings, null) },
					content = { Text(stringResource(R.string.title_settings)) }
				)

				SegmentedListItem(
					shapes = SegmentedListItemDefaults.segmentedShapes(
						index = 1,
						count = 2
					),
					onClick = {
						if (!syncState.isSyncing) {
							syncManager.triggerManualSync()
						} else {
							syncManager.stopPeriodicSync()
						}
					},
					leadingContent = {
						if (!syncState.isSyncing) {
							Icon(Icons.Outlined.Refresh, null)
						} else {
							CircularProgressIndicator(
								progress = { syncState.progress },
								modifier = Modifier.size(24.dp),
								color = MaterialTheme.colorScheme.secondary,
								trackColor = MaterialTheme.colorScheme.surfaceVariant,
							)
						}
					},
					content = {
						val label = if (syncState.isSyncing) {
							stringResource(syncState.message)
						} else {
							stringResource(R.string.action_trigger_sync)
						}

						Text(label)
					}
				)
			}
		}
	}

	accountToRemove?.let { account ->
		AlertDialog(
			onDismissRequest = { accountToRemove = null },
			title = {
				Text(
					stringResource(
						if (account.serverType != ServerType.LOCAL)
							R.string.title_remove_account else R.string.title_delete_local_library_database
					)
				)
			},
			text = {
				Text(
					stringResource(
						if (account.serverType != ServerType.LOCAL)
							R.string.notice_remove_server
						else
							R.string.notice_remove_local_account, account.baseUrl
					)
				)
			},
			confirmButton = {
				TextButton(
					onClick = {
						loginManager.removeAccount(account.id)
						accountToRemove = null
					}
				) {
					Text(
						stringResource(
							if (account.serverType != ServerType.LOCAL)
								R.string.action_remove_account
							else
								R.string.action_ok
						)
					)
				}
			},
			dismissButton = {
				TextButton(onClick = { accountToRemove = null }) {
					Text(stringResource(R.string.action_cancel))
				}
			}
		)
	}
}
