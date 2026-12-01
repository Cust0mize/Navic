/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.designsystem.theme.AdaptiveAnimatedVisibility
import paige.navic.domain.model.settings.StreamingQuality
import paige.navic.domain.model.settings.description
import paige.navic.icons.Icons
import paige.navic.icons.outlined.Info
import paige.navic.playback.exoplayer.impl.cache.StreamCacheManager
import paige.navic.preferences.PreferenceManager
import paige.navic.ui.component.common.SegmentedListItemDefaults
import paige.navic.ui.component.layout.NestedTopBar
import paige.navic.ui.screen.settings.component.SettingsGroup
import paige.navic.ui.screen.settings.component.SettingsGroupDefaults
import paige.navic.ui.screen.settings.component.SettingsRadioItem
import paige.navic.ui.screen.settings.component.SettingsToggleItem
import paige.navic.ui.util.label

@Composable
fun SettingsDownloadQualityScreen() {
	val preferenceManager = koinInject<PreferenceManager>()
	val streamCacheManager = koinInject<StreamCacheManager>()

	Scaffold(
		topBar = { NestedTopBar({ Text(stringResource(R.string.title_download_quality)) }) }
	) { innerPadding ->
		CompositionLocalProvider(
			LocalMinimumInteractiveComponentSize provides 0.dp
		) {
			Column(
				modifier = Modifier
					.padding(innerPadding)
					.verticalScroll(rememberScrollState())
					.padding(horizontal = 16.dp)
			) {
				AdaptiveAnimatedVisibility(visible = !preferenceManager.isAdvancedDownloadTranscodingActive) {
					SettingsGroup(
						modifier = Modifier
							.selectableGroup()
							.padding(bottom = SettingsGroupDefaults.GapBetweenGroups),
					) {
						RadioButtons(
							value = preferenceManager.downloadQuality,
							onChangeValue = {
								preferenceManager.downloadQuality = it
								streamCacheManager.clear()
							}
						)
					}
				}

				SettingsGroup(
					modifier = Modifier.padding(bottom = SettingsGroupDefaults.GapBetweenGroups),
					title = { Text(stringResource(R.string.title_advanced)) }
				) {
					SettingsToggleItem(
						checked = preferenceManager.isAdvancedDownloadTranscodingActive,
						onCheckedChange = {
							preferenceManager.isAdvancedDownloadTranscodingActive = it
							streamCacheManager.clear()
						},
						content = { Text(stringResource(R.string.option_download_custom_quality)) }
					)
				}

				AdaptiveAnimatedVisibility(visible = preferenceManager.isAdvancedDownloadTranscodingActive) {
					CustomOptions(
						onCustomDownloadFormatChanged = { customDownloadFormat ->
							preferenceManager.customDownloadFormat = customDownloadFormat
							streamCacheManager.clear()
						},
						onCustomDownloadMaxBitrateChanged = { customDownloadMaxBitrate ->
							preferenceManager.customDownloadMaxBitrate = customDownloadMaxBitrate
							streamCacheManager.clear()
						}
					)
				}

				Row(
					modifier = Modifier.padding(horizontal = 8.dp),
					horizontalArrangement = Arrangement.spacedBy(16.dp)
				) {
					Icon(
						imageVector = Icons.Outlined.Info,
						contentDescription = null,
						tint = MaterialTheme.colorScheme.onSurfaceVariant
					)
					Text(
						text = stringResource(R.string.info_download_quality),
						color = MaterialTheme.colorScheme.onSurfaceVariant,
						style = MaterialTheme.typography.bodyMedium
					)
				}
			}
		}
	}
}

@Composable
private fun RadioButtons(
	value: StreamingQuality,
	onChangeValue: (StreamingQuality) -> Unit
) {
	StreamingQuality.entries.forEachIndexed { index, quality ->
		val selected = value == quality

		SettingsRadioItem(
			selected = selected,
			onClick = { onChangeValue(quality) },
			content = { Text(quality.label()) },
			supportingContent = {
				quality.description()?.let { description ->
					AdaptiveAnimatedVisibility(visible = selected) {
						Text(description)
					}
				}
			},
			shapes = SegmentedListItemDefaults.segmentedShapes(
				index = index,
				count = StreamingQuality.entries.count()
			)
		)
	}
}

@Composable
private fun CustomOptions(
	onCustomDownloadFormatChanged: (String) -> Unit,
	onCustomDownloadMaxBitrateChanged: (Int) -> Unit
) {
	val preferenceManager = koinInject<PreferenceManager>()
	var wifiInput by remember {
		val current = preferenceManager.customDownloadMaxBitrate
		mutableStateOf(if (current > 0) current.toString() else "")
	}

	Column(
		modifier = Modifier.padding(16.dp),
		verticalArrangement = Arrangement.spacedBy(8.dp)
	) {
		OutlinedTextField(
			value = wifiInput,
			onValueChange = { newValue ->
				if (newValue.isEmpty() || newValue.all { it.isDigit() }) {
					wifiInput = newValue
					onCustomDownloadMaxBitrateChanged(newValue.toIntOrNull() ?: 0)
				}
			},
			label = { Text(stringResource(R.string.option_max_bitrate)) },
			placeholder = { Text("0") },
			keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
			modifier = Modifier.fillMaxWidth(),
			singleLine = true
		)

		OutlinedTextField(
			value = preferenceManager.customDownloadFormat,
			onValueChange = onCustomDownloadFormatChanged,
			label = { Text(stringResource(R.string.option_download_format)) },
			modifier = Modifier.fillMaxWidth(),
			singleLine = true
		)
	}
}
