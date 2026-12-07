/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.nowPlaying.sheet

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.core.ui.component.SegmentedListButton
import paige.navic.core.ui.component.SegmentedListButtonDefaults
import paige.navic.core.ui.component.SegmentedListItem
import paige.navic.core.ui.component.SegmentedListItemDefaults
import paige.navic.core.ui.component.dialog.FormDialog
import paige.navic.domain.cast.CastConnectionState
import paige.navic.domain.cast.CastController
import paige.navic.domain.cast.CastDevice
import paige.navic.domain.manager.runtime.PermissionManager
import paige.navic.icons.Icons
import paige.navic.icons.outlined.Cast
import paige.navic.icons.outlined.Error
import paige.navic.icons.outlined.Lock
import paige.navic.icons.outlined.VolumeUp
import paige.navic.ui.component.sheet.ModalBottomSheet
import paige.navic.ui.screen.nowPlaying.component.controls.VolumeSlider

/** whether a connection error is the transport asking for a code or password */
private fun CastConnectionState.Error.asksForSecret(): Boolean =
	message.startsWith("Enter the code", ignoreCase = true) ||
		message.contains("requires a password", ignoreCase = true)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CastSheet(
	onDismissRequest: () -> Unit
) {
	val castController = koinInject<CastController>()
	val discoveredDevices by castController.devices.collectAsStateWithLifecycle()
	val connectionState by castController.connectionState.collectAsStateWithLifecycle()
	val playbackState by castController.playbackState.collectAsStateWithLifecycle()

	val permissionManager = koinInject<PermissionManager>()
	var localNetworkDenied by rememberSaveable { mutableStateOf(false) }
	var passwordDevice by remember { mutableStateOf<CastDevice?>(null) }
	var selectedDevice by remember { mutableStateOf<CastDevice?>(null) }
	var receiverPassword by remember { mutableStateOf("") }
	var hasSavedSecrets by remember { mutableStateOf(false) }
	var confirmForget by remember { mutableStateOf(false) }

	LaunchedEffect(discoveredDevices) {
		hasSavedSecrets = castController.hasSavedSecrets()
	}

	LaunchedEffect(connectionState) {
		val awaiting = connectionState as? CastConnectionState.AwaitingSecret
		if (awaiting != null) {
			selectedDevice =
				discoveredDevices.firstOrNull { it.id == awaiting.deviceId } ?: selectedDevice
			passwordDevice = selectedDevice
			receiverPassword = ""
			return@LaunchedEffect
		}
		val error = connectionState as? CastConnectionState.Error
		val selected = selectedDevice
		if (error != null && selected != null && error.asksForSecret()) {
			passwordDevice = selected
			receiverPassword = ""
		}
	}

	LaunchedEffect(Unit) {
		if (!permissionManager.requestLocalNetworkPermission()) {
			localNetworkDenied = true
			return@LaunchedEffect
		}
		castController.startDiscovery()
	}

	DisposableEffect(Unit) {
		onDispose {
			castController.stopDiscovery()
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

	passwordDevice?.let { device ->
		FormDialog(
			onDismissRequest = {
				passwordDevice = null
				receiverPassword = ""
			},
			title = { Text(stringResource(R.string.title_cast_password)) },
			content = {
				Text(stringResource(R.string.subtitle_cast_password, device.name))
				Spacer(Modifier.height(12.dp))
				if (device.secretIsPin) {
					PinField(
						modifier = Modifier.fillMaxWidth(),
						onValueChange = { receiverPassword = it }
					)
				} else {
					OutlinedTextField(
						value = receiverPassword,
						onValueChange = { receiverPassword = it },
						modifier = Modifier.fillMaxWidth(),
						label = { Text(stringResource(R.string.option_account_password)) },
						singleLine = true,
						keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
					)
				}
			},
			buttons = {
				SegmentedListButton(
					modifier = Modifier.fillMaxWidth(),
					enabled = receiverPassword.isNotEmpty(),
					onClick = {
						selectedDevice = device
						passwordDevice = null
						castController.connect(device, receiverPassword)
						receiverPassword = ""
					},
					shapes = SegmentedListButtonDefaults.shapes(index = 0, count = 2)
				) {
					Text(stringResource(R.string.action_connect))
				}
				SegmentedListButton(
					modifier = Modifier.fillMaxWidth(),
					onClick = {
						passwordDevice = null
						receiverPassword = ""
					},
					shapes = SegmentedListButtonDefaults.shapes(index = 1, count = 2)
				) {
					Text(stringResource(R.string.action_cancel))
				}
			}
		)
	}

	if (confirmForget) {
		FormDialog(
			onDismissRequest = { confirmForget = false },
			icon = { Icon(Icons.Outlined.Lock, null) },
			title = { Text(stringResource(R.string.title_forget_pairings)) },
			content = { Text(stringResource(R.string.subtitle_forget_pairings)) },
			buttons = {
				SegmentedListButton(
					modifier = Modifier.fillMaxWidth(),
					onClick = {
						confirmForget = false
						hasSavedSecrets = false
						castController.forgetSavedSecrets()
					},
					shapes = SegmentedListButtonDefaults.shapes(index = 0, count = 2)
				) {
					Text(stringResource(R.string.action_forget_pairings))
				}
				SegmentedListButton(
					modifier = Modifier.fillMaxWidth(),
					onClick = { confirmForget = false },
					shapes = SegmentedListButtonDefaults.shapes(index = 1, count = 2)
				) {
					Text(stringResource(R.string.action_cancel))
				}
			}
		)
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
				visible = connectionState is CastConnectionState.Connected,
				modifier = Modifier.fillMaxWidth()
			) {
				(connectionState as? CastConnectionState.Connected)?.let { (device) ->
					val subtitle =
						stringResource(R.string.info_cast_connected) + " • " + device.protocol
					Column(
						verticalArrangement = Arrangement.spacedBy(16.dp)
					) {
						SegmentedListItem(
							content = { Text(device.name) },
							supportingContent = { Text(subtitle) },
							leadingContent = { Icon(Icons.Outlined.VolumeUp, null) },
							colors = SegmentedListItemDefaults.segmentedTonalColors()
						)
						VolumeSlider(
							state = volumeSliderState,
							onValueChange = { castController.setVolume(it.toDouble()) }
						)
					}
				}
			}

			(connectionState as? CastConnectionState.Error)?.let { error ->
				SegmentedListItem(
					content = { Text(error.message) },
					leadingContent = { Icon(Icons.Outlined.Error, null) },
					colors = SegmentedListItemDefaults.segmentedTonalColors()
				)
			}

			LazyColumn(
				modifier = Modifier
					.fillMaxWidth()
					.animateContentSize(),
				verticalArrangement = Arrangement.spacedBy(SegmentedListItemDefaults.segmentedGap())
			) {
				itemsIndexed(
					items = discoveredDevices,
					key = { _, device -> device.id }
				) { index, device ->
					val unavailable = device.unavailableReason
					SegmentedListItem(
						modifier = Modifier.animateItem(),
						content = { Text(device.name) },
						supportingContent = { Text(unavailable ?: device.protocol) },
						enabled = unavailable == null,
						trailingContent = {
							val connectingDeviceId =
								(connectionState as? CastConnectionState.Connecting)?.device?.id
							if (connectingDeviceId == device.id) {
								CircularProgressIndicator(
									modifier = Modifier.size(32.dp)
								)
							}
						},
						onClick = {
							selectedDevice = device
							// its pairing; prompting here would skip that
							castController.connect(device)
						},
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

			if (hasSavedSecrets) {
				OutlinedButton(
					modifier = Modifier
						.fillMaxWidth()
						.padding(horizontal = 10.dp),
					onClick = { confirmForget = true }
				) {
					Text(stringResource(R.string.action_forget_pairings))
				}
			}

			Row(
				modifier = Modifier
					.fillMaxWidth()
					.padding(horizontal = 10.dp),
				horizontalArrangement = Arrangement.SpaceBetween
			) {
				OutlinedButton(
					onClick = castController::disconnect,
					enabled = connectionState is CastConnectionState.Connected
						|| connectionState is CastConnectionState.Connecting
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

private const val MAX_PIN_LENGTH = 8
private const val MIN_PIN_LENGTH = 4

private val digitsOnly = InputTransformation {
	val digits = asCharSequence().toString().filter { it.isDigit() }.take(MAX_PIN_LENGTH)
	if (digits != asCharSequence().toString()) replace(0, length, digits)
}

@Composable
private fun PinField(
	onValueChange: (String) -> Unit,
	modifier: Modifier = Modifier
) {
	val state = rememberTextFieldState()
	val currentOnValueChange by rememberUpdatedState(onValueChange)

	LaunchedEffect(state) {
		snapshotFlow { state.text.toString() }.collect { currentOnValueChange(it) }
	}

	BasicTextField(
		state = state,
		modifier = modifier,
		lineLimits = TextFieldLineLimits.SingleLine,
		keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
		inputTransformation = digitsOnly,
		// the squares below are the visible field, the real one only takes input
		textStyle = TextStyle(color = Color.Transparent),
		cursorBrush = SolidColor(Color.Transparent),
		decorator = { innerTextField ->
			Box {
				Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
					val code = state.text
					repeat(maxOf(MIN_PIN_LENGTH, code.length)) { index ->
						Box(
							modifier = Modifier
								.weight(1f)
								.aspectRatio(1f)
								.background(
									color = if (index < code.length) {
										MaterialTheme.colorScheme.primaryContainer
									} else {
										MaterialTheme.colorScheme.surfaceVariant
									},
									shape = MaterialTheme.shapes.small
								),
							contentAlignment = Alignment.Center
						) {
							Text(
								text = code.getOrNull(index)?.toString().orEmpty(),
								style = MaterialTheme.typography.headlineSmall
							)
						}
					}
				}
				innerTextField()
			}
		}
	)
}
