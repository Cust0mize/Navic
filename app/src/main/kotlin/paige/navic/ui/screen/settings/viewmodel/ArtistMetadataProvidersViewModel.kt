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
	val state = MutableStateFlow(preferenceManager.artistMetadataProviders.normalized())

	private fun update(block: (ArtistMetadataProvidersConfig) -> ArtistMetadataProvidersConfig) {
		val next = block(state.value).normalized()
		state.value = next
		preferenceManager.artistMetadataProviders = next
	}

	fun move(fromHost: ArtistMetadataHost, toHost: ArtistMetadataHost) = update { config ->
		val providers = config.providers.toMutableList()
		val fromIndex = providers.indexOfFirst { it.host == fromHost }
		val toIndex = providers.indexOfFirst { it.host == toHost }
		if (fromIndex != -1 && toIndex != -1 && fromIndex != toIndex) {
			val item = providers.removeAt(fromIndex)
			providers.add(toIndex, item)
			config.copy(providers = providers)
		} else {
			config
		}
	}

	fun toggleEnabled(host: ArtistMetadataHost) = update { config ->
		config.copy(
			providers = config.providers.map {
				if (it.host == host) it.copy(enabled = !it.enabled) else it
			}
		)
	}
}
