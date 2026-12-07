/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.model.settings

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

@Immutable
@Serializable
enum class ArtistMetadataHost {
	Server,
	LastFM,
	Deezer,
	AppleMusic,
	MusicBrainz
}

@Immutable
@Serializable
data class ArtistMetadataProvider(
	val host: ArtistMetadataHost,
	val enabled: Boolean = true
)

@Immutable
@Serializable
data class ArtistMetadataProvidersConfig(
	val providers: List<ArtistMetadataProvider>,
	val version: Int = VERSION
) {
	fun normalized(): ArtistMetadataProvidersConfig {
		val existingHosts = providers.map { it.host }.toSet()
		val missingProviders = ArtistMetadataHost.entries
			.filter { it !in existingHosts }
			.map { ArtistMetadataProvider(it) }

		return if (missingProviders.isNotEmpty() || version < VERSION) {
			copy(
				providers = providers + missingProviders,
				version = VERSION
			)
		} else {
			this
		}
	}

	companion object {
		const val VERSION = 2
		val Default = ArtistMetadataProvidersConfig(
			providers = ArtistMetadataHost.entries.map { ArtistMetadataProvider(it) },
			version = VERSION
		)
	}
}
