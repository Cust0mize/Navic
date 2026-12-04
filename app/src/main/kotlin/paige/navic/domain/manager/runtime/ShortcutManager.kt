/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.manager.runtime

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import paige.navic.R
import paige.navic.core.common.util.AppIntents
import paige.navic.domain.manager.session.SessionManager

class ShortcutManager(
	private val context: Context,
	private val sessionManager: SessionManager,
	private val imageLoader: ImageLoader
) {
	private val scope = CoroutineScope(Dispatchers.Default)

	fun pushShortcut(
		id: String,
		coverArtId: String?,
		title: String,
		destination: String
	) = scope.launch {
		ShortcutManagerCompat.removeDynamicShortcuts(context, listOf(id))

		val bitmap = coverArtId?.let { coverArtId ->
			imageLoader.execute(
				ImageRequest.Builder(context)
					.data(sessionManager.getCoverArtUrl(coverArtId))
					.build()
			).image?.toBitmap()
		}
		val icon = bitmap?.let { bitmap ->
			IconCompat.createWithBitmap(bitmap)
		} ?: IconCompat.createWithResource(context, R.drawable.ic_note)

		val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)!!.apply {
			action = Intent.ACTION_VIEW
			flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or
				Intent.FLAG_ACTIVITY_CLEAR_TOP
			putExtra(AppIntents.EXTRA_DESTINATION, destination)
			putExtra(AppIntents.EXTRA_ID, id)
		}

		val shortcut = ShortcutInfoCompat.Builder(context, id)
			.setShortLabel(title)
			.setLongLabel(title)
			.setIcon(icon)
			.setIntent(intent)
			.build()

		ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
		removeOldShortcuts()
	}

	private fun removeOldShortcuts() = scope.launch {
		val limit = ShortcutManagerCompat.getMaxShortcutCountPerActivity(context)
		val shortcutIds = ShortcutManagerCompat.getDynamicShortcuts(context)
			.filterIndexed { index, _ -> index >= limit }
			.map { it.id }
		ShortcutManagerCompat.removeDynamicShortcuts(context, shortcutIds)
	}
}
