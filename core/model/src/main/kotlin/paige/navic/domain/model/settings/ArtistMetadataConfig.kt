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
	AppleMusic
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
	companion object {
		const val VERSION = 1
		val Default = ArtistMetadataProvidersConfig(
			providers = ArtistMetadataHost.entries.map { ArtistMetadataProvider(it) },
			version = VERSION
		)
	}
}
