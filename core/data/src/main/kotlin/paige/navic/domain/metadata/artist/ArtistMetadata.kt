/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.metadata.artist

data class ArtistMetadataResult(
	val imageUrl: String? = null,
	val bio: String? = null,
	val lastFmUrl: String? = null,
	val similarArtistNames: List<String> = emptyList()
)

interface ArtistMetadataProvider {
	suspend fun fetchMetadata(
		artistId: String? = null,
		artistName: String,
		musicBrainzId: String? = null
	): ArtistMetadataResult
}
