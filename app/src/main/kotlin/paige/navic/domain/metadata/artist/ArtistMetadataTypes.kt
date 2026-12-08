/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.metadata.artist

interface ArtistMetadataFetcher {
	suspend fun fetch(artistName: String, musicBrainzId: String? = null): ArtistMetadataResult?
}
