/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.core.ui.component

import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import paige.navic.domain.server.ServerType
import paige.navic.icons.Icons
import paige.navic.icons.brand.Jellyfin
import paige.navic.icons.brand.Navidrome
import paige.navic.icons.brand.Subsonic
import paige.navic.icons.filled.Storage

@Composable
fun ServerTypeIcon(
	serverType: ServerType,
	modifier: Modifier = Modifier
) {
	Icon(
		imageVector = when (serverType) {
			ServerType.SUBSONIC -> Icons.Brand.Subsonic
			ServerType.NAVIDROME -> Icons.Brand.Navidrome
			ServerType.JELLYFIN -> Icons.Brand.Jellyfin
			ServerType.LOCAL -> Icons.Filled.Storage
		},
		contentDescription = serverType.prettyName,
		modifier = modifier
	)
}
