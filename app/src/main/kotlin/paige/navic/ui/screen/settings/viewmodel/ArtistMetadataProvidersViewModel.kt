/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.settings.viewmodel

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import paige.navic.domain.model.settings.ArtistMetadataHost
import paige.navic.domain.model.settings.ArtistMetadataProvidersConfig
import paige.navic.preferences.PreferenceManager

class ArtistMetadataProvidersViewModel(
	private val preferenceManager: PreferenceManager
) : ViewModel() {
	val state = MutableStateFlow(preferenceManager.artistMetadataProviders)

	private fun update(block: (ArtistMetadataProvidersConfig) -> ArtistMetadataProvidersConfig) {
		val next = block(state.value)
		state.value = next
		preferenceManager.artistMetadataProviders = next
	}

	fun move(from: Int, to: Int) = update { config ->
		config.copy(
			providers = config.providers.toMutableList().apply {
				add(to, removeAt(from))
			}
		)
	}

	fun toggleEnabled(host: ArtistMetadataHost) = update { config ->
		config.copy(
			providers = config.providers.map {
				if (it.host == host) it.copy(enabled = !it.enabled) else it
			}
		)
	}
}
