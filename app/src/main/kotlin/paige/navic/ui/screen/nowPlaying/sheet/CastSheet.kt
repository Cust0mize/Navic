/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.nowPlaying.sheet

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.fcast.sender_sdk.ProtocolType
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.domain.fcast.FCastConnectionState
import paige.navic.domain.fcast.FCastManager
import paige.navic.domain.manager.runtime.PermissionManager
import paige.navic.icons.Icons
import paige.navic.icons.outlined.Cast
import paige.navic.icons.outlined.Error
import paige.navic.icons.outlined.VolumeUp
import paige.navic.ui.component.common.SegmentedListButton
import paige.navic.ui.component.common.SegmentedListItem
import paige.navic.ui.component.common.SegmentedListItemDefaults
import paige.navic.ui.component.dialog.FormDialog
import paige.navic.ui.component.sheet.ModalBottomSheet
import paige.navic.ui.screen.nowPlaying.component.controls.VolumeSlider

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CastSheet(
	onDismissRequest: () -> Unit
) {
	val fcastManager = koinInject<FCastManager>()
	val discoveredDevices by fcastManager.discoveredDevices.collectAsStateWithLifecycle()
	val connectionState by fcastManager.connectionState.collectAsStateWithLifecycle()
	val playbackState by fcastManager.playbackState.collectAsStateWithLifecycle()

	val permissionManager = koinInject<PermissionManager>()
	var localNetworkDenied by rememberSaveable { mutableStateOf(false) }

	LaunchedEffect(Unit) {
		if (!permissionManager.requestLocalNetworkPermission()) {
			localNetworkDenied = true
			return@LaunchedEffect
		}
		fcastManager.startDiscovery()
	}

	DisposableEffect(Unit) {
		onDispose {
			fcastManager.stopDiscovery()
		}
	}

	val volumeSliderState = rememberSliderState(playbackState.volume.toFloat())
	LaunchedEffect(playbackState.volume) {
		volumeSliderState.value = playbackState.volume.toFloat()
	}

	val sheetState = rememberBottomSheetState(
		initialValue = SheetValue.Hidden,
		enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
	)
	val closeScope = rememberCoroutineScope()
	val animateToDismiss: () -> Unit = {
		closeScope
			.launch { sheetState.hide() }
			.invokeOnCompletion {
				if (!sheetState.isVisible) {
					onDismissRequest()
				}
			}
	}

	if (localNetworkDenied) {
		FormDialog(
			onDismissRequest = {
				localNetworkDenied = false
				animateToDismiss()
			},
			icon = { Icon(Icons.Outlined.Error, null) },
			title = { Text(stringResource(R.string.notice_local_network_denied)) },
			content = { Text(stringResource(R.string.subtitle_nearby_devices_denied)) },
			buttons = {
				SegmentedListButton(
					modifier = Modifier.fillMaxWidth(),
					onClick = {
						localNetworkDenied = false
						animateToDismiss()
						permissionManager.openPermissionsSettings()
					}
				) {
					Text(stringResource(R.string.action_open_settings))
				}
			}
		)
		return
	}

	ModalBottomSheet(
		onDismissRequest = onDismissRequest,
		sheetState = sheetState,
		dragHandle = null,
		contentWindowInsets = {
			BottomSheetDefaults.modalWindowInsets.add(
				WindowInsets(
					left = 8.dp,
					right = 8.dp
				)
			)
		}
	) {
		Column(
			modifier = Modifier.padding(vertical = 8.dp),
			verticalArrangement = Arrangement.spacedBy(16.dp)
		) {
			Row(
				modifier = Modifier.padding(
					start = 14.dp,
					end = 14.dp,
					top = 10.dp,
					bottom = 4.dp
				),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(14.dp)
			) {
				Icon(
					imageVector = Icons.Outlined.Cast,
					contentDescription = null
				)
				Text(
					text = stringResource(R.string.title_cast),
					style = MaterialTheme.typography.titleLarge
				)
			}

			AnimatedVisibility(
				visible = connectionState is FCastConnectionState.Connected,
				modifier = Modifier.fillMaxWidth()
			) {
				(connectionState as? FCastConnectionState.Connected)?.let { (device) ->
					Column(
						verticalArrangement = Arrangement.spacedBy(16.dp)
					) {
						SegmentedListItem(
							content = { Text(device.name) },
							supportingContent = { Text(stringResource(R.string.info_cast_connected)) },
							leadingContent = { Icon(Icons.Outlined.VolumeUp, null) },
							colors = SegmentedListItemDefaults.segmentedTonalColors()
						)
						VolumeSlider(
							state = volumeSliderState,
							onValueChange = { fcastManager.setVolume(it.toDouble()) }
						)
					}
				}
			}

			LazyColumn(
				modifier = Modifier
					.fillMaxWidth()
					.animateContentSize(),
				verticalArrangement = Arrangement.spacedBy(SegmentedListItemDefaults.segmentedGap())
			) {
				itemsIndexed(
					items = discoveredDevices,
					key = { _, device -> device.hashCode() }
				) { index, device ->
					val protocol = when (device.protocol) {
						ProtocolType.CHROMECAST -> "Chromecast"
						ProtocolType.F_CAST -> "FCast"
					}
					SegmentedListItem(
						modifier = Modifier.animateItem(),
						content = { Text(device.name) },
						supportingContent = { Text(protocol) },
						trailingContent = {
							val connectingDevice =
								(connectionState as? FCastConnectionState.Connecting)?.device
							if (connectingDevice == device) {
								CircularProgressIndicator(
									modifier = Modifier.size(32.dp)
								)
							}
						},
						onClick = { fcastManager.connectToDevice(device) },
						colors = SegmentedListItemDefaults.segmentedColors(
							containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
						),
						shapes = SegmentedListItemDefaults.segmentedShapes(
							index = index,
							count = discoveredDevices.size
						)
					)
				}
			}

			Row(
				modifier = Modifier
					.fillMaxWidth()
					.padding(horizontal = 10.dp),
				horizontalArrangement = Arrangement.SpaceBetween
			) {
				OutlinedButton(
					onClick = fcastManager::disconnect,
					enabled = connectionState is FCastConnectionState.Connected
						|| connectionState is FCastConnectionState.Connecting
				) {
					Text(stringResource(R.string.action_cast_stop))
				}
				Button(onClick = animateToDismiss) {
					Text(stringResource(R.string.action_done))
				}
			}
		}
	}
}
