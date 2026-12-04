/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.login.page

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.core.ui.component.SegmentedListItem
import paige.navic.core.ui.component.SegmentedListItemDefaults
import paige.navic.core.ui.component.ServerTypeIcon
import paige.navic.designsystem.theme.LocalSizeClass
import paige.navic.designsystem.theme.defaultFont
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.account.Account
import paige.navic.domain.server.ServerType
import paige.navic.icons.Icons
import paige.navic.icons.outlined.ChevronForward

@Composable
fun ServerPage(
	modifier: Modifier = Modifier,
	showAccounts: Boolean,
	onServerTypeChanged: (ServerType) -> Unit,
	onAccountSelected: (Account) -> Unit
) {
	Scaffold(
		modifier = modifier
	) { innerPadding ->
		val sizeClass = LocalSizeClass.current
		val isLandscape = sizeClass.widthSizeClass >= WindowWidthSizeClass.Expanded

		if (!isLandscape) {
			Column(
				modifier = Modifier
					.fillMaxSize()
					.padding(innerPadding)
					.consumeWindowInsets(innerPadding)
					.verticalScroll(rememberScrollState()),
				horizontalAlignment = Alignment.CenterHorizontally
			) {
				Content(
					modifier = Modifier
						.weight(1f)
						.widthIn(120.dp),
					showAccounts = showAccounts,
					onServerTypeChanged = onServerTypeChanged,
					onAccountSelected = onAccountSelected
				)
			}
		} else {
			Row(
				modifier = Modifier
					.fillMaxSize()
					.padding(innerPadding)
					.consumeWindowInsets(innerPadding),
				verticalAlignment = Alignment.CenterVertically
			) {
				Content(
					modifier = Modifier
						.weight(1f)
						.fillMaxHeight(),
					showAccounts = showAccounts,
					onServerTypeChanged = onServerTypeChanged,
					onAccountSelected = onAccountSelected
				)
			}
		}
	}
}

@Composable
private fun Content(
	modifier: Modifier,
	showAccounts: Boolean,
	onAccountSelected: (Account) -> Unit,
	onServerTypeChanged: (ServerType) -> Unit
) {
	Header(
		modifier = modifier
	)
	if (showAccounts) {
		SavedServers(onAccountSelected = onAccountSelected)
	}
	ServerChoices(
		modifier = modifier,
		onServerTypeChanged = {
			onServerTypeChanged(it)
		}
	)
}

@Composable
private fun Header(
	modifier: Modifier = Modifier
) {
	Column(
		modifier = modifier,
		horizontalAlignment = Alignment.CenterHorizontally,
		verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
	) {
		Logo()

		Text(
			text = stringResource(R.string.title_welcome),
			style = MaterialTheme.typography.headlineMedium,
			fontFamily = defaultFont(round = 100f)
		)
		Text(
			text = stringResource(R.string.subtitle_welcome)
		)
	}
}

@Composable
private fun SavedServers(
	onAccountSelected: (Account) -> Unit
) {
	val sessionManager = koinInject<SessionManager>()
	val accounts by sessionManager.accounts.collectAsStateWithLifecycle()

	if (accounts.isEmpty()) return

	Column(
		modifier = Modifier
			.fillMaxWidth()
			.padding(horizontal = 16.dp),
		verticalArrangement = Arrangement.spacedBy(SegmentedListItemDefaults.segmentedGap())
	) {
		Text(
			text = stringResource(R.string.title_saved_accounts),
			style = MaterialTheme.typography.titleSmall,
			color = MaterialTheme.colorScheme.onSurfaceVariant,
			modifier = Modifier.padding(start = 4.dp)
		)
		accounts.forEachIndexed { index, account ->
			SegmentedListItem(
				onClick = { onAccountSelected(account) },
				shapes = SegmentedListItemDefaults.segmentedShapes(
					index = index,
					count = accounts.size
				),
				leadingContent = {
					account.serverType?.let { ServerTypeIcon(it) }
				},
				trailingContent = { Icon(Icons.Outlined.ChevronForward, null) },
				supportingContent = {
					if (account.serverType == ServerType.LOCAL) {
						val folders = pluralStringResource(
							R.plurals.count_folders,
							account.localFolderUris.size,
							account.localFolderUris.size
						)
						Text("$folders ${stringResource(R.string.info_on_this_device)}")
					} else {
						Text(account.baseUrl)
					}
				},
				content = {
					if (account.serverType == ServerType.LOCAL) {
						Text(stringResource(R.string.subtitle_local_library))
					} else {
						Text(account.username?.ifBlank { account.baseUrl } ?: account.baseUrl)
					}
				}
			)
		}
	}
}

@Composable
private fun Logo() {
	var atEnd by rememberSaveable { mutableStateOf(false) }

	LaunchedEffect(Unit) {
		atEnd = true
	}

	var pressedDown by remember { mutableStateOf(false) }
	val scale by animateFloatAsState(if (pressedDown) 0.8f else 1f)
	val spinny = remember { Animatable(0f) }
	var spinTrigger by remember { mutableIntStateOf(0) }
	val animationSpec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
	val haptics = LocalHapticFeedback.current

	LaunchedEffect(spinTrigger) {
		if (spinTrigger != 0) {
			spinny.animateTo(360f, animationSpec)
			spinny.snapTo(0f)
		}
	}

	Icon(
		painter = rememberAnimatedVectorPainter(
			AnimatedImageVector.animatedVectorResource(R.drawable.splash),
			atEnd = atEnd
		),
		contentDescription = null,
		modifier = Modifier
			.size(160.dp)
			.rotate(spinny.value)
			.pointerInput(Unit) {
				detectTapGestures(
					onPress = {
						try {
							pressedDown = true
							haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
							awaitRelease()
							spinTrigger++
							haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
						} finally {
							pressedDown = false
						}
					},
				)
			}
			.scale(scale)
	)
}

@Composable
private fun ServerChoices(
	modifier: Modifier = Modifier,
	onServerTypeChanged: (ServerType) -> Unit
) {
	val context = LocalContext.current
	val packageInfo = remember {
		context.packageManager.getPackageInfo(context.packageName, 0)
	}
	val sessionManager = koinInject<SessionManager>()
	val accounts by sessionManager.accounts.collectAsStateWithLifecycle()

	// "navidrome" is just the same as subsonic, it's just there for people who don't know what subsonic is
	val serverTypes = remember(accounts) {
		buildList {
			add(ServerType.SUBSONIC)
			add(ServerType.NAVIDROME)
			add(ServerType.JELLYFIN)
			if (!accounts.any { it.serverType == ServerType.LOCAL }) {
				add(ServerType.LOCAL)
			}
		}
	}

	Column(
		modifier = modifier.padding(horizontal = 16.dp),
		horizontalAlignment = Alignment.CenterHorizontally,
		verticalArrangement = Arrangement.spacedBy(SegmentedListItemDefaults.segmentedGap())
	) {
		Spacer(Modifier.weight(1f))
		serverTypes.forEachIndexed { index, type ->
			SegmentedListItem(
				leadingContent = {
					ServerTypeIcon(type)
				},
				trailingContent = { Icon(Icons.Outlined.ChevronForward, null) },
				supportingContent = if (type == ServerType.LOCAL) {
					{ Text(stringResource(R.string.info_local_library_short)) }
				} else {
					null
				},
				content = {
					Text(
						if (type == ServerType.LOCAL) {
							stringResource(R.string.subtitle_local_library)
						} else {
							type.prettyName
						}
					)
				},
				onClick = { onServerTypeChanged(type) },
				shapes = SegmentedListItemDefaults.segmentedShapes(
					index = index,
					count = serverTypes.count()
				)
			)
		}
		Spacer(Modifier.weight(1.5f))
		Text(
			text = packageInfo.versionName!!,
			color = MaterialTheme.colorScheme.onSurfaceVariant,
			style = MaterialTheme.typography.labelSmall
		)
		Spacer(Modifier.height(12.dp))
	}
}
