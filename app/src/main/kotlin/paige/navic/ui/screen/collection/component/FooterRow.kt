/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.collection.component

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import paige.navic.R
import paige.navic.core.common.util.toSummaryString
import paige.navic.designsystem.theme.defaultFont
import paige.navic.domain.model.DomainSongCollection

@Composable
fun CollectionDetailScreenFooterRow(
	collection: DomainSongCollection
) {
	Text(
		buildString {
			append(
				pluralStringResource(
					R.plurals.count_songs,
					collection.songCount,
					collection.songCount
				)
			)
			collection.duration
				?.toSummaryString(showSeconds = true)
				?.let { computed ->
					append(" • ")
					append(computed)
				}
		},
		style = MaterialTheme.typography.titleSmall,
		fontFamily = defaultFont(round = 100f),
		color = MaterialTheme.colorScheme.onSurfaceVariant,
		modifier = Modifier
			.fillMaxWidth()
			.padding(
				horizontal = 16.dp,
				vertical = 8.dp
			)
	)
}
