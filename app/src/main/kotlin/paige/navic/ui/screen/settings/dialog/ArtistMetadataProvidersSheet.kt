/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.settings.dialog

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import paige.navic.R
import paige.navic.core.ui.util.DraggableListState
import paige.navic.core.ui.util.dragHandle
import paige.navic.core.ui.util.draggableItems
import paige.navic.core.ui.util.rememberDraggableListState
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.isLocal
import paige.navic.domain.model.settings.ArtistMetadataHost
import paige.navic.domain.model.settings.ArtistMetadataProvider
import paige.navic.icons.Icons
import paige.navic.icons.outlined.DragHandle
import paige.navic.ui.component.sheet.ModalBottomSheet
import paige.navic.ui.screen.settings.viewmodel.ArtistMetadataProvidersViewModel
import paige.navic.ui.util.description
import paige.navic.ui.util.label

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistMetadataProvidersSheet(
	presented: Boolean,
	onDismissRequest: () -> Unit
) {
	if (!presented) return

	val viewModel = koinViewModel<ArtistMetadataProvidersViewModel>()
	val sessionManager = koinInject<SessionManager>()
	val config by viewModel.state.collectAsStateWithLifecycle()
	val haptic = LocalHapticFeedback.current

	val isLocal = sessionManager.isLocal()
	val displayedProviders = remember(config.providers, isLocal) {
		if (isLocal) {
			config.providers.filter { it.host != ArtistMetadataHost.Server }
		} else {
			config.providers
		}
	}

	val draggableState = rememberDraggableListState { from, to ->
		val fromItem = displayedProviders.getOrNull(from)
		val toItem = displayedProviders.getOrNull(to)
		if (fromItem != null && toItem != null && fromItem.host != toItem.host) {
			viewModel.move(fromItem.host, toItem.host)
			haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
		}
	}

	ModalBottomSheet(
		onDismissRequest = onDismissRequest,
		sheetTitle = stringResource(R.string.title_artist_metadata_providers)
	) {
		Column(
			modifier = Modifier.padding(horizontal = 16.dp),
			verticalArrangement = Arrangement.spacedBy(8.dp)
		) {
			Text(
				text = stringResource(R.string.title_artist_metadata_providers),
				style = MaterialTheme.typography.titleLarge
			)
			Text(
				text = stringResource(R.string.subtitle_artist_metadata_providers),
				style = MaterialTheme.typography.bodyMedium,
				color = MaterialTheme.colorScheme.onSurfaceVariant
			)
			Spacer(Modifier.height(8.dp))

			LazyColumn(
				modifier = Modifier
					.fillMaxWidth()
					.wrapContentHeight(),
				state = draggableState.listState,
				verticalArrangement = Arrangement.spacedBy(8.dp)
			) {
				draggableItems(
					state = draggableState,
					items = displayedProviders,
					key = { it.host }
				) { provider, isDragging ->
					ProviderRow(
						provider = provider,
						state = draggableState,
						isDragging = isDragging,
						onToggleEnabled = { viewModel.toggleEnabled(provider.host) }
					)
				}
			}

			Spacer(Modifier.height(8.dp))
		}
	}
}

@Composable
private fun ProviderRow(
	provider: ArtistMetadataProvider,
	state: DraggableListState,
	isDragging: Boolean,
	onToggleEnabled: () -> Unit
) {
	val elevation by animateDpAsState(
		targetValue = if (isDragging) 4.dp else 0.dp,
		animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
	)

	Surface(
		shadowElevation = elevation,
		modifier = Modifier.fillMaxWidth(),
		shape = MaterialTheme.shapes.large,
		color = MaterialTheme.colorScheme.surfaceContainer
	) {
		Row(
			modifier = Modifier
				.fillMaxWidth()
				.padding(horizontal = 16.dp, vertical = 8.dp),
			horizontalArrangement = Arrangement.spacedBy(8.dp),
			verticalAlignment = Alignment.CenterVertically
		) {
			Checkbox(
				checked = provider.enabled,
				onCheckedChange = { onToggleEnabled() }
			)

			Column(modifier = Modifier.weight(1f)) {
				Text(
					text = provider.host.label(),
					style = MaterialTheme.typography.bodyLarge
				)
				Text(
					text = provider.host.description(),
					style = MaterialTheme.typography.bodySmall,
					color = MaterialTheme.colorScheme.onSurfaceVariant
				)
			}

			Box(
				modifier = Modifier
					.size(40.dp)
					.dragHandle(state = state, key = provider.host),
				contentAlignment = Alignment.Center
			) {
				Icon(
					imageVector = Icons.Outlined.DragHandle,
					contentDescription = stringResource(R.string.action_reorder),
					tint = MaterialTheme.colorScheme.onSurfaceVariant
				)
			}
		}
	}
}
