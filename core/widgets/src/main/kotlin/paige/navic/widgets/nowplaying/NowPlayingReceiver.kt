/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.widgets.nowplaying

import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.state.updateAppWidgetState
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

private const val NOW_PLAYING_UPDATED_ACTION_SUFFIX = ".NOW_PLAYING_UPDATED"

/**
 * Base receiver class which widgets' receivers will inherit from. Used with `NowPlayingWidget`
 */
abstract class NowPlayingReceiver : GlanceAppWidgetReceiver() {

	abstract val widgetClass: Class<out NowPlayingWidget>

	override val glanceAppWidget: GlanceAppWidget by lazy {
		widgetClass.getDeclaredConstructor().newInstance()
	}

	override fun onReceive(context: Context, intent: Intent) {
		super.onReceive(context, intent)

		if (intent.action != "${context.packageName}$NOW_PLAYING_UPDATED_ACTION_SUFFIX") return

		val isLoading = intent.getBooleanExtra("isLoading", false)
		val isPlaying = intent.getBooleanExtra("isPlaying", false)
		val title = intent.getStringExtra("title") ?: ""
		val artist = intent.getStringExtra("artist") ?: ""
		val artUrl = intent.getStringExtra("artUrl")

		val pendingResult = goAsync()

		MainScope().launch {
			try {
				val glanceIds = GlanceAppWidgetManager(context).getGlanceIds(widgetClass)
				glanceIds.forEach { id ->
					updateAppWidgetState(context, id) { prefs ->
						prefs[NowPlayingKeys.isLoading] = isLoading
						prefs[NowPlayingKeys.isPlaying] = isPlaying
						prefs[NowPlayingKeys.titleKey] = title
						prefs[NowPlayingKeys.artistKey] = artist
						prefs[NowPlayingKeys.artUrlKey] = artUrl ?: ""
					}
					glanceAppWidget.update(context, id)
				}
			} finally {
				runCatching { pendingResult.finish() }
			}
		}
	}
}
