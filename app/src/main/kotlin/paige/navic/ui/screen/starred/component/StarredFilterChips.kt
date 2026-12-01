/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.starred.component

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import paige.navic.R
import paige.navic.icons.Icons
import paige.navic.icons.outlined.Album
import paige.navic.icons.outlined.Artist
import paige.navic.icons.outlined.Check
import paige.navic.icons.outlined.LibraryMusic
import paige.navic.icons.outlined.PlaylistPlay

@Composable
fun StarredFilterChips(
	selectedTab: StarredFilterTab,
	onSelectTab: (StarredFilterTab) -> Unit,
	songCount: Int,
	albumCount: Int,
	playlistCount: Int,
	artistCount: Int
) {
	Row(
		modifier = Modifier
			.fillMaxWidth()
			.horizontalScroll(rememberScrollState())
			.padding(horizontal = 16.dp),
		horizontalArrangement = Arrangement.spacedBy(8.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		StarredFilterTab.entries.forEach { tab ->
			val (label, count, icon) = when (tab) {
				StarredFilterTab.ALL -> Triple(stringResource(R.string.action_see_all), 0, null)
				StarredFilterTab.SONGS -> Triple(stringResource(R.string.title_songs), songCount, Icons.Outlined.LibraryMusic)
				StarredFilterTab.ALBUMS -> Triple(stringResource(R.string.title_albums), albumCount, Icons.Outlined.Album)
				StarredFilterTab.PLAYLISTS -> Triple(stringResource(R.string.title_playlists), playlistCount, Icons.Outlined.PlaylistPlay)
				StarredFilterTab.ARTISTS -> Triple(stringResource(R.string.title_artists), artistCount, Icons.Outlined.Artist)
			}

			if (tab == StarredFilterTab.ALL || count > 0) {
				val isSelected = tab == selectedTab
				FilterChip(
					modifier = Modifier.animateContentSize(),
					selected = isSelected,
					onClick = { onSelectTab(tab) },
					label = {
						Text(
							text = if (count > 0) "$label ($count)" else label,
							maxLines = 1
						)
					},
					leadingIcon = {
						if (isSelected) {
							Icon(
								imageVector = Icons.Outlined.Check,
								contentDescription = null,
								modifier = Modifier.size(FilterChipDefaults.IconSize)
							)
						} else if (icon != null) {
							Icon(
								imageVector = icon,
								contentDescription = null,
								modifier = Modifier.size(FilterChipDefaults.IconSize)
							)
						}
					},
					shape = MaterialTheme.shapes.small
				)
			}
		}
	}
}
