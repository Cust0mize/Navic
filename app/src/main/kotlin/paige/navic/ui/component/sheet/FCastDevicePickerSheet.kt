/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.component.sheet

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.domain.fcast.FCastConnectionState
import paige.navic.domain.fcast.FCastManager
import paige.navic.icons.Icons
import paige.navic.icons.outlined.Cast
import paige.navic.icons.outlined.CastConnected
import paige.navic.icons.outlined.Refresh
import paige.navic.icons.outlined.VolumeOff
import paige.navic.icons.outlined.VolumeUp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FCastDevicePickerSheet(
	onDismissRequest: () -> Unit
) {
	val fcastManager = koinInject<FCastManager>()
	val discoveredDevices by fcastManager.discoveredDevices.collectAsStateWithLifecycle()
	val connectionState by fcastManager.connectionState.collectAsStateWithLifecycle()
	val isDiscovering by fcastManager.isDiscovering.collectAsStateWithLifecycle()

	DisposableEffect(Unit) {
		fcastManager.startDiscovery()
		onDispose {
			fcastManager.stopDiscovery()
		}
	}

	ModalBottomSheet(
		onDismissRequest = onDismissRequest,
		sheetState = rememberBottomSheetState(
			initialValue = SheetValue.Hidden,
			enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
		),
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
			modifier = Modifier.padding(bottom = 24.dp)
		) {
			Row(
				modifier = Modifier
					.fillMaxWidth()
					.padding(horizontal = 16.dp, vertical = 8.dp),
				horizontalArrangement = Arrangement.SpaceBetween,
				verticalAlignment = Alignment.CenterVertically
			) {
				Row(
					horizontalArrangement = Arrangement.spacedBy(12.dp),
					verticalAlignment = Alignment.CenterVertically
				) {
					Icon(
						imageVector = if (connectionState is FCastConnectionState.Connected) {
							Icons.Outlined.CastConnected
						} else {
							Icons.Outlined.Cast
						},
						contentDescription = null,
						tint = MaterialTheme.colorScheme.primary
					)
					Text(
						text = "FCast Receivers",
						style = MaterialTheme.typography.titleLarge
					)
				}
				IconButton(
					onClick = {
						fcastManager.stopDiscovery()
						fcastManager.startDiscovery()
					}
				) {
					if (isDiscovering) {
						CircularProgressIndicator(
							modifier = Modifier.size(20.dp),
							strokeWidth = 2.dp
						)
					} else {
						Icon(
							imageVector = Icons.Outlined.Refresh,
							contentDescription = stringResource(R.string.action_refresh)
						)
					}
				}
			}

			Spacer(Modifier.height(8.dp))

			when (val state = connectionState) {
				is FCastConnectionState.Connected -> {
					val fcastPlaybackState by fcastManager.playbackState.collectAsStateWithLifecycle()
					Column {
						ListItem(
							content = {
								Text(
									text = state.device.name,
									style = MaterialTheme.typography.titleMedium
								)
							},
							supportingContent = {
								Text(
									text = "Connected (${state.device.protocol.name})",
									color = MaterialTheme.colorScheme.primary
								)
							},
							trailingContent = {
								OutlinedButton(
									onClick = { fcastManager.disconnect() }
								) {
									Text("Disconnect")
								}
							},
							colors = ListItemDefaults.colors(containerColor = Color.Transparent)
						)

						Row(
							modifier = Modifier
								.fillMaxWidth()
								.padding(horizontal = 16.dp, vertical = 4.dp),
							verticalAlignment = Alignment.CenterVertically,
							horizontalArrangement = Arrangement.spacedBy(12.dp)
						) {
							Icon(
								imageVector = if (fcastPlaybackState.volume > 0) {
									Icons.Outlined.VolumeUp
								} else {
									Icons.Outlined.VolumeOff
								},
								contentDescription = "Volume",
								tint = MaterialTheme.colorScheme.onSurfaceVariant
							)
							Slider(
								value = fcastPlaybackState.volume.toFloat(),
								onValueChange = { newVol ->
									fcastManager.setVolume(newVol.toDouble())
								},
								modifier = Modifier.weight(1f)
							)
							Text(
								text = "${(fcastPlaybackState.volume * 100).toInt()}%",
								style = MaterialTheme.typography.labelMedium,
								color = MaterialTheme.colorScheme.onSurfaceVariant
							)
						}
					}
				}
				is FCastConnectionState.Connecting -> {
					ListItem(
						content = {
							Text("Connecting to ${state.device.name}...")
						},
						trailingContent = {
							CircularProgressIndicator(modifier = Modifier.size(24.dp))
						},
						colors = ListItemDefaults.colors(containerColor = Color.Transparent)
					)
				}
				is FCastConnectionState.Error -> {
					Text(
						text = "Error: ${state.message}",
						color = MaterialTheme.colorScheme.error,
						modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
						style = MaterialTheme.typography.bodyMedium
					)
				}
				else -> {}
			}

			if (discoveredDevices.isEmpty()) {
				Box(
					modifier = Modifier
						.fillMaxWidth()
						.padding(32.dp),
					contentAlignment = Alignment.Center
				) {
					Column(
						horizontalAlignment = Alignment.CenterHorizontally,
						verticalArrangement = Arrangement.spacedBy(12.dp)
					) {
						if (isDiscovering) {
							CircularProgressIndicator()
							Text(
								text = "Searching for FCast receivers on local network...",
								style = MaterialTheme.typography.bodyMedium,
								color = MaterialTheme.colorScheme.onSurfaceVariant
							)
						} else {
							Text(
								text = "No FCast receivers found.",
								style = MaterialTheme.typography.bodyMedium,
								color = MaterialTheme.colorScheme.onSurfaceVariant
							)
						}
					}
				}
			} else {
				LazyColumn {
					items(discoveredDevices) { device ->
						val isCurrentDevice = (connectionState as? FCastConnectionState.Connected)?.device?.name == device.name
						ListItem(
							onClick = {
								if (!isCurrentDevice) {
									fcastManager.connectToDevice(device)
								}
							},
							content = {
								Text(device.name)
							},
							supportingContent = {
								val addressStr = device.addresses.firstOrNull()?.toString() ?: ""
								Text("${device.protocol.name} • $addressStr")
							},
							colors = ListItemDefaults.colors(
								containerColor = if (isCurrentDevice) {
									MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
								} else {
									Color.Transparent
								}
							)
						)
					}
				}
			}
		}
	}
}
